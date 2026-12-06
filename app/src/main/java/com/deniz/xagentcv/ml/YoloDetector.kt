package com.deniz.xagentcv.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.Letterbox
import com.deniz.xagentcv.core.YoloDecoder
import com.deniz.xagentcv.quietly
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import org.pytorch.IValue
import org.pytorch.LiteModuleLoader
import org.pytorch.LitePyTorchAndroid
import org.pytorch.Module
import org.pytorch.Tensor

/**
 * YOLO26n object detector: a TorchScript `.pt` file run with PyTorch Mobile's lite interpreter
 * (`org.pytorch:pytorch_android_lite`).
 *
 * Input : `1 x 3 x 640 x 640` float32, RGB, 0..1, letterboxed with gray (114).
 * Output: decoded by [YoloDecoder] from the real output shape (`[1, 84, 8400]` for the default export).
 *
 * Not thread safe: call it from the single inference thread only. The input bitmap, pixel array and
 * tensor are allocated once and reused for every frame.
 */
class YoloDetector(modelFile: File, val labels: List<String>, threads: Int) : Closeable {

    data class Output(
        val detections: List<Detection>,
        val outputShape: LongArray,
        val preprocessMs: Long,
        val inferenceMs: Long,
        val decodeMs: Long,
    ) {
        val totalMs: Long get() = preprocessMs + inferenceMs + decodeMs
    }

    private val module: Module
    private val inputBuffer: FloatBuffer = Tensor.allocateFloatBuffer(3 * SIZE * SIZE)
    private val inputTensor: Tensor = Tensor.fromBlob(inputBuffer, longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong()))
    private val square: Bitmap = createBitmap(SIZE, SIZE)
    private val canvas = Canvas(square)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pixels = IntArray(SIZE * SIZE)
    private val planes = FloatArray(3 * SIZE * SIZE)
    private val destination = Rect()

    @Volatile
    private var closed = false

    init {
        setThreads(threads)
        module = LiteModuleLoader.load(modelFile.absolutePath)
    }

    /** PyTorch Mobile has one global thread pool; this sets its size. */
    fun setThreads(threads: Int) {
        LitePyTorchAndroid.setNumThreads(threads.coerceIn(1, 8))
    }

    fun detect(
        bitmap: Bitmap,
        confidence: Float = YoloDecoder.DEFAULT_CONFIDENCE,
        iou: Float = YoloDecoder.DEFAULT_IOU,
    ): Output {
        check(!closed) { "The detector was released." }
        val t0 = SystemClock.elapsedRealtimeNanos()
        val letterbox = Letterbox.compute(bitmap.width, bitmap.height, SIZE)
        preprocess(bitmap, letterbox)
        val t1 = SystemClock.elapsedRealtimeNanos()

        val result = module.forward(IValue.from(inputTensor))
        val tensor = when {
            result.isTensor -> result.toTensor()
            result.isTuple -> result.toTuple()[0].toTensor()
            result.isList -> result.toList()[0].toTensor()
            else -> throw IllegalStateException("The YOLO model returned an unexpected value.")
        }
        val shape = tensor.shape()
        val values = tensor.dataAsFloatArray
        val t2 = SystemClock.elapsedRealtimeNanos()

        val detections = YoloDecoder.decode(values, shape, labels, letterbox, confidence, iou)
        val t3 = SystemClock.elapsedRealtimeNanos()
        return Output(detections, shape, (t1 - t0) / NS_PER_MS, (t2 - t1) / NS_PER_MS, (t3 - t2) / NS_PER_MS)
    }

    private fun preprocess(bitmap: Bitmap, letterbox: Letterbox) {
        canvas.drawColor(PAD_COLOR)
        destination.set(
            letterbox.offsetX,
            letterbox.offsetY,
            letterbox.offsetX + letterbox.drawnW,
            letterbox.offsetY + letterbox.drawnH,
        )
        canvas.drawBitmap(bitmap, null, destination, paint)
        square.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        val area = SIZE * SIZE
        for (i in 0 until area) {
            val p = pixels[i]
            planes[i] = ((p shr 16) and 0xFF) * INV_255
            planes[area + i] = ((p shr 8) and 0xFF) * INV_255
            planes[2 * area + i] = (p and 0xFF) * INV_255
        }
        inputBuffer.rewind()
        inputBuffer.put(planes)
    }

    override fun close() {
        if (closed) return
        closed = true
        quietly("Releasing the detector") { module.destroy() }
        square.recycle()
    }

    companion object {
        const val SIZE = 640
        private const val INV_255 = 1f / 255f
        private const val NS_PER_MS = 1_000_000L
        private val PAD_COLOR = Color.rgb(114, 114, 114)
    }
}
