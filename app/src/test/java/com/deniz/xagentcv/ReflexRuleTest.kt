package com.deniz.xagentcv

import com.deniz.xagentcv.core.Box
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.ReflexTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReflexRuleTest {
    /** One detection that covers [fraction] of the frame. */
    private fun frame(fraction: Float) = listOf(Detection(0, "person", 0.9f, Box(0f, 0f, fraction, 1f)))
    private val big = frame(0.40f)
    private val small = frame(0.10f)

    @Test
    fun defaultsAre25PercentAndTwoFrames() {
        assertEquals(25, ReflexTracker.DEFAULT_THRESHOLD_PERCENT)
        assertEquals(2, ReflexTracker.DEFAULT_REQUIRED_FRAMES)
    }

    @Test
    fun exactlyAtTheThresholdDoesNotCount() {
        assertFalse(ReflexTracker.exceeds(frame(0.25f), 25))
        assertTrue(ReflexTracker.exceeds(frame(0.26f), 25))
    }

    @Test
    fun usesTheLargestBox() {
        val detections = small + big + small
        assertEquals(0.40f, ReflexTracker.largestBoxFraction(detections), 1e-6f)
        assertTrue(ReflexTracker.exceeds(detections, 25))
    }

    @Test
    fun noDetectionsNeverTrigger() {
        assertEquals(0f, ReflexTracker.largestBoxFraction(emptyList()), 0f)
        assertFalse(ReflexTracker.exceeds(emptyList(), 25))
    }

    @Test
    fun firesOnTheSecondFrameInARow() {
        val tracker = ReflexTracker()
        assertFalse("one frame is not enough", tracker.update(big, 25))
        assertTrue("second frame in a row fires", tracker.update(big, 25))
        assertTrue("keeps firing while the object stays", tracker.update(big, 25))
    }

    @Test
    fun aSmallFrameInBetweenResetsTheCount() {
        val tracker = ReflexTracker()
        assertFalse(tracker.update(big, 25))
        assertFalse(tracker.update(small, 25))
        assertEquals(0, tracker.streak)
        assertFalse("the count starts again", tracker.update(big, 25))
        assertTrue(tracker.update(big, 25))
    }

    @Test
    fun thresholdIsASetting() {
        val tracker = ReflexTracker()
        // 40% is below a 50% limit.
        assertFalse(tracker.update(big, 50))
        assertFalse(tracker.update(big, 50))
        // 10% is above a 5% limit.
        val low = ReflexTracker()
        assertFalse(low.update(small, 5))
        assertTrue(low.update(small, 5))
    }

    @Test
    fun resetClearsTheStreak() {
        val tracker = ReflexTracker()
        tracker.update(big, 25)
        tracker.reset()
        assertFalse(tracker.update(big, 25))
    }

    @Test
    fun requiredFramesCanBeChanged() {
        val tracker = ReflexTracker(requiredFrames = 3)
        assertFalse(tracker.update(big, 25))
        assertFalse(tracker.update(big, 25))
        assertTrue(tracker.update(big, 25))
    }
}
