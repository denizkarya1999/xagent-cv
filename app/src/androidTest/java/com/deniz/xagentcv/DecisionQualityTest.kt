package com.deniz.xagentcv

import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.deniz.xagentcv.core.ActionRules
import com.deniz.xagentcv.core.BpeTokenizer
import com.deniz.xagentcv.core.PromptBuilder
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReflexTracker
import com.deniz.xagentcv.core.RobotAction
import com.deniz.xagentcv.ml.MediaLoader
import com.deniz.xagentcv.ml.ModelFiles
import com.deniz.xagentcv.ml.ModelValidator
import com.deniz.xagentcv.ml.PipelineListener
import com.deniz.xagentcv.ml.SmolVlmEngine
import com.deniz.xagentcv.ml.VisionPipeline
import com.deniz.xagentcv.ml.YoloDetector
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures the decisions of the real models on pictures with an expected decision. It runs the
 * default options first and then other wordings of the instruction and the action list, so the
 * wordings can be compared on the same pictures. Decoding is greedy, so a run gives the same
 * answers every time.
 *
 * It is a measurement. It fails only when a run cannot be made, not when a decision is wrong.
 *
 * Needs `test_media/decision/decision_test.json` in the app's external files folder, next to the
 * pictures it names:
 *
 *     {"cases": [{"file": "laptop.jpg", "expected": ["GRAB"]}],
 *      "variants": [{"name": "other words", "instruction": "...",
 *                    "actions": [{"name": "GRAB", "description": "..."}]}]}
 *
 * "variants", "instruction" and "actions" are optional. The test is skipped when the file or the
 * models are absent. Results are logged under `XAgentTest` (lines that start with `DECISION`) and
 * written to `test_media/decision/results.txt`.
 */
@RunWith(AndroidJUnit4::class)
class DecisionQualityTest {

    private data class Case(val file: String, val expected: List<String>)
    private data class Variant(val name: String, val config: PromptConfig)

    @Test
    fun decisionsOnPicturesWithExpectedResults() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(File(ctx.getExternalFilesDir(null), "test_media"), "decision")
        // Created by the app itself: a folder made with adb is not readable by the app.
        dir.mkdirs()
        val spec = File(dir, "decision_test.json")
        assumeTrue("missing ${spec.path}", spec.isFile)
        val models = File(ctx.getExternalFilesDir(null), ModelFiles.DIR_NAME)
        assumeTrue("models are not on the device", ModelFiles.scan(listOf(models)).ready != null)

        val json = JSONObject(spec.readText())
        val cases = json.getJSONArray("cases").let { array ->
            List(array.length()) { i ->
                val case = array.getJSONObject(i)
                val expected = case.getJSONArray("expected")
                Case(case.getString("file"), List(expected.length()) { expected.getString(it) })
            }
        }
        val variants = mutableListOf(Variant("default", PromptConfig()))
        json.optJSONArray("variants")?.let { array ->
            for (i in 0 until array.length()) variants += variant(array.getJSONObject(i))
        }
        // Every variant must be one the app accepts on the Prompt and Actions screen.
        for (v in variants) assertEquals("variant '${v.name}'", emptyMap<String, String>(), PromptBuilder.validate(v.config))

        val tokenizer = BpeTokenizer.fromJson(File(models, ModelFiles.TOKENIZER).readText())
        val pipeline = VisionPipeline(
            YoloDetector(File(models, ModelFiles.YOLO), ModelValidator.readLabels(File(models, ModelFiles.LABELS)), 4),
            SmolVlmEngine(File(models, ModelFiles.VLM), tokenizer, 4),
        )
        val out = StringBuilder()
        fun line(text: String) {
            Log.i(TAG, text)
            out.append(text).append('\n')
        }
        try {
            val bitmaps = cases.associate { case ->
                val loaded = MediaLoader.load(ctx, Uri.fromFile(File(dir, case.file)))
                assertTrue("${case.file}: $loaded", loaded is MediaLoader.Loaded.Image)
                case.file to (loaded as MediaLoader.Loaded.Image).bitmap
            }
            for (v in variants) {
                var right = 0
                val decisions = LinkedHashMap<String, Int>()
                var promptTokens = 0
                for (case in cases) {
                    val result = pipeline.run(
                        bitmaps.getValue(case.file), v.config, ReflexTracker.DEFAULT_THRESHOLD_PERCENT, reflex = null,
                        forceVlm = true, wantVlm = { true }, listener = object : PipelineListener {}, isCancelled = { false },
                    )
                    assertTrue("${v.name}, ${case.file}: the VLM did not run", result.vlmRan)
                    val ok = result.action in case.expected
                    if (ok) right++
                    decisions[result.action ?: "none"] = (decisions[result.action ?: "none"] ?: 0) + 1
                    promptTokens = maxOf(promptTokens, tokenizer.encode(result.prompt.orEmpty()).size)
                    line(
                        "DECISION | ${v.name} | ${case.file} | expected ${case.expected.joinToString("/")} | got ${result.action} | " +
                            "${if (ok) "ok" else "WRONG"} | scene '${result.sceneText}' | answer '${result.vlmAnswer.trim()}' | " +
                            "${result.times.vlmFirstTokenMs}/${result.times.vlmTotalMs} ms",
                    )
                }
                line("DECISION SUMMARY | ${v.name} | $right of ${cases.size} as expected | $decisions | longest prompt text $promptTokens tokens")
            }
        } finally {
            pipeline.close()
            File(dir, "results.txt").writeText(out.toString())
        }
    }

    private fun variant(json: JSONObject): Variant {
        val defaults = PromptConfig()
        val actions = json.optJSONArray("actions")?.let { array ->
            List(array.length()) { i ->
                val action = array.getJSONObject(i)
                RobotAction(action.getString("name"), action.optString("description"))
            }
        } ?: defaults.actions
        return Variant(
            json.getString("name"),
            defaults.copy(
                instruction = json.optString("instruction").ifEmpty { defaults.instruction },
                actions = actions,
                reflexAction = ActionRules.resolveReflexAction(actions, defaults.reflexAction).reflexAction,
            ),
        )
    }

    private companion object {
        const val TAG = "XAgentTest"
    }
}
