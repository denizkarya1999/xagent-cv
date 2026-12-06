package com.deniz.xagentcv

import com.deniz.xagentcv.core.ActionRules
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.PromptDraft
import com.deniz.xagentcv.core.RobotAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionRulesTest {
    @Test
    fun validNames() {
        for (name in listOf("STOP", "TURN_LEFT", "MOVE_FORWARD", "A", "ARM_2", "GO_2_LEFT", "X9")) {
            assertNull(name, ActionRules.nameError(name, emptyList()))
        }
    }

    @Test
    fun invalidNames() {
        for (name in listOf("", "stop", "Turn_Left", "TURN LEFT", "TURN-LEFT", "_STOP", "STOP_", "TURN__LEFT", "2FAST", "STOP!", "STÖP", "A".repeat(33))) {
            assertNotNull(name, ActionRules.nameError(name, emptyList()))
        }
    }

    @Test
    fun namesMustBeUnique() {
        assertNotNull(ActionRules.nameError("STOP", listOf("GO", "STOP")))
        assertNull(ActionRules.nameError("STOP", listOf("GO")))
    }

    @Test
    fun typingHelperMakesUpperSnakeCase() {
        assertEquals("TURN_LEFT", ActionRules.normalizeName(" turn left "))
        assertEquals("MOVE_FORWARD", ActionRules.normalizeName("move-forward"))
    }

    @Test
    fun descriptionIsOneShortLine() {
        assertNull(ActionRules.descriptionError(""))
        assertNull(ActionRules.descriptionError("the path ahead is clear"))
        assertNotNull(ActionRules.descriptionError("two\nlines"))
        assertNotNull(ActionRules.descriptionError("x".repeat(81)))
    }

    @Test
    fun listNeedsAtLeastOneValidUniqueAction() {
        assertNull(ActionRules.listError(ActionRules.DEFAULT_ACTIONS))
        assertNotNull(ActionRules.listError(emptyList()))
        assertNotNull(ActionRules.listError(listOf(RobotAction("STOP"), RobotAction("STOP"))))
        assertNotNull(ActionRules.listError(listOf(RobotAction("stop"))))
        assertNull(ActionRules.listError(listOf(RobotAction("ONLY_ONE"))))
    }

    @Test
    fun defaultsAreTheFourFromTheSpec() {
        assertEquals(listOf("MOVE_FORWARD", "TURN_LEFT", "TURN_RIGHT", "STOP"), ActionRules.DEFAULT_ACTIONS.map { it.name })
    }

    // ---- Editing the list (the draft of the Prompt and Actions screen) ----

    private val draft = PromptDraft.from(PromptConfig())

    @Test
    fun addAppendsAValidAction() {
        val added = draft.addAction("WAVE", "say hello")!!
        assertEquals(listOf("MOVE_FORWARD", "TURN_LEFT", "TURN_RIGHT", "STOP", "WAVE"), added.actions.map { it.name })
        assertNull("duplicate is refused", draft.addAction("STOP", ""))
        assertNull("bad name is refused", draft.addAction("wave", ""))
    }

    @Test
    fun deletingTheReflexActionResetsItAndTellsTheUser() {
        // STOP is both reflex and fallback by default. With STOP gone, the first action takes over.
        val after = draft.deleteAction(draft.actions.indexOfFirst { it.name == "STOP" })
        assertEquals(listOf("MOVE_FORWARD", "TURN_LEFT", "TURN_RIGHT"), after.actions.map { it.name })
        assertEquals("MOVE_FORWARD", after.reflexAction)
        assertEquals("MOVE_FORWARD", after.fallbackAction)
        assertEquals(2, after.notices.size)
        assertTrue(after.notices[0].contains("Reflex action STOP") && after.notices[0].contains("MOVE_FORWARD"))
        assertTrue(after.notices[1].contains("Fallback action STOP"))
        assertTrue(after.errors().isEmpty())
    }

    @Test
    fun deletedReflexActionFallsBackToStopWhenStopExists() {
        val custom = draft.copy(reflexAction = "TURN_LEFT", fallbackAction = "MOVE_FORWARD")
        val after = custom.deleteAction(custom.actions.indexOfFirst { it.name == "TURN_LEFT" })
        assertEquals("STOP", after.reflexAction)
        assertEquals("MOVE_FORWARD", after.fallbackAction)
        assertEquals(1, after.notices.size)
    }

    @Test
    fun deletingAnOrdinaryActionChangesNothingElse() {
        val after = draft.deleteAction(0)
        assertEquals("STOP", after.reflexAction)
        assertEquals("STOP", after.fallbackAction)
        assertTrue(after.notices.isEmpty())
    }

    @Test
    fun theLastActionCannotBeDeleted() {
        val one = draft.copy(actions = listOf(RobotAction("STOP")))
        val after = one.deleteAction(0)
        assertEquals(1, after.actions.size)
        assertTrue(after.notices.single().contains("at least one"))
    }

    @Test
    fun renamingTheReflexActionKeepsItsRole() {
        val index = draft.actions.indexOfFirst { it.name == "STOP" }
        val after = draft.editAction(index, "HALT", "stop now")!!
        assertEquals("HALT", after.reflexAction)
        assertEquals("HALT", after.fallbackAction)
        assertEquals("stop now", after.actions[index].description)
        assertNull("cannot rename to an existing name", draft.editAction(index, "TURN_LEFT", ""))
        assertNotNull("keeping the same name is fine", draft.editAction(index, "STOP", "changed"))
    }

    @Test
    fun reorderMovesOneStep() {
        assertEquals(listOf("TURN_LEFT", "MOVE_FORWARD", "TURN_RIGHT", "STOP"), draft.moveAction(0, 1).actions.map { it.name })
        assertEquals(listOf("MOVE_FORWARD", "TURN_LEFT", "STOP", "TURN_RIGHT"), draft.moveAction(3, -1).actions.map { it.name })
        assertEquals("moving past the end does nothing", draft.actions, draft.moveAction(3, 1).actions)
        assertEquals(draft.actions, draft.moveAction(0, -1).actions)
    }

    @Test
    fun draftRoundTripsAndDetectsChanges() {
        assertTrue(draft.isSameAs(PromptConfig()))
        assertFalse(draft.copy(instruction = "x").isSameAs(PromptConfig()))
        assertFalse(draft.copy(maxTokensText = "40").isSameAs(PromptConfig()))
    }

    @Test
    fun unreadableTokenCountIsAnError() {
        for (text in listOf("", "abc", "0", "9999")) {
            assertTrue(text, draft.copy(maxTokensText = text).errors().isNotEmpty())
        }
        assertTrue(draft.copy(maxTokensText = " 64 ").errors().isEmpty())
    }
}
