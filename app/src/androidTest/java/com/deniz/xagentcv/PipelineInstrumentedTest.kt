package com.deniz.xagentcv

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.deniz.xagentcv.core.ActionRules
import com.deniz.xagentcv.core.BpeTokenizer
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.ReflexTracker
import com.deniz.xagentcv.ml.ActionSource
import com.deniz.xagentcv.ml.MediaLoader
import com.deniz.xagentcv.ml.MemoryLog
import com.deniz.xagentcv.ml.ModelFiles
import com.deniz.xagentcv.ml.ModelValidator
import com.deniz.xagentcv.ml.PipelineListener
import com.deniz.xagentcv.ml.SmolVlmEngine
import com.deniz.xagentcv.ml.VisionPipeline
import com.deniz.xagentcv.ml.VlmEngine
import com.deniz.xagentcv.ml.VlmException
import com.deniz.xagentcv.ml.VlmOutput
import com.deniz.xagentcv.ml.VlmStop
import com.deniz.xagentcv.ml.YoloDetector
import java.io.File
import kotlin.math.abs
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Runs the app's real classes with the real models on the device or emulator.
 *
 * Needs, in the app's external files folder (`/sdcard/Android/data/com.deniz.xagentcv/files/`):
 *  - `models/` with yolo.pt, labels.txt, smolvlm.pte, tokenizer.json
 *  - `test_media/` with the files made by the commands in TESTING.md
 * Tests are skipped, not failed, when the files are absent. Results are logged under `XAgentTest`.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PipelineInstrumentedTest {

    companion object {
        private const val TAG = "XAgentTest"
        private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        private var pipeline: VisionPipeline? = null
        private var tokenizer: BpeTokenizer? = null

        private fun modelDir(): File = File(ctx.getExternalFilesDir(null), ModelFiles.DIR_NAME)
        private fun media(name: String): File = File(File(ctx.getExternalFilesDir(null), "test_media"), name)
        private fun threads(key: String): Int =
            InstrumentationRegistry.getArguments().getString(key)?.toIntOrNull() ?: 4

        @BeforeClass
        @JvmStatic
        fun loadModels() {
            // Created by the app itself: a folder made with `adb shell mkdir` belongs to the shell user and the app cannot read it.
            media("").mkdirs()
            val dir = modelDir()
            if (ModelFiles.scan(listOf(dir)).ready == null) return
            assertEquals(null, ModelValidator.checkYolo(File(dir, ModelFiles.YOLO)))
            assertEquals(null, ModelValidator.checkVlm(File(dir, ModelFiles.VLM)))
            val t0 = SystemClock.elapsedRealtime()
            val tok = BpeTokenizer.fromJson(File(dir, ModelFiles.TOKENIZER).readText())
            val t1 = SystemClock.elapsedRealtime()
            val yolo = YoloDetector(File(dir, ModelFiles.YOLO), ModelValidator.readLabels(File(dir, ModelFiles.LABELS)), threads("yoloThreads"))
            val t2 = SystemClock.elapsedRealtime()
            val vlm = SmolVlmEngine(File(dir, ModelFiles.VLM), tok, threads("vlmThreads"))
            val t3 = SystemClock.elapsedRealtime()
            tokenizer = tok
            pipeline = VisionPipeline(yolo, vlm)
            Log.i(TAG, "LOAD tokenizer ${t1 - t0} ms, yolo ${t2 - t1} ms, vlm ${t3 - t2} ms (threads yolo ${threads("yoloThreads")}, vlm ${threads("vlmThreads")})")
            MemoryLog.log(ctx, "after model load (test)")
        }

        @AfterClass
        @JvmStatic
        fun release() {
            pipeline?.close()
            pipeline = null
        }
    }

    private fun pipeline(): VisionPipeline {
        assumeTrue("models are not on the device", pipeline != null)
        return pipeline!!
    }

    private fun image(name: String): Bitmap {
        val file = media(name)
        assumeTrue("missing ${file.path}", file.isFile)
        val loaded = MediaLoader.load(ctx, Uri.fromFile(file))
        assertTrue("$name: $loaded", loaded is MediaLoader.Loaded.Image)
        return (loaded as MediaLoader.Loaded.Image).bitmap
    }

    private fun List<Detection>.describe() = joinToString { "${it.label} %.2f [%.3f %.3f %.3f %.3f]".format(it.score, it.box.left, it.box.top, it.box.right, it.box.bottom) }

    /** The bus in bus.jpg, as found by the export notebook's reference run (section 2.6): x 10..802, y 230..747 of 810 x 1080. */
    private fun assertBusFound(detections: List<Detection>, what: String) {
        val bus = detections.firstOrNull { it.label == "bus" }
        assertNotNull("$what: no bus in ${detections.describe()}", bus)
        val box = bus!!.box
        assertTrue("$what: bus box ${detections.describe()}", abs(box.left - 10f / 810f) < 0.04f && abs(box.right - 802f / 810f) < 0.04f)
        assertTrue("$what: bus box ${detections.describe()}", abs(box.top - 230f / 1080f) < 0.04f && abs(box.bottom - 747f / 1080f) < 0.04f)
        assertTrue("$what: expected at least 3 people in ${detections.describe()}", detections.count { it.label == "person" } >= 3)
    }

    // ---- Tokenizer --------------------------------------------------------------------------

    /**
     * Android's regex engine is not the JVM's, so the Hugging Face reference vectors are checked here too
     * (the JVM unit test alone missed a flag that Android rejects).
     */
    @Test
    fun a0_tokenizer_matchesTheHuggingFaceVectors_onAndroid() {
        assumeTrue("models are not on the device", tokenizer != null)
        val tok = tokenizer!!
        val json = InstrumentationRegistry.getInstrumentation().context.assets.open("tokenizer_vectors.json").bufferedReader().use { it.readText() }
        val vectors = JSONObject(json).getJSONArray("vectors")
        assertTrue(vectors.length() >= 20)
        for (i in 0 until vectors.length()) {
            val vector = vectors.getJSONObject(i)
            val text = vector.getString("text")
            val expected = vector.getJSONArray("ids").let { ids -> List(ids.length()) { ids.getInt(it) } }
            assertEquals("ids for '$text'", expected, tok.encode(text).toList())
            assertEquals("round trip of '$text'", vector.getString("decoded"), tok.decode(expected.toIntArray()))
        }
        Log.i(TAG, "TOKENIZER ${vectors.length()} reference vectors match on Android")
    }

    // ---- Detector ---------------------------------------------------------------------------

    @Test
    fun a1_yolo_findsTheBusAndThePeople_likeTheNotebook() {
        val bitmap = image("bus.jpg")
        assertEquals(810, bitmap.width)
        assertEquals(1080, bitmap.height)
        val output = pipeline().yolo.detect(bitmap)
        Log.i(TAG, "YOLO bus.jpg: shape ${output.outputShape.contentToString()}, pre ${output.preprocessMs} ms, model ${output.inferenceMs} ms, decode ${output.decodeMs} ms -> ${output.detections.describe()}")
        assertEquals(listOf(1L, 84L, 8400L), output.outputShape.toList())
        assertBusFound(output.detections, "bus.jpg")
        assertTrue(output.detections.first { it.label == "bus" }.score > 0.8f)
    }

    @Test
    fun a2_yolo_timing() {
        val bitmap = image("bus.jpg")
        val yolo = pipeline().yolo
        repeat(3) { yolo.detect(bitmap) }
        val runs = (0 until 10).map { yolo.detect(bitmap) }
        Log.i(TAG, "YOLO TIMING median total ${runs.map { it.totalMs }.sorted()[5]} ms (pre ${runs.map { it.preprocessMs }.sorted()[5]}, model ${runs.map { it.inferenceMs }.sorted()[5]}, decode ${runs.map { it.decodeMs }.sorted()[5]})")
    }

    // ---- File mode decoding -----------------------------------------------------------------

    @Test
    fun b1_pngAndWebpDecodeAndDetect() {
        for (name in listOf("bus.png", "bus.webp")) {
            val bitmap = image(name)
            assertEquals(Bitmap.Config.ARGB_8888, bitmap.config)
            assertBusFound(pipeline().yolo.detect(bitmap).detections, name)
        }
    }

    @Test
    fun b2_exifRotationIsApplied() {
        // Stored sideways (1080 x 810) with EXIF orientation 6: must come out upright, 810 x 1080.
        val rotated = image("bus_exif6.jpg")
        assertEquals(810, rotated.width)
        assertEquals(1080, rotated.height)
        assertBusFound(pipeline().yolo.detect(rotated).detections, "bus_exif6.jpg")
        // Stored upside down with EXIF orientation 3.
        val flipped = image("bus_exif3.jpg")
        assertEquals(810, flipped.width)
        assertBusFound(pipeline().yolo.detect(flipped).detections, "bus_exif3.jpg")
    }

    @Test
    fun b3_64MegapixelPhotoIsDecodedSmall() {
        val file = media("bus_64mp.jpg")
        assumeTrue(file.isFile)
        val before = MemoryLog.snapshot(ctx)
        val opened = MediaLoader.load(ctx, Uri.fromFile(file))
        assertTrue("bus_64mp.jpg: $opened", opened is MediaLoader.Loaded.Image)
        val loaded = opened as MediaLoader.Loaded.Image
        val after = MemoryLog.snapshot(ctx)
        Log.i(TAG, "64MP: source ${loaded.sourceWidth}x${loaded.sourceHeight}, sample 1/${loaded.sampleSize}, bitmap ${loaded.bitmap.width}x${loaded.bitmap.height} (${loaded.bitmap.byteCount / 1024} kB), PSS ${before.totalPssMb} -> ${after.totalPssMb} MB")
        assertEquals(6936, loaded.sourceWidth)
        assertEquals(9248, loaded.sourceHeight)
        assertEquals(8, loaded.sampleSize)
        assertTrue(maxOf(loaded.bitmap.width, loaded.bitmap.height) <= MediaLoader.MAX_SIDE)
        assertTrue("decoded bitmap must be far below the 256 MB full size", loaded.bitmap.byteCount < 8 * 1024 * 1024)
        assertBusFound(pipeline().yolo.detect(loaded.bitmap).detections, "bus_64mp.jpg")
    }

    @Test
    fun b4_brokenFileGivesAMessageNotACrash() {
        val file = media("broken.jpg")
        assumeTrue(file.isFile)
        val loaded = MediaLoader.load(ctx, Uri.fromFile(file))
        assertTrue(loaded is MediaLoader.Loaded.Failed)
        val message = (loaded as MediaLoader.Loaded.Failed).message
        Log.i(TAG, "broken file message: $message")
        assertTrue("the message should say what to use instead: $message", message.contains("JPG, PNG or WebP"))
        val missing = MediaLoader.load(ctx, Uri.fromFile(media("does_not_exist.jpg")))
        assertTrue(missing is MediaLoader.Loaded.Failed)
    }

    @Test
    fun b5_videoFramesAtOneSecondSteps() {
        for (name in listOf("clip_h264.mp4", "clip.mp4")) {
            val file = media(name)
            if (!file.isFile) continue
            val loaded = MediaLoader.load(ctx, Uri.fromFile(file))
            Log.i(TAG, "video $name: $loaded")
            assertTrue("$name: $loaded", loaded is MediaLoader.Loaded.Video)
            val video = loaded as MediaLoader.Loaded.Video
            assertTrue("$name duration ${video.durationMs}", video.durationMs in 3000..7000)
            val first = pipeline().yolo.detect(video.firstFrame).detections
            assertTrue("$name frame 0 should show the bus: ${first.describe()}", first.any { it.label == "bus" })
            val later = MediaLoader.videoFrame(ctx, Uri.fromFile(file), video.durationMs - 1000)
            assertNotNull(later)
            val last = pipeline().yolo.detect(later!!).detections
            Log.i(TAG, "video $name last second: ${last.describe()}")
            assertTrue("$name last second should show people, not the bus: ${last.describe()}", last.any { it.label == "person" } && last.none { it.label == "bus" })
        }
    }

    // ---- VLM --------------------------------------------------------------------------------

    /**
     * Mean of each cell of a 4 x 4 grid over the 512 x 512 VLM input, for R, G, B (row, column, channel order),
     * computed in Python from test_media/bus.jpg with the Hugging Face recipe (resize to 512 x 512, x / 127.5 - 1).
     * Matching it shows that the app feeds the model RGB (not BGR), upright, in the -1..1 range.
     */
    private val busGridReference = floatArrayOf(
        0.128f, 0.055f, -0.148f, 0.183f, 0.097f, -0.010f, 0.016f, -0.047f, -0.080f, 0.092f, 0.043f, -0.022f,
        -0.133f, -0.195f, -0.237f, -0.441f, -0.360f, -0.222f, -0.398f, -0.325f, -0.200f, -0.222f, -0.186f, -0.110f,
        -0.167f, -0.224f, -0.224f, -0.471f, -0.401f, -0.245f, -0.002f, 0.069f, 0.184f, -0.246f, -0.199f, -0.068f,
        0.059f, -0.001f, 0.006f, 0.198f, 0.138f, 0.138f, 0.150f, 0.104f, 0.120f, -0.021f, -0.062f, -0.028f,
    )

    private fun gridMeans(planes: FloatArray): FloatArray {
        val size = 512
        val cell = size / 4
        val out = FloatArray(4 * 4 * 3)
        for (channel in 0 until 3) for (row in 0 until 4) for (column in 0 until 4) {
            var sum = 0.0
            for (y in row * cell until (row + 1) * cell) for (x in column * cell until (column + 1) * cell) {
                sum += planes[channel * size * size + y * size + x]
            }
            out[(row * 4 + column) * 3 + channel] = (sum / (cell * cell)).toFloat()
        }
        return out
    }

    @Test
    fun c0_vlm_imageTensorMatchesThePythonReference() {
        val engine = pipeline().vlm as SmolVlmEngine
        for ((name, tolerance) in listOf("bus.jpg" to 0.01f, "bus.png" to 0.01f, "bus_exif6.jpg" to 0.015f, "bus_64mp.jpg" to 0.02f)) {
            val planes = engine.imagePlanesFor(image(name))
            assertEquals(3 * 512 * 512, planes.size)
            assertTrue("$name: values must be in -1..1", planes.all { it >= -1f && it <= 1f })
            val grid = gridMeans(planes)
            val worst = grid.indices.maxOf { abs(grid[it] - busGridReference[it]) }
            Log.i(TAG, "VLM INPUT $name: largest difference from the Python reference grid $worst (limit $tolerance)")
            assertTrue("$name: VLM input differs from the Python reference by $worst", worst <= tolerance)
        }
    }

    @Test
    fun c1_vlm_describesWhatIsInTheImage() {
        // The exact wording depends on the resize filter (Python gives five different openings for five filters),
        // so the check is on content: the bus picture is a street scene with a bus, the other one shows two men.
        val vlm = pipeline().vlm
        val pieces = ArrayList<String>()
        val bus = vlm.generate(image("bus.jpg"), "What is in this image?", 24, { pieces += it }, { false })
        Log.i(TAG, "VLM bus.jpg: prompt ${bus.promptTokens} tokens, ${bus.newTokens} new, vision ${bus.visionMs} ms, first token ${bus.firstTokenMs} ms, total ${bus.totalMs} ms, stop ${bus.stop} -> '${bus.text}'")
        // The same prompt is 81 tokens in the Python reference run.
        assertEquals(81, bus.promptTokens)
        assertEquals(bus.text, pieces.joinToString(""))
        assertTrue("answer should describe the bus or the street: '${bus.text}'", Regex("\\b(bus|street)\\b", RegexOption.IGNORE_CASE).containsMatchIn(bus.text))

        val men = vlm.generate(image("zidane.jpg"), "What is in this image?", 24, { }, { false })
        Log.i(TAG, "VLM zidane.jpg: ${men.newTokens} new, total ${men.totalMs} ms -> '${men.text}'")
        assertTrue("answer should describe the two men: '${men.text}'", Regex("\\b(men|man|people|person|soccer|player|players)\\b", RegexOption.IGNORE_CASE).containsMatchIn(men.text))
        assertFalse("different images must give different answers", bus.text == men.text)
        MemoryLog.log(ctx, "after VLM run (test)")
    }

    @Test
    fun c2_vlm_canBeCancelledBetweenTokens() {
        val bitmap = image("bus.jpg")
        var tokens = 0
        val output = pipeline().vlm.generate(bitmap, "Describe this image in detail.", 64, { tokens++ }, { tokens >= 3 })
        Log.i(TAG, "VLM cancel: stop ${output.stop} after ${output.newTokens} tokens, ${output.totalMs} ms")
        assertEquals(VlmStop.CANCELLED, output.stop)
        assertTrue(output.newTokens <= 4)
        // The engine still works after a cancelled run.
        val again = pipeline().vlm.generate(bitmap, "What is in this image?", 8, { }, { false })
        assertTrue(again.text.isNotBlank())
    }

    @Test
    fun c3_vlm_tooLongPromptIsRefusedInKotlin_noNativeCrash() {
        val bitmap = image("bus.jpg")
        val longText = "robot ".repeat(600)
        val error = runCatching { pipeline().vlm.generate(bitmap, longText, 16, { }, { false }) }.exceptionOrNull()
        Log.i(TAG, "VLM long prompt: ${error?.message}")
        assertTrue("expected VlmException, got $error", error is VlmException)
    }

    @Test
    fun c4_vlm_stopsAtTheContextLimitInsteadOfOverrunning() {
        val bitmap = image("bus.jpg")
        val vlm = pipeline().vlm
        // Build a prompt that leaves room for only a few answer tokens.
        var text = "Describe everything you see. "
        while (vlm.promptTokens(text + "Describe everything you see. ") <= 506) text += "Describe everything you see. "
        val room = 512 - vlm.promptTokens(text)
        val output = vlm.generate(bitmap, text, 64, { }, { false })
        Log.i(TAG, "VLM near limit: prompt ${output.promptTokens}, room $room, new ${output.newTokens}, stop ${output.stop}, ${output.totalMs} ms")
        assertTrue(output.promptTokens + output.newTokens <= 512)
        assertTrue(output.newTokens <= room)
    }

    // ---- Whole pipeline ---------------------------------------------------------------------

    private val quiet = object : PipelineListener {}

    @Test
    fun d1_pipeline_fileMode_alwaysRunsTheVlmAndReturnsAnAction() {
        // The default scenario on a second picture (two people), for the log only.
        val people = pipeline().run(image("zidane.jpg"), PromptConfig(), 25, reflex = null, forceVlm = true, wantVlm = { true }, listener = quiet, isCancelled = { false })
        Log.i(TAG, "PIPELINE file (zidane.jpg): scene '${people.sceneText}' | answer '${people.vlmAnswer}' | action ${people.action} (${people.actionSource}) | note ${people.note}")
        assertTrue(people.vlmRan)

        val bitmap = image("bus.jpg")
        val streamed = StringBuilder()
        val listener = object : PipelineListener {
            override fun onVlmText(piece: String) {
                streamed.append(piece)
            }
        }
        val config = PromptConfig()
        val result = pipeline().run(bitmap, config, 25, reflex = null, forceVlm = true, wantVlm = { true }, listener = listener, isCancelled = { false })
        Log.i(TAG, "PIPELINE file: scene '${result.sceneText}' | answer '${result.vlmAnswer}' | action ${result.action} (${result.actionSource}) | note ${result.note} | times ${result.times}")
        Log.i(TAG, "PIPELINE prompt:\n${result.prompt}")
        assertTrue(result.vlmRan)
        assertFalse(result.reflexFired)
        assertTrue(result.sceneText.contains("bus ("))
        assertEquals(result.vlmAnswer, streamed.toString())
        assertNotNull(result.times.vlmFirstTokenMs)
        if (result.actionSource == ActionSource.ERROR) {
            assertEquals(ActionRules.ERROR, result.action)
            assertNotNull(result.note)
        } else {
            assertEquals(ActionSource.VLM, result.actionSource)
            assertTrue(result.action in config.actionNames)
        }
    }

    @Test
    fun d2_pipeline_reflexFiresOnTheSecondFrameAndSkipsTheVlm() {
        // The bus covers about 47% of the frame: above the 25% limit.
        val bitmap = image("bus.jpg")
        val tracker = ReflexTracker()
        val config = PromptConfig()
        val first = pipeline().run(bitmap, config, 25, tracker, forceVlm = false, wantVlm = { false }, listener = quiet, isCancelled = { false })
        assertFalse("one frame is not enough", first.reflexFired)
        assertEquals(null, first.action)
        val second = pipeline().run(bitmap, config, 25, tracker, forceVlm = false, wantVlm = { true }, listener = quiet, isCancelled = { false })
        Log.i(TAG, "PIPELINE reflex: largest box ${second.largestBoxPercent}%, fired ${second.reflexFired}, action ${second.action} (${second.actionSource}), vlmRan ${second.vlmRan}")
        assertTrue(second.largestBoxPercent > 25)
        assertTrue(second.reflexFired)
        assertFalse("the VLM is skipped when the reflex fires", second.vlmRan)
        assertEquals(config.reflexAction, second.action)
        assertEquals(ActionSource.REFLEX, second.actionSource)
        // With a 60% limit the same frames do not trigger it.
        val relaxed = ReflexTracker()
        pipeline().run(bitmap, config, 60, relaxed, false, { false }, quiet, { false })
        assertFalse(pipeline().run(bitmap, config, 60, relaxed, false, { false }, quiet, { false }).reflexFired)
    }

    @Test
    fun d3_pipeline_cancelledRunReturnsNoAction() {
        val bitmap = image("bus.jpg")
        var pieces = 0
        val listener = object : PipelineListener {
            override fun onVlmText(piece: String) {
                pieces++
            }
        }
        val result = pipeline().run(bitmap, PromptConfig(maxAnswerTokens = 64), 25, null, true, { true }, listener, isCancelled = { pieces >= 2 })
        Log.i(TAG, "PIPELINE cancel: cancelled ${result.cancelled}, action ${result.action}")
        assertTrue(result.cancelled || result.action != null)
        if (result.cancelled) assertEquals(null, result.action)
    }

    @Test
    fun d4_pipeline_sceneTextIsShortenedWhenThePromptIsNearlyFull() {
        val bitmap = image("bus.jpg")
        val vlm = pipeline().vlm
        // An instruction long enough that the full detector text no longer fits next to a 32-token answer.
        var instruction = "You control a small robot."
        fun promptFor(text: String) = com.deniz.xagentcv.core.PromptBuilder.build(PromptConfig(instruction = text), "no objects detected")
        while (vlm.promptTokens(promptFor("$instruction Be careful.")) + 32 <= 512 - 12) instruction += " Be careful."
        val config = PromptConfig(instruction = instruction)
        val result = pipeline().run(bitmap, config, 25, null, true, { true }, quiet, { false })
        val prompt = result.prompt
        assertNotNull(prompt)
        val promptTokens = vlm.promptTokens(prompt!!)
        Log.i(TAG, "PIPELINE tight: prompt tokens $promptTokens, note ${result.note}, action ${result.action}")
        assertTrue(promptTokens + 1 <= 512)
        assertNotNull(result.action)
        assertTrue(result.note?.contains("shortened") == true)
    }

    /** A stand-in VLM with a fixed answer (or a fixed failure), to test what the pipeline does with it. */
    private class FixedVlm(private val answer: String?, private val failure: String? = null) : VlmEngine {
        override val name = "fixed"
        override fun promptTokens(text: String) = 100
        override fun textTokens(text: String) = 25
        override fun generate(image: Bitmap, text: String, maxNewTokens: Int, onText: (String) -> Unit, shouldStop: () -> Boolean): VlmOutput {
            if (failure != null) throw VlmException(failure)
            onText(answer!!)
            return VlmOutput(answer, 100, 4, 1, 2, 3, VlmStop.END_OF_ANSWER)
        }
        override fun close() = Unit
    }

    @Test
    fun d5_pipeline_vlmFailureGivesTheStandardError() {
        val bitmap = image("bus.jpg")
        val yolo = pipeline().yolo
        fun run(vlm: VlmEngine) =
            VisionPipeline(yolo, vlm).run(bitmap, PromptConfig(), 25, reflex = null, forceVlm = true, wantVlm = { true }, listener = quiet, isCancelled = { false })

        val ok = run(FixedVlm(" do not grab"))
        assertEquals("DO_NOT_GRAB", ok.action)
        assertEquals(ActionSource.VLM, ok.actionSource)
        assertFalse(ok.noteIsError)

        val cases = mapOf(
            "empty answer" to FixedVlm("  "),
            "no allowed action" to FixedVlm(" I see a bus on the street."),
            "VLM could not run" to FixedVlm(null, failure = "The model file is damaged."),
        )
        for ((what, vlm) in cases) {
            val result = run(vlm)
            Log.i(TAG, "PIPELINE error ($what): action ${result.action} (${result.actionSource}), note ${result.note}")
            assertEquals(what, ActionRules.ERROR, result.action)
            assertEquals(what, ActionSource.ERROR, result.actionSource)
            assertTrue(what, result.noteIsError)
            assertTrue(what, result.note!!.startsWith(VisionPipeline.VLM_ERROR))
            assertFalse(what, result.cancelled)
        }
    }
}
