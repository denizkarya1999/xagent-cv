package com.deniz.xagentcv.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import com.deniz.xagentcv.quietly
import kotlin.math.max

/**
 * Opens a picked image (JPG, PNG, WebP) or video (MP4) for File mode.
 *
 * Images are never decoded at full size: the size is read first, then the file is decoded with
 * `inSampleSize` so the longer side is at most [MAX_SIDE] pixels. A 64 MP photo (9248 x 6936) is
 * decoded at 1/8 scale, about 4 MB of pixels instead of 256 MB. EXIF rotation is applied afterwards.
 */
object MediaLoader {
    private const val TAG = "XAgentMedia"

    /** Longest side of a decoded image or video frame. YOLO uses 640 and the VLM 512, so this is plenty. */
    const val MAX_SIDE = 2048

    sealed interface Loaded {
        data class Image(val bitmap: Bitmap, val name: String, val sourceWidth: Int, val sourceHeight: Int, val sampleSize: Int) : Loaded
        data class Video(val firstFrame: Bitmap, val name: String, val durationMs: Long) : Loaded
        data class Failed(val message: String) : Loaded
    }

    /** Smallest power of two that brings the longer side down to [maxSide] or less. */
    fun sampleSizeFor(width: Int, height: Int, maxSide: Int = MAX_SIDE): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / sample > maxSide) sample *= 2
        return sample
    }

    fun displayName(context: Context, uri: Uri): String {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        quietly("Reading the file name") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && index >= 0 && !cursor.isNull(index)) name = cursor.getString(index)
            }
        }
        return name
    }

    private fun isVideo(context: Context, uri: Uri, name: String): Boolean {
        val type = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return type?.startsWith("video/") == true || name.lowercase().endsWith(".mp4")
    }

    fun load(context: Context, uri: Uri): Loaded {
        val name = displayName(context, uri)
        return try {
            if (isVideo(context, uri, name)) loadVideo(context, uri, name) else loadImage(context, uri, name)
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "Out of memory opening $name", e)
            Loaded.Failed("Not enough memory to open $name.")
        } catch (e: SecurityException) {
            Loaded.Failed("The app is not allowed to read $name. Choose it again.")
        } catch (e: Exception) {
            Log.e(TAG, "Could not open $name", e)
            Loaded.Failed("$name could not be opened. (${e.message ?: e.javaClass.simpleName})")
        }
    }

    private fun loadImage(context: Context, uri: Uri, name: String): Loaded {
        val resolver = context.contentResolver

        // Pass 1: size only, no pixels. (decodeStream returns null here by design: only `bounds` is filled in.)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val stream = resolver.openInputStream(uri) ?: return Loaded.Failed("$name could not be opened.")
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return Loaded.Failed("$name is not an image the app can read. Use JPG, PNG or WebP (or an MP4 video).")
        }

        // Pass 2: decode scaled down.
        val sample = sampleSizeFor(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return Loaded.Failed("$name could not be decoded.")
        bitmap = toSoftwareArgb(bitmap)

        // EXIF orientation (photos from a phone camera are often stored rotated).
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        bitmap = applyExifOrientation(bitmap, orientation)

        Log.i(TAG, "Opened $name: ${bounds.outWidth}x${bounds.outHeight}, sample 1/$sample, EXIF $orientation -> ${bitmap.width}x${bitmap.height}")
        return Loaded.Image(bitmap, name, bounds.outWidth, bounds.outHeight, sample)
    }

    /** Returns an upright bitmap. The input is recycled when a new bitmap had to be made. */
    fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    /** The pipeline draws frames on a software canvas, which cannot read HARDWARE bitmaps. */
    fun toSoftwareArgb(bitmap: Bitmap): Bitmap {
        if (bitmap.config == Bitmap.Config.ARGB_8888) return bitmap
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return bitmap
        bitmap.recycle()
        return copy
    }

    private fun loadVideo(context: Context, uri: Uri, name: String): Loaded {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frame = frameAt(retriever, 0L)
                ?: return Loaded.Failed("No frame could be read from $name. Use an MP4 (H.264) video.")
            Log.i(TAG, "Opened video $name: $durationMs ms, frame ${frame.width}x${frame.height}")
            return Loaded.Video(frame, name, durationMs)
        } finally {
            quietly("Releasing the video reader") { retriever.release() }
        }
    }

    /** One frame of a video, scaled so the longer side is at most [MAX_SIDE]. Null when it cannot be read. */
    fun videoFrame(context: Context, uri: Uri, positionMs: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            frameAt(retriever, positionMs)
        } catch (e: Exception) {
            Log.e(TAG, "Could not read video frame at $positionMs ms", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "Out of memory reading a video frame", e)
            null
        } finally {
            quietly("Releasing the video reader") { retriever.release() }
        }
    }

    private fun frameAt(retriever: MediaMetadataRetriever, positionMs: Long): Bitmap? {
        val timeUs = positionMs * 1000L
        // Ask for a scaled frame only when the video is larger than needed: getScaledFrameAtTime also scales UP.
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val tooLarge = width <= 0 || height <= 0 || max(width, height) > MAX_SIDE
        val frame = if (tooLarge && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, MAX_SIDE, MAX_SIDE)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        } ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        var bitmap = toSoftwareArgb(frame)
        val sample = sampleSizeFor(bitmap.width, bitmap.height)
        if (sample > 1) {
            val scaled = bitmap.scale(bitmap.width / sample, bitmap.height / sample)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        return bitmap
    }
}
