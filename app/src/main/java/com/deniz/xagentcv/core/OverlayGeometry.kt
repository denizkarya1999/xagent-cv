package com.deniz.xagentcv.core

/** A rectangle in container pixels. */
data class FitRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

/** Maps normalized detection boxes onto the view that shows the frame (camera preview or image). */
object OverlayGeometry {
    /**
     * Where content with [contentAspect] (width / height) sits when it is fitted inside a container
     * and centered: the same rule the image view and the camera container use. When the container
     * has the same aspect ratio as the content, the result is the whole container.
     */
    fun fit(containerWidth: Float, containerHeight: Float, contentAspect: Float): FitRect {
        if (containerWidth <= 0f || containerHeight <= 0f || contentAspect <= 0f) return FitRect(0f, 0f, 0f, 0f)
        val containerAspect = containerWidth / containerHeight
        return if (contentAspect > containerAspect) {
            val height = containerWidth / contentAspect
            FitRect(0f, (containerHeight - height) / 2f, containerWidth, height)
        } else {
            val width = containerHeight * contentAspect
            FitRect((containerWidth - width) / 2f, 0f, width, containerHeight)
        }
    }

    /** A normalized box placed inside the fitted content rectangle. */
    fun place(box: Box, content: FitRect): FitRect = FitRect(
        left = content.left + box.left * content.width,
        top = content.top + box.top * content.height,
        width = box.width * content.width,
        height = box.height * content.height,
    )
}
