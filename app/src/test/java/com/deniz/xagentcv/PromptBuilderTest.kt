package com.deniz.xagentcv

import com.deniz.xagentcv.core.PromptBudget
import com.deniz.xagentcv.core.PromptBuilder
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReasoningMode
import com.deniz.xagentcv.core.RobotAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {
    @Test
    fun defaultsMatchTheSpec() {
        val config = PromptConfig()
        assertEquals("You control a small robot. Look at the image and the detector text.", config.instruction)
        assertEquals(ReasoningMode.OFF, config.reasoning)
        assertEquals(32, config.maxAnswerTokens)
        assertEquals(listOf("MOVE_FORWARD", "TURN_LEFT", "TURN_RIGHT", "STOP"), config.actionNames)
        assertEquals("STOP", config.reflexAction)
        assertEquals("STOP", config.fallbackAction)
    }

    @Test
    fun finalPromptIsInstructionThenDetectorThenActionsThenFormat() {
        val config = PromptConfig(
            instruction = "You control a small robot.",
            actions = listOf(RobotAction("GO", "path is clear"), RobotAction("STOP")),
        )
        assertEquals(
            "You control a small robot.\n" +
                "Detector: person (92%) left, near\n" +
                "Allowed actions:\n" +
                "GO: path is clear\n" +
                "STOP\n" +
                "Answer with exactly one action name and nothing else.",
            PromptBuilder.build(config, "person (92%) left, near"),
        )
    }

    @Test
    fun shortReasoningChangesOnlyTheAnswerFormat() {
        val off = PromptBuilder.build(PromptConfig(reasoning = ReasoningMode.OFF), "x")
        val short = PromptBuilder.build(PromptConfig(reasoning = ReasoningMode.SHORT), "x")
        assertTrue(off.endsWith(PromptBuilder.ANSWER_FORMAT_OFF))
        assertTrue(short.endsWith(PromptBuilder.ANSWER_FORMAT_SHORT))
        assertEquals(off.removeSuffix(PromptBuilder.ANSWER_FORMAT_OFF), short.removeSuffix(PromptBuilder.ANSWER_FORMAT_SHORT))
    }

    @Test
    fun everyActionIsListedInOrderWithItsDescription() {
        val text = PromptBuilder.build(PromptConfig(), "x")
        val lines = text.lines()
        val start = lines.indexOf("Allowed actions:")
        assertEquals("MOVE_FORWARD: the path ahead is clear", lines[start + 1])
        assertEquals("TURN_LEFT: there is an obstacle on the right", lines[start + 2])
        assertEquals("TURN_RIGHT: there is an obstacle on the left", lines[start + 3])
        assertEquals("STOP: something is very close", lines[start + 4])
    }

    @Test
    fun emptySceneTextBecomesNoObjects() {
        assertTrue(PromptBuilder.build(PromptConfig(), "  ").contains("Detector: no objects detected\n"))
    }

    @Test
    fun actionWithoutDescriptionIsJustTheName() {
        assertEquals("STOP", PromptBuilder.actionLine(RobotAction("STOP", "  ")))
        assertEquals("STOP: now", PromptBuilder.actionLine(RobotAction("STOP", " now ")))
    }

    @Test
    fun validConfigHasNoErrors() {
        assertTrue(PromptBuilder.validate(PromptConfig()).isEmpty())
    }

    @Test
    fun validationFindsEachProblem() {
        assertTrue(PromptBuilder.FIELD_INSTRUCTION in PromptBuilder.validate(PromptConfig(instruction = "  ")))
        assertTrue(PromptBuilder.FIELD_INSTRUCTION in PromptBuilder.validate(PromptConfig(instruction = "x".repeat(601))))
        assertTrue(PromptBuilder.FIELD_MAX_TOKENS in PromptBuilder.validate(PromptConfig(maxAnswerTokens = 0)))
        assertTrue(PromptBuilder.FIELD_MAX_TOKENS in PromptBuilder.validate(PromptConfig(maxAnswerTokens = 257)))
        assertTrue(PromptBuilder.FIELD_MAX_TOKENS in PromptBuilder.validate(PromptConfig(maxAnswerTokens = -1)))
        assertTrue(PromptBuilder.FIELD_ACTIONS in PromptBuilder.validate(PromptConfig(actions = emptyList())))
        assertTrue(PromptBuilder.FIELD_REFLEX in PromptBuilder.validate(PromptConfig(reflexAction = "JUMP")))
        assertTrue(PromptBuilder.FIELD_FALLBACK in PromptBuilder.validate(PromptConfig(fallbackAction = "JUMP")))
        assertFalse(PromptBuilder.FIELD_MAX_TOKENS in PromptBuilder.validate(PromptConfig(maxAnswerTokens = 256)))
    }

    // ---- Token budget: 512 tokens, the image uses 64 ----

    @Test
    fun budgetConstantsMatchTheModel() {
        assertEquals(512, PromptBudget.CONTEXT_TOKENS)
        assertEquals(64, PromptBudget.IMAGE_TOKENS)
    }

    @Test
    fun smallPromptIsOk() {
        val report = PromptBudget.evaluate(textTokens = 90, maxAnswerTokens = 32, exact = true)
        assertEquals(PromptBudget.Level.OK, report.level)
        assertEquals(90 + 64 + 11 + 32, report.totalTokens)
        assertEquals(512 - 197, report.freeTokens)
    }

    @Test
    fun warnsWhenDetectorTextMightNotFit() {
        // 330 + 75 + 32 = 437: fits, but not with 96 more tokens of detector text.
        assertEquals(PromptBudget.Level.WARN, PromptBudget.evaluate(330, 32, exact = true).level)
    }

    @Test
    fun blocksWhenItCannotFitAtAll() {
        // 420 + 75 + 32 = 527 > 512.
        val report = PromptBudget.evaluate(420, 32, exact = true)
        assertEquals(PromptBudget.Level.BLOCK, report.level)
        assertTrue(report.freeTokens < 0)
    }

    @Test
    fun boundariesAreExact() {
        // total == 512 is not a block; total + 96 == 512 is not a warning.
        assertEquals(PromptBudget.Level.WARN, PromptBudget.evaluate(512 - 75 - 32, 32, exact = true).level)
        assertEquals(PromptBudget.Level.BLOCK, PromptBudget.evaluate(512 - 75 - 32 + 1, 32, exact = true).level)
        assertEquals(PromptBudget.Level.OK, PromptBudget.evaluate(512 - 75 - 32 - 96, 32, exact = true).level)
        assertEquals(PromptBudget.Level.WARN, PromptBudget.evaluate(512 - 75 - 32 - 95, 32, exact = true).level)
    }

    @Test
    fun estimateSaysSo() {
        assertTrue(PromptBudget.evaluate(90, 32, exact = false).message.contains("about"))
        assertFalse(PromptBudget.evaluate(90, 32, exact = true).message.contains("about"))
    }

    @Test
    fun roomForAnswerIsCappedByTheContext() {
        assertEquals(32, PromptBudget.roomForAnswer(promptTokens = 200, requested = 32))
        assertEquals(12, PromptBudget.roomForAnswer(promptTokens = 500, requested = 32))
        assertEquals(0, PromptBudget.roomForAnswer(promptTokens = 512, requested = 32))
        assertTrue(PromptBudget.roomForAnswer(promptTokens = 600, requested = 32) < 0)
    }

    @Test
    fun roughTokenEstimateLeansHigh() {
        assertEquals(0, PromptBudget.estimateTokens(""))
        assertEquals(4, PromptBudget.estimateTokens("0123456789"))
    }
}
