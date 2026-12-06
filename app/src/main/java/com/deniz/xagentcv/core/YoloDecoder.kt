package com.deniz.xagentcv.core

/**
 * Turns the raw YOLO output tensor into detections.
 *
 * Two layouts are handled, chosen from the output shape (see section 2.4 of the export notebook):
 *  - raw head  `[1, 4 + classes, anchors]` (YOLO26n default export gives `[1, 84, 8400]`):
 *    per anchor `cx, cy, w, h` in model-input pixels, then one 0..1 score per class.
 *    NMS is NOT in the model, so it is applied here.
 *  - NMS-free head `[1, detections, 6]`: `x1, y1, x2, y2, score, class`. Only a score filter is needed.
 */
object YoloDecoder {
    const val DEFAULT_CONFIDENCE = 0.25f
    const val DEFAULT_IOU = 0.45f
    const val MAX_DETECTIONS = 100

    enum class Layout { RAW_NEEDS_NMS, END_TO_END }

    fun layoutOf(shape: LongArray): Layout {
        require(shape.size == 3 && shape[0] == 1L) { "unexpected YOLO output shape ${shape.contentToString()}" }
        // End-to-end exports end in 6 values per row; the raw head ends in the number of anchors (8400).
        return if (shape[2] == 6L) Layout.END_TO_END else Layout.RAW_NEEDS_NMS
    }

    fun decode(
        output: FloatArray,
        shape: LongArray,
        labels: List<String>,
        letterbox: Letterbox,
        confidence: Float = DEFAULT_CONFIDENCE,
        iou: Float = DEFAULT_IOU,
        maxDetections: Int = MAX_DETECTIONS,
    ): List<Detection> {
        val kept = when (layoutOf(shape)) {
            Layout.RAW_NEEDS_NMS -> Nms.run(rawCandidates(output, shape, confidence), iou, maxDetections)
            Layout.END_TO_END -> endToEndCandidates(output, shape, confidence)
                .sortedByDescending { it.score }
                .take(maxDetections)
        }
        return kept.map { c ->
            Detection(
                classId = c.classId,
                label = labels.getOrElse(c.classId) { "class ${c.classId}" },
                score = c.score,
                box = letterbox.unmap(c.x1, c.y1, c.x2, c.y2),
            )
        }.filter { it.box.area > 0f }
    }

    /** `[1, C, N]`, stored row by row: value for channel c of anchor i is at `c * N + i`. */
    fun rawCandidates(output: FloatArray, shape: LongArray, confidence: Float): List<Candidate> {
        val channels = shape[1].toInt()
        val anchors = shape[2].toInt()
        require(channels > 4) { "raw YOLO output needs at least one class channel" }
        require(output.size >= channels * anchors) { "YOLO output is smaller than its shape" }
        val result = ArrayList<Candidate>()
        for (i in 0 until anchors) {
            var best = confidence
            var bestClass = -1
            for (c in 4 until channels) {
                val s = output[c * anchors + i]
                if (s > best) {
                    best = s
                    bestClass = c - 4
                }
            }
            if (bestClass < 0) continue
            val cx = output[i]
            val cy = output[anchors + i]
            val w = output[2 * anchors + i]
            val h = output[3 * anchors + i]
            result += Candidate(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, best, bestClass)
        }
        return result
    }

    /** `[1, N, 6]`: rows of `x1, y1, x2, y2, score, class`. */
    fun endToEndCandidates(output: FloatArray, shape: LongArray, confidence: Float): List<Candidate> {
        val rows = shape[1].toInt()
        val cols = shape[2].toInt()
        require(cols >= 6) { "end-to-end YOLO output needs 6 values per row" }
        require(output.size >= rows * cols) { "YOLO output is smaller than its shape" }
        val result = ArrayList<Candidate>()
        for (r in 0 until rows) {
            val o = r * cols
            val score = output[o + 4]
            if (score > confidence) {
                result += Candidate(output[o], output[o + 1], output[o + 2], output[o + 3], score, output[o + 5].toInt())
            }
        }
        return result
    }
}
