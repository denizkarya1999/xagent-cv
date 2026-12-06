package com.deniz.xagentcv.ml

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** Names and locations of the four model files the app needs. */
object ModelFiles {
    const val YOLO = "yolo.pt"
    const val LABELS = "labels.txt"
    const val VLM = "smolvlm.pte"
    const val TOKENIZER = "tokenizer.json"
    val REQUIRED: List<String> = listOf(YOLO, LABELS, VLM, TOKENIZER)

    /** Sub-folder of the app's files folder that holds the models. */
    const val DIR_NAME = "models"

    /** Other names the same files are known by, accepted by "Import models". */
    private val ALIASES: Map<String, String> = mapOf(
        "yolo_lite.pt" to YOLO,
        "smolvlm2_256m_video_instruct_xnnpack_8da8w.pte" to VLM,
    )

    /** Maps a picked file name to one of [REQUIRED], or null when it is not a model file. */
    fun canonicalName(displayName: String): String? {
        val name = displayName.trim().substringAfterLast('/').lowercase()
        return REQUIRED.firstOrNull { it == name } ?: ALIASES[name]
    }

    data class Folder(val dir: File, val present: List<String>, val missing: List<String>) {
        val complete: Boolean get() = missing.isEmpty()
    }

    data class Scan(val folders: List<Folder>) {
        /** The first folder (in the given order) that has all four files, or null. */
        val ready: Folder? get() = folders.firstOrNull { it.complete }
    }

    private fun isPresent(file: File): Boolean = file.isFile && file.length() > 0

    /** Looks at each folder in order: the app's external files folder first, then the internal one. */
    fun scan(dirs: List<File>): Scan = Scan(
        dirs.map { dir ->
            val (present, missing) = REQUIRED.partition { isPresent(File(dir, it)) }
            Folder(dir, present, missing)
        },
    )

    /**
     * Where "Import models" should copy to: the folder that already holds the most model files
     * (so an import completes a folder that was partly filled with adb), otherwise the last
     * (internal) folder, which is always writable.
     */
    fun importTarget(scan: Scan): File? {
        if (scan.folders.isEmpty()) return null
        val best = scan.folders.maxByOrNull { it.present.size } ?: return null
        return if (best.present.isEmpty()) scan.folders.last().dir else best.dir
    }
}

/**
 * Checks model files BEFORE they are handed to the native runtimes.
 *
 * This matters because ExecuTorch reports many errors by aborting the process instead of throwing
 * a Java exception (see TESTING.md), so a damaged file must be caught here, in plain Kotlin.
 * Every function returns null when the file looks right, or a message for the user.
 */
object ModelValidator {
    fun checkYolo(file: File): String? {
        if (!file.isFile) return "${file.name} is missing."
        return try {
            ZipFile(file).use { zip ->
                var hasBytecode = false
                var hasData = false
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name.endsWith("/bytecode.pkl")) hasBytecode = true
                    if (name.endsWith("/data.pkl")) hasData = true
                }
                when {
                    hasBytecode -> null
                    hasData -> "${file.name} is a plain TorchScript file. The app needs the mobile (lite interpreter) " +
                        "file that the export notebook saves as yolo.pt."
                    else -> "${file.name} is not a PyTorch model file."
                }
            }
        } catch (e: Exception) {
            "${file.name} cannot be read. It may be incomplete: copy it again. (${e.message})"
        }
    }

    fun checkVlm(file: File): String? {
        if (!file.isFile) return "${file.name} is missing."
        val length = file.length()
        if (length < 64) return "${file.name} is too small to be a model. Copy it again."
        return try {
            val head = ByteArray(40)
            RandomAccessFile(file, "r").use { it.readFully(head) }
            val buffer = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val magic = String(head, 4, 4, Charsets.US_ASCII)
            if (magic != "ET12") {
                return "${file.name} is not an ExecuTorch program this app can read (found \"${magic.filter { it.code in 32..126 }}\")."
            }
            val extended = String(head, 8, 4, Charsets.US_ASCII)
            if (extended != "eh00") return null // no extended header: nothing more to check
            val headerLength = buffer.getInt(12)
            val programSize = buffer.getLong(16)
            val segmentBase = buffer.getLong(24)
            val segmentDataSize = if (headerLength >= 32) buffer.getLong(32) else 0L
            val expected = maxOf(programSize, segmentBase + segmentDataSize)
            if (programSize <= 0 || segmentBase < 0 || segmentDataSize < 0) {
                "${file.name} has a damaged header. Copy it again."
            } else if (length < expected) {
                "${file.name} is incomplete: ${length / MB} MB of ${expected / MB} MB. Copy it again."
            } else {
                null
            }
        } catch (e: Exception) {
            "${file.name} cannot be read. (${e.message})"
        }
    }

    /** Reads class names, one per line. Throws [IllegalArgumentException] with a user message when empty. */
    fun readLabels(file: File): List<String> {
        val labels = file.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        require(labels.isNotEmpty()) { "${file.name} is empty. It should hold one class name per line." }
        return labels
    }

    private const val MB = 1024L * 1024L
}
