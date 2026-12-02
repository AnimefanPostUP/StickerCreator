package com.subspace.stickercreator.scan

import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import org.opencv.video.DISOpticalFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Registers frames onto the (rectified) global reference.
 *
 * 1. Global: ORB features + ratio test + RANSAC homography (the drawing is planar, so one
 *    homography explains camera position, angle and zoom). This also undoes each frame's
 *    perspective, since the reference is already rectified.
 * 2. Local: dense optical flow (DIS) on lighting-normalized images measures what the
 *    homography leaves (paper warp, residual lens distortion); smoothed, clamped, and used only
 *    if it lowers the alignment error.
 * 3. One bicubic resampling of the original frame through the combined mapping.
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
        /** Dense local refinement was applied (it improved the alignment). */
        val refined: Boolean,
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

        return warpRefined(frame, hFull, inliers) to null
    }

    /**
     * Dense refinement + one single resampling.
     *
     * The homography explains the camera; what is left (paper not perfectly flat, residual lens
     * distortion, rolling shutter) is a smooth, small displacement. It is measured with dense
     * optical flow (DIS) between lighting-normalized images, smoothed and clamped, and then the
     * frame is sampled *once* from the original with bicubic interpolation through the combined
     * mapping H^-1(p + flow(p)). Chained bilinear warps softened every frame, and averaging
     * frames that are off by a pixel or two blurred the stack; this keeps it sharp.
     */
    private fun warpRefined(frame: Mat, hFull: DoubleArray, inliers: Int): Result {
        val hMat = Mat(3, 3, CvType.CV_64F).apply { put(0, 0, *hFull) }
        val hInv = hMat.inv()

        // Frame warped straight to the small alignment size (only for measuring the flow).
        val sw = refSmallGray.cols()
        val sh = refSmallGray.rows()
        val small = Size(sw.toDouble(), sh.toDouble())
        val toSmall = Mat(3, 3, CvType.CV_64F).apply { put(0, 0, alignScale, 0.0, 0.0, 0.0, alignScale, 0.0, 0.0, 0.0, 1.0) }
        val hSmall = Mat()
        Core.gemm(toSmall, hMat, 1.0, Mat(), 0.0, hSmall)
        toSmall.release()
        val fGray = Mat()
        Imgproc.cvtColor(frame, fGray, Imgproc.COLOR_RGB2GRAY)
        val wgSmall = Mat()
        Imgproc.warpPerspective(fGray, wgSmall, hSmall, small, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(0.0))
        val ones = Mat(frame.rows(), frame.cols(), CvType.CV_8UC1, Scalar(255.0))
        val vSmall = Mat()
        Imgproc.warpPerspective(ones, vSmall, hSmall, small, Imgproc.INTER_NEAREST, Core.BORDER_CONSTANT, Scalar(0.0))
        fGray.release(); hSmall.release()

        val flowSmall = denseFlow(wgSmall, vSmall)
        wgSmall.release(); vSmall.release()
        val refined = flowSmall != null

        // Full-resolution mapping: p -> H^-1 (p + flow(p)).
        // (native Mats only: at burst resolution these maps are ~80 MB each)
        val q = Mat()
        if (flowSmall != null) {
            val up = Mat()
            Imgproc.resize(flowSmall, up, Size(refW.toDouble(), refH.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            flowSmall.release()
            val s = 1.0 / alignScale
            Core.scaleAdd(up, s, grid(), q)
            up.release()
        } else {
            grid().copyTo(q)
        }
        val map = Mat()
        Core.perspectiveTransform(q, map, hInv)
        q.release(); hInv.release(); hMat.release()

        val warped = Mat()
        Imgproc.remap(frame, warped, map, Mat(), Imgproc.INTER_CUBIC, Core.BORDER_CONSTANT, Scalar(0.0, 0.0, 0.0))
        val valid = Mat()
        Imgproc.remap(ones, valid, map, Mat(), Imgproc.INTER_NEAREST, Core.BORDER_CONSTANT, Scalar(0.0))
        ones.release(); map.release()
        // Stay away from the frame edges (interpolation fringes, vignetting).
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        Imgproc.erode(valid, valid, k)
        k.release()
        return Result(warped, valid, inliers, refined)
    }

    private var gridMat: Mat? = null

    /** CV_32FC2 pixel coordinates (x, y) of the reference, built once (row by row). */
    private fun grid(): Mat = gridMat ?: Mat(refH, refW, CvType.CV_32FC2).also { g ->
        val row = FloatArray(refW * 2)
        for (x in 0 until refW) row[x * 2] = x.toFloat()
        for (y in 0 until refH) {
            for (x in 0 until refW) row[x * 2 + 1] = y.toFloat()
            g.put(y, 0, row)
        }
        gridMat = g
    }

    /**
     * Residual displacement at the small alignment scale (CV_32FC2) such that
     * reference(p) ~ warped(p + flow(p)), or null if it does not improve the alignment.
     */
    private fun denseFlow(warpedSmall: Mat, validSmall: Mat): Mat? {
        val a = normalized(refSmallGray)
        val b = normalized(warpedSmall)
        val flow = Mat()
        val ok = runCatching { DISOpticalFlow.create(DISOpticalFlow.PRESET_MEDIUM).calc(a, b, flow) }.isSuccess
        if (!ok || flow.empty()) { a.release(); b.release(); flow.release(); return null }

        // Smooth with confidence = coverage (flow outside the frame is meaningless), then clamp.
        val wv = Mat()
        validSmall.convertTo(wv, CvType.CV_32F, 1.0 / 255.0)
        val sigma = max(refSmallGray.cols() / 140.0, 2.0)
        val wb = Mat()
        Imgproc.GaussianBlur(wv, wb, Size(0.0, 0.0), sigma)
        Core.max(wb, Scalar(1e-3), wb)
        val lim = MAX_FLOW_PX * alignScale
        val ch = ArrayList<Mat>(2)
        Core.split(flow, ch)
        for (c in ch) {
            Core.multiply(c, wv, c)
            Imgproc.GaussianBlur(c, c, Size(0.0, 0.0), sigma)
            Core.divide(c, wb, c)
            Core.min(c, Scalar(lim), c)
            Core.max(c, Scalar(-lim), c)
        }
        Core.merge(ch, flow)
        ch.forEach { it.release() }
        wv.release(); wb.release()

        // Keep it only if it actually helps (never trust flow blindly, e.g. around glare).
        val before = flowError(a, b, validSmall, null)
        val after = flowError(a, b, validSmall, flow)
        a.release(); b.release()
        if (after >= before * 0.98) { flow.release(); return null }
        return flow
    }

    private fun flowError(a: Mat, b: Mat, valid: Mat, flow: Mat?): Double {
        val img = Mat()
        if (flow != null) {
            val w = a.cols(); val h = a.rows()
            val f = FloatArray(w * h * 2)
            flow.get(0, 0, f)
            for (y in 0 until h) for (x in 0 until w) {
                val i = (y * w + x) * 2
                f[i] += x.toFloat(); f[i + 1] += y.toFloat()
            }
            val map = Mat(h, w, CvType.CV_32FC2).apply { put(0, 0, f) }
            Imgproc.remap(b, img, map, Mat(), Imgproc.INTER_LINEAR)
            map.release()
        } else {
            b.copyTo(img)
        }
        val diff = Mat()
        Core.absdiff(img, a, diff)
        val err = Core.mean(diff, valid).`val`[0]
        img.release(); diff.release()
        return err
    }

    /** Local contrast normalization: makes the flow independent of lighting and exposure. */
    private fun normalized(g: Mat): Mat {
        val f = Mat()
        g.convertTo(f, CvType.CV_32F)
        val sigma = max(g.cols() / 80.0, 4.0)
        val mean = Mat()
        Imgproc.GaussianBlur(f, mean, Size(0.0, 0.0), sigma)
        Core.subtract(f, mean, f)
        val sq = Mat()
        Core.multiply(f, f, sq)
        Imgproc.GaussianBlur(sq, sq, Size(0.0, 0.0), sigma)
        Core.sqrt(sq, sq)
        Core.add(sq, Scalar(4.0), sq)
        Core.divide(f, sq, f)
        val out = Mat()
        f.convertTo(out, CvType.CV_8U, 40.0, 128.0)
        listOf(f, mean, sq).forEach { it.release() }
        return out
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
        gridMat?.release(); gridMat = null
    }

    companion object {
        private const val ALIGN_MAX = 1100.0
        private const val RATIO = 0.8f
        private const val MIN_MATCHES = 30
        private const val MIN_INLIERS = 25
        /** Largest residual correction after the homography, full-resolution px. */
        private const val MAX_FLOW_PX = 12.0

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
