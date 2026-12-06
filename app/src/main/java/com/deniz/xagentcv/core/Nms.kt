package com.deniz.xagentcv.core

import kotlin.math.max
import kotlin.math.min

/** A candidate box in model-input pixels, corner format. */
data class Candidate(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val score: Float,
    val classId: Int,
) {
    val area: Float get() = max(0f, x2 - x1) * max(0f, y2 - y1)
}

object Nms {
    fun iou(a: Candidate, b: Candidate): Float {
        val ix = max(0f, min(a.x2, b.x2) - max(a.x1, b.x1))
        val iy = max(0f, min(a.y2, b.y2) - max(a.y1, b.y1))
        val inter = ix * iy
        val union = a.area + b.area - inter
        return if (union <= 0f) 0f else inter / union
    }

    /**
     * Class-aware non-maximum suppression: a box is dropped only when a higher-scoring box of the
     * SAME class overlaps it by more than [iouThreshold]. Returns boxes sorted by score, highest first.
     */
    fun run(candidates: List<Candidate>, iouThreshold: Float, maxDetections: Int = 100): List<Candidate> {
        val sorted = candidates.sortedByDescending { it.score }
        val kept = ArrayList<Candidate>(min(sorted.size, maxDetections))
        for (c in sorted) {
            if (kept.size >= maxDetections) break
            var suppressed = false
            for (k in kept) {
                if (k.classId == c.classId && iou(k, c) > iouThreshold) {
                    suppressed = true
                    break
                }
            }
            if (!suppressed) kept += c
        }
        return kept
    }
}
