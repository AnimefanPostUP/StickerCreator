package com.subspace.stickercreator.image

import android.graphics.Bitmap
import com.subspace.stickercreator.data.EdgeColor
import com.subspace.stickercreator.data.EdgeMode
import com.subspace.stickercreator.data.EdgeRemove
import com.subspace.stickercreator.data.EdgeStyle
import com.subspace.stickercreator.data.EditSettings
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min

/**
 * Edge fix: recolors and / or softens the pixels along the cut edge, e.g. turns the white paper
 * fringe between a black outline and the transparent outside black, so it does not clash with
 * the border. Outer silhouette and the edges of holes inside are handled separately
 * ([EditSettings.edgeOuter] / [EditSettings.edgeInnerStyle]).
 */
object EdgeFix {

    /**
     * @param img 8UC3 RGB colors (not changed)
     * @param mask 8UC1 anti-aliased selection
     * @param bias local strength painting (32F, -1..1, 0 = as set), or null
     * @param short the whole image's shorter side (the widths are fractions of it; differs
     *   from [img]'s when that is a crop)
     * @return a new 8UC3 image
     */
    fun apply(img: Mat, mask: Mat, s: EditSettings, bias: Mat?, short: Int = min(img.cols(), img.rows())): Mat {
        val z = zones(mask)
        // processed row by row (no image-sized Java arrays: export runs at full resolution)
        val out = img.clone()
        val hasHoles = Core.countNonZero(z.holes) > 0
        for ((zone, style) in listOf(z.outside to s.edgeOuter, z.holes to s.edgeInnerStyle)) {
            if (zone === z.holes && !hasHoles) continue
            when (style.effectiveMode) {
                EdgeMode.ADD -> side(out, zone, style, short, z.visible, bias)
                EdgeMode.REMOVE -> Unit // mask only
                EdgeMode.FILTER -> {
                    val a = fringe(img, mask, zone, style, short, bias)
                    if (style.filterPaint) paintFringe(out, a, style) else unmixFringe(out, a)
                    a.release()
                }
            }
        }
        z.release()
        return out
    }

    /** Whether the edge fix makes pixels transparent (outer or inner side in remove mode). */
    fun removes(s: EditSettings) = s.edgeFix && (s.edgeOuter.changesMask || s.edgeInnerStyle.changesMask)

    /**
     * Remove mode: [mask] with the chosen pixels (light / dark / all, judged on [img]) along
     * the edge faded out. @return a new 8UC1 mask
     */
    fun removeMask(img: Mat, mask: Mat, s: EditSettings, bias: Mat?, short: Int = min(img.cols(), img.rows())): Mat {
        val z = zones(mask)
        val out = mask.clone()
        val hasHoles = Core.countNonZero(z.holes) > 0
        for ((zone, style) in listOf(z.outside to s.edgeOuter, z.holes to s.edgeInnerStyle)) {
            if (zone === z.holes && !hasHoles) continue
            if (!style.changesMask) continue
            if (style.effectiveMode == EdgeMode.REMOVE) trim(out, img, zone, style, short, bias)
            else {
                val a = fringe(img, mask, zone, style, short, bias)
                fadeMask(out, a)
                a.release()
            }
        }
        z.release()
        return out
    }

    /**
     * Filter edge: how much of each pixel is white fringe (8UC1, 255 = all), 0 elsewhere.
     * Fringe = light pixels within the band along [zero] (the transparent area of this side)
     * that connect to it through light pixels only: the search stops at the first dark pixel,
     * so lines are never eaten into. Partly light pixels (anti-aliased line edge) get a partial
     * amount, so the line ends crisp.
     */
    private fun fringe(img: Mat, mask: Mat, zero: Mat, style: EdgeStyle, short: Int, bias: Mat?): Mat {
        val w = img.cols()
        val h = img.rows()
        val widthPx = 0.5f + style.width * short * 0.006f
        val hi = 0.9f - 0.35f * style.tolerance // this light and brighter = fully fringe
        val lo = hi - 0.35f                      // darker than this = line (stops the search)
        val gray = Mat()
        Imgproc.cvtColor(img, gray, Imgproc.COLOR_RGB2GRAY)
        val d8 = dist8(zero)
        val maxD = ((widthPx * 2 + 1) * 8).coerceAtMost(254f)

        // candidates: visible, light enough, inside the (locally painted) band
        val cand = Mat.zeros(h, w, CvType.CV_8UC1)
        val amount = Mat.zeros(h, w, CvType.CV_8UC1)
        val g = ByteArray(w); val d = ByteArray(w); val m = ByteArray(w)
        val c = ByteArray(w); val am = ByteArray(w)
        val local = if (bias != null) FloatArray(w) else null
        for (y in 0 until h) {
            d8.get(y, 0, d)
            mask.get(y, 0, m)
            var any = false
            for (x in 0 until w) if (m[x].toInt() != 0 && (d[x].toInt() and 0xFF) <= maxD) { any = true; break }
            if (!any) continue
            gray.get(y, 0, g)
            if (local != null) bias!!.get(y, 0, local)
            java.util.Arrays.fill(c, 0); java.util.Arrays.fill(am, 0)
            for (x in 0 until w) {
                if (m[x].toInt() == 0) continue
                val di = d[x].toInt() and 0xFF
                if (di > maxD) continue
                val f = if (local != null) (1f + local[x]).coerceIn(0f, 2f) else 1f
                if (f <= 0f || di / 8f > widthPx * f + 0.5f) continue
                val lum = (g[x].toInt() and 0xFF) / 255f
                if (lum <= lo) continue
                c[x] = -1
                am[x] = (smooth(lo, hi, lum) * style.strength * min(1f, f) * 255f).toInt().coerceIn(0, 255).toByte()
            }
            cand.put(y, 0, c)
            amount.put(y, 0, am)
        }
        gray.release(); d8.release()

        // only what connects to the transparent area through light pixels
        val reach = Mat()
        Core.bitwise_or(zero, cand, reach)
        val labels = Mat()
        val n = Imgproc.connectedComponents(reach, labels, 4, CvType.CV_32S)
        reach.release()
        val hit = BooleanArray(n)
        val li = IntArray(w); val zb = ByteArray(w)
        for (y in 0 until h) {
            zero.get(y, 0, zb)
            var any = false
            for (x in 0 until w) if (zb[x].toInt() != 0) { any = true; break }
            if (!any) continue
            labels.get(y, 0, li)
            for (x in 0 until w) if (zb[x].toInt() != 0) hit[li[x]] = true
        }
        hit[0] = false
        for (y in 0 until h) {
            cand.get(y, 0, c)
            var any = false
            for (x in 0 until w) if (c[x].toInt() != 0) { any = true; break }
            if (!any) continue
            labels.get(y, 0, li)
            amount.get(y, 0, am)
            for (x in 0 until w) if (c[x].toInt() == 0 || !hit[li[x]]) am[x] = 0
            amount.put(y, 0, am)
        }
        labels.release(); cand.release()
        return amount
    }

    /** Filter edge (remove): mask *= 1 - amount. */
    private fun fadeMask(mask: Mat, amount: Mat) {
        val inv = Mat()
        Core.bitwise_not(amount, inv)
        Core.multiply(mask, inv, mask, 1.0 / 255.0)
        inv.release()
    }

    /**
     * Filter edge (remove), colors: a partly white pixel (line edge blended with paper) becomes
     * the line color, so what remains of it (partly transparent) shows no white / gray halo.
     */
    private fun unmixFringe(img: Mat, amount: Mat) {
        val w = img.cols()
        val h = img.rows()
        val px = ByteArray(w * 3); val am = ByteArray(w)
        for (y in 0 until h) {
            amount.get(y, 0, am)
            var any = false
            for (x in 0 until w) if (am[x].toInt() != 0) { any = true; break }
            if (!any) continue
            img.get(y, 0, px)
            for (x in 0 until w) {
                val a = (am[x].toInt() and 0xFF) / 255f
                if (a <= 0f || a >= 0.98f) continue
                for (ch in 0 until 3) {
                    val v = (px[x * 3 + ch].toInt() and 0xFF).toFloat()
                    px[x * 3 + ch] = ((v - a * 255f) / (1f - a)).toInt().coerceIn(0, 255).toByte()
                }
            }
            img.put(y, 0, px)
        }
    }

    /** Filter edge (paint): the white fringe takes the edge color, the line is not touched. */
    private fun paintFringe(img: Mat, amount: Mat, style: EdgeStyle) {
        val c = when (style.color) {
            EdgeColor.WHITE -> 0xFFFFFFFF.toInt()
            EdgeColor.CUSTOM -> style.colorArgb
            else -> 0xFF000000.toInt()
        }
        val t = floatArrayOf(((c shr 16) and 0xFF).toFloat(), ((c shr 8) and 0xFF).toFloat(), (c and 0xFF).toFloat())
        val w = img.cols()
        val h = img.rows()
        val px = ByteArray(w * 3); val am = ByteArray(w)
        for (y in 0 until h) {
            amount.get(y, 0, am)
            var any = false
            for (x in 0 until w) if (am[x].toInt() != 0) { any = true; break }
            if (!any) continue
            img.get(y, 0, px)
            for (x in 0 until w) {
                val a = (am[x].toInt() and 0xFF) / 255f
                if (a <= 0f) continue
                for (ch in 0 until 3) {
                    val v = (px[x * 3 + ch].toInt() and 0xFF).toFloat()
                    px[x * 3 + ch] = (v + (t[ch] - v) * a).toInt().coerceIn(0, 255).toByte()
                }
            }
            img.put(y, 0, px)
        }
    }

    private class Zones(val outside: Mat, val holes: Mat, val visible: Mat) {
        fun release() { outside.release(); holes.release(); visible.release() }
    }

    /** Transparent outside (connected to the image border), holes (enclosed), visible pixels. */
    private fun zones(mask: Mat): Zones {
        val w = mask.cols()
        val h = mask.rows()
        val bin = Mat()
        Imgproc.threshold(mask, bin, 127.0, 255.0, Imgproc.THRESH_BINARY)
        val inv = Mat()
        Core.bitwise_not(bin, inv)
        bin.release()
        // transparent outside (connected to the image border) and holes (enclosed)
        val padded = Mat()
        Core.copyMakeBorder(inv, padded, 1, 1, 1, 1, Core.BORDER_CONSTANT, Scalar(255.0))
        val floodMask = Mat.zeros(h + 4, w + 4, CvType.CV_8UC1)
        Imgproc.floodFill(padded, floodMask, Point(0.0, 0.0), Scalar(128.0), Rect(), Scalar(0.0), Scalar(0.0), 4)
        floodMask.release()
        val sub = padded.submat(1, h + 1, 1, w + 1)
        val outside = Mat()
        Core.compare(sub, Scalar(128.0), outside, Core.CMP_EQ)
        sub.release(); padded.release()
        val holes = Mat()
        Core.subtract(inv, outside, holes)
        inv.release()

        // only visible pixels change (the removed-area overlay shows the colors underneath)
        val vis = Mat()
        Imgproc.threshold(mask, vis, 0.0, 255.0, Imgproc.THRESH_BINARY)
        Imgproc.dilate(vis, vis, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
        return Zones(outside, holes, vis)
    }

    /** Distance to [zero] (the transparent area of one side) in 1/8 px, 8UC1 (saturates). */
    private fun dist8(zero: Mat): Mat {
        val notZero = Mat()
        Core.bitwise_not(zero, notZero)
        val dist = Mat()
        Imgproc.distanceTransform(notZero, dist, Imgproc.DIST_L2, 3)
        notZero.release()
        val d8 = Mat()
        dist.convertTo(d8, CvType.CV_8UC1, 8.0)
        dist.release()
        return d8
    }

    /** Remove mode for one side: fades the chosen pixels in the band along [zero] out of [mask]. */
    private fun trim(mask: Mat, img: Mat, zero: Mat, style: EdgeStyle, short: Int, bias: Mat?) {
        if (style.strength <= 0f) return
        val w = mask.cols()
        val h = mask.rows()
        val widthPx = 0.5f + style.width * short * 0.006f
        val d8 = dist8(zero)
        val d = ByteArray(w)
        val m = ByteArray(w)
        val px = ByteArray(w * 3)
        val local = if (bias != null) FloatArray(w) else null
        val maxD = ((widthPx * 2 + 1) * 8).coerceAtMost(254f)
        for (y in 0 until h) {
            d8.get(y, 0, d)
            mask.get(y, 0, m)
            var any = false
            for (x in 0 until w) if (m[x].toInt() != 0 && (d[x].toInt() and 0xFF) <= maxD) { any = true; break }
            if (!any) continue
            img.get(y, 0, px)
            if (local != null) bias!!.get(y, 0, local)
            for (i in 0 until w) {
                val mv = m[i].toInt() and 0xFF
                if (mv == 0) continue
                val di = d[i].toInt() and 0xFF
                if (di > maxD) continue
                val f = if (local != null) (1f + local[i]).coerceIn(0f, 2f) else 1f
                if (f <= 0f) continue
                val wgt = ((widthPx * f + 0.5f - di / 8f).coerceIn(0f, 1f)) * min(1f, f)
                if (wgt <= 0f) continue
                val o = i * 3
                val lum = (0.299f * (px[o].toInt() and 0xFF) + 0.587f * (px[o + 1].toInt() and 0xFF) + 0.114f * (px[o + 2].toInt() and 0xFF)) / 255f
                val fac = when (style.removeWhat) {
                    EdgeRemove.LIGHT -> smooth(0.45f, 0.8f, lum)
                    EdgeRemove.DARK -> 1f - smooth(0.2f, 0.55f, lum)
                    EdgeRemove.ALL -> 1f
                }
                val a = (wgt * style.strength * fac).coerceIn(0f, 1f)
                m[i] = (mv * (1f - a)).toInt().coerceIn(0, 255).toByte()
            }
            mask.put(y, 0, m)
        }
        d8.release()
    }

    /** Applies [style] to the band along [zero] (the transparent area of this side). */
    private fun side(img: Mat, zero: Mat, style: EdgeStyle, short: Int, visible: Mat, bias: Mat?) {
        val colorOn = style.color != EdgeColor.NONE && style.strength > 0f
        if (!colorOn && style.soften <= 0f) return
        val w = img.cols()
        val h = img.rows()
        val widthPx = 0.5f + style.width * short * 0.006f
        // distance to the transparent area, 1/8 px steps (saturates far inside: not needed)
        val d8 = dist8(zero)

        val blurredMat = if (style.soften > 0f) {
            Mat().also { Imgproc.GaussianBlur(img, it, Size(0.0, 0.0), max(0.7, widthPx * 0.7).toDouble()) }
        } else null
        val px = ByteArray(w * 3)
        val blurred = if (blurredMat != null) ByteArray(w * 3) else null
        val visRow = ByteArray(w)
        val d = ByteArray(w)
        val local = if (bias != null) FloatArray(w) else null

        val tr: Float; val tg: Float; val tb: Float
        when (style.color) {
            EdgeColor.WHITE -> { tr = 255f; tg = 255f; tb = 255f }
            EdgeColor.CUSTOM -> {
                tr = ((style.colorArgb shr 16) and 0xFF).toFloat()
                tg = ((style.colorArgb shr 8) and 0xFF).toFloat()
                tb = (style.colorArgb and 0xFF).toFloat()
            }
            else -> { tr = 0f; tg = 0f; tb = 0f }
        }
        val maxD = ((widthPx * 2 + 1) * 8).coerceAtMost(254f) // band can be at most twice as wide (stronger)
        for (y in 0 until h) {
          d8.get(y, 0, d)
          visible.get(y, 0, visRow)
          var any = false
          for (x in 0 until w) if (visRow[x].toInt() != 0 && (d[x].toInt() and 0xFF) <= maxD) { any = true; break }
          if (!any) continue
          img.get(y, 0, px)
          blurredMat?.get(y, 0, blurred)
          if (local != null) bias!!.get(y, 0, local)
          for (i in 0 until w) {
            if (visRow[i].toInt() == 0) continue
            val di = d[i].toInt() and 0xFF
            if (di > maxD) continue
            // painted strength: stronger widens the band, weaker narrows / fades it
            val f = if (local != null) (1f + local[i]).coerceIn(0f, 2f) else 1f
            if (f <= 0f) continue
            val wgt = ((widthPx * f + 0.5f - di / 8f).coerceIn(0f, 1f)) * min(1f, f)
            if (wgt <= 0f) continue
            val o = i * 3
            var r = (px[o].toInt() and 0xFF).toFloat()
            var g = (px[o + 1].toInt() and 0xFF).toFloat()
            var b = (px[o + 2].toInt() and 0xFF).toFloat()
            if (blurred != null) {
                val a = wgt * style.soften
                r += ((blurred[o].toInt() and 0xFF) - r) * a
                g += ((blurred[o + 1].toInt() and 0xFF) - g) * a
                b += ((blurred[o + 2].toInt() and 0xFF) - b) * a
            }
            if (colorOn) {
                val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                // black only darkens light pixels (the fringe), white only lightens dark ones
                val fac = when (style.color) {
                    EdgeColor.BLACK -> smooth(0.2f, 0.65f, lum)
                    EdgeColor.WHITE -> 1f - smooth(0.35f, 0.8f, lum)
                    else -> 1f
                }
                val a = wgt * style.strength * fac
                r += (tr - r) * a
                g += (tg - g) * a
                b += (tb - b) * a
            }
            px[o] = r.toInt().coerceIn(0, 255).toByte()
            px[o + 1] = g.toInt().coerceIn(0, 255).toByte()
            px[o + 2] = b.toInt().coerceIn(0, 255).toByte()
          }
          img.put(y, 0, px)
        }
        d8.release()
        blurredMat?.release()
    }

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** Last result per input key. */
    class Cache {
        private var key: Any? = null
        private var bmp: Bitmap? = null

        fun get(k: Any, compute: () -> Mat): Bitmap {
            if (key == k && bmp != null) return bmp!!
            val m = compute()
            bmp = LinearColor.rgb8ToBitmap(m)
            m.release()
            key = k
            return bmp!!
        }
    }
}
