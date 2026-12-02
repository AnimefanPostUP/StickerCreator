package com.subspace.stickercreator.image

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/**
 * "Development" detail controls, as in photo editors. Works in Lab (float), so lightness detail
 * and color noise are handled separately, without banding:
 *  1. color denoise: blur of the a/b (color) channels only — removes colored speckles / blotches
 *  2. luminance denoise: edge-preserving (bilateral) filter on lightness
 *  3. clarity: large-radius local contrast; texture: medium-radius detail (both +/-)
 *  4. sharpening: unsharp mask on lightness, optionally only on edges ("masking"), so flat paper
 *     and color areas stay clean.
 */
object DetailEnhance {

    data class Params(
        val sharpenAmount: Float,   // 0..2
        val sharpenSigma: Double,   // px
        val sharpenMasking: Float,  // 0..1
        val clarity: Float,         // -1..1
        val claritySigma: Double,   // px
        val texture: Float,         // -1..1
        val textureSigma: Double,   // px
        val lumaNoise: Float,       // 0..1
        val colorNoise: Float,      // 0..1
        val colorSigma: Double,     // px
    ) {
        val isIdentity get() = sharpenAmount <= 0f && clarity == 0f && texture == 0f && lumaNoise <= 0f && colorNoise <= 0f
    }

    /** @param rgb8 8UC3 (not modified) @return new 8UC3 */
    fun apply(rgb8: Mat, p: Params): Mat {
        val f = Mat()
        rgb8.convertTo(f, CvType.CV_32FC3, 1.0 / 255)
        val lab = Mat()
        Imgproc.cvtColor(f, lab, Imgproc.COLOR_RGB2Lab) // float: L 0..100, a/b about -128..127
        f.release()
        val ch = ArrayList<Mat>(3)
        Core.split(lab, ch)
        lab.release()
        var l = ch[0]

        // 1. color noise
        if (p.colorNoise > 0f && p.colorSigma >= 0.3) {
            for (i in 1..2) Imgproc.GaussianBlur(ch[i], ch[i], Size(0.0, 0.0), p.colorSigma)
        }

        // 2. luminance noise (bilateral: smooths flat areas, keeps edges; noise is pixel scale)
        if (p.lumaNoise > 0f) {
            val d = if (p.lumaNoise < 0.4f) 5 else if (p.lumaNoise < 0.75f) 7 else 9
            val out = Mat()
            Imgproc.bilateralFilter(l, out, d, 2.0 + 14.0 * p.lumaNoise, d / 2.0)
            l.release(); l = out
        }

        // 3. clarity / texture: L += k * (L - blur(L)), softly limited against halos
        if (p.clarity != 0f) addBand(l, p.claritySigma, p.clarity * 0.9, limit = 25.0)
        if (p.texture != 0f) addBand(l, p.textureSigma, p.texture * 1.2, limit = 15.0)

        // 4. sharpening
        if (p.sharpenAmount > 0f && p.sharpenSigma >= 0.2) {
            val blur = Mat()
            Imgproc.GaussianBlur(l, blur, Size(0.0, 0.0), p.sharpenSigma)
            val detail = Mat()
            Core.subtract(l, blur, detail)
            if (p.sharpenMasking > 0f) {
                // edge weight = g^2 / (g^2 + t^2), g = gradient magnitude of the smoothed lightness
                val gx = Mat(); val gy = Mat()
                Imgproc.Sobel(blur, gx, CvType.CV_32F, 1, 0)
                Imgproc.Sobel(blur, gy, CvType.CV_32F, 0, 1)
                val g2 = Mat()
                Core.multiply(gx, gx, gx); Core.multiply(gy, gy, gy)
                Core.add(gx, gy, g2)
                val t = 40.0 * p.sharpenMasking
                val den = Mat()
                Core.add(g2, Scalar(t * t), den)
                val w = Mat()
                Core.divide(g2, den, w)
                Core.multiply(detail, w, detail)
                listOf(gx, gy, g2, den, w).forEach { it.release() }
            }
            Core.scaleAdd(detail, p.sharpenAmount.toDouble(), l, l)
            blur.release(); detail.release()
        }

        ch[0] = l
        Core.min(l, Scalar(100.0), l)
        Core.max(l, Scalar(0.0), l)
        val merged = Mat()
        Core.merge(ch, merged)
        ch.forEach { it.release() }
        val rgb = Mat()
        Imgproc.cvtColor(merged, rgb, Imgproc.COLOR_Lab2RGB)
        merged.release()
        val out = Mat()
        rgb.convertTo(out, CvType.CV_8UC3, 255.0) // saturating
        rgb.release()
        return out
    }

    /** In place: l += k * soft(l - blur(l)), with soft(x) = x / (1 + |x| / limit). */
    private fun addBand(l: Mat, sigma: Double, k: Double, limit: Double) {
        val blur = Mat()
        Imgproc.GaussianBlur(l, blur, Size(0.0, 0.0), max(0.5, sigma))
        val d = Mat()
        Core.subtract(l, blur, d)
        val a = Mat()
        Core.absdiff(d, Scalar(0.0), a)
        Core.multiply(a, Scalar(1.0 / limit), a)
        Core.add(a, Scalar(1.0), a)
        Core.divide(d, a, d)
        Core.scaleAdd(d, k, l, l)
        listOf(blur, d, a).forEach { it.release() }
    }
}
