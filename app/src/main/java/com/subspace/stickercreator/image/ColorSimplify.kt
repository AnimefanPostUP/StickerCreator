package com.subspace.stickercreator.image

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.TermCriteria
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import kotlin.math.max
import kotlin.math.min

/**
 * "Color smoothing": edge-preserving smoothing plus optional quantization to a few flat colors
 * (a cleaner, more printed / vector-like look for hand-colored drawings).
 */
object ColorSimplify {

    /**
     * @param rgb8 8UC3 input (not modified)
     * @param sigmaPx spatial smoothing radius in pixels (0 = no smoothing)
     * @param strength 0..1, how strongly colors may differ and still be blended
     * @param levels number of colors, 0 = no quantization
     * @return new 8UC3 Mat
     */
    fun apply(rgb8: Mat, sigmaPx: Float, strength: Float, levels: Int): Mat {
        var cur = rgb8.clone()
        if (sigmaPx >= 0.5f) {
            val out = Mat()
            // Domain-transform recursive filter: O(pixels), independent of the radius.
            Photo.edgePreservingFilter(cur, out, Photo.RECURS_FILTER, min(sigmaPx, 200f), 0.12f + 0.38f * strength)
            cur.release()
            cur = out
        }
        if (levels >= 2) {
            val q = quantize(cur, levels, cleanRadius = if (sigmaPx >= 0.5f) 2 else 1)
            cur.release()
            cur = q
        }
        return cur
    }

    /** k-means in Lab on a subsample, every pixel mapped to its nearest center, speckles cleaned. */
    private fun quantize(rgb8: Mat, k: Int, cleanRadius: Int): Mat {
        val w = rgb8.cols(); val h = rgb8.rows(); val n = w * h
        val lab = Mat()
        Imgproc.cvtColor(rgb8, lab, Imgproc.COLOR_RGB2Lab)
        val px = ByteArray(n * 3)
        lab.get(0, 0, px)
        lab.release()

        // Subsample (~40k pixels) for clustering.
        val step = max(1, n / 40_000)
        val m = (n + step - 1) / step
        val samples = Mat(m, 3, CvType.CV_32F)
        val sf = FloatArray(m * 3)
        var j = 0
        var i = 0
        while (i < n && j < m) {
            sf[j * 3] = (px[i * 3].toInt() and 0xFF).toFloat()
            sf[j * 3 + 1] = (px[i * 3 + 1].toInt() and 0xFF).toFloat()
            sf[j * 3 + 2] = (px[i * 3 + 2].toInt() and 0xFF).toFloat()
            j++; i += step
        }
        samples.put(0, 0, sf)
        val kk = min(k, j)
        val labels = Mat(); val centersM = Mat()
        Core.setRNGSeed(0x5717) // same palette for preview and export of the same image
        Core.kmeans(
            samples.rowRange(0, j), kk, labels,
            TermCriteria(TermCriteria.EPS + TermCriteria.MAX_ITER, 20, 0.5), 3, Core.KMEANS_PP_CENTERS, centersM,
        )
        samples.release(); labels.release()
        val c = FloatArray(kk * 3)
        centersM.get(0, 0, c)
        centersM.release()

        // Order centers by lightness so a median over the label map behaves sensibly.
        val order = (0 until kk).sortedBy { c[it * 3] }
        val cl = FloatArray(kk) { c[order[it] * 3] }
        val ca = FloatArray(kk) { c[order[it] * 3 + 1] }
        val cb = FloatArray(kk) { c[order[it] * 3 + 2] }

        // Nearest center per pixel.
        val lb = ByteArray(n)
        for (p in 0 until n) {
            val l = (px[p * 3].toInt() and 0xFF).toFloat()
            val a = (px[p * 3 + 1].toInt() and 0xFF).toFloat()
            val b = (px[p * 3 + 2].toInt() and 0xFF).toFloat()
            var best = 0; var bd = Float.MAX_VALUE
            for (q in 0 until kk) {
                val dl = l - cl[q]; val da = a - ca[q]; val db = b - cb[q]
                val d = dl * dl + da * da + db * db
                if (d < bd) { bd = d; best = q }
            }
            lb[p] = best.toByte()
        }
        val labelMat = Mat(h, w, CvType.CV_8UC1)
        labelMat.put(0, 0, lb)
        // Remove isolated pixels / thin noise between flat regions.
        Imgproc.medianBlur(labelMat, labelMat, 2 * cleanRadius + 1)
        labelMat.get(0, 0, lb)
        labelMat.release()

        // Palette back to RGB.
        val palLab = Mat(1, kk, CvType.CV_8UC3)
        val pb = ByteArray(kk * 3)
        for (q in 0 until kk) {
            pb[q * 3] = cl[q].toInt().coerceIn(0, 255).toByte()
            pb[q * 3 + 1] = ca[q].toInt().coerceIn(0, 255).toByte()
            pb[q * 3 + 2] = cb[q].toInt().coerceIn(0, 255).toByte()
        }
        palLab.put(0, 0, pb)
        val palRgb = Mat()
        Imgproc.cvtColor(palLab, palRgb, Imgproc.COLOR_Lab2RGB)
        palRgb.get(0, 0, pb)
        palLab.release(); palRgb.release()

        for (p in 0 until n) {
            val q = lb[p].toInt() and 0xFF
            px[p * 3] = pb[q * 3]; px[p * 3 + 1] = pb[q * 3 + 1]; px[p * 3 + 2] = pb[q * 3 + 2]
        }
        return Mat(h, w, CvType.CV_8UC3).apply { put(0, 0, px) }
    }
}
