package com.deniz.xagentcv.data

import com.deniz.xagentcv.core.ActionRules
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReasoningMode
import com.deniz.xagentcv.core.ReflexTracker
import com.deniz.xagentcv.core.RobotAction

/** Every persisted setting of the app. `AppSettings()` is the factory default. */
data class AppSettings(
    val prompt: PromptConfig = PromptConfig(),
    /** One box larger than this share of the frame, on two frames in a row, triggers the reflex action. */
    val reflexThresholdPercent: Int = ReflexTracker.DEFAULT_THRESHOLD_PERCENT,
    val yoloThreads: Int = DEFAULT_THREADS,
    val vlmThreads: Int = DEFAULT_THREADS,
) {
    companion object {
        /**
         * CPU threads used by each model. Measured with 2, 3 and 4 threads:
         * 4 was the fastest for both models (see TESTING.md).
         */
        const val DEFAULT_THREADS = 4
        val THREAD_CHOICES = listOf(2, 3, 4)

        /** The reflex limit can be set in steps of [REFLEX_PERCENT_STEP] between these two values. */
        const val MIN_REFLEX_PERCENT = 5
        const val MAX_REFLEX_PERCENT = 90
        const val REFLEX_PERCENT_STEP = 5
    }
}

/**
 * Converts [AppSettings] to and from a flat string map (what SharedPreferences stores).
 * Unknown or damaged values fall back to the default for that field, so a bad entry can never
 * make the app unusable. Keys of settings that no longer exist are ignored.
 */
object SettingsCodec {
    const val KEY_INSTRUCTION = "instruction"
    const val KEY_REASONING = "reasoning"
    const val KEY_MAX_TOKENS = "max_answer_tokens"
    const val KEY_ACTIONS = "actions"
    const val KEY_REFLEX_ACTION = "reflex_action"
    const val KEY_REFLEX_PERCENT = "reflex_threshold_percent"
    const val KEY_YOLO_THREADS = "yolo_threads"
    const val KEY_VLM_THREADS = "vlm_threads"

    /** One action per line: `NAME<TAB>description`. Names cannot contain tabs or line breaks. */
    fun encodeActions(actions: List<RobotAction>): String =
        actions.joinToString("\n") { it.name + "\t" + it.description.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ') }

    fun decodeActions(text: String): List<RobotAction> =
        text.split('\n').mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val tab = line.indexOf('\t')
            if (tab < 0) RobotAction(line.trim()) else RobotAction(line.substring(0, tab).trim(), line.substring(tab + 1))
        }

    fun encode(settings: AppSettings): Map<String, String> = linkedMapOf(
        KEY_INSTRUCTION to settings.prompt.instruction,
        KEY_REASONING to settings.prompt.reasoning.name,
        KEY_MAX_TOKENS to settings.prompt.maxAnswerTokens.toString(),
        KEY_ACTIONS to encodeActions(settings.prompt.actions),
        KEY_REFLEX_ACTION to settings.prompt.reflexAction,
        KEY_REFLEX_PERCENT to settings.reflexThresholdPercent.toString(),
        KEY_YOLO_THREADS to settings.yoloThreads.toString(),
        KEY_VLM_THREADS to settings.vlmThreads.toString(),
    )

    fun decode(values: Map<String, String?>): AppSettings {
        val defaults = AppSettings()
        val actions = values[KEY_ACTIONS]?.let(::decodeActions)
            ?.takeIf { it.isNotEmpty() && ActionRules.listError(it) == null }
            ?: defaults.prompt.actions
        val names = actions.map { it.name }
        val safe = ActionRules.safeDefault(actions)
        val prompt = PromptConfig(
            instruction = values[KEY_INSTRUCTION]?.takeIf { it.isNotBlank() } ?: defaults.prompt.instruction,
            reasoning = ReasoningMode.entries.firstOrNull { it.name == values[KEY_REASONING] } ?: defaults.prompt.reasoning,
            maxAnswerTokens = values[KEY_MAX_TOKENS]?.toIntOrNull()
                ?.takeIf { it in PromptConfig.MIN_ANSWER_TOKENS..PromptConfig.MAX_ANSWER_TOKENS }
                ?: defaults.prompt.maxAnswerTokens,
            actions = actions,
            // Stored choice, else the default reflex action when the list still has it, else a safe one.
            reflexAction = values[KEY_REFLEX_ACTION]?.takeIf { it in names }
                ?: defaults.prompt.reflexAction.takeIf { it in names }
                ?: safe,
        )
        return AppSettings(
            prompt = prompt,
            reflexThresholdPercent = values[KEY_REFLEX_PERCENT]?.toIntOrNull()
                ?.takeIf { it in AppSettings.MIN_REFLEX_PERCENT..AppSettings.MAX_REFLEX_PERCENT }
                ?: defaults.reflexThresholdPercent,
            yoloThreads = values[KEY_YOLO_THREADS]?.toIntOrNull()?.takeIf { it in AppSettings.THREAD_CHOICES } ?: defaults.yoloThreads,
            vlmThreads = values[KEY_VLM_THREADS]?.toIntOrNull()?.takeIf { it in AppSettings.THREAD_CHOICES } ?: defaults.vlmThreads,
        )
    }
}
