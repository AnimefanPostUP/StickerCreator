package com.subspace.stickercreator.scan

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import kotlinx.serialization.Serializable
import org.opencv.calib3d.Calib3d
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

@Serializable
enum class LensSource(val label: String) {
    HARDWARE("Lens distortion corrected by the camera"),
    CALIBRATED("Lens distortion corrected from device calibration"),
    FOCAL_ONLY("No distortion data – focal length only"),
    ESTIMATED("No lens data – using a typical field of view"),
}

/**
 * Lens model of the back camera, in pixels of the sensor array (sensor orientation).
 * Distortion uses the Camera2 / OpenCV Brown–Conrady model: [k1, k2, k3, p1, p2].
 */
@Serializable
data class LensCalibration(
    val source: LensSource,
    val arrayW: Int,
    val arrayH: Int,
    val fx: Float,
    val fy: Float,
    val cx: Float,
    val cy: Float,
    val k1: Float = 0f,
    val k2: Float = 0f,
    val k3: Float = 0f,
    val p1: Float = 0f,
    val p2: Float = 0f,
) {
    val needsSoftwareUndistort get() = source == LensSource.CALIBRATED &&
        (k1 != 0f || k2 != 0f || k3 != 0f || p1 != 0f || p2 != 0f)

    /**
     * Intrinsics for a captured image of [imgW] x [imgH] (sensor orientation). The captured
     * image is the array, center-cropped to the output aspect ratio and scaled.
     * @return [fx, fy, cx, cy]
     */
    fun intrinsicsFor(imgW: Int, imgH: Int): DoubleArray {
        val aspect = imgW.toDouble() / imgH
        val cropW = min(arrayW.toDouble(), arrayH * aspect)
        val cropH = cropW / aspect
        val offX = (arrayW - cropW) / 2
        val offY = (arrayH - cropH) / 2
        val s = imgW / cropW
        return doubleArrayOf(fx * s, fy * s, (cx - offX) * s, (cy - offY) * s)
    }

    /** Focal length in pixels for an image whose long side is [longSide] px. */
    fun focalPx(imgW: Int, imgH: Int): Double = intrinsicsFor(imgW, imgH)[0]

    /** Undistorts an image in sensor orientation (any type). Returns a new Mat. */
    fun undistort(src: Mat, cache: UndistortCache): Mat {
        val maps = cache.mapsFor(this, src.cols(), src.rows())
        val out = Mat()
        Imgproc.remap(src, out, maps.first, maps.second, Imgproc.INTER_CUBIC)
        return out
    }

    companion object {
        /** Reads the lens model of the camera behind [info]. */
        @OptIn(ExperimentalCamera2Interop::class)
        fun read(info: CameraInfo): LensCalibration {
            val c2 = Camera2CameraInfo.from(info)
            val pre = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)
            val active = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val array = pre ?: active
            val aw = array?.width() ?: 4000
            val ah = array?.height() ?: 3000

            val hwModes = c2.getCameraCharacteristic(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES)
            val hardware = hwModes?.any {
                it == CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY || it == CameraMetadata.DISTORTION_CORRECTION_MODE_FAST
            } == true

            val intr = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)
            val dist = c2.getCameraCharacteristic(CameraCharacteristics.LENS_DISTORTION)
            if (intr != null && intr.size >= 4 && intr[0] > 0f) {
                return LensCalibration(
                    source = when {
                        hardware -> LensSource.HARDWARE
                        dist != null && dist.size >= 5 -> LensSource.CALIBRATED
                        else -> LensSource.FOCAL_ONLY
                    },
                    arrayW = aw, arrayH = ah,
                    fx = intr[0], fy = intr[1], cx = intr[2], cy = intr[3],
                    k1 = if (hardware) 0f else dist?.getOrNull(0) ?: 0f,
                    k2 = if (hardware) 0f else dist?.getOrNull(1) ?: 0f,
                    k3 = if (hardware) 0f else dist?.getOrNull(2) ?: 0f,
                    p1 = if (hardware) 0f else dist?.getOrNull(3) ?: 0f,
                    p2 = if (hardware) 0f else dist?.getOrNull(4) ?: 0f,
                )
            }

            // No calibration: focal length from the lens focal length and physical sensor size.
            val focal = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            val phys = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val pixArr = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            if (focal != null && phys != null && pixArr != null && phys.width > 0f) {
                val fpx = focal / phys.width * pixArr.width
                return LensCalibration(
                    source = if (hardware) LensSource.HARDWARE else LensSource.FOCAL_ONLY,
                    arrayW = aw, arrayH = ah, fx = fpx, fy = fpx, cx = aw / 2f, cy = ah / 2f,
                )
            }
            return estimated(aw, ah, hardware)
        }

        /** Typical phone main camera: ~70 degrees horizontal field of view. */
        fun estimated(aw: Int = 4000, ah: Int = 3000, hardware: Boolean = false): LensCalibration {
            val fpx = (max(aw, ah) / 2.0 / tan(Math.toRadians(35.0))).toFloat()
            return LensCalibration(
                source = if (hardware) LensSource.HARDWARE else LensSource.ESTIMATED,
                arrayW = aw, arrayH = ah, fx = fpx, fy = fpx, cx = aw / 2f, cy = ah / 2f,
            )
        }
    }
}

/** initUndistortRectifyMap is expensive; frames all have the same size, so cache the maps. */
class UndistortCache {
    private var key: Triple<LensCalibration, Int, Int>? = null
    private var maps: Pair<Mat, Mat>? = null

    @Synchronized
    fun release() {
        maps?.let { it.first.release(); it.second.release() }
        maps = null; key = null
    }

    @Synchronized
    fun mapsFor(lens: LensCalibration, w: Int, h: Int): Pair<Mat, Mat> {
        val k = Triple(lens, w, h)
        maps?.let { if (key == k) return it }
        maps?.let { it.first.release(); it.second.release() }
        val (fx, fy, cx, cy) = lens.intrinsicsFor(w, h).toList()
        val camera = Mat(3, 3, CvType.CV_64F).apply { put(0, 0, fx, 0.0, cx, 0.0, fy, cy, 0.0, 0.0, 1.0) }
        // OpenCV order: k1, k2, p1, p2, k3
        val coeffs = Mat(1, 5, CvType.CV_64F).apply {
            put(0, 0, lens.k1.toDouble(), lens.k2.toDouble(), lens.p1.toDouble(), lens.p2.toDouble(), lens.k3.toDouble())
        }
        val m1 = Mat(); val m2 = Mat()
        Calib3d.initUndistortRectifyMap(camera, coeffs, Mat(), camera, Size(w.toDouble(), h.toDouble()), CvType.CV_32FC1, m1, m2)
        camera.release(); coeffs.release()
        key = k
        return Pair(m1, m2).also { maps = it }
    }
}
