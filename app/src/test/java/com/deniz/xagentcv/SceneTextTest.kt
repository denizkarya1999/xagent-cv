package com.deniz.xagentcv

import com.deniz.xagentcv.core.Box
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.SceneText
import org.junit.Assert.assertEquals
import org.junit.Test

class SceneTextTest {
    private fun det(label: String, score: Float, l: Float, t: Float, r: Float, b: Float) = Detection(0, label, score, Box(l, t, r, b))

    @Test
    fun matchesTheExampleFromTheSpec() {
        // Left third, and tall enough to be near.
        assertEquals("person (92%) left, near", SceneText.describe(det("person", 0.92f, 0.05f, 0.2f, 0.3f, 0.9f)))
    }

    @Test
    fun horizontalPositionUsesThirdsOfTheFrame() {
        assertEquals("left", SceneText.horizontal(Box(0.0f, 0f, 0.2f, 0.1f)))
        assertEquals("center", SceneText.horizontal(Box(0.4f, 0f, 0.6f, 0.1f)))
        assertEquals("right", SceneText.horizontal(Box(0.8f, 0f, 1.0f, 0.1f)))
        assertEquals("center", SceneText.horizontal(Box(0.3f, 0f, 0.4f, 0.1f)))
        assertEquals("left", SceneText.horizontal(Box(0.2f, 0f, 0.4f, 0.1f)))
        assertEquals("right", SceneText.horizontal(Box(0.6f, 0f, 0.8f, 0.1f)))
    }

    @Test
    fun nearMeansLargeAreaOrTall() {
        assertEquals("near", SceneText.distance(Box(0f, 0f, 0.3f, 0.3f))) // 9% of the frame
        assertEquals("near", SceneText.distance(Box(0.45f, 0.2f, 0.5f, 0.75f))) // thin but 55% tall
        assertEquals("far", SceneText.distance(Box(0f, 0f, 0.2f, 0.2f))) // 4% and short
        assertEquals("far", SceneText.distance(Box(0.5f, 0.5f, 0.52f, 0.55f)))
    }

    @Test
    fun scoreIsRoundedToAPercentage() {
        assertEquals("cup (71%) center, far", SceneText.describe(det("cup", 0.706f, 0.45f, 0.45f, 0.55f, 0.55f)))
        assertEquals("cup (100%) center, far", SceneText.describe(det("cup", 0.999f, 0.45f, 0.45f, 0.55f, 0.55f)))
    }

    @Test
    fun emptySceneHasAFixedText() {
        assertEquals("no objects detected", SceneText.build(emptyList()))
    }

    @Test
    fun objectsAreListedLargestFirst() {
        val text = SceneText.build(
            listOf(
                det("cup", 0.5f, 0.8f, 0.8f, 0.9f, 0.9f),
                det("person", 0.9f, 0.0f, 0.0f, 0.3f, 1.0f),
            ),
        )
        assertEquals("person (90%) left, near; cup (50%) right, far", text)
    }

    @Test
    fun longListsAreCutWithACount() {
        val many = (0 until 9).map { det("chair", 0.5f, 0.1f * it, 0f, 0.1f * it + 0.05f, 0.05f + it * 0.01f) }
        val text = SceneText.build(many, maxObjects = 6)
        assertEquals(6, text.split("; ").count { it.startsWith("chair") })
        assertEquals(true, text.endsWith("; and 3 more"))
    }
}
