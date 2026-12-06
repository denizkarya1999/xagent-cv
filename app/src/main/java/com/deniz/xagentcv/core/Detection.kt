package com.deniz.xagentcv.core

/** A box in normalized image coordinates: 0..1 from the left/top edge of the upright source image. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class Detection(
    val classId: Int,
    val label: String,
    val score: Float,
    val box: Box,
)
