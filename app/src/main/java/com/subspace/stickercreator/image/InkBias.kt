package com.subspace.stickercreator.image

import com.subspace.stickercreator.data.BrushKind
import com.subspace.stickercreator.data.InkMode
import com.subspace.stickercreator.data.InkOp
import com.subspace.stickercreator.data.SelectTool
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Local ink sensitivity: replays the [InkOp]s into a smooth float map (CV_32F, -1..1) that shifts
 * the ink threshold per pixel (+ = stronger: more counts as ink, - = weaker). Like the selection,
 * the map after every step is cached, so a new stroke or undo only recomputes the steps after it.
 */
class InkBiasComposer : AutoCloseable {
    private var ctxKey: Any? = null
    private val cache = ArrayList<Pair<InkOp, Mat>>()

    /** @return the bias map (owned by the composer), or null when there are no steps. */
    fun compose(ctx: Segmentation.Context, key: Any, ops: List<InkOp>): Mat? {
        // tap / line regions depend on the segmentation context
        if (key != ctxKey) { clearCache(); ctxKey = key }
        var k = 0
        while (k < cache.size && k < ops.size && cache[k].first == ops[k]) k++
        while (cache.size > k) cache.removeAt(cache.size - 1).second.release()
        if (ops.isEmpty()) return null
        var cur: Mat? = if (k == 0) null else cache[k - 1].second
        for (i in k until ops.size) {
            val next = apply(ctx, cur, ops[i])
            cache += ops[i] to next
            cur = next
        }
        return cur
    }

    private fun apply(ctx: Segmentation.Context, cur: Mat?, op: InkOp): Mat {
        val short = min(ctx.w, ctx.h)
        // Refine brush: exactly the pixels under the brush, hard edged (softness not used);
        // optimized for lines: only the repaired line under the brush
        val refine = op.shape.tool == SelectTool.BRUSH && op.shape.brush == BrushKind.REFINE
        if (refine && op.shape.lines) return lineRefine(ctx, cur, op)
        val region = if (refine && !op.shape.lines) {
            val pts = op.shape.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * ctx.w.toDouble(), it[1] * ctx.h.toDouble()) }
            MaskComposer.strokeMask(ctx.w, ctx.h, pts, max(1.0, op.shape.radius * short.toDouble()))
        } else MaskComposer.region(ctx, op.shape)
        val f = Mat()
        region.convertTo(f, CvType.CV_32F, 1.0 / 255.0)
        region.release()
        // soft edges: a brush feathers relative to its size, shapes relative to the image
        val feather = if (refine) (if (op.shape.lines) 0.7f else 0f) else op.softness * if (op.shape.tool == SelectTool.BRUSH) op.shape.radius * short * 0.7f else short * 0.02f
        if (feather > 0.3f) Imgproc.GaussianBlur(f, f, Size(0.0, 0.0), feather.toDouble())
        val out = cur?.clone() ?: Mat.zeros(ctx.h, ctx.w, CvType.CV_32F)
        when (op.mode) {
            InkMode.STRONGER -> Core.scaleAdd(f, op.strength.toDouble(), out, out)
            InkMode.WEAKER -> Core.scaleAdd(f, -op.strength.toDouble(), out, out)
            InkMode.RESET -> {
                // fade back to neutral; strength 1 = fully reset under the shape
                val keep = Mat()
                f.convertTo(keep, -1, -op.strength.toDouble(), 1.0)
                Core.multiply(out, keep, out)
                keep.release()
            }
        }
        f.release()
        Core.min(out, Scalar(1.0), out)
        Core.max(out, Scalar(-1.0), out)
        return out
    }

    /**
     * Refine brush for lines: Stronger makes the repaired line ink and the specks next to it
     * paper (speck removed, line smoothed, no dent); Weaker removes both; Reset resets both.
     */
    private fun lineRefine(ctx: Segmentation.Context, cur: Mat?, op: InkOp): Mat {
        val short = min(ctx.w, ctx.h)
        val pts = op.shape.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * ctx.w.toDouble(), it[1] * ctx.h.toDouble()) }
        val stroke = MaskComposer.strokeMask(ctx.w, ctx.h, pts, max(1.0, op.shape.radius * short.toDouble()))
        val rep = ctx.refineLines(stroke)
        val line = Mat()
        Core.bitwise_and(rep.line, stroke, line)
        stroke.release()
        fun soft(m: Mat): Mat {
            val f = Mat()
            m.convertTo(f, CvType.CV_32F, 1.0 / 255.0)
            Imgproc.GaussianBlur(f, f, Size(0.0, 0.0), 0.7)
            return f
        }
        val fl = soft(line)
        val fs = soft(rep.specks)
        line.release(); rep.close()
        val out = cur?.clone() ?: Mat.zeros(ctx.h, ctx.w, CvType.CV_32F)
        val k = op.strength.toDouble()
        when (op.mode) {
            InkMode.STRONGER -> {
                Core.scaleAdd(fl, k, out, out)
                Core.scaleAdd(fs, -k, out, out)
            }
            InkMode.WEAKER -> {
                Core.scaleAdd(fl, -k, out, out)
                Core.scaleAdd(fs, -k, out, out)
            }
            InkMode.RESET -> {
                val both = Mat()
                Core.max(fl, fs, both)
                both.convertTo(both, -1, -k, 1.0)
                Core.multiply(out, both, out)
                both.release()
            }
        }
        fl.release(); fs.release()
        Core.min(out, Scalar(1.0), out)
        Core.max(out, Scalar(-1.0), out)
        return out
    }

    private fun clearCache() {
        cache.forEach { it.second.release() }
        cache.clear()
    }

    override fun close() = clearCache()

    companion object {
        /** Threshold shift (in luminance) at bias ±1; must match the shader's `biasRange`. */
        const val RANGE = 0.35f

        /** Encodes the map for the shader: 0.5 + 0.5·bias in `.r`. */
        fun toBitmap(bias: Mat): android.graphics.Bitmap {
            val m8 = Mat()
            bias.convertTo(m8, CvType.CV_8U, 127.5, 127.5)
            return LinearColor.maskToBitmap(m8).also { m8.release() }
        }
    }
}

/**
 * "Crisp black lines": photographed lines have a blurry dark halo that mixes into the colors next
 * to them. Assuming the real lines are sharp, every pixel within [radius] of the ink is repainted
 * with the colors of its clean surroundings (normalized convolution); the shader then draws the
 * ink itself with a sharp edge on top.
 */
object CrispInk {
    /** Ink core: pixels of [inkSrc] (8UC3) darker than the threshold, shifted locally by [bias]. */
    fun core(inkSrc: Mat, threshold: Float, bias: Mat?): Mat {
        val g = Mat()
        Imgproc.cvtColor(inkSrc, g, Imgproc.COLOR_RGB2GRAY)
        val l = Mat()
        g.convertTo(l, CvType.CV_32F, 1.0 / 255.0)
        g.release()
        // ink where l < thr + bias·range  <=>  l - bias·range < thr
        if (bias != null) Core.scaleAdd(bias, -InkBiasComposer.RANGE.toDouble(), l, l)
        val c = Mat()
        Imgproc.threshold(l, c, threshold.toDouble(), 255.0, Imgproc.THRESH_BINARY_INV)
        l.release()
        val c8 = Mat()
        c.convertTo(c8, CvType.CV_8U)
        c.release()
        return c8
    }

    /** [src] (8UC3) with the halo around [core] replaced by nearby clean colors; caller releases. */
    fun removeHalo(src: Mat, core: Mat, radius: Float): Mat {
        val r = max(1, radius.roundToInt())
        val wide = Mat()
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(2.0 * r + 1, 2.0 * r + 1))
        Imgproc.dilate(core, wide, k)
        k.release()

        // weight = 1 on clean pixels, 0 on ink + halo
        val inv = Mat()
        Core.bitwise_not(wide, inv)
        val wgt = Mat()
        inv.convertTo(wgt, CvType.CV_32F, 1.0 / 255.0)
        inv.release()

        val srcF = Mat()
        src.convertTo(srcF, CvType.CV_32FC3)
        val w3 = Mat()
        Core.merge(listOf(wgt, wgt, wgt), w3)
        val num = Mat()
        Core.multiply(srcF, w3, num)
        srcF.release(); w3.release()

        val sigma = max(1.0, radius * 1.5)
        Imgproc.GaussianBlur(num, num, Size(0.0, 0.0), sigma)
        val den = Mat()
        Imgproc.GaussianBlur(wgt, den, Size(0.0, 0.0), sigma)
        wgt.release()
        // where no clean color is near (inside big black fills) the pixel is kept as is
        val enough = Mat()
        Core.compare(den, Scalar(0.02), enough, Core.CMP_GT)
        Core.max(den, Scalar(1e-4), den)
        val den3 = Mat()
        Core.merge(listOf(den, den, den), den3)
        den.release()
        Core.divide(num, den3, num)
        den3.release()
        val clean = Mat()
        num.convertTo(clean, CvType.CV_8UC3)
        num.release()

        val replace = Mat()
        Core.bitwise_and(wide, enough, replace)
        wide.release(); enough.release()
        val out = src.clone()
        clean.copyTo(out, replace)
        clean.release(); replace.release()
        return out
    }
}
