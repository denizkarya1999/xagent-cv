package com.deniz.xagentcv.ml

import android.graphics.Bitmap
import android.util.Log
import com.deniz.xagentcv.core.AnswerParser
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.PromptBudget
import com.deniz.xagentcv.core.PromptBuilder
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReflexTracker
import com.deniz.xagentcv.core.SceneText
import com.deniz.xagentcv.quietly
import kotlin.math.roundToInt

enum class ActionSource { REFLEX, VLM, FALLBACK }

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
    /** The decided action, or null when this run made no decision (detector only, or cancelled). */
    val action: String?,
    val actionSource: ActionSource?,
    /** A message for the user: empty answer, no action found, shortened prompt, VLM error. */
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
 * The one pipeline shared by Live mode, File mode and "Test on current image":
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
                action = prompt.fallbackAction,
                source = ActionSource.FALLBACK,
                note = "${e.message} Using the fallback action ${prompt.fallbackAction}.",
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
        val parsed = AnswerParser.parse(output.text, prompt.actionNames, prompt.fallbackAction)
        val notes = ArrayList<String>()
        when (parsed.outcome) {
            AnswerParser.Outcome.MATCHED -> Unit
            AnswerParser.Outcome.EMPTY_ANSWER ->
                notes += "The model returned an empty answer. Using the fallback action ${prompt.fallbackAction}."
            AnswerParser.Outcome.NO_ACTION_FOUND ->
                notes += "No allowed action was found in the answer. Using the fallback action ${prompt.fallbackAction}."
        }
        if (shortened) notes += "The detector text was shortened to fit the 512-token limit."
        if (output.stop == VlmStop.CONTEXT_FULL) notes += "The answer was cut because the 512-token limit was reached."
        logTimes(times, "vlm ${output.promptTokens}+${output.newTokens} tokens")
        return result(
            reflexFired = reflexFired,
            vlmRan = true,
            answer = output.text,
            action = parsed.action,
            source = if (parsed.usedFallback) ActionSource.FALLBACK else ActionSource.VLM,
            note = notes.joinToString(" ").ifEmpty { null },
            noteIsError = parsed.usedFallback,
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
    }
}
