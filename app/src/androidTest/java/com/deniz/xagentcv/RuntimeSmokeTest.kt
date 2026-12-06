package com.deniz.xagentcv

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.pytorch.IValue
import org.pytorch.LiteModuleLoader
import org.pytorch.LitePyTorchAndroid
import org.pytorch.executorch.EValue
import org.pytorch.executorch.Module as EtModule
import org.pytorch.executorch.Tensor as EtTensor
import org.pytorch.executorch.extension.llm.LlmCallback
import org.pytorch.executorch.extension.llm.LlmModule

/**
 * Proves that both native runtimes load and run in ONE process:
 *  - PyTorch Mobile lite interpreter (org.pytorch:pytorch_android_lite) with the YOLO26n `.pt`
 *  - ExecuTorch (org.pytorch:executorch-android) with the SmolVLM2 `.pte`
 *
 * Model files are read from the app's external files folder:
 *   /sdcard/Android/data/com.deniz.xagentcv/files/models/
 * Tests are skipped (not failed) when a file is absent.
 *
 * Run each test in its own process (`am instrument -e class ...#method`): `b2` and `b3` exercise
 * ExecuTorch error paths, and ExecuTorch 1.5.1 ends the process there instead of throwing a Java
 * exception. They document that behaviour (see TESTING.md); they are not expected to pass.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RuntimeSmokeTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun model(name: String) = File(ctx.getExternalFilesDir("models"), name)
    private fun log(msg: String) = Log.i(TAG, msg)

    private fun runYolo(name: String) {
        val f = model(name)
        assumeTrue("missing ${f.path}", f.isFile)
        LitePyTorchAndroid.setNumThreads(4)
        val t0 = System.nanoTime()
        val module = LiteModuleLoader.load(f.absolutePath)
        val t1 = System.nanoTime()
        val input = org.pytorch.Tensor.fromBlob(FloatArray(3 * 640 * 640) { 0.5f }, longArrayOf(1, 3, 640, 640))
        val out = module.forward(IValue.from(input)).toTensor()
        val t2 = System.nanoTime()
        module.forward(IValue.from(input))
        val t3 = System.nanoTime()
        log("YOLO $name: load ${(t1 - t0) / 1_000_000} ms, first forward ${(t2 - t1) / 1_000_000} ms, " +
            "second forward ${(t3 - t2) / 1_000_000} ms, output shape ${out.shape().contentToString()}")
        assertArrayEquals(longArrayOf(1, 84, 8400), out.shape())
        module.destroy()
    }

    @Test fun a1_pytorchLite_mobileOptimized_yolo_pt() = runYolo("yolo.pt")

    @Test fun a2_pytorchLite_plainLite() = runYolo("yolo_lite_noopt.pt")

    @Test
    fun a3_pytorchLite_plainTorchScript_isRejected() {
        val f = model("yolo26n.torchscript")
        assumeTrue("missing ${f.path}", f.isFile)
        val result = runCatching { LiteModuleLoader.load(f.absolutePath).destroy() }
        log("plain TorchScript in lite runtime: " +
            (result.exceptionOrNull()?.let { "REJECTED with Java exception: ${it.toString().take(300)}" } ?: "LOADED"))
    }

    @Test
    fun b1_executorch_module_runsAllThreeMethods() {
        val f = model("smolvlm.pte")
        assumeTrue("missing ${f.path}", f.isFile)
        val t0 = System.nanoTime()
        val module = EtModule.load(f.absolutePath, EtModule.LOAD_MODE_MMAP, 4)
        val methods = module.getMethods().sorted()
        log("ExecuTorch methods: $methods, load ${(System.nanoTime() - t0) / 1_000_000} ms")
        assertTrue(methods.containsAll(listOf("vision_encoder", "token_embeddings", "text_model")))

        val t1 = System.nanoTime()
        val vis = module.execute(
            "vision_encoder",
            EValue.from(EtTensor.fromBlob(FloatArray(3 * 512 * 512), longArrayOf(1, 3, 512, 512))),
        )[0].toTensor()
        val t2 = System.nanoTime()
        log("vision_encoder: ${(t2 - t1) / 1_000_000} ms, shape ${vis.shape().contentToString()}")
        assertArrayEquals(longArrayOf(1, 64, 576), vis.shape())

        val ids = longArrayOf(1, 11126, 42, 198)
        val emb = module.execute("token_embeddings", EValue.from(EtTensor.fromBlob(ids, longArrayOf(1, 4))))[0].toTensor()
        assertArrayEquals(longArrayOf(1, 4, 576), emb.shape())
        val logits = module.execute(
            "text_model",
            EValue.from(EtTensor.fromBlob(emb.dataAsFloatArray, longArrayOf(1, 4, 576))),
            EValue.from(EtTensor.fromBlob(longArrayOf(0, 1, 2, 3), longArrayOf(1, 4))),
        )[0].toTensor()
        log("text_model: ${(System.nanoTime() - t2) / 1_000_000} ms, shape ${logits.shape().contentToString()}")
        assertEquals(49280L, logits.shape()[2])
        module.close()
    }

    @Test
    fun b2_llmModule_cannotDriveThePrebuiltFile() {
        val pte = model("smolvlm.pte")
        val tok = model("tokenizer.json")
        assumeTrue("missing model files", pte.isFile && tok.isFile)
        val sb = StringBuilder()
        var error: String? = null
        val result = runCatching {
            val llm = LlmModule(LlmModule.MODEL_TYPE_TEXT_VISION, pte.absolutePath, tok.absolutePath, 0f)
            try {
                llm.load()
                llm.generate("<|im_start|>User: Say hello.<end_of_utterance>\nAssistant:", 64, object : LlmCallback {
                    override fun onResult(result: String) { sb.append(result) }
                    override fun onStats(stats: String) {}
                    override fun onError(errorCode: Int, message: String) { error = "$errorCode $message" }
                }, false)
            } finally {
                try {
                    llm.close()
                } catch (ignored: Throwable) {
                    // Closing a module that failed to load may itself fail: nothing to do.
                }
            }
        }
        log("LlmModule with prebuilt .pte: thrown=${result.exceptionOrNull()?.toString()?.take(300)} " +
            "callbackError=$error text='${sb.toString().take(120)}'")
    }

    @Test
    fun b3_executorch_errorBecomesJavaException() {
        val f = model("smolvlm.pte")
        assumeTrue("missing ${f.path}", f.isFile)
        val module = EtModule.load(f.absolutePath, EtModule.LOAD_MODE_MMAP, 2)
        val result = runCatching { module.execute("no_such_method") }
        log("ExecuTorch unknown method: " + (result.exceptionOrNull()?.toString()?.take(200) ?: "NO EXCEPTION"))
        assertTrue(result.isFailure)
        module.close()
    }

    companion object {
        const val TAG = "XAgentSmoke"
    }
}
