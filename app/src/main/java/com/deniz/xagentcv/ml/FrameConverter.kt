package com.deniz.xagentcv.ml

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import androidx.camera.core.ImageProxy
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer

/**
 * Turns a CameraX analysis frame (`OUTPUT_IMAGE_FORMAT_RGBA_8888`) into an upright bitmap.
 *
 * The raw frame is copied into one reused bitmap; only the small rotated result is new per frame.
 * The caller closes the [ImageProxy]. Not thread safe: use it from the analysis thread only.
 */
class FrameConverter {
    private var raw: Bitmap? = null
    private var packed: ByteBuffer? = null
    private val matrix = Matrix()

    /**
     * @param cropRect the part of the frame that is visible in the preview ([ImageProxy.getCropRect]).
     * @param rotationDegrees how far the frame must be turned clockwise to be upright.
     */
    fun toUprightBitmap(image: ImageProxy, cropRect: Rect = image.cropRect, rotationDegrees: Int = image.imageInfo.rotationDegrees): Bitmap {
        val width = image.width
        val height = image.height
        val plane = image.planes[0]
        val source = plane.buffer
        source.rewind()

        var bitmap = raw
        if (bitmap == null || bitmap.width != width || bitmap.height != height) {
            bitmap?.recycle()
            bitmap = createBitmap(width, height)
            raw = bitmap
        }

        val rowBytes = width * 4
        if (plane.rowStride == rowBytes && plane.pixelStride == 4) {
            bitmap.copyPixelsFromBuffer(source)
        } else {
            // Rows are padded: copy them one by one into a tightly packed buffer.
            var buffer = packed
            if (buffer == null || buffer.capacity() != rowBytes * height) {
                buffer = ByteBuffer.allocateDirect(rowBytes * height)
                packed = buffer
            }
            buffer.rewind()
            val row = ByteArray(rowBytes)
            for (y in 0 until height) {
                source.position(y * plane.rowStride)
                source.get(row, 0, minOf(rowBytes, source.remaining()))
                buffer.put(row)
            }
            buffer.rewind()
            bitmap.copyPixelsFromBuffer(buffer)
        }

        val crop = Rect(cropRect)
        if (!crop.intersect(0, 0, width, height) || crop.width() <= 0 || crop.height() <= 0) crop.set(0, 0, width, height)
        matrix.reset()
        matrix.postRotate(rotationDegrees.toFloat())
        // createBitmap returns a NEW bitmap whenever a crop or a rotation is applied; copy otherwise,
        // because `raw` is overwritten by the next frame.
        val upright = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height(), matrix, true)
        return if (upright === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else upright
    }

    fun release() {
        raw?.recycle()
        raw = null
        packed = null
    }
}
