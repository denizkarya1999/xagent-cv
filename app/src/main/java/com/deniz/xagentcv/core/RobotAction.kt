package com.deniz.xagentcv.core

/** One action the robot can take. [name] is UPPER_SNAKE_CASE and unique; [description] is one optional line. */
data class RobotAction(val name: String, val description: String = "")

/** Validation rules for the editable action list on the "Prompt and Actions" screen. */
object ActionRules {
    const val STOP = "STOP"

    /**
     * The standard result when the VLM fails: it could not run, its answer was empty, or the answer
     * named no allowed action. It is not an action the model can choose, so the name is reserved.
     */
    const val ERROR = "ERROR"
    const val MAX_NAME_LENGTH = 32
    const val MAX_DESCRIPTION_LENGTH = 80

    private val NAME_PATTERN = Regex("^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$")

    /** The reflex action of the default scenario. */
    const val DEFAULT_REFLEX_ACTION = "WAIT"

    /**
     * The default scenario: a robot arm that collects the items needed for software development
     * and for assembling a robot, and decides whether to grab what it sees.
     *
     * The descriptions were chosen by measurement (`DecisionQualityTest`, see TESTING.md): the small
     * VLM follows concrete words. "no objects detected" is the detector's own text for an empty frame.
     */
    val DEFAULT_ACTIONS: List<RobotAction> = listOf(
        RobotAction("GRAB", "a laptop, keyboard, mouse, cell phone, tool, cable or electronic part is in view"),
        RobotAction("DO_NOT_GRAB", "a person, an animal or another thing is in view"),
        RobotAction("MOVE_AROUND", "no objects detected"),
        RobotAction(DEFAULT_REFLEX_ACTION, "something is very close or the view is not clear"),
    )

    /** Helps while typing: "turn left" becomes "TURN_LEFT". The result is still checked by [nameError]. */
    fun normalizeName(input: String): String =
        input.trim().uppercase().replace(Regex("[\\s-]+"), "_")

    /**
     * @param otherNames the names of all OTHER actions in the list (not the one being edited).
     * @return an error message for the user, or null when the name is valid.
     */
    fun nameError(name: String, otherNames: Collection<String>): String? = when {
        name.isEmpty() -> "Enter a name."
        name.length > MAX_NAME_LENGTH -> "Use at most $MAX_NAME_LENGTH characters."
        name == ERROR -> "$ERROR is reserved: it is the result when the VLM fails."
        !NAME_PATTERN.matches(name) -> "Use UPPER_SNAKE_CASE: capital letters, digits and single underscores, for example TURN_LEFT."
        otherNames.any { it.equals(name, ignoreCase = true) } -> "This name is already used."
        else -> null
    }

    fun descriptionError(description: String): String? = when {
        description.contains('\n') || description.contains('\r') -> "Keep the description on one line."
        description.length > MAX_DESCRIPTION_LENGTH -> "Use at most $MAX_DESCRIPTION_LENGTH characters."
        else -> null
    }

    /** Checks a whole list. Returns the first problem found, or null. */
    fun listError(actions: List<RobotAction>): String? {
        if (actions.isEmpty()) return "Keep at least one action."
        actions.forEachIndexed { index, action ->
            val others = actions.filterIndexed { i, _ -> i != index }.map { it.name }
            nameError(action.name, others)?.let { return "${action.name.ifEmpty { "Action ${index + 1}" }}: $it" }
            descriptionError(action.description)?.let { return "${action.name}: $it" }
        }
        return null
    }

    /** The action used when the chosen reflex action no longer exists: STOP if defined, else the first one. */
    fun safeDefault(actions: List<RobotAction>): String =
        actions.firstOrNull { it.name == STOP }?.name ?: actions.firstOrNull()?.name ?: STOP

    data class Resolved(val reflexAction: String, val notices: List<String>)

    /**
     * Makes sure the reflex action still exists after the list changed (delete or rename).
     * When it is gone it is reset with [safeDefault] and a notice for the user is returned.
     */
    fun resolveReflexAction(actions: List<RobotAction>, reflexAction: String): Resolved {
        if (actions.any { it.name == reflexAction }) return Resolved(reflexAction, emptyList())
        val replacement = safeDefault(actions)
        return Resolved(replacement, listOf("Reflex action $reflexAction no longer exists. It was reset to $replacement."))
    }

    fun moved(actions: List<RobotAction>, from: Int, to: Int): List<RobotAction> {
        if (from !in actions.indices || to !in actions.indices || from == to) return actions
        return actions.toMutableList().apply { add(to, removeAt(from)) }
    }
}
