package com.deniz.xagentcv.core

enum class ReasoningMode(val label: String) {
    OFF("Off"),
    SHORT("Short"),
}

/** Everything the user can edit on the "Prompt and Actions" screen that shapes the VLM prompt. */
data class PromptConfig(
    val instruction: String = DEFAULT_INSTRUCTION,
    val reasoning: ReasoningMode = ReasoningMode.OFF,
    val maxAnswerTokens: Int = DEFAULT_MAX_ANSWER_TOKENS,
    val actions: List<RobotAction> = ActionRules.DEFAULT_ACTIONS,
    val reflexAction: String = ActionRules.DEFAULT_REFLEX_ACTION,
) {
    val actionNames: List<String> get() = actions.map { it.name }

    companion object {
        const val DEFAULT_INSTRUCTION =
            "You control a robot arm. It collects items that are important for software development " +
                "and for assembling a robot, such as a laptop, a keyboard, a mouse, a cell phone, tools, " +
                "cables and electronic parts. Look at the image and the detector text."
        const val DEFAULT_MAX_ANSWER_TOKENS = 32
        const val MIN_ANSWER_TOKENS = 1
        const val MAX_ANSWER_TOKENS = 256
        const val MAX_INSTRUCTION_LENGTH = 600
    }
}

/**
 * Builds the text part of the VLM prompt:
 *
 *     <instruction>
 *     Detector: <scene text from YOLO>
 *     Allowed actions:
 *     NAME: description
 *     NAME
 *     <answer format>
 *
 * The image and the chat markers of the SmolVLM template are added by the VLM engine, not here.
 */
object PromptBuilder {
    const val ANSWER_FORMAT_OFF = "Answer with exactly one action name and nothing else."
    const val ANSWER_FORMAT_SHORT = "Answer with one action name first, then one short sentence that gives the reason."

    fun answerFormat(mode: ReasoningMode): String = when (mode) {
        ReasoningMode.OFF -> ANSWER_FORMAT_OFF
        ReasoningMode.SHORT -> ANSWER_FORMAT_SHORT
    }

    fun actionLine(action: RobotAction): String {
        val description = action.description.trim()
        return if (description.isEmpty()) action.name else "${action.name}: $description"
    }

    fun build(config: PromptConfig, sceneText: String): String = buildString {
        val instruction = config.instruction.trim()
        if (instruction.isNotEmpty()) append(instruction).append('\n')
        append("Detector: ").append(sceneText.trim().ifEmpty { SceneText.NO_OBJECTS }).append('\n')
        append("Allowed actions:\n")
        for (action in config.actions) append(actionLine(action)).append('\n')
        append(answerFormat(config.reasoning))
    }

    /** Checks the fields that are not part of the action list. Returns a message per field name, empty when valid. */
    fun validate(config: PromptConfig): Map<String, String> {
        val errors = LinkedHashMap<String, String>()
        if (config.instruction.isBlank()) {
            errors[FIELD_INSTRUCTION] = "Enter an instruction."
        } else if (config.instruction.length > PromptConfig.MAX_INSTRUCTION_LENGTH) {
            errors[FIELD_INSTRUCTION] = "Use at most ${PromptConfig.MAX_INSTRUCTION_LENGTH} characters."
        }
        if (config.maxAnswerTokens !in PromptConfig.MIN_ANSWER_TOKENS..PromptConfig.MAX_ANSWER_TOKENS) {
            errors[FIELD_MAX_TOKENS] =
                "Enter a number from ${PromptConfig.MIN_ANSWER_TOKENS} to ${PromptConfig.MAX_ANSWER_TOKENS}."
        }
        ActionRules.listError(config.actions)?.let { errors[FIELD_ACTIONS] = it }
        if (config.reflexAction !in config.actionNames) errors[FIELD_REFLEX] = "Choose an action from the list."
        return errors
    }

    const val FIELD_INSTRUCTION = "instruction"
    const val FIELD_MAX_TOKENS = "maxTokens"
    const val FIELD_ACTIONS = "actions"
    const val FIELD_REFLEX = "reflex"
}
