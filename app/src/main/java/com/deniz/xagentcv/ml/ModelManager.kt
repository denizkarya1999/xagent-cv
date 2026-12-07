package com.deniz.xagentcv.ml

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.deniz.xagentcv.core.BpeTokenizer
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed interface ModelState {
    /** Nothing has been tried yet, or a load is running. */
    data class Loading(val step: String) : ModelState

    /** No folder holds all four files. */
    data class Missing(val scan: ModelFiles.Scan) : ModelState

    /** The files are there but could not be loaded. */
    data class Failed(val message: String, val scan: ModelFiles.Scan) : ModelState

    data class Ready(val info: ModelInfo) : ModelState
}

data class ModelInfo(
    val folder: File,
    val classCount: Int,
    val tokenizerLoadMs: Long,
    val yoloLoadMs: Long,
    val vlmLoadMs: Long,
    val yoloThreads: Int,
    val vlmThreads: Int,
    val memory: MemorySnapshot,
) {
    val totalLoadMs: Long get() = tokenizerLoadMs + yoloLoadMs + vlmLoadMs
}

/**
 * Finds, checks, loads and releases the two models.
 *
 * The app has ONE manager (see `XAgentApp`), shared by every screen. Android can create a second
 * screen before the first one is gone, for example when it restarts the app after an update. If
 * each screen had its own manager, both would load the models and two copies would be in memory.
 * A screen calls [acquire] and [ensureLoaded] when it starts and [release] when it is gone.
 *
 * Everything that touches a model runs on ONE dedicated thread ([inference]), started with a higher
 * priority than normal background work. Using a single thread is what keeps YOLO and the VLM from
 * ever running at the same time, and what keeps two loads from running at the same time.
 */
class ModelManager(context: Context) {
    private val appContext = context.applicationContext

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(
            {
                // Above default background priority, below the UI threads.
                Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
                runnable.run()
            },
            "xagent-inference",
        )
    }

    /** The single inference thread, as a coroutine dispatcher. */
    val inference: CoroutineDispatcher = executor.asCoroutineDispatcher()

    private val _state = MutableStateFlow<ModelState>(ModelState.Loading("Starting"))
    val state: StateFlow<ModelState> = _state.asStateFlow()

    @Volatile
    var pipeline: VisionPipeline? = null
        private set

    @Volatile
    var tokenizer: BpeTokenizer? = null
        private set

    /** Folders that are searched, in order: the app's external files folder, then the internal one. */
    fun modelDirs(): List<File> = buildList {
        appContext.getExternalFilesDir(ModelFiles.DIR_NAME)?.let(::add)
        add(File(appContext.filesDir, ModelFiles.DIR_NAME).apply { mkdirs() })
    }

    fun scan(): ModelFiles.Scan = ModelFiles.scan(modelDirs())

    /** How many screens use the models now. */
    private val users = AtomicInteger(0)

    /** Called once by a screen that uses the models. It must call [release] once when it is gone. */
    fun acquire() {
        users.incrementAndGet()
    }

    /** Releases both models when no screen uses them any more. */
    fun release() {
        if (users.decrementAndGet() > 0) return
        executor.execute {
            // This ran after any load that was in progress. A new screen may have started since.
            if (users.get() > 0) return@execute
            releaseOnThisThread()
            _state.value = ModelState.Loading("Starting")
            Log.i(TAG, "Models released")
        }
    }

    /**
     * Loads both models unless they are loaded already. This is what a screen calls when it starts:
     * when another screen has loaded them (or is loading them), nothing is loaded again.
     */
    suspend fun ensureLoaded(yoloThreads: Int, vlmThreads: Int) = withContext(inference) {
        val loaded = pipeline
        val info = (_state.value as? ModelState.Ready)?.info
        // ExecuTorch fixes its thread count when the model is loaded, so that count must match.
        if (loaded != null && info != null && info.vlmThreads == vlmThreads) {
            loaded.yolo.setThreads(yoloThreads)
            Log.i(TAG, "Models are already loaded")
        } else {
            loadOnThisThread(yoloThreads, vlmThreads)
        }
    }

    /** Loads both models again (releasing any that are loaded). For use after an import or a new VLM thread count. */
    suspend fun load(yoloThreads: Int, vlmThreads: Int) = withContext(inference) {
        loadOnThisThread(yoloThreads, vlmThreads)
    }

    private fun loadOnThisThread(yoloThreads: Int, vlmThreads: Int) {
        releaseOnThisThread()
        _state.value = ModelState.Loading("Looking for the model files")
        val scan = scan()
        val folder = scan.ready
        if (folder == null) {
            Log.w(TAG, "Models not found. " + scan.folders.joinToString { "${it.dir}: missing ${it.missing}" })
            _state.value = ModelState.Missing(scan)
            return
        }
        try {
            val dir = folder.dir
            ModelValidator.checkYolo(File(dir, ModelFiles.YOLO))?.let { throw IllegalArgumentException(it) }
            ModelValidator.checkVlm(File(dir, ModelFiles.VLM))?.let { throw IllegalArgumentException(it) }
            val labels = ModelValidator.readLabels(File(dir, ModelFiles.LABELS))
            val before = MemoryLog.log(appContext, "before loading models")
            if (before.deviceLowMemory) {
                throw IllegalStateException(
                    "The phone is low on memory (${before.deviceAvailableMb} MB free). Close other apps and try again.",
                )
            }

            _state.value = ModelState.Loading("Reading the tokenizer")
            val t0 = SystemClock.elapsedRealtime()
            val loadedTokenizer = BpeTokenizer.fromJson(File(dir, ModelFiles.TOKENIZER).readText())
            val t1 = SystemClock.elapsedRealtime()

            _state.value = ModelState.Loading("Loading YOLOv26n")
            val yolo = YoloDetector(File(dir, ModelFiles.YOLO), labels, yoloThreads)
            val t2 = SystemClock.elapsedRealtime()

            _state.value = ModelState.Loading("Loading SmolVLM2-256M")
            val vlm = try {
                SmolVlmEngine(File(dir, ModelFiles.VLM), loadedTokenizer, vlmThreads)
            } catch (t: Throwable) {
                yolo.close()
                throw t
            }
            val t3 = SystemClock.elapsedRealtime()

            tokenizer = loadedTokenizer
            pipeline = VisionPipeline(yolo, vlm)
            val memory = MemoryLog.log(appContext, "after loading models")
            val info = ModelInfo(dir, labels.size, t1 - t0, t2 - t1, t3 - t2, yoloThreads, vlmThreads, memory)
            Log.i(
                TAG,
                "Models loaded from $dir: tokenizer ${info.tokenizerLoadMs} ms, YOLO ${info.yoloLoadMs} ms " +
                    "($yoloThreads threads), VLM ${info.vlmLoadMs} ms ($vlmThreads threads), ${labels.size} classes",
            )
            _state.value = ModelState.Ready(info)
        } catch (e: OutOfMemoryError) {
            releaseOnThisThread()
            Log.e(TAG, "Out of memory while loading models", e)
            _state.value = ModelState.Failed("Not enough memory to load the models. Close other apps and try again.", scan)
        } catch (t: Throwable) {
            releaseOnThisThread()
            Log.e(TAG, "Could not load models", t)
            _state.value = ModelState.Failed(t.message ?: t.toString(), scan)
        }
    }

    /** Changes the YOLO thread count without reloading. */
    suspend fun setYoloThreads(threads: Int) = withContext(inference) {
        pipeline?.yolo?.setThreads(threads)
        Unit
    }

    private fun releaseOnThisThread() {
        pipeline?.close()
        pipeline = null
        tokenizer = null
    }

    private companion object {
        const val TAG = "XAgentModels"
    }
}
