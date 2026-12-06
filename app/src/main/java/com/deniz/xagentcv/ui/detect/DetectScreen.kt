package com.deniz.xagentcv.ui.detect

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deniz.xagentcv.ActionOutcome
import com.deniz.xagentcv.DetectMode
import com.deniz.xagentcv.DetectUiState
import com.deniz.xagentcv.MainViewModel
import com.deniz.xagentcv.PanelState
import com.deniz.xagentcv.core.ActionRules
import com.deniz.xagentcv.data.AppSettings
import com.deniz.xagentcv.ml.ActionSource
import com.deniz.xagentcv.ml.ModelState
import com.deniz.xagentcv.ml.ThermalMonitor
import com.deniz.xagentcv.ui.Banner
import com.deniz.xagentcv.ui.BannerKind
import com.deniz.xagentcv.ui.FieldLabel
import com.deniz.xagentcv.ui.SectionCard
import com.deniz.xagentcv.ui.models.ModelsScreen
import com.deniz.xagentcv.ui.quietSliderColors
import com.deniz.xagentcv.ui.quietTrackColor
import com.deniz.xagentcv.ui.theme.AppIcons
import com.deniz.xagentcv.ui.theme.Spacing
import com.deniz.xagentcv.ui.theme.XAgentTheme
import java.util.Locale
import kotlin.math.roundToInt

/** File types offered by "Choose file". No storage permission is needed: the system picker grants access. */
private val PICKER_TYPES = arrayOf("image/jpeg", "image/png", "image/webp", "video/mp4")

@Composable
fun DetectScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val models by vm.models.collectAsStateWithLifecycle()
    Box(modifier.fillMaxSize()) {
        when (val state = models) {
            is ModelState.Loading -> LoadingModels(state.step)
            is ModelState.Missing -> ModelsScreen(vm, scan = state.scan, failure = null)
            is ModelState.Failed -> ModelsScreen(vm, scan = state.scan, failure = state.message)
            is ModelState.Ready -> DetectContent(vm)
        }
    }
}

@Composable
private fun LoadingModels(step: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(Spacing.screen),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.size(Spacing.section))
        Text("Loading models", style = MaterialTheme.typography.titleMedium)
        Text(step, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetectContent(vm: MainViewModel) {
    val state by vm.detect.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val thermal by vm.thermalStatus.collectAsStateWithLifecycle()
    val cooling = ThermalMonitor.isCooling(thermal)
    val panel = state.panel
    val alert = panel.reflexActive || panel.action?.source == ActionSource.REFLEX || panel.action?.name == ActionRules.STOP

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        if (landscape) {
            Row(
                modifier = Modifier.fillMaxSize().padding(Spacing.screen),
                horizontalArrangement = Arrangement.spacedBy(Spacing.section),
            ) {
                PreviewContainer(
                    vm, state, alert,
                    Modifier.fillMaxHeight().aspectRatio(4f / 3f, matchHeightConstraintsFirst = true),
                )
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.item),
                ) {
                    ModeSwitch(state.mode, vm::setMode)
                    if (cooling && state.mode == DetectMode.LIVE) CoolingBanner()
                    Controls(vm, state)
                    ResultPanel(state, settings)
                }
            }
        } else {
            val previewMaxHeight = maxHeight * 0.55f
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
                verticalArrangement = Arrangement.spacedBy(Spacing.item),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ModeSwitch(state.mode, vm::setMode)
                if (cooling && state.mode == DetectMode.LIVE) CoolingBanner()
                PreviewContainer(vm, state, alert, Modifier.heightIn(max = previewMaxHeight).aspectRatio(3f / 4f))
                Controls(vm, state)
                ResultPanel(state, settings)
            }
        }
    }
}

@Composable
private fun CoolingBanner() {
    Banner(
        "Cooling down. The phone is warm, so detection runs every 2 seconds and automatic VLM runs are paused.",
        BannerKind.WARNING,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSwitch(mode: DetectMode, onMode: (DetectMode) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        DetectMode.entries.forEachIndexed { index, item ->
            SegmentedButton(
                selected = mode == item,
                onClick = { onMode(item) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = DetectMode.entries.size),
            ) {
                Text(item.label)
            }
        }
    }
}

/** The 3:4 (portrait) or 4:3 (landscape) frame that holds the camera preview or the opened file, plus the overlay. */
@Composable
private fun PreviewContainer(vm: MainViewModel, state: DetectUiState, alert: Boolean, modifier: Modifier) {
    val colors = XAgentTheme.colors
    Box(
        modifier = modifier.clip(MaterialTheme.shapes.medium).background(colors.previewBackground),
        contentAlignment = Alignment.Center,
    ) {
        when (state.mode) {
            DetectMode.LIVE -> LivePreview(vm, state.live, alert)
            DetectMode.FILE -> FilePreview(state, alert)
        }
    }
}

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** Live mode. The camera permission is asked for here and nowhere else. */
@Composable
private fun LivePreview(vm: MainViewModel, panel: PanelState, alert: Boolean) {
    val context = LocalContext.current
    val colors = XAgentTheme.colors
    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    // The user may change the permission in system settings and come back.
    LifecycleResumeEffect(Unit) {
        granted = hasCameraPermission(context)
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        if (!granted && vm.shouldAskForCamera()) launcher.launch(Manifest.permission.CAMERA)
    }

    if (granted) {
        KeepScreenOn()
        CameraPreview(vm, onError = { cameraError = it }, modifier = Modifier.fillMaxSize())
        OverlayView(panel.detections, panel.frameAspect, alert, Modifier.fillMaxSize())
        cameraError?.let {
            Text(
                it,
                color = colors.previewContent,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(Spacing.section),
            )
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.small, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(AppIcons.Camera, contentDescription = null, tint = colors.topBarAccent, modifier = Modifier.size(40.dp))
            Text(
                "Live mode needs the camera.",
                color = colors.previewContent,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                "File mode works without it.",
                color = colors.previewContent,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            // Maize with blue text: the default (blue) button would disappear on the blue panel.
            Button(
                onClick = { launcher.launch(Manifest.permission.CAMERA) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.actionBadge, contentColor = colors.actionBadgeText),
            ) { Text("Allow camera") }
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            ) {
                Text("Open app settings", color = colors.topBarAccent)
            }
        }
    }
}

/** Keeps the screen on while Live mode is showing, and only then. No wake lock is used. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun FilePreview(state: DetectUiState, alert: Boolean) {
    val colors = XAgentTheme.colors
    val bitmap = state.fileState.bitmap?.takeUnless { it.isRecycled }
    if (bitmap != null) {
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        Image(
            bitmap = image,
            contentDescription = state.fileState.name ?: "Opened file",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        OverlayView(state.file.detections, bitmap.width.toFloat() / bitmap.height, alert, Modifier.fillMaxSize())
    } else if (!state.fileState.loading) {
        Column(
            modifier = Modifier.padding(Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(AppIcons.Folder, contentDescription = null, tint = colors.topBarAccent, modifier = Modifier.size(40.dp))
            Text(
                "Choose a JPG, PNG or WebP image, or an MP4 video.",
                color = colors.previewContent,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
    if (state.fileState.loading) CircularProgressIndicator(color = colors.topBarAccent)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(vm: MainViewModel, state: DetectUiState) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.openFile(uri)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        when (state.mode) {
            DetectMode.LIVE -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small), verticalArrangement = Arrangement.Center) {
                    Button(onClick = vm::runNow) {
                        Icon(AppIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.small))
                        Text("Run now")
                    }
                }
                Text(
                    "The detector runs about once a second. The VLM runs when the detected objects change " +
                        "(at most every 5 seconds) or when you tap Run now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DetectMode.FILE -> {
                val file = state.fileState
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small), verticalArrangement = Arrangement.Center) {
                    Button(onClick = { picker.launch(PICKER_TYPES) }) {
                        Icon(AppIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.small))
                        Text("Choose file")
                    }
                    OutlinedButton(onClick = vm::runFile, enabled = file.bitmap != null && !file.loading) {
                        Icon(AppIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.small))
                        Text("Run again")
                    }
                }
                file.name?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                file.error?.let { Banner(it, BannerKind.ERROR) }
                if (file.isVideo && file.durationMs >= 1000) VideoSlider(file.positionMs, file.durationMs, vm::seekVideo)
            }
        }
    }
}

private fun clock(ms: Long): String = String.format(Locale.US, "%d:%02d", ms / 60000, (ms / 1000) % 60)

/** Steps through a video one second at a time (about one frame per second). */
@Composable
private fun VideoSlider(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    val lastSecond = (durationMs / 1000).toInt().coerceAtLeast(1)
    // One step per second of video. A new state is made when the shown frame changes (after a seek).
    val state = remember(positionMs, lastSecond) {
        // SliderState(start value, steps between the ends, range)
        SliderState((positionMs / 1000).toFloat().coerceIn(0f, lastSecond.toFloat()), (lastSecond - 1).coerceAtLeast(0), 0f..lastSecond.toFloat())
    }
    Column {
        FieldLabel("Video frame at ${clock(state.value.roundToInt() * 1000L)} of ${clock(durationMs)}")
        Slider(
            state = state,
            colors = quietSliderColors(),
            onValueChange = { state.value = it },
            onValueChangeFinished = { onSeek(state.value.roundToInt() * 1000L) },
        )
    }
}

/** YOLO text, the streaming VLM answer and the parsed action. */
@Composable
private fun ResultPanel(state: DetectUiState, settings: AppSettings) {
    val panel = state.panel
    SectionCard {
        if (panel.busy || panel.vlmRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), trackColor = quietTrackColor())
        }

        FieldLabel("Detector (YOLO26n)")
        Text(
            text = when {
                panel.hasResult -> panel.sceneText
                panel.busy -> "Running"
                state.mode == DetectMode.LIVE -> "Waiting for the first camera frame."
                else -> "No file analysed yet."
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        panel.reflexNote?.let { Banner(it, BannerKind.ERROR) }

        FieldLabel(if (panel.vlmRunning) "VLM answer (SmolVLM2-256M), writing" else "VLM answer (SmolVLM2-256M)")
        Text(
            // The model's answer starts with a space (it continues "Assistant:"); it is not shown.
            text = panel.vlmAnswer.trimStart().ifBlank { if (panel.vlmRunning) "Thinking" else "No answer yet." },
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )

        FieldLabel("Action")
        ActionLine(panel.action, state.mode, settings)

        panel.note?.let { Banner(it, if (panel.noteIsError) BannerKind.ERROR else BannerKind.INFO) }

        if (settings.showDebugLine) {
            Text(
                text = debugLine(panel, state.memoryMb),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActionLine(action: ActionOutcome?, mode: DetectMode, settings: AppSettings) {
    if (action == null) {
        Text("No action yet.", style = MaterialTheme.typography.bodyLarge)
        return
    }
    val colors = XAgentTheme.colors
    val alert = action.source == ActionSource.REFLEX || action.name == ActionRules.STOP || action.name == settings.prompt.reflexAction
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
        Surface(
            color = if (alert) colors.alertBadge else colors.actionBadge,
            contentColor = if (alert) colors.alertBadgeText else colors.actionBadgeText,
            shape = MaterialTheme.shapes.small,
        ) {
            Text(
                action.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = Spacing.item, vertical = Spacing.small),
            )
        }
        val source = when (action.source) {
            ActionSource.REFLEX -> "reflex"
            ActionSource.VLM -> "from the VLM answer"
            ActionSource.FALLBACK -> "fallback"
        }
        val delivery = when {
            action.sentToRobot -> "Sent to robot"
            mode == DetectMode.FILE -> "Would run: ${action.name}"
            else -> "Not sent"
        }
        Column {
            Text(delivery, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun debugLine(panel: PanelState, memoryMb: Int?): String {
    val detector = panel.detectorTimes?.let { t ->
        val fps = if (t.detectorMs > 0) String.format(Locale.US, "%.1f", 1000.0 / t.detectorMs) else "-"
        "YOLO $fps FPS (${t.detectorMs} ms = pre ${t.preprocessMs} + model ${t.yoloMs} + decode ${t.decodeMs})"
    } ?: "YOLO -"
    val vlm = if (panel.vlmTotalMs != null) {
        "VLM first token ${panel.vlmFirstTokenMs ?: "-"} ms, total ${panel.vlmTotalMs} ms"
    } else {
        "VLM -"
    }
    val memory = memoryMb?.let { "RAM $it MB" } ?: "RAM -"
    return "$detector\n$vlm\n$memory"
}
