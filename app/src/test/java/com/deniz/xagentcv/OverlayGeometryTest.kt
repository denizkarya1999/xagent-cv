package com.deniz.xagentcv

import com.deniz.xagentcv.core.Box
import com.deniz.xagentcv.core.OverlayGeometry
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayGeometryTest {
    @Test
    fun sameAspectFillsTheWholeContainer() {
        // Live mode, portrait: a 3:4 frame in a 3:4 container.
        val fit = OverlayGeometry.fit(300f, 400f, 3f / 4f)
        assertEquals(0f, fit.left, 1e-3f)
        assertEquals(0f, fit.top, 1e-3f)
        assertEquals(300f, fit.width, 1e-3f)
        assertEquals(400f, fit.height, 1e-3f)
    }

    @Test
    fun landscapeFrameInLandscapeContainer() {
        val fit = OverlayGeometry.fit(400f, 300f, 4f / 3f)
        assertEquals(400f, fit.width, 1e-3f)
        assertEquals(300f, fit.height, 1e-3f)
    }

    @Test
    fun wideImageInTallContainerIsCenteredVertically() {
        // File mode: a 4:3 photo shown in the 3:4 container.
        val fit = OverlayGeometry.fit(300f, 400f, 4f / 3f)
        assertEquals(0f, fit.left, 1e-3f)
        assertEquals(300f, fit.width, 1e-3f)
        assertEquals(225f, fit.height, 1e-3f)
        assertEquals(87.5f, fit.top, 1e-3f)
    }

    @Test
    fun tallImageInWideContainerIsCenteredHorizontally() {
        val fit = OverlayGeometry.fit(400f, 300f, 9f / 16f)
        assertEquals(300f, fit.height, 1e-3f)
        assertEquals(168.75f, fit.width, 1e-3f)
        assertEquals((400f - 168.75f) / 2f, fit.left, 1e-3f)
    }

    @Test
    fun boxesArePlacedInsideTheFittedArea() {
        val fit = OverlayGeometry.fit(300f, 400f, 4f / 3f) // 300 x 225 at top 87.5
        val box = OverlayGeometry.place(Box(0.25f, 0.5f, 0.75f, 1f), fit)
        assertEquals(75f, box.left, 1e-3f)
        assertEquals(87.5f + 112.5f, box.top, 1e-3f)
        assertEquals(150f, box.width, 1e-3f)
        assertEquals(112.5f, box.height, 1e-3f)
        assertEquals(87.5f + 225f, box.bottom, 1e-3f)
    }

    @Test
    fun emptyContainerGivesAnEmptyArea() {
        assertEquals(0f, OverlayGeometry.fit(0f, 400f, 1f).width, 0f)
        assertEquals(0f, OverlayGeometry.fit(300f, 400f, 0f).height, 0f)
    }
}
