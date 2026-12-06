package com.subspace.stickercreator.image

import com.subspace.stickercreator.data.CutElement
import com.subspace.stickercreator.data.ElementShape
import com.subspace.stickercreator.data.SelectMode
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The area of a [CutElement] (its lasso loops added / cut away in order), worked out on a small
 * mask: its outline for the editor and its bounds for cropping.
 */
object ElementShapes {
    /**
     * [outline]: closed polygons, normalized x,y pairs (as the selection outline).
     * [bounds]: left, top, right, bottom, normalized; null = the element is empty.
     */
    class Shape(val outline: List<FloatArray>, val bounds: FloatArray?)

    /** Long edge of the mask the shape is worked out on (plenty for an outline and a crop). */
    private const val MASK_MAX = 1024

    /**
     * The outer outlines of binary [mask] (e.g. a tapped drawing), grown by [growPx] so the
     * drawing's soft edge stays inside, as loops for an element (normalized x,y pairs).
     */
    fun loops(mask: Mat, growPx: Double): List<List<Float>> {
        val w = mask.cols()
        val h = mask.rows()
        val m = Mat()
        val r = max(1, growPx.roundToInt())
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, org.opencv.core.Size(2.0 * r + 1, 2.0 * r + 1))
        Imgproc.dilate(mask, m, k)
        k.release()
        val list = ArrayList<MatOfPoint>()
        val hier = Mat()
        Imgproc.findContours(m, list, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        hier.release(); m.release()
        val minArea = w.toDouble() * h * 1e-5
        val out = ArrayList<List<Float>>()
        for (c in list) {
            if (Imgproc.contourArea(c) < minArea) { c.release(); continue }
            val c2 = MatOfPoint2f(*c.toArray())
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(c2, approx, 1.0, true)
            val p = approx.toArray()
            if (p.size >= 3) out += p.flatMap { listOf(round5((it.x / w).toFloat()), round5((it.y / h).toFloat())) }
            c.release(); c2.release(); approx.release()
        }
        return out
    }

    private fun round5(v: Float) = Math.round(v * 1e5f) / 1e5f

    /**
     * The area of [shapes] (added / cut away in order) as a binary [w] x [h] 8UC1 mask; caller
     * releases. A crop of a larger image: [fullW] x [fullH] is the whole image, ([ox], [oy]) the
     * crop's corner in it.
     */
    fun mask(shapes: List<ElementShape>, w: Int, h: Int, fullW: Int = w, fullH: Int = h, ox: Int = 0, oy: Int = 0): Mat {
        val m = Mat.zeros(h, w, CvType.CV_8UC1)
        for (sh in shapes) {
            val pts = sh.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * fullW.toDouble() - ox, it[1] * fullH.toDouble() - oy) }
            if (pts.size < 3) continue
            val mp = MatOfPoint(*pts.toTypedArray())
            Imgproc.fillPoly(m, listOf(mp), Scalar(if (sh.mode == SelectMode.SUBTRACT) 0.0 else 255.0))
            mp.release()
        }
        return m
    }

    /** [w], [h]: the image's size (only its aspect ratio matters). */
    fun compute(element: CutElement, w: Int, h: Int): Shape {
        if (w <= 0 || h <= 0 || element.shapes.none { it.mode == SelectMode.ADD }) return Shape(emptyList(), null)
        val s = MASK_MAX.toFloat() / max(w, h)
        val mw = max(1, (w * s).roundToInt())
        val mh = max(1, (h * s).roundToInt())
        val m = mask(element.shapes, mw, mh)
        try {
            if (Core.countNonZero(m) == 0) return Shape(emptyList(), null)
            val r = Imgproc.boundingRect(m)
            val bounds = floatArrayOf(
                r.x.toFloat() / mw, r.y.toFloat() / mh,
                (r.x + r.width).toFloat() / mw, (r.y + r.height).toFloat() / mh,
            )
            val list = ArrayList<MatOfPoint>()
            val hier = Mat()
            Imgproc.findContours(m, list, hier, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            hier.release()
            val out = ArrayList<FloatArray>()
            for (c in list) {
                if (Imgproc.contourArea(c) < 4.0) { c.release(); continue }
                val c2 = MatOfPoint2f(*c.toArray())
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(c2, approx, 0.8, true)
                val p = approx.toArray()
                out += FloatArray(p.size * 2) { i -> if (i % 2 == 0) (p[i / 2].x / mw).toFloat() else (p[i / 2].y / mh).toFloat() }
                c.release(); c2.release(); approx.release()
            }
            return Shape(out, bounds)
        } finally {
            m.release()
        }
    }
}
