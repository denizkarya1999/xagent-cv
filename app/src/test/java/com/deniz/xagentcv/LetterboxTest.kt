package com.deniz.xagentcv

import com.deniz.xagentcv.core.Letterbox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterboxTest {
    @Test
    fun landscapeFrameIsCenteredVertically() {
        val lb = Letterbox.compute(640, 480, 640)
        assertEquals(640, lb.drawnW)
        assertEquals(480, lb.drawnH)
        assertEquals(0, lb.offsetX)
        assertEquals(80, lb.offsetY)
    }

    @Test
    fun portraitFrameIsCenteredHorizontally() {
        val lb = Letterbox.compute(480, 640, 640)
        assertEquals(480, lb.drawnW)
        assertEquals(640, lb.drawnH)
        assertEquals(80, lb.offsetX)
        assertEquals(0, lb.offsetY)
    }

    @Test
    fun largeImageIsScaledDownKeepingAspect() {
        val lb = Letterbox.compute(4000, 3000, 640)
        assertEquals(640, lb.drawnW)
        assertEquals(480, lb.drawnH)
        assertEquals(80, lb.offsetY)
    }

    @Test
    fun smallImageIsScaledUp() {
        val lb = Letterbox.compute(100, 50, 640)
        assertEquals(640, lb.drawnW)
        assertEquals(320, lb.drawnH)
        assertEquals(160, lb.offsetY)
    }

    @Test
    fun squareImageFillsTheInput() {
        val lb = Letterbox.compute(512, 512, 640)
        assertEquals(640, lb.drawnW)
        assertEquals(640, lb.drawnH)
        assertEquals(0, lb.offsetX)
        assertEquals(0, lb.offsetY)
    }

    @Test
    fun undoLetterboxMapsModelPixelsBackToTheSource() {
        val lb = Letterbox.compute(640, 480, 640)
        // The whole drawn area maps to the whole source image.
        val whole = lb.unmap(0f, 80f, 640f, 560f)
        assertEquals(0f, whole.left, 1e-6f)
        assertEquals(0f, whole.top, 1e-6f)
        assertEquals(1f, whole.right, 1e-6f)
        assertEquals(1f, whole.bottom, 1e-6f)
        // The center of the model input is the center of the source.
        assertEquals(0.5f, lb.unmapX(320f), 1e-6f)
        assertEquals(0.5f, lb.unmapY(320f), 1e-6f)
    }

    @Test
    fun undoLetterboxClampsBoxesThatReachIntoThePadding() {
        val lb = Letterbox.compute(640, 480, 640)
        val box = lb.unmap(-20f, 0f, 700f, 640f)
        assertEquals(0f, box.left, 0f)
        assertEquals(0f, box.top, 0f)
        assertEquals(1f, box.right, 0f)
        assertEquals(1f, box.bottom, 0f)
    }

    @Test
    fun mapThenUnmapIsTheIdentity() {
        for ((w, h) in listOf(640 to 480, 480 to 640, 1920 to 1080, 1080 to 2400, 9248 to 6936, 333 to 777)) {
            val lb = Letterbox.compute(w, h, 640)
            assertTrue(lb.offsetX >= 0 && lb.offsetY >= 0)
            assertTrue(lb.offsetX + lb.drawnW <= 640 && lb.offsetY + lb.drawnH <= 640)
            for (n in listOf(0f, 0.1f, 0.25f, 0.5f, 0.9f, 1f)) {
                assertEquals("x $n for ${w}x$h", n, lb.unmapX(lb.mapX(n)), 1e-5f)
                assertEquals("y $n for ${w}x$h", n, lb.unmapY(lb.mapY(n)), 1e-5f)
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyImages() {
        Letterbox.compute(0, 480, 640)
    }
}
