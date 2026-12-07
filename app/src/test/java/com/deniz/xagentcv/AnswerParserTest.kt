package com.deniz.xagentcv

import com.deniz.xagentcv.core.AnswerParser
import com.deniz.xagentcv.core.AnswerParser.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerParserTest {
    private val actions = listOf("MOVE_FORWARD", "TURN_LEFT", "TURN_RIGHT", "STOP")
    private fun parse(answer: String, names: List<String> = actions) = AnswerParser.parse(answer, names)

    @Test
    fun exactName() {
        val parsed = parse("TURN_LEFT")
        assertEquals("TURN_LEFT", parsed.action)
        assertEquals(Outcome.MATCHED, parsed.outcome)
        assertFalse(parsed.failed)
    }

    @Test
    fun caseDoesNotMatter() {
        assertEquals("TURN_RIGHT", parse("turn_right").action)
        assertEquals("MOVE_FORWARD", parse(" Move_Forward.").action)
    }

    @Test
    fun surroundingTextAndPunctuationAreIgnored() {
        assertEquals("MOVE_FORWARD", parse("The path is clear, so: MOVE_FORWARD.").action)
        assertEquals("TURN_LEFT", parse("\"TURN_LEFT\"\n").action)
        assertEquals("STOP", parse("Answer: STOP!").action)
    }

    @Test
    fun theFirstActionInTheAnswerWins() {
        assertEquals("TURN_LEFT", parse("TURN_LEFT, because STOP is not needed").action)
        assertEquals("STOP", parse("STOP then TURN_LEFT").action)
        // Order of the action list does not matter, only the position in the answer.
        assertEquals("STOP", parse("STOP then MOVE_FORWARD", names = actions.reversed()).action)
    }

    @Test
    fun onlyWholeWordsMatch() {
        assertEquals(Outcome.NO_ACTION_FOUND, parse("STOPPED").outcome)
        assertEquals(Outcome.NO_ACTION_FOUND, parse("NONSTOP").outcome)
        assertEquals(Outcome.NO_ACTION_FOUND, parse("MOVE_FORWARD_FAST").outcome)
        assertEquals(Outcome.NO_ACTION_FOUND, parse("XTURN_LEFT").outcome)
        assertEquals(Outcome.NO_ACTION_FOUND, parse("STOP2").outcome)
    }

    @Test
    fun aPartialWordIsSkippedAndALaterWholeWordIsFound() {
        assertEquals("TURN_RIGHT", parse("STOPPED? No: TURN_RIGHT").action)
    }

    @Test
    fun spaceOrHyphenIsAcceptedInPlaceOfTheUnderscore() {
        assertEquals("TURN_LEFT", parse("turn left").action)
        assertEquals("MOVE_FORWARD", parse("Move-Forward").action)
    }

    @Test
    fun shorterNameIsNotFoundInsideALongerOne() {
        val names = listOf("TURN", "TURN_LEFT")
        assertEquals("TURN_LEFT", parse("TURN_LEFT", names).action)
        assertEquals("TURN", parse("TURN now", names).action)
    }

    @Test
    fun grabIsNotFoundInsideDoNotGrab() {
        val names = listOf("GRAB", "DO_NOT_GRAB", "MOVE_AROUND", "WAIT")
        assertEquals("DO_NOT_GRAB", parse("DO_NOT_GRAB", names).action)
        assertEquals("DO_NOT_GRAB", parse("do not grab", names).action)
        assertEquals("DO_NOT_GRAB", parse("Do-not-grab.", names).action)
        assertEquals("DO_NOT_GRAB", parse("DO_NOT_GRAB: the object is a person", names).action)
        assertEquals("GRAB", parse("GRAB", names).action)
        assertEquals("GRAB", parse("GRAB: a laptop, keyboard, mouse, cell phone, tool, cable or electronic part is in view", names).action)
        assertEquals("MOVE_AROUND", parse("move around", names).action)
        assertEquals("WAIT", parse("WAIT, do not grab yet", names).action)
    }

    @Test
    fun aNegationInOtherWordsIsNotUnderstood() {
        // Known limit: the parser looks for action names only. It does not understand sentences.
        val names = listOf("GRAB", "DO_NOT_GRAB", "MOVE_AROUND", "WAIT")
        assertEquals("GRAB", parse("Don't grab it", names).action)
    }

    @Test
    fun emptyAnswerIsAFailureWithoutAnAction() {
        for (answer in listOf("", "   ", "\n\t")) {
            val parsed = parse(answer)
            assertNull(parsed.action)
            assertEquals(Outcome.EMPTY_ANSWER, parsed.outcome)
            assertTrue(parsed.failed)
        }
    }

    @Test
    fun answerWithoutAnActionIsAFailureWithoutAnAction() {
        val parsed = parse("I see a bus on the street.")
        assertNull(parsed.action)
        assertEquals(Outcome.NO_ACTION_FOUND, parsed.outcome)
        assertTrue(parsed.failed)
    }

    @Test
    fun worksWithASingleCustomAction() {
        assertEquals("WAVE_ARM_2", parse("ok wave_arm_2", listOf("WAVE_ARM_2")).action)
    }
}
