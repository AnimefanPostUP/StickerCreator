package com.subspace.stickercreator.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import com.subspace.stickercreator.image.LinearColor
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Loads camera JPEGs (sensor orientation, as the camera delivered them; EXIF is ignored, the
 * rotation comes from CameraX) as upright, lens-corrected 8UC3 Mats — either whole, or only a
 * rectangle of the upright image. For a rectangle only the needed part of the JPEG is decoded
 * and undistorted, which is what makes box-limited bursts fast.
 */
class BoxFrameLoader(
    private val lens: LensCalibration,
    private val rotationDegrees: Int,
    val sensorW: Int,
    val sensorH: Int,
) : AutoCloseable {
    private val rot = ((rotationDegrees % 360) + 360) % 360
    private val cache = UndistortCache()

    val uprightW get() = if (rot == 90 || rot == 270) sensorH else sensorW
    val uprightH get() = if (rot == 90 || rot == 270) sensorW else sensorH

    /** Focal length in px of the full image (rotation does not change it). */
    val focalPx: Double get() = lens.focalPx(sensorW, sensorH)

    fun loadFull(file: File): Mat = loadRegion(file, Rect(0, 0, uprightW, uprightH))

    /** The upright rectangle [r] (clamped to the image) of [file]. */
    fun loadRegion(file: File, r: Rect): Mat {
        val up = clamp(r, uprightW, uprightH)
        val s = uprightToSensor(up)
        var rgb = if (lens.needsSoftwareUndistort) undistortedRegion(file, s) else decode(file, s)
        val code = when (rot) {
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> -1
        }
        if (code >= 0) {
            val o = Mat()
            Core.rotate(rgb, o, code)
            rgb.release(); rgb = o
        }
        return rgb
    }

    /** Undistorted pixels of sensor rect [s]: decode just the distorted source area they come from. */
    private fun undistortedRegion(file: File, s: Rect): Mat {
        val (m1, m2) = cache.mapsFor(lens, sensorW, sensorH)
        val sx = m1.submat(s); val sy = m2.submat(s)
        val bx = Core.minMaxLoc(sx); val by = Core.minMaxLoc(sy)
        val x0 = max(0, floor(bx.minVal).toInt() - 2); val x1 = min(sensorW, ceil(bx.maxVal).toInt() + 3)
        val y0 = max(0, floor(by.minVal).toInt() - 2); val y1 = min(sensorH, ceil(by.maxVal).toInt() + 3)
        val src = Rect(x0, y0, max(1, x1 - x0), max(1, y1 - y0))
        val part = decode(file, src)
        val mx = Mat(); val my = Mat()
        Core.subtract(sx, Scalar(src.x.toDouble()), mx)
        Core.subtract(sy, Scalar(src.y.toDouble()), my)
        val out = Mat()
        Imgproc.remap(part, out, mx, my, Imgproc.INTER_CUBIC)
        listOf(part, mx, my, sx, sy).forEach { it.release() }
        return out
    }

    private fun decode(file: File, s: Rect): Mat {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = if (s.x == 0 && s.y == 0 && s.width == sensorW && s.height == sensorH) {
            BitmapFactory.decodeFile(file.path, opts)
        } else {
            val dec = BitmapRegionDecoder.newInstance(file.path)
            try {
                dec.decodeRegion(android.graphics.Rect(s.x, s.y, s.x + s.width, s.y + s.height), opts)
            } finally {
                dec.recycle()
            }
        } ?: error("Could not decode ${file.name}")
        return LinearColor.bitmapToRgb8(bmp).also { bmp.recycle() }
    }

    /** Upright rect -> the same pixels in sensor orientation. */
    private fun uprightToSensor(u: Rect): Rect {
        val x0 = u.x; val y0 = u.y; val x1 = u.x + u.width; val y1 = u.y + u.height
        return when (rot) {
            90 -> Rect(y0, sensorH - x1, y1 - y0, x1 - x0)
            180 -> Rect(sensorW - x1, sensorH - y1, x1 - x0, y1 - y0)
            270 -> Rect(sensorW - y1, x0, y1 - y0, x1 - x0)
            else -> Rect(x0, y0, x1 - x0, y1 - y0)
        }
    }

    override fun close() = cache.release()

    companion object {
        /** Sensor-oriented size of a JPEG without decoding it. */
        fun jpegSize(file: File): Pair<Int, Int> {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            return o.outWidth to o.outHeight
        }

        fun clamp(r: Rect, w: Int, h: Int): Rect {
            val x0 = r.x.coerceIn(0, w - 1); val y0 = r.y.coerceIn(0, h - 1)
            val x1 = (r.x + r.width).coerceIn(x0 + 1, w); val y1 = (r.y + r.height).coerceIn(y0 + 1, h)
            return Rect(x0, y0, x1 - x0, y1 - y0)
        }
    }
}
