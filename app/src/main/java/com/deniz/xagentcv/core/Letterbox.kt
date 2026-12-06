package com.deniz.xagentcv.core

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Letterbox geometry: the source image is scaled to fit inside a [dst] x [dst] square, keeping its
 * aspect ratio, and centered. The unused border is filled with gray by the caller.
 *
 * [offsetX]/[offsetY] is where the scaled image is drawn, [drawnW]/[drawnH] is its size, all in
 * model-input pixels. The same numbers are used to draw and to map boxes back, so they cannot drift.
 */
data class Letterbox(
    val srcW: Int,
    val srcH: Int,
    val dst: Int,
    val offsetX: Int,
    val offsetY: Int,
    val drawnW: Int,
    val drawnH: Int,
) {
    /** Maps one x coordinate from model-input pixels to 0..1 of the source width. */
    fun unmapX(x: Float): Float = ((x - offsetX) / drawnW).coerceIn(0f, 1f)

    /** Maps one y coordinate from model-input pixels to 0..1 of the source height. */
    fun unmapY(y: Float): Float = ((y - offsetY) / drawnH).coerceIn(0f, 1f)

    /** Undoes the letterbox for a corner-format box given in model-input pixels. */
    fun unmap(x1: Float, y1: Float, x2: Float, y2: Float): Box =
        Box(unmapX(x1), unmapY(y1), unmapX(x2), unmapY(y2))

    /** Forward mapping, used by tests: a normalized source point to model-input pixels. */
    fun mapX(nx: Float): Float = offsetX + nx * drawnW
    fun mapY(ny: Float): Float = offsetY + ny * drawnH

    companion object {
        fun compute(srcW: Int, srcH: Int, dst: Int = 640): Letterbox {
            require(srcW > 0 && srcH > 0 && dst > 0) { "sizes must be positive" }
            val scale = min(dst.toFloat() / srcW, dst.toFloat() / srcH)
            val drawnW = (srcW * scale).roundToInt().coerceIn(1, dst)
            val drawnH = (srcH * scale).roundToInt().coerceIn(1, dst)
            return Letterbox(
                srcW = srcW,
                srcH = srcH,
                dst = dst,
                offsetX = (dst - drawnW) / 2,
                offsetY = (dst - drawnH) / 2,
                drawnW = drawnW,
                drawnH = drawnH,
            )
        }
    }
}
