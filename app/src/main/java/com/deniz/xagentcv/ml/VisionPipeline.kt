package com.deniz.xagentcv.ml

import android.graphics.Bitmap
import android.util.Log
import com.deniz.xagentcv.core.ActionRules
import com.deniz.xagentcv.core.AnswerParser
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.PromptBudget
import com.deniz.xagentcv.core.PromptBuilder
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReflexTracker
import com.deniz.xagentcv.core.SceneText
import com.deniz.xagentcv.quietly
import kotlin.math.roundToInt

/**
 * Where a result came from. [ERROR] is the standard result when the VLM fails: the action is
 * [ActionRules.ERROR] and the note says why.
 */
enum class ActionSource { REFLEX, VLM, ERROR }

/** Time spent in each stage of one pipeline run, in milliseconds. VLM values are null when it did not run. */
data class StageTimes(
    val preprocessMs: Long,
    val yoloMs: Long,
    val decodeMs: Long,
    val vlmFirstTokenMs: Long? = null,
    val vlmTotalMs: Long? = null,
) {
    val detectorMs: Long get() = preprocessMs + yoloMs + decodeMs
}

data class PipelineResult(
    val detections: List<Detection>,
    val sceneText: String,
    /** Share of the frame covered by the largest box, 0..100. */
    val largestBoxPercent: Int,
    val reflexFired: Boolean,
    val vlmRan: Boolean,
    val vlmAnswer: String,
    /** The decided action ([ActionRules.ERROR] when the VLM failed), or null when this run made no decision (detector only, or cancelled). */
    val action: String?,
    val actionSource: ActionSource?,
    /** A message for the user: the standard VLM error with its cause, or a shortened prompt. */
    val note: String?,
    val noteIsError: Boolean,
    val prompt: String?,
    val times: StageTimes,
    val cancelled: Boolean,
)

/** Progress callbacks. They are called on the inference thread. */
interface PipelineListener {
    fun onDetections(detections: List<Detection>, sceneText: String, times: StageTimes) {}
    fun onVlmStarted(prompt: String) {}
    fun onVlmText(piece: String) {}
}

/**
 * The one pipeline shared by Live mode and File mode:
 *
 *     Bitmap -> YOLO detections -> scene text -> reflex rule -> VLM answer -> parsed action
 *
 * [run] is blocking and must be called on the single inference thread, which also guarantees that
 * YOLO and the VLM never run at the same time and that two VLM jobs never overlap.
 */
class VisionPipeline(val yolo: YoloDetector, val vlm: VlmEngine) {

    /**
     * @param frame an upright, software (not HARDWARE) bitmap.
     * @param reflex the tracker that counts consecutive frames for the reflex rule, or null to turn
     *   the rule off (File mode runs each file once, so there are no consecutive frames).
     * @param forceVlm run the VLM even when the reflex fired or [wantVlm] says no ("Run now", File mode).
     * @param wantVlm decides, from this frame's detections, whether the VLM should run.
     */
    fun run(
        frame: Bitmap,
        prompt: PromptConfig,
        reflexThresholdPercent: Int,
        reflex: ReflexTracker?,
        forceVlm: Boolean,
        wantVlm: (List<Detection>) -> Boolean,
        listener: PipelineListener,
        isCancelled: () -> Boolean,
    ): PipelineResult {
        // 1. Detector.
        val detection = yolo.detect(frame)
        val detections = detection.detections
        val sceneText = SceneText.build(detections)
        var times = StageTimes(detection.preprocessMs, detection.inferenceMs, detection.decodeMs)
        val largestPercent = (ReflexTracker.largestBoxFraction(detections) * 100f).roundToInt()
        listener.onDetections(detections, sceneText, times)

        fun result(
            reflexFired: Boolean = false,
            vlmRan: Boolean = false,
            answer: String = "",
            action: String? = null,
            source: ActionSource? = null,
            note: String? = null,
            noteIsError: Boolean = false,
            promptText: String? = null,
            cancelled: Boolean = false,
        ) = PipelineResult(
            detections, sceneText, largestPercent, reflexFired, vlmRan, answer, action, source,
            note, noteIsError, promptText, times, cancelled,
        )

        if (isCancelled()) return result(cancelled = true)

        // 2. Reflex rule: a very large box on enough frames in a row means "act now, do not wait for the VLM".
        val reflexFired = reflex?.update(detections, reflexThresholdPercent) ?: false
        if (reflexFired && !forceVlm) {
            logTimes(times, "reflex")
            return result(reflexFired = true, action = prompt.reflexAction, source = ActionSource.REFLEX)
        }
        if (!forceVlm && !wantVlm(detections)) {
            logTimes(times, "detector only")
            return result()
        }

        // 3. VLM. Keep the whole prompt inside the 512-token context: list fewer objects if needed.
        var objects = SceneText.MAX_OBJECTS
        var text = PromptBuilder.build(prompt, sceneText)
        var shortened = false
        while (objects > 0 && PromptBudget.roomForAnswer(vlm.promptTokens(text), prompt.maxAnswerTokens) < prompt.maxAnswerTokens) {
            objects--
            shortened = true
            text = PromptBuilder.build(prompt, if (objects == 0) SceneText.NO_OBJECTS else SceneText.build(detections, objects))
        }
        listener.onVlmStarted(text)

        val output = try {
            vlm.generate(frame, text, prompt.maxAnswerTokens, listener::onVlmText, isCancelled)
        } catch (e: VlmException) {
            Log.w(TAG, "VLM could not run: ${e.message}")
            return result(
                reflexFired = reflexFired,
                action = ActionRules.ERROR,
                source = ActionSource.ERROR,
                note = "$VLM_ERROR ${e.message}",
                noteIsError = true,
                promptText = text,
            )
        }
        times = times.copy(vlmFirstTokenMs = output.firstTokenMs, vlmTotalMs = output.totalMs)
        if (output.stop == VlmStop.CANCELLED || isCancelled()) {
            logTimes(times, "vlm cancelled after ${output.newTokens} tokens")
            return result(reflexFired = reflexFired, vlmRan = true, answer = output.text, promptText = text, cancelled = true)
        }

        // 4. Answer -> action.
        val parsed = AnswerParser.parse(output.text, prompt.actionNames)
        val notes = ArrayList<String>()
        when (parsed.outcome) {
            AnswerParser.Outcome.MATCHED -> Unit
            AnswerParser.Outcome.EMPTY_ANSWER -> notes += "$VLM_ERROR the answer was empty."
            AnswerParser.Outcome.NO_ACTION_FOUND -> notes += "$VLM_ERROR the answer names no allowed action."
        }
        if (shortened) notes += "The detector text was shortened to fit the 512-token limit."
        if (output.stop == VlmStop.CONTEXT_FULL) notes += "The answer was cut because the 512-token limit was reached."
        logTimes(times, "vlm ${output.promptTokens}+${output.newTokens} tokens")
        return result(
            reflexFired = reflexFired,
            vlmRan = true,
            answer = output.text,
            action = parsed.action ?: ActionRules.ERROR,
            source = if (parsed.failed) ActionSource.ERROR else ActionSource.VLM,
            note = notes.joinToString(" ").ifEmpty { null },
            noteIsError = parsed.failed,
            promptText = text,
        )
    }

    private fun logTimes(times: StageTimes, what: String) {
        Log.i(
            TAG_PERF,
            "preprocess ${times.preprocessMs} ms, yolo ${times.yoloMs} ms, decode+nms ${times.decodeMs} ms, " +
                "vlm first token ${times.vlmFirstTokenMs ?: "-"} ms, vlm total ${times.vlmTotalMs ?: "-"} ms ($what)",
        )
    }

    fun close() {
        quietly("Closing the detector") { yolo.close() }
        quietly("Closing the VLM") { vlm.close() }
    }

    companion object {
        private const val TAG = "XAgentPipeline"
        const val TAG_PERF = "XAgentPerf"

        /** Start of the standard message shown when the VLM fails. The cause follows. */
        const val VLM_ERROR = "VLM error:"
    }
}
