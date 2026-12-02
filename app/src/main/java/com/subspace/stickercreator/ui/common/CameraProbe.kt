package com.subspace.stickercreator.ui.common

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Debug test: can this app see / open cameras the system does not list (e.g. a hidden
 * ultra-wide)? Tries to read the characteristics of each id and to open it briefly.
 */
object CameraProbe {
    private const val TAG = "CameraProbe"

    suspend fun run(ctx: Context, ids: List<String> = listOf("0", "2", "3", "4")): String {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val sb = StringBuilder()
        sb.appendLine("Listed ids: ${runCatching { cm.cameraIdList.joinToString() }.getOrElse { "error: ${it.message}" }}")
        for (id in ids) {
            val chars = runCatching { cm.getCameraCharacteristics(id) }
            val info = chars.fold(
                {
                    val f = it.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
                    val px = it.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                    val phys = it.physicalCameraIds
                    "info ok (f=${f}mm, ${px?.width}x${px?.height}${if (!phys.isNullOrEmpty()) ", physical=$phys" else ""})"
                },
                { "info denied: ${it.javaClass.simpleName}: ${it.message}" },
            )
            val open = tryOpen(cm, id)
            sb.appendLine("Camera $id: $info; open: $open")
        }
        return sb.toString().trim().also { Log.i(TAG, "\n$it") }
    }

    @SuppressLint("MissingPermission") // only called from screens behind the camera permission gate
    private suspend fun tryOpen(cm: CameraManager, id: String): String {
        val handler = Handler(Looper.getMainLooper())
        return withTimeoutOrNull(4000) {
            suspendCancellableCoroutine { cont ->
                try {
                    cm.openCamera(id, object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            camera.close()
                            if (cont.isActive) cont.resume("OPENED")
                        }

                        override fun onDisconnected(camera: CameraDevice) {
                            camera.close()
                            if (cont.isActive) cont.resume("disconnected")
                        }

                        override fun onError(camera: CameraDevice, error: Int) {
                            camera.close()
                            if (cont.isActive) cont.resume("error $error")
                        }
                    }, handler)
                } catch (e: Throwable) {
                    if (cont.isActive) cont.resume("denied: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        } ?: "timeout"
    }
}
