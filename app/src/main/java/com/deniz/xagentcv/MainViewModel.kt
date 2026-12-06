package com.deniz.xagentcv

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.core.PromptBudget
import com.deniz.xagentcv.core.PromptBuilder
import com.deniz.xagentcv.core.PromptConfig
import com.deniz.xagentcv.core.PromptDraft
import com.deniz.xagentcv.core.ReflexTracker
import com.deniz.xagentcv.core.SceneText
import com.deniz.xagentcv.data.AppSettings
import com.deniz.xagentcv.data.SettingsStore
import com.deniz.xagentcv.ml.ImportProgress
import com.deniz.xagentcv.ml.MediaLoader
import com.deniz.xagentcv.ml.MemoryLog
import com.deniz.xagentcv.ml.ModelFiles
import com.deniz.xagentcv.ml.ModelImporter
import com.deniz.xagentcv.ml.ModelManager
import com.deniz.xagentcv.ml.ModelState
import com.deniz.xagentcv.ml.PipelineListener
import com.deniz.xagentcv.ml.PipelineResult
import com.deniz.xagentcv.ml.StageTimes
import com.deniz.xagentcv.ml.ThermalMonitor
import com.deniz.xagentcv.robot.RobotLink
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds all state that must survive rotation and tab switches: the loaded models, the current mode,
 * the results of both modes, the opened file and the prompt draft.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val settingsStore = SettingsStore(app)
    private val modelManager = ModelManager(app)
    private val thermal = ThermalMonitor(app)

    val settings: StateFlow<AppSettings> = settingsStore.settings
    val models: StateFlow<ModelState> = modelManager.state
    val thermalStatus: StateFlow<Int> = thermal.status

    private val _detect = MutableStateFlow(DetectUiState())
    val detect: StateFlow<DetectUiState> = _detect.asStateFlow()

    private val _importProgress = MutableStateFlow(ImportProgress())
    val importProgress: StateFlow<ImportProgress> = _importProgress.asStateFlow()

    private val _draft = MutableStateFlow(PromptDraft.from(settings.value.prompt))
    val draft: StateFlow<PromptDraft> = _draft.asStateFlow()

    private val _promptTest = MutableStateFlow(PromptTestState())
    val promptTest: StateFlow<PromptTestState> = _promptTest.asStateFlow()

    // ---- Live mode bookkeeping --------------------------------------------------------------
    private val liveGate = AtomicBoolean(false)
    private val forceVlm = AtomicBoolean(false)
    private val reflexTracker = ReflexTracker()

    @Volatile private var latestLiveFrame: Bitmap? = null
    @Volatile private var lastLiveFrameAtMs = 0L
    @Volatile private var lastVlmLabels: Set<String>? = null
    @Volatile private var lastVlmAtMs = 0L
    @Volatile private var inForeground = true

    /** The one pipeline job that may be running (Live frame, File run, or prompt test). Main thread only. */
    private var pipelineJob: Job? = null
    private var fileLoadJob: Job? = null
    private var modelJob: Job? = null

    init {
        thermal.start()
        loadModels()
    }

    // ---- Models -----------------------------------------------------------------------------

    fun modelDirs() = modelManager.modelDirs()

    fun loadModels() {
        cancelPipeline()
        modelJob?.cancel()
        modelJob = viewModelScope.launch {
            val s = settings.value
            modelManager.load(s.yoloThreads, s.vlmThreads)
            readMemory()
        }
    }

    fun importModels(uris: List<Uri>) {
        if (_importProgress.value.running) return
        viewModelScope.launch {
            _importProgress.value = ImportProgress(running = true)
            val dirs = modelManager.modelDirs()
            val target = ModelFiles.importTarget(modelManager.scan()) ?: dirs.last()
            val result = withContext(Dispatchers.IO) {
                ModelImporter.import(app, uris, target, dirs.last()) { _importProgress.value = it }
            }
            _importProgress.value = result
            if (!result.failed) loadModels()
        }
    }

    private suspend fun readMemory() {
        val snapshot = withContext(modelManager.inference) { MemoryLog.snapshot(app) }
        _detect.update { it.copy(memoryMb = snapshot.totalPssMb) }
    }

    // ---- Settings ---------------------------------------------------------------------------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val before = settings.value
        settingsStore.update(transform)
        val after = settings.value
        if (after.yoloThreads != before.yoloThreads) {
            viewModelScope.launch { modelManager.setYoloThreads(after.yoloThreads) }
        }
        // ExecuTorch fixes its thread count when the model is loaded.
        if (after.vlmThreads != before.vlmThreads && models.value is ModelState.Ready) loadModels()
    }

    fun updateDraft(transform: (PromptDraft) -> PromptDraft) = _draft.update(transform)

    /** Token budget for a prompt. Exact when the tokenizer is loaded, otherwise an estimate. */
    fun budgetReport(config: PromptConfig): PromptBudget.Report {
        val text = PromptBuilder.build(config, SceneText.NO_OBJECTS)
        val tokenizer = modelManager.tokenizer
        val tokens = tokenizer?.countTokens(text) ?: PromptBudget.estimateTokens(text)
        return PromptBudget.evaluate(tokens, config.maxAnswerTokens.coerceAtLeast(0), exact = tokenizer != null)
    }

    /** Saves the draft. Returns null on success or the reason it was not saved. */
    fun saveDraft(): String? {
        val current = _draft.value
        val errors = current.errors()
        if (errors.isNotEmpty()) return errors.values.first()
        val config = current.toConfig()
        val report = budgetReport(config)
        if (report.level == PromptBudget.Level.BLOCK) return report.message
        settingsStore.update { it.copy(prompt = config) }
        _draft.value = PromptDraft.from(config)
        return null
    }

    fun discardDraft() {
        _draft.value = PromptDraft.from(settings.value.prompt)
    }

    fun resetToDefaults() {
        val before = settings.value
        settingsStore.resetToDefaults()
        val after = settings.value
        _draft.value = PromptDraft.from(after.prompt)
        _promptTest.value = PromptTestState()
        if (after.yoloThreads != before.yoloThreads) {
            viewModelScope.launch { modelManager.setYoloThreads(after.yoloThreads) }
        }
        if (after.vlmThreads != before.vlmThreads && models.value is ModelState.Ready) loadModels()
    }

    // ---- Lifecycle --------------------------------------------------------------------------

    /** The app left the screen: stop all inference. The camera is unbound by its own lifecycle. */
    fun onBackground() {
        inForeground = false
        cancelPipeline()
    }

    fun onForeground() {
        inForeground = true
    }

    private fun cancelPipeline() {
        pipelineJob?.cancel()
        pipelineJob = null
    }

    fun setMode(mode: DetectMode) {
        if (_detect.value.mode == mode) return
        // Leaving a mode cancels its running VLM job.
        cancelPipeline()
        reflexTracker.reset()
        lastVlmLabels = null
        lastVlmAtMs = 0L
        _detect.update { state ->
            state.copy(
                mode = mode,
                live = state.live.copy(vlmRunning = false, busy = false, reflexActive = false, reflexNote = null),
                file = state.file.copy(vlmRunning = false, busy = false),
            )
        }
    }

    // ---- Live mode --------------------------------------------------------------------------

    private var cameraAsked = false

    /** True the first time Live mode is shown without the camera permission; the prompt is not repeated on its own. */
    fun shouldAskForCamera(): Boolean {
        if (cameraAsked) return false
        cameraAsked = true
        return true
    }

    val isCooling: Boolean get() = ThermalMonitor.isCooling(thermal.status.value)

    /** Asked by the camera analyzer for every frame, on the camera thread. Cheap. */
    fun wantsLiveFrame(nowMs: Long): Boolean {
        if (!inForeground || _detect.value.mode != DetectMode.LIVE) return false
        if (modelManager.pipeline == null || liveGate.get()) return false
        if (forceVlm.get()) return true
        val interval = if (isCooling) COOLING_FRAME_INTERVAL_MS else FRAME_INTERVAL_MS
        return nowMs - lastLiveFrameAtMs >= interval
    }

    /** Hands one upright camera frame to the pipeline. Frames that arrive while one is in flight are dropped. */
    fun onLiveFrame(frame: Bitmap, nowMs: Long) {
        if (!liveGate.compareAndSet(false, true)) return
        lastLiveFrameAtMs = nowMs
        latestLiveFrame = frame
        var started = false
        val job = viewModelScope.launch {
            started = true
            try {
                runLive(frame)
            } finally {
                liveGate.set(false)
            }
        }
        job.invokeOnCompletion { if (!started) liveGate.set(false) }
    }

    /** "Run now": the next frame runs the VLM, whatever the detected objects or the cooldown say. */
    fun runNow() {
        if (models.value !is ModelState.Ready) return
        forceVlm.set(true)
        _detect.update { it.copy(live = it.live.copy(note = RUN_NOW_NOTE, noteIsError = false)) }
    }

    private fun wantsAutoVlm(detections: List<Detection>, cooling: Boolean): Boolean {
        if (cooling) return false // automatic VLM runs pause while the phone cools down
        val labels = detections.mapTo(HashSet()) { it.label }
        if (labels == lastVlmLabels) return false
        val last = lastVlmAtMs
        return last == 0L || SystemClock.elapsedRealtime() - last >= VLM_COOLDOWN_MS
    }

    private suspend fun runLive(frame: Bitmap) {
        if (_detect.value.mode != DetectMode.LIVE || !inForeground) return
        val job = coroutineContext.job
        pipelineJob = job
        val s = settings.value
        val force = forceVlm.getAndSet(false)
        val cooling = isCooling
        val aspect = frame.width.toFloat() / frame.height
        val listener = object : PipelineListener {
            override fun onDetections(detections: List<Detection>, sceneText: String, times: StageTimes) {
                if (!job.isActive) return
                _detect.update {
                    it.copy(live = it.live.copy(detections = detections, frameAspect = aspect, sceneText = sceneText, detectorTimes = times, hasResult = true))
                }
            }

            override fun onVlmStarted(prompt: String) {
                if (!job.isActive) return
                _detect.update { it.copy(live = it.live.copy(vlmRunning = true, vlmAnswer = "", note = null)) }
            }

            override fun onVlmText(piece: String) {
                if (!job.isActive) return
                _detect.update { it.copy(live = it.live.copy(vlmAnswer = it.live.vlmAnswer + piece)) }
            }
        }
        try {
            val result = withContext(modelManager.inference) {
                modelManager.pipeline?.run(
                    frame, s.prompt, s.reflexThresholdPercent, reflexTracker, force,
                    wantVlm = { wantsAutoVlm(it, cooling) }, listener = listener, isCancelled = { !job.isActive },
                )
            } ?: return
            if (result.cancelled) return
            if (result.vlmRan) {
                lastVlmLabels = result.detections.mapTo(HashSet()) { it.label }
                lastVlmAtMs = SystemClock.elapsedRealtime()
            }
            val action = result.action
            if (action != null) sendToRobot(action)
            _detect.update { state ->
                val old = state.live
                state.copy(
                    live = old.copy(
                        reflexActive = result.reflexFired,
                        reflexNote = if (result.reflexFired) {
                            "Reflex: one object fills ${result.largestBoxPercent}% of the frame (limit ${s.reflexThresholdPercent}%)." +
                                if (result.vlmRan) "" else " The VLM was skipped."
                        } else {
                            null
                        },
                        action = if (action != null) ActionOutcome(action, result.actionSource!!, sentToRobot = true) else old.action,
                        vlmAnswer = if (result.vlmRan) result.vlmAnswer else old.vlmAnswer,
                        note = if (result.vlmRan || result.note != null) result.note else old.note.takeUnless { it == RUN_NOW_NOTE },
                        noteIsError = if (result.vlmRan || result.note != null) result.noteIsError else old.noteIsError,
                        vlmFirstTokenMs = result.times.vlmFirstTokenMs ?: old.vlmFirstTokenMs,
                        vlmTotalMs = result.times.vlmTotalMs ?: old.vlmTotalMs,
                    ),
                )
            }
            if (result.vlmRan) readMemory()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            reportFailure(DetectMode.LIVE, t)
        } finally {
            _detect.update { it.copy(live = it.live.copy(vlmRunning = false, busy = false)) }
        }
    }

    private fun sendToRobot(action: String) {
        viewModelScope.launch(Dispatchers.IO) { RobotLink.onAction(action) }
    }

    // ---- File mode --------------------------------------------------------------------------

    fun openFile(uri: Uri) {
        cancelPipeline()
        fileLoadJob?.cancel()
        fileLoadJob = viewModelScope.launch {
            _detect.update { it.copy(fileState = it.fileState.copy(loading = true, error = null), file = PanelState()) }
            when (val loaded = withContext(Dispatchers.IO) { MediaLoader.load(app, uri) }) {
                is MediaLoader.Loaded.Failed -> {
                    val old = _detect.value.fileState.bitmap
                    _detect.update { it.copy(fileState = FileState(error = loaded.message)) }
                    recycleLater(old)
                }
                is MediaLoader.Loaded.Image -> {
                    showFileBitmap(FileState(uri = uri, name = loaded.name, isVideo = false, bitmap = loaded.bitmap))
                    runFile()
                }
                is MediaLoader.Loaded.Video -> {
                    showFileBitmap(
                        FileState(uri = uri, name = loaded.name, isVideo = true, bitmap = loaded.firstFrame, durationMs = loaded.durationMs),
                    )
                    runFile()
                }
            }
        }
    }

    /** Moves to another moment of the opened video (the slider steps one second, about 1 frame per second). */
    fun seekVideo(positionMs: Long) {
        val current = _detect.value.fileState
        val uri = current.uri ?: return
        if (!current.isVideo) return
        cancelPipeline()
        fileLoadJob?.cancel()
        fileLoadJob = viewModelScope.launch {
            _detect.update { it.copy(fileState = it.fileState.copy(loading = true, positionMs = positionMs, error = null)) }
            val frame = withContext(Dispatchers.IO) { MediaLoader.videoFrame(app, uri, positionMs) }
            if (frame == null) {
                _detect.update { it.copy(fileState = it.fileState.copy(loading = false, error = "That video frame could not be read.")) }
            } else {
                showFileBitmap(_detect.value.fileState.copy(bitmap = frame, positionMs = positionMs))
                runFile()
            }
        }
    }

    private fun showFileBitmap(newState: FileState) {
        val old = _detect.value.fileState.bitmap
        _detect.update { it.copy(fileState = newState.copy(loading = false, error = null), file = PanelState()) }
        if (old !== newState.bitmap) recycleLater(old)
    }

    /**
     * Frees a bitmap that is no longer shown. Waits a moment so a frame that is being drawn, or a
     * cancelled run that has not noticed yet, never touches a recycled bitmap.
     */
    private fun recycleLater(bitmap: Bitmap?) {
        if (bitmap == null) return
        viewModelScope.launch {
            delay(RECYCLE_DELAY_MS)
            withContext(modelManager.inference) {
                if (bitmap !== _detect.value.fileState.bitmap && !bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    /** "Run again", and the automatic run after a file is opened. File mode always runs the VLM. */
    fun runFile() {
        val bitmap = _detect.value.fileState.bitmap ?: return
        cancelPipeline()
        pipelineJob = viewModelScope.launch {
            val job = coroutineContext.job
            if (modelManager.pipeline == null) {
                _detect.update {
                    it.copy(file = PanelState(note = "The models are not loaded, so this file cannot be analysed yet.", noteIsError = true))
                }
                return@launch
            }
            val s = settings.value
            val aspect = bitmap.width.toFloat() / bitmap.height
            _detect.update { it.copy(file = PanelState(busy = true, frameAspect = aspect)) }
            val listener = object : PipelineListener {
                override fun onDetections(detections: List<Detection>, sceneText: String, times: StageTimes) {
                    if (!job.isActive) return
                    _detect.update {
                        it.copy(file = it.file.copy(detections = detections, sceneText = sceneText, detectorTimes = times, hasResult = true))
                    }
                }

                override fun onVlmStarted(prompt: String) {
                    if (!job.isActive) return
                    _detect.update { it.copy(file = it.file.copy(vlmRunning = true, vlmAnswer = "")) }
                }

                override fun onVlmText(piece: String) {
                    if (!job.isActive) return
                    _detect.update { it.copy(file = it.file.copy(vlmAnswer = it.file.vlmAnswer + piece)) }
                }
            }
            try {
                val result = withContext(modelManager.inference) {
                    if (bitmap.isRecycled) null else modelManager.pipeline?.run(
                        bitmap, s.prompt, s.reflexThresholdPercent, reflex = null, forceVlm = true,
                        wantVlm = { true }, listener = listener, isCancelled = { !job.isActive },
                    )
                } ?: return@launch
                if (result.cancelled) return@launch
                val action = result.action
                // File mode does not drive the robot unless the user turned that setting on.
                val send = action != null && s.sendFileActionsToRobot
                if (send) sendToRobot(action)
                _detect.update {
                    it.copy(
                        file = it.file.copy(
                            action = action?.let { name -> ActionOutcome(name, result.actionSource!!, sentToRobot = send) },
                            vlmAnswer = result.vlmAnswer,
                            note = result.note,
                            noteIsError = result.noteIsError,
                            vlmFirstTokenMs = result.times.vlmFirstTokenMs,
                            vlmTotalMs = result.times.vlmTotalMs,
                        ),
                    )
                }
                readMemory()
            } catch (e: CancellationException) {
                _detect.update { state ->
                    if (state.file.action == null) {
                        state.copy(file = state.file.copy(note = "Stopped. Tap \"Run again\" to analyse this file.", noteIsError = false))
                    } else {
                        state
                    }
                }
                throw e
            } catch (t: Throwable) {
                reportFailure(DetectMode.FILE, t)
            } finally {
                _detect.update { it.copy(file = it.file.copy(vlmRunning = false, busy = false)) }
            }
        }
    }

    private fun reportFailure(mode: DetectMode, t: Throwable) {
        Log.e(TAG, "Pipeline failed in $mode", t)
        val message = when (t) {
            is OutOfMemoryError -> "Not enough memory to run the models. Close other apps and try again."
            else -> "Something went wrong while running the models: ${t.message ?: t.javaClass.simpleName}"
        }
        _detect.update {
            if (mode == DetectMode.LIVE) {
                it.copy(live = it.live.copy(note = message, noteIsError = true))
            } else {
                it.copy(file = it.file.copy(note = message, noteIsError = true))
            }
        }
    }

    // ---- Prompt test ------------------------------------------------------------------------

    /** "Test on current image": runs the DRAFT prompt on the latest live frame or the opened file. Never drives the robot. */
    fun testDraft() {
        val current = _draft.value
        val errors = current.errors()
        if (errors.isNotEmpty()) {
            _promptTest.value = PromptTestState(message = "Fix this first: ${errors.values.first()}", isError = true)
            return
        }
        val config = current.toConfig()
        val budget = budgetReport(config)
        if (budget.level == PromptBudget.Level.BLOCK) {
            _promptTest.value = PromptTestState(message = budget.message, isError = true)
            return
        }
        val state = _detect.value
        val fileBitmap = state.fileState.bitmap?.takeUnless { it.isRecycled }
        val liveFrame = latestLiveFrame?.takeUnless { it.isRecycled }
        val useFile = if (state.mode == DetectMode.FILE) fileBitmap != null else liveFrame == null && fileBitmap != null
        val frame = if (useFile) fileBitmap else liveFrame
        if (frame == null) {
            _promptTest.value = PromptTestState(
                message = "There is no image yet. Open Detect, then point the camera at something in Live mode " +
                    "or choose a file in File mode, and come back.",
                isError = true,
            )
            return
        }
        if (modelManager.pipeline == null) {
            _promptTest.value = PromptTestState(message = "The models are not loaded, so the test cannot run.", isError = true)
            return
        }
        val source = if (useFile) "the opened file${state.fileState.name?.let { " ($it)" } ?: ""}" else "the latest camera frame"
        cancelPipeline()
        pipelineJob = viewModelScope.launch {
            val job = coroutineContext.job
            _promptTest.value = PromptTestState(running = true, imageSource = source)
            val listener = object : PipelineListener {
                override fun onDetections(detections: List<Detection>, sceneText: String, times: StageTimes) {
                    if (job.isActive) _promptTest.update { it.copy(sceneText = sceneText) }
                }

                override fun onVlmText(piece: String) {
                    if (job.isActive) _promptTest.update { it.copy(answer = it.answer + piece) }
                }
            }
            try {
                val result: PipelineResult = withContext(modelManager.inference) {
                    if (frame.isRecycled) null else modelManager.pipeline?.run(
                        frame, config, settings.value.reflexThresholdPercent, reflex = null, forceVlm = true,
                        wantVlm = { true }, listener = listener, isCancelled = { !job.isActive },
                    )
                } ?: run {
                    _promptTest.value = PromptTestState(message = "The image is no longer available. Try again.", isError = true)
                    return@launch
                }
                if (result.cancelled) return@launch
                _promptTest.value = PromptTestState(
                    running = false,
                    message = result.note,
                    isError = result.noteIsError,
                    imageSource = source,
                    sceneText = result.sceneText,
                    answer = result.vlmAnswer,
                    action = result.action,
                    source = result.actionSource,
                    vlmTotalMs = result.times.vlmTotalMs,
                )
            } catch (e: CancellationException) {
                _promptTest.value = PromptTestState(message = "The test was stopped.", imageSource = source)
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "Prompt test failed", t)
                _promptTest.value = PromptTestState(
                    message = if (t is OutOfMemoryError) "Not enough memory to run the test." else "The test failed: ${t.message ?: t.javaClass.simpleName}",
                    isError = true,
                )
            }
        }
    }

    override fun onCleared() {
        thermal.stop()
        cancelPipeline()
        // Load once, release when the ViewModel (and with it the app's UI) is destroyed for good.
        modelManager.shutdown()
    }

    companion object {
        private const val TAG = "XAgentViewModel"
        const val FRAME_INTERVAL_MS = 1000L
        const val COOLING_FRAME_INTERVAL_MS = 2000L
        const val VLM_COOLDOWN_MS = 5000L
        private const val RECYCLE_DELAY_MS = 1500L
        private const val RUN_NOW_NOTE = "Running on the next frame."
    }
}
