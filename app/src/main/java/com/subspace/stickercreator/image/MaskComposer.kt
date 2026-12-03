package com.subspace.stickercreator.image

import com.subspace.stickercreator.data.BrushKind
import com.subspace.stickercreator.data.BrushStroke
import com.subspace.stickercreator.data.SelectMode
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.data.SelectionOp
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Replays the selection operations on top of a base mask (automatic cutout, or everything).
 * The mask after every operation is cached, so adding a stroke, undo and redo only recompute
 * the operations after the first one that changed.
 */
class MaskComposer : AutoCloseable {
    private var baseKey: Any? = null
    private var base: Mat? = null
    private val cache = ArrayList<Pair<SelectionOp, Mat>>()

    /** @return binary 8UC1 mask, owned by the composer (do not release). */
    fun compose(
        ctx: Segmentation.Context,
        key: Any,
        autoBase: Boolean,
        ops: List<SelectionOp>,
        ctxFor: (SelectionOp) -> Segmentation.Context = { ctx },
    ): Mat {
        val bk = listOf(key, autoBase)
        if (bk != baseKey) {
            clearCache()
            base?.release()
            base = if (autoBase) ctx.auto.clone() else Mat(ctx.h, ctx.w, CvType.CV_8UC1, Scalar(255.0))
            baseKey = bk
        }
        var k = 0
        while (k < cache.size && k < ops.size && cache[k].first == ops[k]) k++
        while (cache.size > k) cache.removeAt(cache.size - 1).second.release()

        var cur = if (k == 0) base!! else cache[k - 1].second
        for (i in k until ops.size) {
            val next = apply(ctxFor(ops[i]), cur, ops[i])
            cache += ops[i] to next
            cur = next
        }
        return cur
    }

    private fun apply(ctx: Segmentation.Context, cur: Mat, op: SelectionOp): Mat {
        if (op.tool == SelectTool.CLEANUP) {
            val res = ctx.outlineCleanup(cur, op.inner)
            if (op.protect.isNotEmpty()) {
                // painted-over parts the cleanup wanted to remove are kept
                val keep = protectMask(ctx.w, ctx.h, op.protect)
                Core.bitwise_and(keep, cur, keep)
                Core.bitwise_or(res, keep, res)
                keep.release()
            }
            return res
        }
        if (op.isCleanupBrush) return brushCleanup(ctx, cur, op)
        if (op.tool == SelectTool.BRUSH && op.brush == BrushKind.REFINE && op.lines) {
            // lines: always a repair (specks off, line smoothed), whatever the mode
            val short = min(ctx.w, ctx.h)
            val pts = op.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * ctx.w.toDouble(), it[1] * ctx.h.toDouble()) }
            val stroke = strokeMask(ctx.w, ctx.h, pts, max(1.0, op.radius * short.toDouble()))
            return ctx.lineRepair(cur, stroke).also { stroke.release() }
        }
        val region = region(ctx, op)
        val out = Mat()
        when (op.mode) {
            SelectMode.NEW -> region.copyTo(out)
            SelectMode.ADD -> Core.bitwise_or(cur, region, out)
            SelectMode.SUBTRACT -> {
                val inv = Mat()
                Core.bitwise_not(region, inv)
                Core.bitwise_and(cur, inv, out)
                inv.release()
            }
        }
        region.release()
        return out
    }

    /** Local outline cleanup where the brush went; the rest of the selection is kept. */
    private fun brushCleanup(ctx: Segmentation.Context, cur: Mat, op: SelectionOp): Mat {
        val short = min(ctx.w, ctx.h)
        val pts = op.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * ctx.w.toDouble(), it[1] * ctx.h.toDouble()) }
        val stroke = strokeMask(ctx.w, ctx.h, pts, max(1.0, op.radius * short.toDouble()))
        return ctx.brushCleanup(cur, stroke).also { stroke.release() }
    }

    private fun clearCache() {
        cache.forEach { it.second.release() }
        cache.clear()
    }

    override fun close() {
        clearCache()
        base?.release()
        base = null
    }

    companion object {
        /**
         * The area a tap / lasso / polygon / brush step covers (binary 8UC1, caller releases),
         * before it is combined with the current selection. Not for the cleanup tools.
         */
        fun region(ctx: Segmentation.Context, op: SelectionOp): Mat {
            val w = ctx.w
            val h = ctx.h
            val short = min(w, h)
            val pts = op.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * w.toDouble(), it[1] * h.toDouble()) }
            return when (op.tool) {
                SelectTool.AUTO ->
                    if (pts.isEmpty()) Mat.zeros(h, w, CvType.CV_8UC1)
                    else ctx.autoAt(pts[0].x, pts[0].y, searchRadius = (short * 0.03).roundToInt())
                SelectTool.LASSO, SelectTool.POLYGON ->
                    if (pts.size < 3) Mat.zeros(h, w, CvType.CV_8UC1)
                    else if (op.smart) ctx.smart(pts) else ctx.polygonMask(pts)
                SelectTool.BRUSH -> {
                    val stroke = strokeMask(w, h, pts, max(1.0, op.radius * short.toDouble()))
                    when (op.brush) {
                        BrushKind.PAINT -> stroke
                        BrushKind.ELEMENT -> ctx.elements(stroke).also { stroke.release() }
                        BrushKind.PAPER -> ctx.whiteSpace(stroke).also { stroke.release() }
                        BrushKind.REFINE -> if (op.lines) {
                            ctx.refineLines(stroke).use { r -> Mat().also { Core.bitwise_and(r.line, stroke, it) } }.also { stroke.release() }
                        } else ctx.refine(stroke).also { stroke.release() }
                        BrushKind.CLEANUP -> stroke
                    }
                }
                SelectTool.CLEANUP -> Mat.zeros(h, w, CvType.CV_8UC1)
            }
        }

        /** Union of [strokes] (normalized) as a binary 8UC1 mask; caller releases. */
        fun protectMask(w: Int, h: Int, strokes: List<BrushStroke>): Mat {
            val m = Mat.zeros(h, w, CvType.CV_8UC1)
            val short = min(w, h)
            for (s in strokes) {
                val pts = s.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * w.toDouble(), it[1] * h.toDouble()) }
                val one = strokeMask(w, h, pts, max(1.0, s.radius * short.toDouble()))
                Core.bitwise_or(m, one, m)
                one.release()
            }
            return m
        }

        fun strokeMask(w: Int, h: Int, pts: List<Point>, r: Double): Mat {
            val m = Mat.zeros(h, w, CvType.CV_8UC1)
            val ri = r.roundToInt()
            val white = Scalar(255.0)
            for (i in pts.indices) {
                Imgproc.circle(m, pts[i], ri, white, -1)
                if (i > 0) Imgproc.line(m, pts[i - 1], pts[i], white, 2 * ri)
            }
            return m
        }
    }
}
