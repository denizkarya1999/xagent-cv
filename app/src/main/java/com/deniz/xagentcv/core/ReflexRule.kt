package com.deniz.xagentcv.core

/**
 * Reflex rule: when any box covers more than a threshold share of the frame, the robot takes the
 * reflex action at once and the VLM is skipped. To avoid flicker the condition must hold on
 * [requiredFrames] frames in a row.
 */
class ReflexTracker(private val requiredFrames: Int = DEFAULT_REQUIRED_FRAMES) {
    init {
        require(requiredFrames >= 1)
    }

    var streak: Int = 0
        private set

    /** Feed one frame. Returns true when the reflex should fire on this frame. */
    fun update(detections: List<Detection>, thresholdPercent: Int): Boolean {
        streak = if (exceeds(detections, thresholdPercent)) streak + 1 else 0
        return streak >= requiredFrames
    }

    fun reset() {
        streak = 0
    }

    companion object {
        const val DEFAULT_REQUIRED_FRAMES = 2
        const val DEFAULT_THRESHOLD_PERCENT = 25

        /** Largest share of the frame covered by a single box, 0..1. */
        fun largestBoxFraction(detections: List<Detection>): Float =
            detections.maxOfOrNull { it.box.area } ?: 0f

        /** True when a box covers MORE than the threshold (exactly at the threshold does not count). */
        fun exceeds(detections: List<Detection>, thresholdPercent: Int): Boolean =
            largestBoxFraction(detections) > thresholdPercent / 100f
    }
}
