package com.deniz.xagentcv

import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReasoningMode
import com.deniz.xagentcv.core.ReflexTracker
import com.deniz.xagentcv.core.RobotAction
import com.deniz.xagentcv.data.AppSettings
import com.deniz.xagentcv.data.SettingsCodec
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsCodecTest {
    @Test
    fun defaultsMatchTheSpec() {
        val d = AppSettings()
        assertEquals(PromptConfig(), d.prompt)
        assertEquals(ReasoningMode.OFF, d.prompt.reasoning)
        assertEquals(4, d.yoloThreads)
        assertEquals(4, d.vlmThreads)
        assertEquals(25, ReflexTracker.DEFAULT_THRESHOLD_PERCENT)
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
            ),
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
        // Keys of settings that were removed from the app may still be stored on a phone: they are ignored.
        stored["reflex_threshold_percent"] = "400"
        stored["show_debug_line"] = "true"
        stored["send_file_actions_to_robot"] = "true"
        stored["fallback_action"] = "TURN_LEFT"
        stored[SettingsCodec.KEY_YOLO_THREADS] = "64"
        stored[SettingsCodec.KEY_ACTIONS] = "not valid\tx\nSTOP\t"
        stored[SettingsCodec.KEY_INSTRUCTION] = "kept"
        val decoded = SettingsCodec.decode(stored)
        assertEquals(32, decoded.prompt.maxAnswerTokens)
        assertEquals(ReasoningMode.OFF, decoded.prompt.reasoning)
        assertEquals(AppSettings.DEFAULT_THREADS, decoded.yoloThreads)
        assertEquals(AppSettings().prompt.actions, decoded.prompt.actions)
        assertEquals("kept", decoded.prompt.instruction)
    }

    @Test
    fun reflexActionMustExistInTheStoredList() {
        val stored = SettingsCodec.encode(AppSettings()).toMutableMap<String, String?>()
        stored[SettingsCodec.KEY_ACTIONS] = SettingsCodec.encodeActions(listOf(RobotAction("GO"), RobotAction("HALT")))
        // The stored reflex action (WAIT) is no longer in the list: the reflex role moves to the first action.
        val decoded = SettingsCodec.decode(stored)
        assertEquals("GO", decoded.prompt.reflexAction)
    }

    @Test
    fun missingReflexActionBecomesTheDefaultOneWhenTheListHasIt() {
        // A fresh install stores nothing: the reflex action must be WAIT, not the first action (GRAB).
        assertEquals("WAIT", SettingsCodec.decode(emptyMap()).prompt.reflexAction)
        val stored = mapOf<String, String?>(
            SettingsCodec.KEY_ACTIONS to SettingsCodec.encodeActions(listOf(RobotAction("GO"), RobotAction("WAIT"))),
        )
        assertEquals("WAIT", SettingsCodec.decode(stored).prompt.reflexAction)
    }

    @Test
    fun actionListEncodingKeepsOrderAndDescriptions() {
        val actions = listOf(RobotAction("B", "second: with, punctuation"), RobotAction("A"), RobotAction("C", "x"))
        assertEquals(actions, SettingsCodec.decodeActions(SettingsCodec.encodeActions(actions)))
    }
}
