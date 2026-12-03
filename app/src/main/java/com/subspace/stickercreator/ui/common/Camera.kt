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
import android.graphics.ImageFormat
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.scan.LensSource
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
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
class CameraRig(
    val imageCapture: ImageCapture,
    val lens: LensCalibration,
    val executor: Executor,
    val camera: Camera? = null,
    /** All back lenses that can be selected (only shown when there is more than one). */
    val lenses: List<CameraLens> = emptyList(),
    /** The lens in use ([CameraLens.key]). */
    val lensKey: String? = null,
)

/**
 * One selectable back lens.
 * @param cameraId the Camera2 camera that is bound
 * @param zoom null: the camera is used as is; else this zoom ratio on [cameraId] (a lens that is
 *   only reachable through the logical multi-camera, e.g. the ultra-wide at 0.6x)
 */
data class CameraLens(val key: String, val equivMm: Int, val cameraId: String, val zoom: Float?) {
    val label get() = "$equivMm mm"
}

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

/**
 * Camera preview that binds the back camera and reports the [CameraRig] once ready (again after
 * every lens switch). With several back lenses, lens pills (e.g. "14 mm | 24 mm") are shown
 * above the shutter; the choice is remembered for all camera screens.
 */
@Composable
fun CameraView(
    modifier: Modifier = Modifier,
    highQuality: Boolean,
    lensSwitchEnabled: Boolean = true,
    onReady: (CameraRig) -> Unit,
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val prefs = remember { ctx.getSharedPreferences("camera", Context.MODE_PRIVATE) }
    var lensKey by remember { mutableStateOf(prefs.getString(KEY_LENS, null)) }
    var rig by remember { mutableStateOf<CameraRig?>(null) }
    val previewView = remember {
        PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    }
    LaunchedEffect(previewView, lensKey) {
        val r = bindBackCamera(ctx, owner, previewView, highQuality, lensKey)
        rig = r
        onReady(r)
    }
    Box(modifier) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        val lenses = rig?.lenses.orEmpty()
        if (lensSwitchEnabled && lenses.size > 1) {
            Row(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 150.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (l in lenses) {
                    val selected = l.key == rig?.lensKey
                    Text(
                        l.label,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .background(if (selected) Color(0xFFFFD54F) else Color.Transparent, RoundedCornerShape(50))
                            .clickable(enabled = !selected) {
                                lensKey = l.key
                                prefs.edit().putString(KEY_LENS, l.key).apply()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

private const val KEY_LENS = "lens"

/** 35 mm equivalent focal length of a camera (from focal length and sensor size), or null. */
private fun equivMm(c: CameraCharacteristics): Float? {
    val f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return null
    val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
    val diag = hypot(size.width, size.height)
    return if (diag > 0f) f * 43.27f / diag else null
}

/**
 * Back lenses: every back camera the system lists, plus lenses inside a logical multi-camera
 * (reached by zooming that camera, as most phones only allow that). Same focal length = one entry.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun listLenses(provider: ProcessCameraProvider): List<CameraLens> {
    val out = ArrayList<CameraLens>()
    for (info in provider.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }) {
        val c2 = runCatching { Camera2CameraInfo.from(info) }.getOrNull() ?: continue
        val id = c2.cameraId
        val map = runCatching { c2.cameraCharacteristicsMap }.getOrDefault(emptyMap())
        val own = map[id]?.let(::equivMm) ?: continue
        out += CameraLens(id, own.roundToInt(), id, null)
        val range = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        for ((pid, pc) in map) {
            if (pid == id) continue
            val eq = equivMm(pc) ?: continue
            val ratio = eq / own
            if (abs(ratio - 1f) < 0.08f || range == null) continue
            if (ratio < range.lower - 0.02f || ratio > range.upper) continue
            out += CameraLens("$id:$pid", eq.roundToInt(), id, max(ratio, range.lower))
        }
    }
    // one entry per focal length; prefer a directly bound camera over a zoomed one
    val unique = ArrayList<CameraLens>()
    for (l in out.sortedWith(compareBy<CameraLens> { it.zoom != null })) {
        if (unique.none { abs(it.equivMm - l.equivMm) <= 2 }) unique += l
    }
    return unique.sortedBy { it.equivMm }
}

@OptIn(ExperimentalCamera2Interop::class)
private suspend fun bindBackCamera(
    ctx: Context,
    owner: LifecycleOwner,
    previewView: PreviewView,
    highQuality: Boolean,
    lensKey: String?,
): CameraRig {
    val provider = suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            runCatching { future.get() }.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
        }, ContextCompat.getMainExecutor(ctx))
    }
    val lenses = runCatching { listLenses(provider) }.getOrDefault(emptyList())
    val defaultInfo = provider.availableCameraInfos.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_BACK }
    val defaultId = defaultInfo?.let { runCatching { Camera2CameraInfo.from(it).cameraId }.getOrNull() }
    val chosen = lenses.firstOrNull { it.key == lensKey }
        ?: lenses.firstOrNull { it.cameraId == defaultId && it.zoom == null }
    val info = chosen?.let { c ->
        provider.availableCameraInfos.firstOrNull { runCatching { Camera2CameraInfo.from(it).cameraId }.getOrNull() == c.cameraId }
    } ?: defaultInfo
    val selector = if (chosen != null && info != null) {
        CameraSelector.Builder()
            .requireLensFacing(CameraSelector.LENS_FACING_BACK)
            .addCameraFilter { infos -> infos.filter { runCatching { Camera2CameraInfo.from(it).cameraId }.getOrNull() == chosen.cameraId } }
            .build()
    } else {
        CameraSelector.DEFAULT_BACK_CAMERA
    }
    var lens = info?.let { LensCalibration.read(it) } ?: LensCalibration.estimated()
    val zoom = chosen?.zoom
    if (zoom != null) {
        // Zoomed onto another lens of a multi-camera: the camera crops / switches and corrects
        // that lens itself; only the field of view changes for us.
        lens = lens.copy(
            source = if (lens.source == LensSource.ESTIMATED) LensSource.ESTIMATED else LensSource.HARDWARE,
            fx = lens.fx * zoom, fy = lens.fy * zoom,
            cx = lens.arrayW / 2f, cy = lens.arrayH / 2f,
            k1 = 0f, k2 = 0f, k3 = 0f, p1 = 0f, p2 = 0f,
        )
    }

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
    val camera = provider.bindToLifecycle(owner, selector, preview, capture)
    if (zoom != null) runCatching { camera.cameraControl.setZoomRatio(zoom) }
    return CameraRig(capture, lens, ContextCompat.getMainExecutor(ctx), camera, lenses, chosen?.key)
}

/** Upright size (w, h) of the photos this rig takes, or null before the camera is ready. */
fun CameraRig.uprightResolution(): Pair<Int, Int>? = imageCapture.resolutionInfo?.let { info ->
    val s = info.resolution
    if (info.rotationDegrees % 180 == 90) s.height to s.width else s.width to s.height
}

/** "4000 × 3000" */
fun px(w: Int, h: Int) = "$w × $h"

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

/**
 * Captures and writes the camera's own JPEG bytes to [file] (no decode / re-encode: faster, and
 * no second compression). The file is in sensor orientation; EXIF orientation must be ignored.
 * @return the clockwise rotation that makes the image upright
 */
suspend fun CameraRig.captureJpeg(file: File): Int {
    val (bytes, rot) = suspendCancellableCoroutine<Pair<ByteArray, Int>> { cont ->
        imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val bytes = if (image.format == ImageFormat.JPEG) {
                        val buf = image.planes[0].buffer.duplicate()
                        ByteArray(buf.remaining()).also { buf.get(it) }
                    } else {
                        val bmp = image.toBitmap()
                        ByteArrayOutputStream().use { o ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 95, o); bmp.recycle(); o.toByteArray()
                        }
                    }
                    cont.resume(bytes to image.imageInfo.rotationDegrees)
                } catch (e: Throwable) {
                    cont.resumeWithException(e)
                } finally {
                    image.close()
                }
            }

            override fun onError(exception: ImageCaptureException) = cont.resumeWithException(exception)
        })
    }
    withContext(Dispatchers.IO) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(file)
    }
    return rot
}

/**
 * Focuses and meters on the upright normalized point ([nx], [ny]) and then locks focus,
 * exposure and white balance, so all frames of a burst match (and no refocusing slows it down).
 * Best effort: devices without a lock just keep auto mode.
 */
@OptIn(ExperimentalCamera2Interop::class)
suspend fun CameraRig.lock3A(nx: Float, ny: Float, rotationDegrees: Int) {
    val cam = camera ?: return
    // ImageCapture's surface is sensor oriented: undo the upright rotation.
    val (sx, sy) = when (((rotationDegrees % 360) + 360) % 360) {
        90 -> ny to 1f - nx
        180 -> 1f - nx to 1f - ny
        270 -> 1f - ny to nx
        else -> nx to ny
    }
    runCatching {
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, imageCapture).createPoint(sx, sy)
        val action = FocusMeteringAction.Builder(
            point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB,
        ).disableAutoCancel().build()
        withTimeoutOrNull(2000) { cam.cameraControl.startFocusAndMetering(action).await(executor) }
    }
    runCatching {
        Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(
            CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
                .build(),
        )
    }
}

/** Undoes [lock3A]. */
@OptIn(ExperimentalCamera2Interop::class)
fun CameraRig.unlock3A() {
    val cam = camera ?: return
    runCatching { Camera2CameraControl.from(cam.cameraControl).clearCaptureRequestOptions() }
    runCatching { cam.cameraControl.cancelFocusAndMetering() }
}

private suspend fun <T> ListenableFuture<T>.await(executor: Executor): T = suspendCancellableCoroutine { cont ->
    addListener({
        runCatching { get() }.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
    }, executor)
    cont.invokeOnCancellation { cancel(false) }
}

/** Captures to a JPEG file (EXIF orientation is written by CameraX). */
suspend fun CameraRig.captureFile(file: File): File = suspendCancellableCoroutine { cont ->
    val opts = ImageCapture.OutputFileOptions.Builder(file).build()
    imageCapture.takePicture(opts, executor, object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(output: ImageCapture.OutputFileResults) = cont.resume(file)
        override fun onError(exception: ImageCaptureException) = cont.resumeWithException(exception)
    })
}
