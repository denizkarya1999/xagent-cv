package com.deniz.xagentcv.ui.detect

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.deniz.xagentcv.MainViewModel
import com.deniz.xagentcv.ml.FrameConverter
import com.deniz.xagentcv.quietly
import java.util.concurrent.Executors

private const val TAG = "XAgentCamera"

/**
 * CameraX preview plus frame analysis for Live mode.
 *
 * - Preview and analysis both use 4:3; analysis asks for the size closest to 640 x 480, in RGBA,
 *   and keeps only the latest frame.
 * - Frames are throttled by the ViewModel (about one per second, one every two seconds while the
 *   phone cools down); all others are closed at once.
 * - Every [androidx.camera.core.ImageProxy] is closed on every path (`finally`).
 * - The camera is bound to the screen's lifecycle, so it stops in the background, and it is
 *   unbound when this composable leaves the screen (File mode, another tab) and bound again on return.
 *
 * @param onError called with a message when the camera cannot be started.
 */
@Composable
fun CameraPreview(vm: MainViewModel, onError: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            // TextureView mode, so the preview can be clipped to rounded corners and drawn under the overlay.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor { Thread(it, "xagent-camera-analysis") }
        val converter = FrameConverter()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        var provider: ProcessCameraProvider? = null
        var preview: Preview? = null
        var analysis: ImageAnalysis? = null
        var disposed = false

        // A 180 degree turn does not recreate the screen, so the target rotation is updated here.
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                preview?.targetRotation = rotation
                analysis?.targetRotation = rotation
            }
        }
        displayManager.registerDisplayListener(displayListener, null)

        providerFuture.addListener({
            if (disposed) return@addListener
            try {
                val cameraProvider = providerFuture.get()
                provider = cameraProvider
                val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                val fourByThree = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .build()
                val nearVga = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build()

                val newPreview = Preview.Builder().setResolutionSelector(fourByThree).setTargetRotation(rotation).build()
                newPreview.surfaceProvider = previewView.surfaceProvider

                val newAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(nearVga)
                    .setTargetRotation(rotation)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                newAnalysis.setAnalyzer(analysisExecutor) { image ->
                    try {
                        val now = SystemClock.elapsedRealtime()
                        if (vm.wantsLiveFrame(now)) {
                            vm.onLiveFrame(converter.toUprightBitmap(image), now)
                        }
                    } catch (t: Throwable) {
                        Log.e(TAG, "Frame could not be read", t)
                    } finally {
                        image.close()
                    }
                }

                val selector = when {
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> throw IllegalStateException("this device has no camera")
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, newPreview, newAnalysis)
                preview = newPreview
                analysis = newAnalysis
                Log.i(TAG, "Camera bound. Analysis ${newAnalysis.resolutionInfo?.resolution}, preview ${newPreview.resolutionInfo?.resolution}")
            } catch (t: Throwable) {
                Log.e(TAG, "Camera could not be started", t)
                onError("The camera could not be started: ${t.message ?: t.javaClass.simpleName}")
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            displayManager.unregisterDisplayListener(displayListener)
            analysis?.clearAnalyzer()
            quietly("Unbinding the camera") { provider?.unbindAll() }
            // Release the reused frame bitmap on the analysis thread, after any frame in progress.
            analysisExecutor.execute { converter.release() }
            analysisExecutor.shutdown()
            Log.i(TAG, "Camera unbound")
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}
