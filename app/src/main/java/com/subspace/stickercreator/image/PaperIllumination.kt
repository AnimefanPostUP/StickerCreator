package com.subspace.stickercreator.image

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Estimates the per-pixel light falling on the page by assuming the paper around (and between)
 * the drawing is white.
 *
 * 1. At low resolution, find "paper" pixels: bright relative to their neighbourhood and unsaturated.
 * 2. Interpolate the paper color into inked areas with multi-scale normalized convolution
 *    (blur(I*M)/blur(M)), coarse to fine, so large colored fills get a sensible estimate.
 * 3. Upsample to full resolution.
 *
 * Dividing an image by this map ("flat-fielding") removes vignetting, shadows, light gradients
 * and the color cast of the light (paper becomes neutral white). This is also what makes frames
 * taken under different lights comparable for stacking.
 */
object PaperIllumination {
    private const val WORK_SIZE = 256

    /**
     * @param lin linear 32FC3
     * @param exclude optional 8UC1 mask (same size, 255 = known drawing, never paper), e.g. the
     *   user's selection: makes the estimate robust for colorful or pale drawings.
     * @return illumination 32FC3, same size.
     */
    fun estimate(lin: Mat, exclude: Mat? = null): Mat {
        val w = lin.cols()
        val h = lin.rows()
        val scale = WORK_SIZE.toDouble() / max(w, h)
        val sw = max(8, (w * scale).roundToInt())
        val sh = max(8, (h * scale).roundToInt())
        val small = Mat()
        Imgproc.resize(lin, small, Size(sw.toDouble(), sh.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        val n = sw * sh
        val px = FloatArray(n * 3)
        small.get(0, 0, px)
        small.release()

        // Brightness (linear max channel) and saturation (in gamma space, perceptual).
        val v = FloatArray(n)
        val sat = FloatArray(n)
        val inv = 1.0 / LinearColor.GAMMA
        for (i in 0 until n) {
            val r = px[i * 3]; val g = px[i * 3 + 1]; val b = px[i * 3 + 2]
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            v[i] = mx
            val gmx = mx.toDouble().pow(inv); val gmn = mn.toDouble().pow(inv)
            sat[i] = if (gmx > 1e-4) ((gmx - gmn) / gmx).toFloat() else 0f
        }

        // Local maximum brightness: dark strokes vanish, the paper level remains.
        val vMat = Mat(sh, sw, CvType.CV_32FC1).apply { put(0, 0, v) }
        val k = max(3, (max(sw, sh) / 6) or 1)
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(k.toDouble(), k.toDouble()))
        val lmaxMat = Mat()
        Imgproc.dilate(vMat, lmaxMat, kernel)
        Imgproc.GaussianBlur(lmaxMat, lmaxMat, Size(0.0, 0.0), k / 2.0)
        val lmax = FloatArray(n)
        lmaxMat.get(0, 0, lmax)
        vMat.release(); lmaxMat.release(); kernel.release()

        val excluded = FloatArray(n)
        if (exclude != null) {
            val ex = Mat()
            Imgproc.resize(exclude, ex, Size(sw.toDouble(), sh.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            ex.convertTo(ex, CvType.CV_32FC1)
            ex.get(0, 0, excluded)
            ex.release()
        }
        val isPaper = BooleanArray(n) { i ->
            excluded[i] < 8f && v[i] > 0.02f && v[i] > 0.55f * lmax[i] && sat[i] < 0.28f
        }

        // Glare rejection: a grey-level opening over paper pixels only removes bright blobs smaller
        // than the kernel (reflections). Paper pixels clearly above the opened level are glare and
        // must not inflate the light estimate (that would darken the paper around them).
        val ko = max(3, (max(sw, sh) / 14) or 1)
        val kOpen = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(ko.toDouble(), ko.toDouble()))
        val vp = Mat(sh, sw, CvType.CV_32FC1).apply { put(0, 0, FloatArray(n) { if (isPaper[it]) v[it] else 10f }) }
        Imgproc.erode(vp, vp, kOpen)
        Imgproc.dilate(vp, vp, kOpen)
        val opened = FloatArray(n)
        vp.get(0, 0, opened)
        vp.release(); kOpen.release()

        val m = FloatArray(n) { i -> if (isPaper[i] && v[i] <= 1.06f * opened[i]) 1f else 0f }
        val paperCount = m.sum()

        // Global fallback: mean paper color, or the bright end of the image if no paper was found.
        val fallback = FloatArray(3)
        if (paperCount > n * 0.01f) {
            for (i in 0 until n) if (m[i] > 0f) for (c in 0..2) fallback[c] += px[i * 3 + c]
            for (c in 0..2) fallback[c] /= paperCount
        } else {
            val sorted = v.sortedArray()
            val p95 = sorted[(n * 0.95f).toInt().coerceIn(0, n - 1)]
            for (c in 0..2) fallback[c] = max(p95, 0.05f)
        }

        val est = FloatArray(n * 3) { fallback[it % 3] }
        if (paperCount > 0f) {
            val num = Mat(sh, sw, CvType.CV_32FC3).apply {
                put(0, 0, FloatArray(n * 3) { px[it] * m[it / 3] })
            }
            val den = Mat(sh, sw, CvType.CV_32FC1).apply { put(0, 0, m) }
            val nb = Mat(); val db = Mat()
            val numA = FloatArray(n * 3); val denA = FloatArray(n)
            val longSide = max(sw, sh).toDouble()
            for (sigma in doubleArrayOf(longSide / 4, longSide / 10, longSide / 28)) {
                Imgproc.GaussianBlur(num, nb, Size(0.0, 0.0), sigma)
                Imgproc.GaussianBlur(den, db, Size(0.0, 0.0), sigma)
                nb.get(0, 0, numA); db.get(0, 0, denA)
                for (i in 0 until n) {
                    val d = denA[i]
                    if (d < 1e-4f) continue
                    val conf = (d / 0.3f).coerceIn(0f, 1f)
                    for (c in 0..2) {
                        val e = numA[i * 3 + c] / d
                        est[i * 3 + c] = est[i * 3 + c] * (1 - conf) + e * conf
                    }
                }
            }
            num.release(); den.release(); nb.release(); db.release()
        }

        val estSmall = Mat(sh, sw, CvType.CV_32FC3).apply { put(0, 0, est) }
        val full = Mat()
        Imgproc.resize(estSmall, full, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
        estSmall.release()
        return full
    }

    /**
     * lin / mix(1, illum, strength): strength 0 = untouched, 1 = paper becomes exactly white.
     * @return new linear 32FC3 Mat.
     */
    fun flatten(lin: Mat, illum: Mat, strength: Float): Mat {
        val denom = Mat()
        Core.max(illum, Scalar(0.03, 0.03, 0.03), denom)
        if (strength < 0.999f) {
            val s = strength.toDouble()
            Core.multiply(denom, Scalar(s, s, s), denom)
            val off = 1.0 - s
            Core.add(denom, Scalar(off, off, off), denom)
        }
        val out = Mat()
        Core.divide(lin, denom, out)
        denom.release()
        return out
    }
}
