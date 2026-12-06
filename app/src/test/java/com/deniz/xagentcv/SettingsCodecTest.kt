package com.deniz.xagentcv

import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReasoningMode
import com.deniz.xagentcv.core.RobotAction
import com.deniz.xagentcv.data.AppSettings
import com.deniz.xagentcv.data.SettingsCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsCodecTest {
    @Test
    fun defaultsMatchTheSpec() {
        val d = AppSettings()
        assertEquals(25, d.reflexThresholdPercent)
        assertFalse(d.sendFileActionsToRobot)
        assertFalse(d.showDebugLine)
    }

    @Test
    fun nothingStoredGivesDefaults() {
        assertEquals(AppSettings(), SettingsCodec.decode(emptyMap()))
    }

    @Test
    fun roundTrip() {
        val custom = AppSettings(
            prompt = PromptConfig(
                instruction = "Line one.\nLine two with \"quotes\" and a\ttab.",
                reasoning = ReasoningMode.SHORT,
                maxAnswerTokens = 48,
                actions = listOf(RobotAction("GO", "path: clear, go"), RobotAction("HALT"), RobotAction("SPIN_2", "turn around")),
                reflexAction = "HALT",
                fallbackAction = "SPIN_2",
            ),
            reflexThresholdPercent = 40,
            sendFileActionsToRobot = true,
            showDebugLine = true,
            yoloThreads = 2,
            vlmThreads = 3,
        )
        assertEquals(custom, SettingsCodec.decode(SettingsCodec.encode(custom)))
    }

    @Test
    fun damagedValuesFallBackToDefaultsFieldByField() {
        val stored = SettingsCodec.encode(AppSettings()).toMutableMap<String, String?>()
        stored[SettingsCodec.KEY_MAX_TOKENS] = "lots"
        stored[SettingsCodec.KEY_REASONING] = "LOUD"
        stored[SettingsCodec.KEY_REFLEX_PERCENT] = "400"
        stored[SettingsCodec.KEY_YOLO_THREADS] = "64"
        stored[SettingsCodec.KEY_ACTIONS] = "not valid\tx\nSTOP\t"
        stored[SettingsCodec.KEY_INSTRUCTION] = "kept"
        val decoded = SettingsCodec.decode(stored)
        assertEquals(32, decoded.prompt.maxAnswerTokens)
        assertEquals(ReasoningMode.OFF, decoded.prompt.reasoning)
        assertEquals(25, decoded.reflexThresholdPercent)
        assertEquals(AppSettings.DEFAULT_THREADS, decoded.yoloThreads)
        assertEquals(AppSettings().prompt.actions, decoded.prompt.actions)
        assertEquals("kept", decoded.prompt.instruction)
    }

    @Test
    fun reflexAndFallbackMustExistInTheStoredList() {
        val stored = SettingsCodec.encode(AppSettings()).toMutableMap<String, String?>()
        stored[SettingsCodec.KEY_ACTIONS] = SettingsCodec.encodeActions(listOf(RobotAction("GO"), RobotAction("WAIT")))
        // STOP is no longer in the list: both roles move to the first action.
        val decoded = SettingsCodec.decode(stored)
        assertEquals("GO", decoded.prompt.reflexAction)
        assertEquals("GO", decoded.prompt.fallbackAction)
    }

    @Test
    fun actionListEncodingKeepsOrderAndDescriptions() {
        val actions = listOf(RobotAction("B", "second: with, punctuation"), RobotAction("A"), RobotAction("C", "x"))
        assertEquals(actions, SettingsCodec.decodeActions(SettingsCodec.encodeActions(actions)))
    }
}
