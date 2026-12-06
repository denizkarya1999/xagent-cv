package com.deniz.xagentcv.ui.detect

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.OverlayGeometry
import com.deniz.xagentcv.ui.theme.XAgentTheme
import kotlin.math.roundToInt

/**
 * Draws detection boxes and label chips over the camera preview (Live) or the image (File).
 * The same overlay is used in both modes.
 *
 * @param frameAspect width / height of the frame the boxes were computed on. The boxes are placed
 *   on the area that frame occupies when fitted in this view, so they stay aligned in portrait and
 *   landscape and for images of any shape.
 * @param alert true in the STOP / reflex state: boxes and chips turn red.
 */
@Composable
fun OverlayView(detections: List<Detection>, frameAspect: Float, alert: Boolean, modifier: Modifier = Modifier) {
    val colors = XAgentTheme.colors
    val boxColor = if (alert) colors.alertBox else colors.overlayBox
    val chipColor = if (alert) colors.alertChip else colors.overlayChip
    val chipTextColor = if (alert) colors.alertChipText else colors.overlayChipText
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)

    Canvas(modifier) {
        if (detections.isEmpty()) return@Canvas
        val content = OverlayGeometry.fit(size.width, size.height, frameAspect)
        if (content.width <= 0f || content.height <= 0f) return@Canvas
        val stroke = 2.5.dp.toPx()
        val corner = CornerRadius(6.dp.toPx())
        val padding = 4.dp.toPx()
        // Labels follow the system font size, but only up to a point: at the largest setting the chips
        // would cover the boxes they name (the same text is in the result panel at full size).
        val labelDensity = Density(density, fontScale.coerceAtMost(MAX_LABEL_FONT_SCALE))

        for (detection in detections) {
            val box = OverlayGeometry.place(detection.box, content)
            drawRoundRect(
                color = boxColor,
                topLeft = Offset(box.left, box.top),
                size = Size(box.width, box.height),
                cornerRadius = corner,
                style = Stroke(width = stroke),
            )
            val label = "${detection.label} ${(detection.score * 100).roundToInt()}%"
            val text = measurer.measure(label, labelStyle, maxLines = 1, density = labelDensity)
            val chipWidth = text.size.width + 2 * padding
            val chipHeight = text.size.height + padding
            val maxLeft = (content.right - chipWidth).coerceAtLeast(content.left)
            val chipLeft = box.left.coerceIn(content.left, maxLeft)
            // Above the box when there is room, otherwise inside its top edge.
            val chipTop = if (box.top - chipHeight >= content.top) box.top - chipHeight else box.top
            drawRoundRect(color = chipColor, topLeft = Offset(chipLeft, chipTop), size = Size(chipWidth, chipHeight), cornerRadius = corner)
            drawText(text, color = chipTextColor, topLeft = Offset(chipLeft + padding, chipTop + padding / 2))
        }
    }
}

private const val MAX_LABEL_FONT_SCALE = 1.3f
