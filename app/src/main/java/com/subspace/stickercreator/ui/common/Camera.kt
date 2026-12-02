package com.subspace.stickercreator.ui.common

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.subspace.stickercreator.scan.LensCalibration
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A bound back camera: the capture use case plus the lens model read from Camera2. */
class CameraRig(val imageCapture: ImageCapture, val lens: LensCalibration, val executor: Executor)

@Composable
fun CameraPermissionGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    if (granted) {
        content()
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("The camera permission is needed to photograph drawings.")
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            }
        }
    }
}

/** Camera preview that binds the back camera and reports the [CameraRig] once ready. */
@Composable
fun CameraView(modifier: Modifier = Modifier, highQuality: Boolean, onReady: (CameraRig) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    }
    LaunchedEffect(previewView) {
        onReady(bindBackCamera(ctx, owner, previewView, highQuality))
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}

@OptIn(ExperimentalCamera2Interop::class)
private suspend fun bindBackCamera(ctx: Context, owner: LifecycleOwner, previewView: PreviewView, highQuality: Boolean): CameraRig {
    val provider = suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            runCatching { future.get() }.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
        }, ContextCompat.getMainExecutor(ctx))
    }
    val selector = CameraSelector.DEFAULT_BACK_CAMERA
    val info = provider.availableCameraInfos.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_BACK }
    val lens = info?.let { LensCalibration.read(it) } ?: LensCalibration.estimated()

    val builder = ImageCapture.Builder()
        .setCaptureMode(if (highQuality) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
    // Prefer the camera's own lens distortion correction when it has one.
    val hwModes = info?.let {
        Camera2CameraInfo.from(it).getCameraCharacteristic(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)
    }
    val hwMode = when {
        hwModes == null -> null
        CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY in hwModes -> CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY
        CameraMetadata.DISTORTION_CORRECTION_MODE_FAST in hwModes -> CameraMetadata.DISTORTION_CORRECTION_MODE_FAST
        else -> null
    }
    if (hwMode != null) {
        Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.DISTORTION_CORRECTION_MODE, hwMode)
    }
    val capture = builder.build()
    val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
    provider.unbindAll()
    provider.bindToLifecycle(owner, selector, preview, capture)
    return CameraRig(capture, lens, ContextCompat.getMainExecutor(ctx))
}

/** Captures into memory. @return sensor-oriented bitmap and the clockwise rotation to make it upright. */
suspend fun CameraRig.captureBitmap(): Pair<Bitmap, Int> = suspendCancellableCoroutine { cont ->
    imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            try {
                val bmp = image.toBitmap()
                cont.resume(bmp to image.imageInfo.rotationDegrees)
            } catch (e: Throwable) {
                cont.resumeWithException(e)
            } finally {
                image.close()
            }
        }

        override fun onError(exception: ImageCaptureException) = cont.resumeWithException(exception)
    })
}

/** Captures to a JPEG file (EXIF orientation is written by CameraX). */
suspend fun CameraRig.captureFile(file: File): File = suspendCancellableCoroutine { cont ->
    val opts = ImageCapture.OutputFileOptions.Builder(file).build()
    imageCapture.takePicture(opts, executor, object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(output: ImageCapture.OutputFileResults) = cont.resume(file)
        override fun onError(exception: ImageCaptureException) = cont.resumeWithException(exception)
    })
}
