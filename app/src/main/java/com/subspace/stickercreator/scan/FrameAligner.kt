package com.subspace.stickercreator.scan

import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Registers frames onto the (rectified) global reference.
 *
 * 1. Global: ORB features + ratio test + RANSAC homography (the drawing is planar, so one
 *    homography explains camera position, angle and zoom). This also undoes each frame's
 *    perspective, since the reference is already rectified.
 * 2. Local: the image is split into tiles; tiles with enough detail (ink, texture) are refined
 *    with phase correlation. The per-tile shifts are interpolated into a smooth displacement
 *    field that corrects paper warp and residual lens distortion.
 */
class FrameAligner(reference: Mat, focus: Mat? = null) : AutoCloseable {
    private val refW = reference.cols()
    private val refH = reference.rows()
    private val alignScale = min(1.0, ALIGN_MAX / max(refW, refH).toDouble())
    private val refSmallGray = smallGray(reference, alignScale)
    private val orb = ORB.create(4000)
    private val matcher = BFMatcher.create(Core.NORM_HAMMING, false)
    private val refKp = MatOfKeyPoint()
    private val refDesc = Mat()

    /**
     * The user's selection (if any), slightly grown: features and tile refinement concentrate on
     * the drawing, so things around it (pens, table edge, other sketches) don't steer alignment.
     */
    private val focusSmall: Mat? = focus?.let { f ->
        val s = Mat()
        Imgproc.resize(f, s, refSmallGray.size(), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.threshold(s, s, 20.0, 255.0, Imgproc.THRESH_BINARY)
        val grow = (max(s.cols(), s.rows()) * 0.04).toInt() * 2 + 1
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(grow.toDouble(), grow.toDouble()))
        Imgproc.dilate(s, s, k)
        k.release()
        if (Core.countNonZero(s) > s.total() * 0.05) s else { s.release(); null }
    }

    init {
        orb.detectAndCompute(refSmallGray, focusSmall ?: Mat(), refKp, refDesc)
    }

    val referenceFeatures: Int get() = refKp.rows()

    class Result(
        val warped: Mat,   // 8UC3 in reference geometry
        val valid: Mat,    // 8UC1, 255 where the frame covers the reference
        val inliers: Int,
        val tilesRefined: Int,
        val tilesTotal: Int,
    )

    sealed class Failure(val reason: String) {
        object NoFeatures : Failure("No detail found to match")
        class FewMatches(n: Int) : Failure("Only $n matches – move closer to the reference view")
        object Implausible : Failure("Alignment looked wrong – frame skipped")
    }

    fun align(frame: Mat): Pair<Result?, Failure?> {
        val fScale = min(1.0, ALIGN_MAX / max(frame.cols(), frame.rows()).toDouble())
        val fGray = smallGray(frame, fScale)
        val kp = MatOfKeyPoint()
        val desc = Mat()
        orb.detectAndCompute(fGray, Mat(), kp, desc)
        fGray.release()
        if (desc.empty() || refDesc.empty()) return null to Failure.NoFeatures

        val knn = ArrayList<MatOfDMatch>()
        matcher.knnMatch(desc, refDesc, knn, 2)
        val fk = kp.toArray()
        val rk = refKp.toArray()
        val src = ArrayList<Point>()
        val dst = ArrayList<Point>()
        for (m in knn) {
            val a = m.toArray()
            if (a.size >= 2 && a[0].distance < RATIO * a[1].distance) {
                src += fk[a[0].queryIdx].pt
                dst += rk[a[0].trainIdx].pt
            }
            m.release()
        }
        kp.release(); desc.release()
        if (src.size < MIN_MATCHES) return null to Failure.FewMatches(src.size)

        val inlierMask = Mat()
        val srcM = MatOfPoint2f(*src.toTypedArray())
        val dstM = MatOfPoint2f(*dst.toTypedArray())
        val hSmall = Calib3d.findHomography(srcM, dstM, Calib3d.RANSAC, 3.0, inlierMask)
        srcM.release(); dstM.release()
        if (hSmall.empty()) return null to Failure.Implausible
        val inliers = Core.countNonZero(inlierMask)
        inlierMask.release()
        if (inliers < MIN_INLIERS || inliers < src.size * 0.2) return null to Failure.FewMatches(inliers)

        // Lift to full resolution: H = diag(1/refScale) * Hs * diag(frameScale)
        val hs = DoubleArray(9)
        hSmall.get(0, 0, hs)
        hSmall.release()
        val a = doubleArrayOf(1 / alignScale, 1 / alignScale, 1.0)
        val b = doubleArrayOf(fScale, fScale, 1.0)
        val hFull = DoubleArray(9) { i -> a[i / 3] * hs[i] * b[i % 3] }
        if (!plausible(hFull)) return null to Failure.Implausible

        val hMat = Mat(3, 3, CvType.CV_64F).apply { put(0, 0, *hFull) }
        val refSize = Size(refW.toDouble(), refH.toDouble())
        val warped = Mat()
        Imgproc.warpPerspective(frame, warped, hMat, refSize, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(0.0, 0.0, 0.0))
        val ones = Mat(frame.rows(), frame.cols(), CvType.CV_8UC1, Scalar(255.0))
        val valid = Mat()
        Imgproc.warpPerspective(ones, valid, hMat, refSize, Imgproc.INTER_NEAREST, Core.BORDER_CONSTANT, Scalar(0.0))
        ones.release(); hMat.release()
        // Stay away from the frame edges (interpolation fringes, vignetting).
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        Imgproc.erode(valid, valid, k)
        k.release()

        val (refined, tiles) = refineTiles(warped, valid)
        return Result(refined.first, refined.second, inliers, tiles, GRID * GRID) to null
    }

    /** @return ((warped, valid), refined tile count). May return the inputs unchanged. */
    private fun refineTiles(warped: Mat, valid: Mat): Pair<Pair<Mat, Mat>, Int> {
        val sw = refSmallGray.cols()
        val sh = refSmallGray.rows()
        val wg = smallGray(warped, alignScale, Size(sw.toDouble(), sh.toDouble()))
        val vs = Mat()
        Imgproc.resize(valid, vs, Size(sw.toDouble(), sh.toDouble()), 0.0, 0.0, Imgproc.INTER_NEAREST)

        val tw = sw / GRID
        val th = sh / GRID
        val window = Mat()
        Imgproc.createHanningWindow(window, Size(tw.toDouble(), th.toDouble()), CvType.CV_32F)
        val dx = FloatArray(GRID * GRID)
        val dy = FloatArray(GRID * GRID)
        var ok = 0
        val mean = MatOfDouble(); val std = MatOfDouble()
        val r32 = Mat(); val w32 = Mat()
        for (r in 0 until GRID) for (c in 0 until GRID) {
            val rect = Rect(c * tw, r * th, tw, th)
            val refT = refSmallGray.submat(rect)
            val warT = wg.submat(rect)
            val valT = vs.submat(rect)
            try {
                if (Core.countNonZero(valT) < tw * th * 0.98) continue
                val f = focusSmall
                if (f != null) {
                    val ft = f.submat(rect)
                    val covered = Core.countNonZero(ft)
                    ft.release()
                    if (covered < tw * th * 0.02) continue
                }
                // "Split by detail": only tiles with real structure give reliable shifts.
                Core.meanStdDev(refT, mean, std)
                if (std.toArray()[0] < MIN_TILE_STD) continue
                refT.convertTo(r32, CvType.CV_32F)
                warT.convertTo(w32, CvType.CV_32F)
                val resp = DoubleArray(1)
                val shift = Imgproc.phaseCorrelate(r32, w32, window, resp)
                if (resp[0] > 0.08 && hypot(shift.x, shift.y) < 0.08 * min(tw, th)) {
                    dx[r * GRID + c] = shift.x.toFloat()
                    dy[r * GRID + c] = shift.y.toFloat()
                    ok++
                }
            } finally {
                refT.release(); warT.release(); valT.release()
            }
        }
        window.release(); mean.release(); std.release(); r32.release(); w32.release()

        if (ok < 3) {
            wg.release(); vs.release()
            return (warped to valid) to 0
        }

        // phaseCorrelate's sign convention is easy to get backwards; try both and keep whichever
        // actually reduces the error against the reference.
        val baseErr = alignmentError(wg, vs, null, null)
        var best = 0.0 to baseErr
        for (sign in doubleArrayOf(1.0, -1.0)) {
            val (mx, my) = displacementMaps(dx, dy, sign, sw, sh, 1.0)
            val err = alignmentError(wg, vs, mx, my)
            mx.release(); my.release()
            if (err < best.second) best = sign to err
        }
        wg.release(); vs.release()
        if (best.first == 0.0) return (warped to valid) to 0

        val (mx, my) = displacementMaps(dx, dy, best.first, refW, refH, 1.0 / alignScale)
        val outW = Mat(); val outV = Mat()
        Imgproc.remap(warped, outW, mx, my, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(0.0, 0.0, 0.0))
        Imgproc.remap(valid, outV, mx, my, Imgproc.INTER_NEAREST, Core.BORDER_CONSTANT, Scalar(0.0))
        mx.release(); my.release(); warped.release(); valid.release()
        return (outW to outV) to ok
    }

    /** Builds remap maps x + d(x), y + d(y) from the tile grid, smoothly interpolated. */
    private fun displacementMaps(dx: FloatArray, dy: FloatArray, sign: Double, w: Int, h: Int, scale: Double): Pair<Mat, Mat> {
        val gx = Mat(GRID, GRID, CvType.CV_32F).apply { put(0, 0, FloatArray(dx.size) { (dx[it] * sign * scale).toFloat() }) }
        val gy = Mat(GRID, GRID, CvType.CV_32F).apply { put(0, 0, FloatArray(dy.size) { (dy[it] * sign * scale).toFloat() }) }
        val fx = Mat(); val fy = Mat()
        Imgproc.resize(gx, fx, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
        Imgproc.resize(gy, fy, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
        gx.release(); gy.release()
        val ax = FloatArray(w * h); val ay = FloatArray(w * h)
        fx.get(0, 0, ax); fy.get(0, 0, ay)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                ax[row + x] += x.toFloat()
                ay[row + x] += y.toFloat()
            }
        }
        fx.put(0, 0, ax); fy.put(0, 0, ay)
        return fx to fy
    }

    private fun alignmentError(warpedGray: Mat, valid: Mat, mx: Mat?, my: Mat?): Double {
        val img = Mat(); val v = Mat()
        if (mx != null && my != null) {
            Imgproc.remap(warpedGray, img, mx, my, Imgproc.INTER_LINEAR)
            Imgproc.remap(valid, v, mx, my, Imgproc.INTER_NEAREST)
        } else {
            warpedGray.copyTo(img); valid.copyTo(v)
        }
        val diff = Mat()
        Core.absdiff(img, refSmallGray, diff)
        val err = Core.mean(diff, v).`val`[0]
        img.release(); v.release(); diff.release()
        return err
    }

    private fun plausible(h: DoubleArray): Boolean {
        if (abs(h[8]) < 1e-9) return false
        val det = (h[0] * h[4] - h[1] * h[3]) / (h[8] * h[8])
        // Area scale frame -> reference. Close-ups (detail shots) map to a much smaller area:
        // up to ~5x closer is accepted.
        return det in 0.04..6.0
    }

    override fun close() {
        refSmallGray.release(); refKp.release(); refDesc.release(); focusSmall?.release()
    }

    companion object {
        private const val ALIGN_MAX = 1100.0
        private const val RATIO = 0.8f
        private const val MIN_MATCHES = 30
        private const val MIN_INLIERS = 25
        private const val GRID = 6
        private const val MIN_TILE_STD = 10.0

        private fun smallGray(rgb: Mat, scale: Double, size: Size? = null): Mat {
            val s = Mat()
            Imgproc.resize(rgb, s, size ?: Size(rgb.cols() * scale, rgb.rows() * scale), 0.0, 0.0, Imgproc.INTER_AREA)
            val g = Mat()
            Imgproc.cvtColor(s, g, Imgproc.COLOR_RGB2GRAY)
            s.release()
            return g
        }
    }
}
