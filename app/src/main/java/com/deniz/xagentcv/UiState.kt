package com.deniz.xagentcv

import android.graphics.Bitmap
import android.net.Uri
import com.deniz.xagentcv.core.Detection
import com.deniz.xagentcv.ml.ActionSource
import com.deniz.xagentcv.ml.StageTimes

enum class DetectMode(val label: String) {
    LIVE("Live"),
    FILE("File"),
}

/** A decided action and what happened to it. */
data class ActionOutcome(
    val name: String,
    val source: ActionSource,
    /** True when `onAction` was called. False in File mode unless the setting allows it ("Would run"). */
    val sentToRobot: Boolean,
)

/** Everything the result panel and the overlay show for one mode. */
data class PanelState(
    val detections: List<Detection> = emptyList(),
    /** Width / height of the frame the boxes belong to. */
    val frameAspect: Float = 3f / 4f,
    val sceneText: String = "",
    val vlmAnswer: String = "",
    val vlmRunning: Boolean = false,
    val busy: Boolean = false,
    val action: ActionOutcome? = null,
    /** True while the reflex rule is firing: the overlay and the action turn red. */
    val reflexActive: Boolean = false,
    val reflexNote: String? = null,
    val note: String? = null,
    val noteIsError: Boolean = false,
    val detectorTimes: StageTimes? = null,
    val vlmFirstTokenMs: Long? = null,
    val vlmTotalMs: Long? = null,
    val hasResult: Boolean = false,
)

data class FileState(
    val uri: Uri? = null,
    val name: String? = null,
    val isVideo: Boolean = false,
    val bitmap: Bitmap? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
)

data class DetectUiState(
    val mode: DetectMode = DetectMode.LIVE,
    val live: PanelState = PanelState(),
    val file: PanelState = PanelState(),
    val fileState: FileState = FileState(),
    /** Total PSS of the app in MB at the last reading, for the debug line. */
    val memoryMb: Int? = null,
) {
    val panel: PanelState get() = if (mode == DetectMode.LIVE) live else file
}

/** Result of "Test on current image" on the Prompt and Actions screen. */
data class PromptTestState(
    val running: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val imageSource: String? = null,
    val sceneText: String = "",
    val answer: String = "",
    val action: String? = null,
    val source: ActionSource? = null,
    val vlmTotalMs: Long? = null,
)
