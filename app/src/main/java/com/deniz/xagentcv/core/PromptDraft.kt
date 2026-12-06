package com.deniz.xagentcv.core

/**
 * The not-yet-saved state of the "Prompt and Actions" screen.
 *
 * "Max answer tokens" is kept as the typed text so that an invalid entry can be shown with an error
 * instead of being silently changed. All editing rules live here so they can be unit tested.
 */
data class PromptDraft(
    val instruction: String,
    val reasoning: ReasoningMode,
    val maxTokensText: String,
    val actions: List<RobotAction>,
    val reflexAction: String,
    val fallbackAction: String,
    /** Messages for the user caused by an edit, for example a reset reflex action. */
    val notices: List<String> = emptyList(),
) {
    /** The draft as a config. An unreadable token count becomes -1, which [PromptBuilder.validate] rejects. */
    fun toConfig(): PromptConfig = PromptConfig(
        instruction = instruction,
        reasoning = reasoning,
        maxAnswerTokens = maxTokensText.trim().toIntOrNull() ?: -1,
        actions = actions,
        reflexAction = reflexAction,
        fallbackAction = fallbackAction,
    )

    fun errors(): Map<String, String> = PromptBuilder.validate(toConfig())

    fun isSameAs(config: PromptConfig): Boolean = toConfig() == config

    fun withoutNotices(): PromptDraft = copy(notices = emptyList())

    /** Adds an action at the end. Returns null and leaves the draft alone when the input is invalid. */
    fun addAction(name: String, description: String): PromptDraft? {
        if (ActionRules.nameError(name, actions.map { it.name }) != null) return null
        if (ActionRules.descriptionError(description) != null) return null
        return copy(actions = actions + RobotAction(name, description.trim()))
    }

    /** Changes an action. A renamed reflex or fallback action keeps its role under the new name. */
    fun editAction(index: Int, name: String, description: String): PromptDraft? {
        val old = actions.getOrNull(index) ?: return null
        val others = actions.filterIndexed { i, _ -> i != index }.map { it.name }
        if (ActionRules.nameError(name, others) != null) return null
        if (ActionRules.descriptionError(description) != null) return null
        return copy(
            actions = actions.toMutableList().apply { set(index, RobotAction(name, description.trim())) },
            reflexAction = if (reflexAction == old.name) name else reflexAction,
            fallbackAction = if (fallbackAction == old.name) name else fallbackAction,
        )
    }

    /**
     * Deletes an action. The last remaining action cannot be deleted. When the deleted action was the
     * reflex or fallback action, that role is reset (STOP if it exists, otherwise the first action)
     * and a notice is added so the user is told.
     */
    fun deleteAction(index: Int): PromptDraft {
        if (index !in actions.indices) return this
        if (actions.size <= 1) return copy(notices = notices + "Keep at least one action.")
        val remaining = actions.filterIndexed { i, _ -> i != index }
        val resolved = ActionRules.resolveSpecialActions(remaining, reflexAction, fallbackAction)
        return copy(
            actions = remaining,
            reflexAction = resolved.reflexAction,
            fallbackAction = resolved.fallbackAction,
            notices = notices + resolved.notices,
        )
    }

    fun moveAction(index: Int, delta: Int): PromptDraft =
        copy(actions = ActionRules.moved(actions, index, index + delta))

    companion object {
        fun from(config: PromptConfig): PromptDraft = PromptDraft(
            instruction = config.instruction,
            reasoning = config.reasoning,
            maxTokensText = config.maxAnswerTokens.toString(),
            actions = config.actions,
            reflexAction = config.reflexAction,
            fallbackAction = config.fallbackAction,
        )
    }
}
