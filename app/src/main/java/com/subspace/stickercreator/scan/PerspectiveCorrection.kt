package com.subspace.stickercreator.scan

import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Viewing-angle correction from the IMU: if the paper lies flat on a table, gravity tells us
 * how the camera is tilted relative to the paper. Rotating a virtual camera to look straight
 * down gives the homography H = K * R * K^-1, which turns the trapezoid into a top-down view.
 */
object PerspectiveCorrection {

    class Result(val image: Mat, val tiltDeg: Float)

    /**
     * @param img upright (portrait) image
     * @param gravity TYPE_GRAVITY vector in device coordinates (phone held in portrait)
     * @param focalPx focal length in pixels of [img]
     * @param principal optical center in [img] coordinates (default: the image center; differs
     *   when [img] is a crop of the camera image)
     * @return corrected image, or null if no correction was needed/possible
     */
    fun rectify(img: Mat, gravity: FloatArray?, focalPx: Double, maxTiltDeg: Double = 55.0, principal: Point? = null): Result? {
        val g = gravity ?: return null
        val n = sqrt((g[0] * g[0] + g[1] * g[1] + g[2] * g[2]).toDouble())
        if (n < 1.0) return null
        // "Down" in OpenCV camera coordinates (x right, y down, z forward) for the back camera in
        // portrait: device x = image right, device y = image up, device -z = optical axis.
        // TYPE_GRAVITY reports the reaction (up), so down = -g.
        val dx = -g[0] / n
        val dy = g[1] / n
        val dz = g[2] / n
        val tilt = Math.toDegrees(acos(dz.coerceIn(-1.0, 1.0)))
        if (dz <= 0.0 || tilt < 1.5 || tilt > maxTiltDeg) return null

        // Minimal rotation taking `down` onto the optical axis (0,0,1): axis = down x z.
        val ax = dy
        val ay = -dx
        val axisLen = sqrt(ax * ax + ay * ay)
        val angle = acos(dz.coerceIn(-1.0, 1.0))
        val rvec = Mat(3, 1, CvType.CV_64F).apply { put(0, 0, ax / axisLen * angle, ay / axisLen * angle, 0.0) }
        val rot = Mat()
        Calib3d.Rodrigues(rvec, rot)
        val r = DoubleArray(9); rot.get(0, 0, r)
        rvec.release(); rot.release()

        val w = img.cols().toDouble()
        val h = img.rows().toDouble()
        val cx = principal?.x ?: (w / 2); val cy = principal?.y ?: (h / 2); val f = focalPx
        val k = doubleArrayOf(f, 0.0, cx, 0.0, f, cy, 0.0, 0.0, 1.0)
        val kInv = doubleArrayOf(1 / f, 0.0, -cx / f, 0.0, 1 / f, -cy / f, 0.0, 0.0, 1.0)
        var hm = mul(k, mul(r, kInv))

        // Fit the warped corners into an output of about the same size.
        val corners = MatOfPoint2f(Point(0.0, 0.0), Point(w, 0.0), Point(w, h), Point(0.0, h))
        val warped = MatOfPoint2f()
        val hMat = Mat(3, 3, CvType.CV_64F).apply { put(0, 0, *hm) }
        Core.perspectiveTransform(corners, warped, hMat)
        val pts = warped.toArray()
        corners.release(); warped.release()
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        val bw = maxX - minX; val bh = maxY - minY
        val s = min(1.5, max(w, h) / max(bw, bh))
        val fit = doubleArrayOf(s, 0.0, -minX * s, 0.0, s, -minY * s, 0.0, 0.0, 1.0)
        hm = mul(fit, hm)
        hMat.put(0, 0, *hm)

        val outSize = Size(bw * s, bh * s)
        val out = Mat()
        Imgproc.warpPerspective(img, out, hMat, outSize, Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE, Scalar(0.0))
        hMat.release()
        return Result(out, tilt.toFloat())
    }

    private fun mul(a: DoubleArray, b: DoubleArray): DoubleArray {
        val o = DoubleArray(9)
        for (i in 0..2) for (j in 0..2) {
            var sum = 0.0
            for (k in 0..2) sum += a[i * 3 + k] * b[k * 3 + j]
            o[i * 3 + j] = sum
        }
        return o
    }
}
