package com.deniz.xagentcv

import com.deniz.xagentcv.core.Candidate
import com.deniz.xagentcv.core.Nms
import org.junit.Assert.assertEquals
import org.junit.Test

class NmsTest {
    private fun box(x1: Float, y1: Float, x2: Float, y2: Float, score: Float, cls: Int = 0) = Candidate(x1, y1, x2, y2, score, cls)

    @Test
    fun iouOfIdenticalBoxesIsOne() {
        assertEquals(1f, Nms.iou(box(0f, 0f, 10f, 10f, 1f), box(0f, 0f, 10f, 10f, 1f)), 1e-6f)
    }

    @Test
    fun iouOfSeparateBoxesIsZero() {
        assertEquals(0f, Nms.iou(box(0f, 0f, 10f, 10f, 1f), box(20f, 20f, 30f, 30f, 1f)), 0f)
    }

    @Test
    fun iouOfHalfOverlap() {
        // Two 10x10 boxes that share a 5x10 strip: 50 / (100 + 100 - 50).
        assertEquals(50f / 150f, Nms.iou(box(0f, 0f, 10f, 10f, 1f), box(5f, 0f, 15f, 10f, 1f)), 1e-6f)
    }

    @Test
    fun iouOfEmptyBoxesIsZero() {
        assertEquals(0f, Nms.iou(box(5f, 5f, 5f, 5f, 1f), box(5f, 5f, 5f, 5f, 1f)), 0f)
    }

    @Test
    fun keepsTheHighestScoringOfOverlappingBoxes() {
        val kept = Nms.run(
            listOf(box(0f, 0f, 100f, 100f, 0.6f), box(2f, 2f, 102f, 102f, 0.9f), box(4f, 0f, 100f, 98f, 0.7f)),
            iouThreshold = 0.45f,
        )
        assertEquals(1, kept.size)
        assertEquals(0.9f, kept[0].score, 0f)
    }

    @Test
    fun keepsOverlappingBoxesOfDifferentClasses() {
        val kept = Nms.run(listOf(box(0f, 0f, 100f, 100f, 0.9f, cls = 0), box(0f, 0f, 100f, 100f, 0.8f, cls = 1)), 0.45f)
        assertEquals(2, kept.size)
    }

    @Test
    fun keepsBoxesBelowTheIouThreshold() {
        // IoU is 1/3, below 0.45.
        val kept = Nms.run(listOf(box(0f, 0f, 10f, 10f, 0.9f), box(5f, 0f, 15f, 10f, 0.8f)), 0.45f)
        assertEquals(2, kept.size)
    }

    @Test
    fun resultIsSortedByScore() {
        val kept = Nms.run(listOf(box(0f, 0f, 10f, 10f, 0.3f), box(50f, 50f, 60f, 60f, 0.9f), box(100f, 100f, 110f, 110f, 0.6f)), 0.45f)
        assertEquals(listOf(0.9f, 0.6f, 0.3f), kept.map { it.score })
    }

    @Test
    fun respectsTheMaximumNumberOfDetections() {
        val many = (0 until 50).map { box(it * 20f, 0f, it * 20f + 10f, 10f, 0.5f + it * 0.001f) }
        assertEquals(10, Nms.run(many, 0.45f, maxDetections = 10).size)
    }

    @Test
    fun emptyInputGivesEmptyOutput() {
        assertEquals(0, Nms.run(emptyList(), 0.45f).size)
    }
}
