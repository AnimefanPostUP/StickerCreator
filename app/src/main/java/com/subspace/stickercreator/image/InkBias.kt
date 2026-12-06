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
class InkBiasComposer(maxStates: Int = 8) : AutoCloseable {
    private var ctxKey: Any? = null
    private val cache = StepCache<InkOp>(maxStates)

    /** @return the bias map (owned by the composer), or null when there are no steps. */
    fun compose(ctx: Segmentation.Context, key: Any, ops: List<InkOp>): Mat? {
        // tap / line regions depend on the segmentation context
        if (key != ctxKey) { clearCache(); ctxKey = key }
        val (start, from) = cache.resume(ops)
        if (ops.isEmpty()) return null
        var cur: Mat? = from
        for (i in start until ops.size) {
            val next = apply(ctx, cur, ops[i])
            cache.put(i, ops[i], next)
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
        val out = cur?.clone() ?: Mat.zeros(ctx.h, ctx.w, CvType.CV_32F)
        // soft edges: a brush feathers relative to its size, shapes relative to the image
        val feather = if (refine) (if (op.shape.lines) 0.7f else 0f) else op.softness * if (op.shape.tool == SelectTool.BRUSH) op.shape.radius * short * 0.7f else short * 0.02f
        // only the shape's surroundings change: worked on there (the blur dies out after 3 sigma)
        val box = Imgproc.boundingRect(region)
        if (box.width <= 0 || box.height <= 0) { region.release(); return out }
        val pad = if (feather > 0.3f) kotlin.math.ceil(3.0 * feather).toInt() + 2 else 1
        val x0 = max(0, box.x - pad); val y0 = max(0, box.y - pad)
        val x1 = min(ctx.w, box.x + box.width + pad); val y1 = min(ctx.h, box.y + box.height + pad)
        val roi = org.opencv.core.Rect(x0, y0, x1 - x0, y1 - y0)
        val regionRoi = region.submat(roi)
        val f = Mat()
        regionRoi.convertTo(f, CvType.CV_32F, 1.0 / 255.0)
        regionRoi.release(); region.release()
        if (feather > 0.3f) feather(f, feather.toDouble())
        val o = out.submat(roi)
        when (op.mode) {
            InkMode.STRONGER -> Core.scaleAdd(f, op.strength.toDouble(), o, o)
            InkMode.WEAKER -> Core.scaleAdd(f, -op.strength.toDouble(), o, o)
            InkMode.RESET -> {
                // fade back to neutral; strength 1 = fully reset under the shape
                val keep = Mat()
                f.convertTo(keep, -1, -op.strength.toDouble(), 1.0)
                Core.multiply(o, keep, o)
                keep.release()
            }
        }
        f.release()
        Core.min(o, Scalar(1.0), o)
        Core.max(o, Scalar(-1.0), o)
        o.release()
        return out
    }

    /**
     * Gaussian blur of [f] (32F, in place) with [sigma] px. Wide blurs are done on a smaller
     * copy and scaled back up: the result is a smooth falloff either way, at a fraction of the
     * cost (a 60 px blur at full size is very slow on large images).
     */
    private fun feather(f: Mat, sigma: Double) {
        if (sigma <= 6.0) {
            Imgproc.GaussianBlur(f, f, Size(0.0, 0.0), sigma)
            return
        }
        val factor = sigma / 3.0
        val sw = max(1, (f.cols() / factor).toInt())
        val sh = max(1, (f.rows() / factor).toInt())
        val small = Mat()
        Imgproc.resize(f, small, Size(sw.toDouble(), sh.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        // what is left of the blur at the smaller size (its sigma scaled with it)
        Imgproc.GaussianBlur(small, small, Size(0.0, 0.0), sigma * sw / f.cols())
        Imgproc.resize(small, f, f.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        small.release()
    }

    /**
     * Refine brush for lines: always a repair, whatever the mode: the repaired line becomes ink,
     * the bumps / specks next to it paper (line smoothed, no dent). Reset resets both.
     */
    private fun lineRefine(ctx: Segmentation.Context, cur: Mat?, op: InkOp): Mat {
        val short = min(ctx.w, ctx.h)
        val pts = op.shape.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * ctx.w.toDouble(), it[1] * ctx.h.toDouble()) }
        val stroke = MaskComposer.strokeMask(ctx.w, ctx.h, pts, max(1.0, op.shape.radius * short.toDouble()))
        val rep = ctx.refineLines(stroke)
        // brush weight with a soft rim, so the change does not end in a hard step
        val wgt = Mat()
        stroke.convertTo(wgt, CvType.CV_32F, 1.0 / 255.0)
        stroke.release()
        Imgproc.GaussianBlur(wgt, wgt, Size(0.0, 0.0), 1.2)
        val out = cur?.clone() ?: Mat.zeros(ctx.h, ctx.w, CvType.CV_32F)
        val k = op.strength.toDouble()
        val soft = rep.soft
        when {
            op.mode == InkMode.RESET -> {
                wgt.convertTo(wgt, -1, -k, 1.0)
                Core.multiply(out, wgt, out)
            }
            soft != null -> {
                // under the brush: towards ink on the line, towards paper beside it, following
                // the anti-aliased coverage (2·cov − 1), so the edge is smooth, not pixel steps
                val target = Mat()
                soft.convertTo(target, CvType.CV_32F, 2.0 / 255.0, -1.0)
                Core.multiply(target, wgt, target)
                Core.scaleAdd(target, k, out, out)
                target.release()
            }
        }
        wgt.release(); rep.close()
        Core.min(out, Scalar(1.0), out)
        Core.max(out, Scalar(-1.0), out)
        return out
    }

    private fun clearCache() = cache.clear()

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
