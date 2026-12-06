package com.deniz.xagentcv.ml

import android.graphics.Bitmap
import java.io.Closeable

/** A vision-language model that answers a text prompt about one image. */
interface VlmEngine : Closeable {
    /** Short name for logs and the debug line. */
    val name: String

    /** Number of tokens of the whole prompt (image and chat markers included) for this [text]. */
    fun promptTokens(text: String): Int

    /** Number of tokens of [text] alone. */
    fun textTokens(text: String): Int

    /**
     * Generates an answer. Blocking: call it on the inference thread.
     *
     * @param onText called with each new piece of text as it is produced (streaming).
     * @param shouldStop checked between tokens; return true to cancel.
     * @throws VlmException with a message for the user when the prompt cannot be run.
     */
    fun generate(
        image: Bitmap,
        text: String,
        maxNewTokens: Int,
        onText: (String) -> Unit,
        shouldStop: () -> Boolean,
    ): VlmOutput
}

enum class VlmStop { END_OF_ANSWER, TOKEN_LIMIT, CONTEXT_FULL, CANCELLED }

data class VlmOutput(
    val text: String,
    val promptTokens: Int,
    val newTokens: Int,
    val visionMs: Long,
    val firstTokenMs: Long,
    val totalMs: Long,
    val stop: VlmStop,
)

class VlmException(message: String) : Exception(message)
