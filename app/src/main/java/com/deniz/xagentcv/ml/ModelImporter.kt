package com.deniz.xagentcv.ml

import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.util.Log
import com.deniz.xagentcv.quietly
import java.io.File
import java.io.IOException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** Progress of "Import models". */
data class ImportProgress(
    val running: Boolean = false,
    val currentFile: String? = null,
    val copiedBytes: Long = 0,
    val totalBytes: Long = 0,
    /** Shown when the import ends: what was copied, what was skipped, or why it failed. */
    val message: String? = null,
    val failed: Boolean = false,
) {
    val fraction: Float get() = if (totalBytes > 0) (copiedBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * Copies model files picked with the system file picker into the app's models folder.
 *
 * Files are streamed in 1 MB blocks (the 348 MB model is never held in memory), written to a
 * `.part` file first and renamed when complete, and free space is checked before anything is copied.
 */
object ModelImporter {
    private const val TAG = "XAgentImport"
    private const val BUFFER_BYTES = 1024 * 1024
    private const val SPACE_MARGIN_BYTES = 32L * 1024 * 1024

    private data class Picked(val uri: Uri, val displayName: String, val target: String, val size: Long)

    private fun describe(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size = -1L
        quietly("Reading the file name and size") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                    }
                }
        }
        return name to size
    }

    /**
     * @param targetDir where to copy to; if it cannot be written, [fallbackDir] is used.
     * @return the final progress value (also the last value passed to [onProgress]).
     */
    suspend fun import(
        context: Context,
        uris: List<Uri>,
        targetDir: File,
        fallbackDir: File,
        onProgress: (ImportProgress) -> Unit,
    ): ImportProgress {
        fun finish(message: String, failed: Boolean): ImportProgress =
            ImportProgress(running = false, message = message, failed = failed).also(onProgress)

        if (uris.isEmpty()) return finish("No files were chosen.", failed = false)

        val skipped = ArrayList<String>()
        val picked = LinkedHashMap<String, Picked>()
        for (uri in uris) {
            val (name, size) = describe(context, uri)
            val target = ModelFiles.canonicalName(name)
            if (target == null) skipped += name else picked[target] = Picked(uri, name, target, size)
        }
        if (picked.isEmpty()) {
            return finish(
                "None of the chosen files is a model file. Choose ${ModelFiles.REQUIRED.joinToString()}.",
                failed = true,
            )
        }

        var dir = targetDir
        if (!isWritable(dir)) dir = fallbackDir
        if (!isWritable(dir)) return finish("The app's models folder cannot be written.", failed = true)

        val total = picked.values.sumOf { it.size.coerceAtLeast(0) }
        val reusable = picked.values.sumOf { File(dir, it.target).length() }
        val free = freeBytes(context, dir)
        if (free + reusable < total + SPACE_MARGIN_BYTES) {
            return finish(
                "Not enough free storage: the files need ${mb(total)} MB and ${mb(free)} MB is free.",
                failed = true,
            )
        }

        var copied = 0L
        val buffer = ByteArray(BUFFER_BYTES)
        try {
            for (file in picked.values) {
                onProgress(ImportProgress(true, file.target, copied, total))
                val part = File(dir, file.target + ".part")
                val destination = File(dir, file.target)
                try {
                    val input = context.contentResolver.openInputStream(file.uri)
                        ?: throw IOException("${file.displayName} cannot be opened.")
                    input.use { source ->
                        part.outputStream().use { sink ->
                            var lastReport = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = source.read(buffer)
                                if (read < 0) break
                                sink.write(buffer, 0, read)
                                copied += read
                                if (copied - lastReport >= 4L * BUFFER_BYTES) {
                                    lastReport = copied
                                    onProgress(ImportProgress(true, file.target, copied, maxOf(total, copied)))
                                }
                            }
                            sink.fd.sync()
                        }
                    }
                    if (part.length() == 0L) throw IOException("${file.displayName} is empty.")
                    if (destination.exists() && !destination.delete()) {
                        throw IOException("The old ${file.target} cannot be replaced.")
                    }
                    if (!part.renameTo(destination)) throw IOException("${file.target} cannot be saved.")
                } finally {
                    if (part.exists()) part.delete()
                }
                Log.i(TAG, "Imported ${file.displayName} -> $destination (${destination.length()} bytes)")
            }
        } catch (e: IOException) {
            Log.e(TAG, "Import failed", e)
            return finish("Import failed: ${e.message}", failed = true)
        } catch (e: SecurityException) {
            Log.e(TAG, "Import failed", e)
            return finish("Import failed: the app is not allowed to read that file.", failed = true)
        }

        val summary = buildString {
            append("Copied ${picked.keys.joinToString()} to $dir.")
            if (skipped.isNotEmpty()) append(" Skipped (not model files): ${skipped.joinToString()}.")
        }
        return finish(summary, failed = false)
    }

    /**
     * Space the app can use in [dir]'s storage volume. `getAllocatableBytes` also counts cached data
     * the system would clear to make room; if it cannot answer, the plain free space is used.
     */
    private fun freeBytes(context: Context, dir: File): Long = try {
        val storage = context.getSystemService(StorageManager::class.java)
        storage.getAllocatableBytes(storage.getUuidForPath(dir))
    } catch (e: IOException) {
        dir.usableSpace
    } catch (e: RuntimeException) {
        dir.usableSpace
    }

    private fun isWritable(dir: File): Boolean = runCatching {
        dir.mkdirs()
        val probe = File(dir, ".write_test")
        probe.writeText("ok")
        probe.delete()
        true
    }.getOrDefault(false)

    private fun mb(bytes: Long): Long = bytes / (1024 * 1024)
}
