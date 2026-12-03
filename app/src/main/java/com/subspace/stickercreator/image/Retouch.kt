package com.subspace.stickercreator.image

import android.graphics.Bitmap
import com.subspace.stickercreator.data.RetouchOp
import com.subspace.stickercreator.data.RetouchTool
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The correction layer: retouch strokes ([RetouchOp]) painted over an 8UC3 RGB image. Every
 * stroke only touches its own bounding box, so replaying many strokes stays cheap.
 */
object Retouch {

    /** [ops] applied to a copy of [src] (8UC3 RGB); [src] itself is not changed. */
    fun apply(src: Mat, ops: List<RetouchOp>, onto: Mat = src.clone()): Mat {
        for (op in ops) applyOne(src, onto, op)
        return onto
    }

    private fun applyOne(orig: Mat, img: Mat, op: RetouchOp) {
        val w = img.cols()
        val h = img.rows()
        val short = min(w, h)
        val pts = op.stroke.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * w.toDouble(), it[1] * h.toDouble()) }
        if (pts.isEmpty()) return
        val r = max(1.0, op.stroke.radius * short.toDouble())
        val feather = op.softness * r * 0.5
        val blurSigma = when (op.tool) {
            RetouchTool.BLUR -> 1.0 + op.strength * r * 0.35
            RetouchTool.SHARPEN -> max(1.0, short * 0.0015)
            else -> 0.0
        }
        // room for the feathering, the blur and (repair) the surroundings it heals from
        val margin = r + 3 * feather + 3 * blurSigma + (if (op.tool == RetouchTool.REPAIR) 2 * r else 0.0) + 8
        val x0 = max(0, floor(pts.minOf { it.x } - margin).toInt())
        val y0 = max(0, floor(pts.minOf { it.y } - margin).toInt())
        val x1 = min(w, ceil(pts.maxOf { it.x } + margin).toInt())
        val y1 = min(h, ceil(pts.maxOf { it.y } + margin).toInt())
        if (x1 <= x0 || y1 <= y0) return
        val rect = Rect(x0, y0, x1 - x0, y1 - y0)
        val roi = img.submat(rect)
        val stroke = MaskComposer.strokeMask(rect.width, rect.height, pts.map { Point(it.x - x0, it.y - y0) }, r)
        when (op.tool) {
            RetouchTool.REPAIR -> repair(roi, stroke, op, r)
            else -> {
                val target = Mat()
                var alpha = 1.0
                when (op.tool) {
                    RetouchTool.BLUR -> Imgproc.GaussianBlur(roi, target, Size(0.0, 0.0), blurSigma)
                    RetouchTool.SHARPEN -> {
                        val blurred = Mat()
                        Imgproc.GaussianBlur(roi, blurred, Size(0.0, 0.0), blurSigma)
                        val amount = 0.3 + op.strength * 2.2
                        Core.addWeighted(roi, 1 + amount, blurred, -amount, 0.0, target)
                        blurred.release()
                    }
                    RetouchTool.PAINT -> {
                        val c = op.colorArgb
                        Mat(roi.size(), roi.type(), Scalar(((c shr 16) and 0xFF).toDouble(), ((c shr 8) and 0xFF).toDouble(), (c and 0xFF).toDouble()))
                            .copyTo(target)
                        alpha = op.strength.toDouble()
                    }
                    RetouchTool.ERASE -> {
                        orig.submat(rect).copyTo(target)
                        alpha = op.strength.toDouble()
                    }
                    RetouchTool.REPAIR, RetouchTool.EDGES -> Unit
                }
                blend(roi, target, stroke, feather, alpha)
                target.release()
            }
        }
        stroke.release()
        roi.release()
    }

    /** dst = dst + (target - dst) * feathered mask * alpha (written into [dst], may be a submat). */
    private fun blend(dst: Mat, target: Mat, mask8: Mat, feather: Double, alpha: Double) {
        val a = Mat()
        mask8.convertTo(a, CvType.CV_32F, alpha / 255.0)
        if (feather > 0.3) Imgproc.GaussianBlur(a, a, Size(0.0, 0.0), feather)
        val a3 = Mat()
        Core.merge(listOf(a, a, a), a3)
        val d = Mat()
        dst.convertTo(d, CvType.CV_32FC3)
        val t = Mat()
        target.convertTo(t, CvType.CV_32FC3)
        Core.subtract(t, d, t)
        Core.multiply(t, a3, t)
        Core.add(d, t, d)
        val out = Mat()
        d.convertTo(out, CvType.CV_8UC3)
        out.copyTo(dst)
        listOf(a, a3, d, t, out).forEach { it.release() }
    }

    /**
     * Heals specks: smart = marks that differ from their surroundings and lie entirely inside
     * the brush (a line crossing the brush edge is kept); otherwise the whole brush area.
     * The marked pixels are rebuilt from their surroundings (inpainting).
     */
    private fun repair(roi: Mat, stroke: Mat, op: RetouchOp, r: Double) {
        val defect = if (op.smart) speckMask(roi, stroke, op.strength, r) else stroke.clone()
        if (Core.countNonZero(defect) > 0) {
            val healed = Mat()
            Photo.inpaint(roi, defect, healed, max(3.0, min(8.0, r * 0.25)), Photo.INPAINT_TELEA)
            // whole-area repair: soft seam at the brush edge (smart specks are replaced fully)
            if (!op.smart && op.softness > 0.05f) {
                blend(roi, healed, defect, op.softness * r * 0.5, 1.0)
            } else {
                healed.copyTo(roi, defect)
            }
            healed.release()
        }
        defect.release()
    }

    /** Pixels of marks (differing from the local median) whose whole blob is inside [stroke]. */
    private fun speckMask(roi: Mat, stroke: Mat, strength: Float, r: Double): Mat {
        val k = ((r * 2).roundToInt() or 1).coerceIn(5, 61)
        val med = Mat()
        Imgproc.medianBlur(roi, med, k)
        val diff = Mat()
        Core.absdiff(roi, med, diff)
        med.release()
        val ch = ArrayList<Mat>()
        Core.split(diff, ch)
        diff.release()
        val mx = Mat()
        Core.max(ch[0], ch[1], mx)
        Core.max(mx, ch[2], mx)
        ch.forEach { it.release() }
        val bin = Mat()
        Imgproc.threshold(mx, bin, 55.0 - 45.0 * strength, 255.0, Imgproc.THRESH_BINARY)
        mx.release()

        val labels = Mat()
        val n = Imgproc.connectedComponents(bin, labels, 8, CvType.CV_32S)
        bin.release()
        val rows = roi.rows()
        val cols = roi.cols()
        val out = Mat.zeros(rows, cols, CvType.CV_8UC1)
        if (n > 1) {
            val total = rows * cols
            val lab = IntArray(total)
            labels.get(0, 0, lab)
            val st = ByteArray(total)
            stroke.get(0, 0, st)
            val outside = BooleanArray(n)
            for (i in 0 until total) if (lab[i] > 0 && st[i] == 0.toByte()) outside[lab[i]] = true
            val d = ByteArray(total) { i -> if (lab[i] > 0 && !outside[lab[i]]) -1 else 0 }
            out.put(0, 0, d)
            // include the faint halo around each speck
            val grow = (2 + r * 0.06).roundToInt() * 2 + 1
            Imgproc.dilate(out, out, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(grow.toDouble(), grow.toDouble())))
        }
        labels.release()
        return out
    }

    /**
     * Keeps the last result per input; when strokes are only added, just the new ones are applied.
     */
    class Cache : AutoCloseable {
        private var key: Any? = null
        private var ops: List<RetouchOp> = emptyList()
        private var result: Mat? = null
        private var bmp: Bitmap? = null

        /** The last result (owned by the cache). */
        val mat: Mat? get() = result

        fun get(srcKey: Any?, src: Mat, list: List<RetouchOp>): Bitmap {
            if (key == srcKey && list == ops && bmp != null) return bmp!!
            val prev = result
            val r = if (key == srcKey && prev != null && list.size > ops.size && list.subList(0, ops.size) == ops) {
                apply(src, list.subList(ops.size, list.size), prev)
            } else {
                prev?.release()
                apply(src, list)
            }
            result = r
            key = srcKey
            ops = list
            bmp = LinearColor.rgb8ToBitmap(r)
            return bmp!!
        }

        override fun close() {
            result?.release()
            result = null
        }
    }
}
