package me.chinmaysingh.pewceps.feature.photos.camera

import android.content.Context
import android.view.View
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Observer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.suspendCancellableCoroutine

/** What the live preview reports back to the screen. */
internal class CameraCallbacks(
    val onImageCapture: (ImageCapture?) -> Unit,
    val onStreaming: () -> Unit,
    val onError: () -> Unit,
    val onNoCamera: () -> Unit,
)

/**
 * The back camera in a [PreviewView], bound to the current lifecycle. Binding restarts when [attempt] changes
 * ("Try again") and everything is unbound when this leaves composition. The preview and the still capture share
 * one view port, so the saved photo has exactly the crop that is on screen.
 *
 * Uses the TextureView ("compatible") mode on purpose: the ghost overlay is blended over the camera image, which a
 * SurfaceView cannot do.
 */
@Composable
internal fun CameraPreview(attempt: Int, callbacks: CameraCallbacks, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentCallbacks by rememberUpdatedState(callbacks)
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)

    LaunchedEffect(previewView, lifecycleOwner, attempt) {
        var provider: ProcessCameraProvider? = null
        var preview: Preview? = null
        var capture: ImageCapture? = null
        val streamObserver = Observer<PreviewView.StreamState> { if (it == PreviewView.StreamState.STREAMING) currentCallbacks.onStreaming() }
        try {
            provider = ProcessCameraProvider.awaitInstance(context)
            if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                currentCallbacks.onNoCamera()
                return@LaunchedEffect
            }
            val viewPort = previewView.awaitViewPort()
            val ratio = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .build()
            val rotation = previewView.display?.rotation ?: android.view.Surface.ROTATION_0
            preview = Preview.Builder().setResolutionSelector(ratio).setTargetRotation(rotation).build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            capture = ImageCapture.Builder().setResolutionSelector(ratio).setTargetRotation(rotation).build()
            val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(capture).setViewPort(viewPort).build()
            val camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, group)
            val stateObserver = Observer<androidx.camera.core.CameraState> { if (it.error != null) currentCallbacks.onError() }
            camera.cameraInfo.cameraState.observeForever(stateObserver)
            previewView.previewStreamState.observeForever(streamObserver)
            currentCallbacks.onImageCapture(capture)
            try {
                awaitCancellation()
            } finally {
                camera.cameraInfo.cameraState.removeObserver(stateObserver)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            currentCallbacks.onError()
        } finally {
            previewView.previewStreamState.removeObserver(streamObserver)
            currentCallbacks.onImageCapture(null)
            val useCases = listOfNotNull(preview, capture)
            if (useCases.isNotEmpty()) provider?.unbind(*useCases.toTypedArray())
        }
    }
}

/** Waits until the view is laid out, then returns its view port. */
private suspend fun PreviewView.awaitViewPort(): ViewPort {
    viewPort?.let { return it }
    return suspendCancellableCoroutine { continuation ->
        val listener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View?, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                val port = viewPort ?: return
                removeOnLayoutChangeListener(this)
                if (continuation.isActive) continuation.resume(port) {}
            }
        }
        addOnLayoutChangeListener(listener)
        continuation.invokeOnCancellation { removeOnLayoutChangeListener(listener) }
    }
}

internal fun Context.hasAnyCamera(): Boolean =
    packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)
