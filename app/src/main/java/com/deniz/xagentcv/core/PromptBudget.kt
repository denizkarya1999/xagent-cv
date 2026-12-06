package com.deniz.xagentcv.core

import kotlin.math.ceil

/**
 * Token budget of the SmolVLM2-256M export: 512 tokens in total for the prompt AND the answer.
 * The image always uses 64 of them, and the chat markers around it use 11 more
 * (`<|im_start|>User:` + 2 image markers before, 1 after, `<end_of_utterance>\nAssistant:`).
 */
object PromptBudget {
    const val CONTEXT_TOKENS = 512
    const val IMAGE_TOKENS = 64
    const val TEMPLATE_TOKENS = 11

    /** Room kept for the detector text, which changes from frame to frame (up to six objects). */
    const val SCENE_RESERVE_TOKENS = 96

    enum class Level { OK, WARN, BLOCK }

    data class Report(
        val level: Level,
        /** Tokens of the prompt text with an empty scene ("no objects detected"). */
        val textTokens: Int,
        val maxAnswerTokens: Int,
        /** Text + image + chat markers + answer. */
        val totalTokens: Int,
        /** True when [textTokens] came from the real tokenizer, false when it is an estimate. */
        val exact: Boolean,
        val message: String,
    ) {
        val freeTokens: Int get() = CONTEXT_TOKENS - totalTokens
    }

    /**
     * @param textTokens tokens of the prompt text built with an empty scene.
     * @return BLOCK when the prompt cannot fit even with no detected objects, WARN when it may not
     *   fit once detector text is added, OK otherwise.
     */
    fun evaluate(textTokens: Int, maxAnswerTokens: Int, exact: Boolean): Report {
        val total = textTokens + IMAGE_TOKENS + TEMPLATE_TOKENS + maxAnswerTokens
        val about = if (exact) "" else "about "
        val used = "Uses $about$total of $CONTEXT_TOKENS tokens " +
            "(text $textTokens, image $IMAGE_TOKENS, chat markers $TEMPLATE_TOKENS, answer $maxAnswerTokens)."
        return when {
            total > CONTEXT_TOKENS -> Report(
                Level.BLOCK, textTokens, maxAnswerTokens, total, exact,
                "$used This does not fit. Shorten the instruction or the action descriptions, " +
                    "remove actions, or lower \"Max answer tokens\".",
            )
            total + SCENE_RESERVE_TOKENS > CONTEXT_TOKENS -> Report(
                Level.WARN, textTokens, maxAnswerTokens, total, exact,
                "$used It may overflow when many objects are detected. " +
                    "The detector text is shortened automatically if needed.",
            )
            else -> Report(Level.OK, textTokens, maxAnswerTokens, total, exact, used)
        }
    }

    /** Rough count used only while the real tokenizer is not loaded. Leans high on purpose. */
    fun estimateTokens(text: String): Int = if (text.isEmpty()) 0 else ceil(text.length / 3.0).toInt()

    /**
     * How many new tokens may be generated after a prompt of [promptTokens] tokens (image and chat
     * markers included). Returns 0 or less when the prompt itself does not fit.
     */
    fun roomForAnswer(promptTokens: Int, requested: Int): Int =
        minOf(requested, CONTEXT_TOKENS - promptTokens)
}
