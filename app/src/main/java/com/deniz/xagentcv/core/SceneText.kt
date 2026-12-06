package com.deniz.xagentcv.core

import kotlin.math.roundToInt

/** Turns detections into the short text given to the VLM, for example "person (92%) left, near". */
object SceneText {
    const val NO_OBJECTS = "no objects detected"

    /** A box counts as "near" when it covers at least this share of the frame, or spans half its height. */
    const val NEAR_AREA = 0.08f
    const val NEAR_HEIGHT = 0.5f

    /** At most this many objects are listed, largest first, so the prompt stays inside the token budget. */
    const val MAX_OBJECTS = 6

    fun horizontal(box: Box): String = when {
        box.centerX < 1f / 3f -> "left"
        box.centerX > 2f / 3f -> "right"
        else -> "center"
    }

    fun distance(box: Box): String =
        if (box.area >= NEAR_AREA || box.height >= NEAR_HEIGHT) "near" else "far"

    fun describe(d: Detection): String =
        "${d.label} (${(d.score * 100).roundToInt().coerceIn(0, 100)}%) ${horizontal(d.box)}, ${distance(d.box)}"

    fun build(detections: List<Detection>, maxObjects: Int = MAX_OBJECTS): String {
        if (detections.isEmpty()) return NO_OBJECTS
        val listed = detections.sortedByDescending { it.box.area }.take(maxObjects)
        val text = listed.joinToString("; ") { describe(it) }
        val more = detections.size - listed.size
        return if (more > 0) "$text; and $more more" else text
    }
}
