package com.deniz.xagentcv

import com.deniz.xagentcv.core.Letterbox
import com.deniz.xagentcv.core.YoloDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YoloDecoderTest {
    private val labels = listOf("person", "chair")
    private val square = Letterbox.compute(640, 640, 640)

    @Test
    fun recognisesTheTwoOutputLayouts() {
        assertEquals(YoloDecoder.Layout.RAW_NEEDS_NMS, YoloDecoder.layoutOf(longArrayOf(1, 84, 8400)))
        assertEquals(YoloDecoder.Layout.END_TO_END, YoloDecoder.layoutOf(longArrayOf(1, 300, 6)))
        assertEquals(YoloDecoder.Layout.END_TO_END, YoloDecoder.layoutOf(longArrayOf(1, 1000, 6)))
    }

    /** Builds a raw `[1, 4 + classes, anchors]` tensor from rows of (cx, cy, w, h, scores...). */
    private fun raw(vararg anchors: FloatArray): Pair<FloatArray, LongArray> {
        val channels = anchors[0].size
        val out = FloatArray(channels * anchors.size)
        anchors.forEachIndexed { i, a -> for (c in 0 until channels) out[c * anchors.size + i] = a[c] }
        return out to longArrayOf(1, channels.toLong(), anchors.size.toLong())
    }

    @Test
    fun decodesRawOutputAndAppliesNms() {
        val (data, shape) = raw(
            floatArrayOf(320f, 320f, 200f, 400f, 0.90f, 0.05f), // person
            floatArrayOf(324f, 318f, 204f, 396f, 0.80f, 0.02f), // same person, suppressed by NMS
            floatArrayOf(100f, 100f, 50f, 50f, 0.10f, 0.70f), // chair
            floatArrayOf(500f, 500f, 40f, 40f, 0.10f, 0.20f), // below the confidence threshold
        )
        val detections = YoloDecoder.decode(data, shape, labels, square)
        assertEquals(2, detections.size)
        assertEquals("person", detections[0].label)
        assertEquals(0.90f, detections[0].score, 1e-6f)
        assertEquals("chair", detections[1].label)
        // cx 320, w 200 in a 640 input -> 220..420 -> 0.34375..0.65625
        assertEquals(220f / 640f, detections[0].box.left, 1e-5f)
        assertEquals(420f / 640f, detections[0].box.right, 1e-5f)
        assertEquals(120f / 640f, detections[0].box.top, 1e-5f)
        assertEquals(520f / 640f, detections[0].box.bottom, 1e-5f)
    }

    @Test
    fun rawOutputUndoesTheLetterbox() {
        // A 640x480 frame is drawn at y 80..560. A box centered in the model input is centered in the frame.
        val letterbox = Letterbox.compute(640, 480, 640)
        val (data, shape) = raw(floatArrayOf(320f, 320f, 320f, 240f, 0.9f, 0f))
        val box = YoloDecoder.decode(data, shape, labels, letterbox).single().box
        assertEquals(0.25f, box.left, 1e-5f)
        assertEquals(0.75f, box.right, 1e-5f)
        assertEquals(0.25f, box.top, 1e-5f)
        assertEquals(0.75f, box.bottom, 1e-5f)
    }

    @Test
    fun decodesEndToEndOutputWithoutNms() {
        // [1, 3, 6]: x1, y1, x2, y2, score, class
        val data = floatArrayOf(
            0f, 0f, 320f, 320f, 0.9f, 0f,
            0f, 0f, 320f, 320f, 0.8f, 1f,
            10f, 10f, 20f, 20f, 0.1f, 0f,
        )
        val detections = YoloDecoder.decode(data, longArrayOf(1, 3, 6), labels, square)
        assertEquals(listOf("person", "chair"), detections.map { it.label })
        assertEquals(0.5f, detections[0].box.right, 1e-6f)
    }

    @Test
    fun unknownClassIdsGetAPlaceholderLabel() {
        val data = floatArrayOf(0f, 0f, 100f, 100f, 0.9f, 7f)
        assertEquals("class 7", YoloDecoder.decode(data, longArrayOf(1, 1, 6), labels, square).single().label)
    }

    @Test
    fun handlesTheRealOutputSize() {
        // [1, 84, 8400] of zeros: nothing passes the threshold, and nothing crashes.
        val detections = YoloDecoder.decode(FloatArray(84 * 8400), longArrayOf(1, 84, 8400), List(80) { "c$it" }, square)
        assertTrue(detections.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutputSmallerThanItsShape() {
        YoloDecoder.decode(FloatArray(10), longArrayOf(1, 84, 8400), labels, square)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnexpectedShapes() {
        YoloDecoder.layoutOf(longArrayOf(84, 8400))
    }
}
