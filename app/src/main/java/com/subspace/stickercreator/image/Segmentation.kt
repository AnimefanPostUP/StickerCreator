package com.subspace.stickercreator.image

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Cutting drawings out of paper.
 *
 * Drawings are assumed to have a (mostly) closed dark outline on white paper:
 *  1. "ink" = anything not paper-like (dark or saturated) in the flattened image
 *  2. a distance-transform closing bridges gaps in the outline
 *  3. paper connected to the lasso boundary (or the image border) is background;
 *     everything enclosed by ink — including white paper inside the drawing — stays.
 *
 * [Context] caches the per-image analysis so every selection tool can reuse it.
 */
object Segmentation {

    data class Params(
        val tolerance: Float,
        val gapRadius: Float,
        val edgeSigma: Double,
        val minSpeckFraction: Float,
        val fillHoles: Boolean,
    )

    /** Analysis of one flattened image for one set of [Params]. All returned masks are binary 8UC1. */
    /**
     * Component labels (CV_32S, native memory) and how many there are (label 0 = background).
     * Read row by row, so no image-sized Java arrays are needed.
     */
    private class Labels(val mat: Mat, val count: Int) {
        private val w = mat.cols()
        private val h = mat.rows()

        fun at(x: Int, y: Int): Int = IntArray(1).also { mat.get(y, x, it) }[0]

        /** Which labels have a pixel where [m] (8UC1) is set (label 0 never). */
        fun touching(m: Mat): BooleanArray {
            val hit = BooleanArray(count)
            val li = IntArray(w)
            val mb = ByteArray(w)
            for (y in 0 until h) {
                m.get(y, 0, mb)
                var any = false
                for (x in 0 until w) if (mb[x].toInt() != 0) { any = true; break }
                if (!any) continue
                mat.get(y, 0, li)
                for (x in 0 until w) if (mb[x].toInt() != 0) hit[li[x]] = true
            }
            hit[0] = false
            return hit
        }

        /** Per label: how many of its pixels are set in [m]. */
        fun countIn(m: Mat): IntArray {
            val c = IntArray(count)
            val li = IntArray(w)
            val mb = ByteArray(w)
            for (y in 0 until h) {
                m.get(y, 0, mb)
                mat.get(y, 0, li)
                for (x in 0 until w) if (mb[x].toInt() != 0) c[li[x]]++
            }
            return c
        }

        /** 255 where the label (not 0) is kept. */
        inline fun maskOf(keep: (Int) -> Boolean): Mat {
            val out = Mat(h, w, CvType.CV_8UC1)
            val li = IntArray(w)
            val ob = ByteArray(w)
            for (y in 0 until h) {
                mat.get(y, 0, li)
                for (x in 0 until w) { val l = li[x]; ob[x] = if (l != 0 && keep(l)) -1 else 0 }
                out.put(y, 0, ob)
            }
            return out
        }

        fun release() = mat.release()
    }

    private fun labelsOf(mask: Mat, connectivity: Int): Labels {
        val lab = Mat()
        val count = Imgproc.connectedComponents(mask, lab, connectivity, CvType.CV_32S)
        return Labels(lab, count)
    }

    /**
     * Result of the line refine brush: the cleaned line and the specks next to it (8UC1, binary).
     * [soft]: the rebuilt line as anti-aliased coverage (0..255, sub-pixel edge) around the brush,
     * 0 elsewhere; null when nothing was rebuilt.
     */
    class LineRepair(val line: Mat, val specks: Mat, val soft: Mat? = null) : AutoCloseable {
        override fun close() { line.release(); specks.release(); soft?.release() }
    }

    class Context(private val flat: Mat, private val p: Params) : AutoCloseable {
        val w = flat.cols()
        val h = flat.rows()
        private val n = w * h

        /** Ink exactly as thresholded (no gap closing): reaches into narrow corners. */
        private val rawInk: Mat = inkMask(flat, p.tolerance)

        /** Ink with outline gaps closed. */
        val ink: Mat = if (p.gapRadius >= 1f) closeByDistance(rawInk, p.gapRadius) else rawInk.clone()
        private val paper: Mat = Mat().also { Core.bitwise_not(ink, it) }

        private var autoMask: Mat? = null
        // component labels: native (OpenCV) memory, read row by row; full-size Java arrays
        // would fill the Java heap at export resolution
        private var autoLabels: Labels? = null
        private var inkLabels: Labels? = null
        private var paperLabels: Labels? = null
        private var paperEnclosed: BooleanArray? = null

        /** Whole-image automatic cutout. Owned by the context: do not release. */
        val auto: Mat get() = autoMask ?: smart(null).also { autoMask = it }

        /** Drawing inside [lasso] (or the whole image): paper connected to the edge removed. */
        fun smart(lasso: List<Point>?): Mat {
            val region = polygonMask(lasso)

            // Background candidates: paper, or outside the lasso.
            val bgCand = Mat()
            val outside = Mat()
            Core.bitwise_not(region, outside)
            Core.bitwise_or(paper, outside, bgCand)
            outside.release()

            // Flood from a 1px frame so everything touching the border/lasso outside connects.
            val padded = Mat()
            Core.copyMakeBorder(bgCand, padded, 1, 1, 1, 1, Core.BORDER_CONSTANT, Scalar(255.0))
            val floodMask = Mat.zeros(h + 4, w + 4, CvType.CV_8UC1)
            // 4-connectivity: background must not leak diagonally through 1px diagonal lines.
            Imgproc.floodFill(padded, floodMask, Point(0.0, 0.0), Scalar(128.0), Rect(), Scalar(0.0), Scalar(0.0), 4)
            floodMask.release()
            val inner = padded.submat(1, h + 1, 1, w + 1)
            val background = Mat()
            Core.compare(inner, Scalar(128.0), background, Core.CMP_EQ)
            inner.release(); padded.release()

            val fg = Mat()
            Core.bitwise_not(background, fg)
            Core.bitwise_and(fg, region, fg)
            background.release(); region.release()

            if (!p.fillHoles) {
                // Enclosed paper islands larger than a threshold become transparent.
                val holes = Mat()
                Core.bitwise_and(bgCand, fg, holes)
                removeComponents(holes, minArea = (n * 0.002f).roundToInt(), keepLarge = true)
                Core.subtract(fg, holes, fg)
                holes.release()
            }
            bgCand.release()

            if (p.minSpeckFraction > 0f) {
                removeComponents(fg, minArea = max(4, (n * p.minSpeckFraction).roundToInt()), keepLarge = true)
            }
            if (p.edgeSigma > 0.3) {
                Imgproc.GaussianBlur(fg, fg, Size(0.0, 0.0), p.edgeSigma)
                Imgproc.threshold(fg, fg, 127.0, 255.0, Imgproc.THRESH_BINARY)
            }
            return fg
        }

        /** The drawing under (or nearest to) a tap; else the enclosed paper area under it. */
        fun autoAt(x: Double, y: Double, searchRadius: Int): Mat {
            val labels = autoLabels ?: labelsOf(auto, 8).also { autoLabels = it }
            val cx = x.roundToInt().coerceIn(0, w - 1)
            val cy = y.roundToInt().coerceIn(0, h - 1)
            var best = labels.at(cx, cy)
            if (best == 0) {
                var bestD = Long.MAX_VALUE
                val xa = max(0, cx - searchRadius)
                val xb = min(w - 1, cx + searchRadius)
                val row = IntArray(xb - xa + 1)
                for (yy in max(0, cy - searchRadius)..min(h - 1, cy + searchRadius)) {
                    labels.mat.get(yy, xa, row)
                    for (xx in xa..xb) {
                        val l = row[xx - xa]
                        if (l == 0) continue
                        val d = (xx - cx).toLong() * (xx - cx) + (yy - cy).toLong() * (yy - cy)
                        if (d < bestD) { bestD = d; best = l }
                    }
                }
            }
            if (best != 0) return labels.maskOf { it == best }
            val (pl, enclosed) = paperAnalysis()
            val l = pl.at(cx, cy)
            if (l != 0 && enclosed[l]) return pl.maskOf { it == l }
            return Mat.zeros(h, w, CvType.CV_8UC1)
        }

        /** Whole ink elements (connected strokes) touched by [stroke]. */
        fun elements(stroke: Mat): Mat {
            val labels = inkLabels ?: labelsOf(ink, 8).also { inkLabels = it }
            val keep = labels.touching(stroke)
            return labels.maskOf { keep[it] }
        }

        /** Paper only: enclosed white areas touched by [stroke] plus paper pixels under it. */
        fun whiteSpace(stroke: Mat): Mat {
            val (pl, enclosed) = paperAnalysis()
            val touched = pl.touching(stroke)
            // enclosed paper areas touched, plus paper pixels under the brush
            val out = pl.maskOf { touched[it] && enclosed[it] }
            val under = Mat()
            Core.bitwise_and(paper, stroke, under)
            Core.bitwise_or(out, under, out)
            under.release()
            return out
        }

        /**
         * Refine brush: every non-ink pixel under [stroke], judged per pixel on the raw ink
         * (no gap closing, no connectivity), so it works in corners only a few pixels wide.
         */
        fun refine(stroke: Mat): Mat {
            val out = Mat()
            Core.bitwise_not(rawInk, out)
            Core.bitwise_and(out, stroke, out)
            return out
        }

        /**
         * Refine brush optimized for lines: the line under [stroke] found by its contrast and
         * smoothed along its own direction.
         *  1. contrast: ink and paper level under the brush (darkest / brightest 5 %) map every
         *     pixel to "how much line" (0..1);
         *  2. direction: a structure tensor gives the line's direction everywhere;
         *  3. each pixel is averaged with samples along that direction, following the curve
         *     (line integral). Bumps, dents and specks are short in that direction and average
         *     away; the line is constant along it, so its width and position (curves too) stay;
         *  4. the half level of the result is the new line edge. Blobs completely inside the
         *     brush are specks.
         * @return [LineRepair.line] = the line with the brushed part rebuilt (whole image),
         *   [LineRepair.specks] = ink under the brush outside the rebuilt line.
         */
        fun refineLines(stroke: Mat): LineRepair {
            val bb = Imgproc.boundingRect(stroke)
            if (bb.width == 0 || bb.height == 0) {
                return LineRepair(rawInk.clone(), Mat.zeros(h, w, CvType.CV_8UC1))
            }
            val sd = Mat()
            val sSub = stroke.submat(bb)
            Imgproc.distanceTransform(sSub, sd, Imgproc.DIST_L2, 3)
            sSub.release()
            val radius = max(2.0, Core.minMaxLoc(sd).maxVal)
            sd.release()

            // smoothing length along the line: long enough to bridge bumps, short enough for curves
            val len = (radius * 0.9).coerceIn(4.0, 28.0)
            val margin = (radius + len + 6).roundToInt()
            val x0 = max(0, bb.x - margin)
            val y0 = max(0, bb.y - margin)
            val x1 = min(w, bb.x + bb.width + margin)
            val y1 = min(h, bb.y + bb.height + margin)
            val roi = Rect(x0, y0, x1 - x0, y1 - y0)
            val rw = roi.width
            val rh = roi.height
            val rn = rw * rh

            // 1. "how much line" from the contrast under the brush
            val colRoi = flat.submat(roi)
            val gray = Mat()
            Imgproc.cvtColor(colRoi, gray, Imgproc.COLOR_RGB2GRAY)
            colRoi.release()
            Core.pow(gray, 1.0 / 2.2, gray) // perceptual: line edges sit where they look
            val lum = FloatArray(rn).also { gray.get(0, 0, it) }
            gray.release()
            val stRoi = stroke.submat(roi)
            val st = ByteArray(rn).also { stRoi.get(0, 0, it) }
            val under = ArrayList<Float>()
            for (i in 0 until rn) if (st[i].toInt() != 0) under += lum[i]
            under.sort()
            val ink = under[(under.size * 0.05f).toInt().coerceAtMost(under.size - 1)]
            val paper = under[(under.size * 0.95f).toInt().coerceAtMost(under.size - 1)]
            val inkRoi = rawInk.submat(roi)
            if (paper - ink < 0.12f) {
                // no line contrast under the brush: leave everything as it is
                stRoi.release(); inkRoi.release()
                return LineRepair(rawInk.clone(), Mat.zeros(h, w, CvType.CV_8UC1))
            }
            val pv = FloatArray(rn) { i -> ((paper - lum[i]) / (paper - ink)).coerceIn(0f, 1f) }
            val pm = Mat(rh, rw, CvType.CV_32F).apply { put(0, 0, pv) }
            Imgproc.GaussianBlur(pm, pm, Size(0.0, 0.0), 0.8)

            // 2. direction: structure tensor of the line field
            val gx = Mat(); val gy = Mat()
            Imgproc.Sobel(pm, gx, CvType.CV_32F, 1, 0, 3)
            Imgproc.Sobel(pm, gy, CvType.CV_32F, 0, 1, 3)
            val jxx = Mat(); val jxy = Mat(); val jyy = Mat()
            Core.multiply(gx, gx, jxx); Core.multiply(gx, gy, jxy); Core.multiply(gy, gy, jyy)
            gx.release(); gy.release()
            val ts = max(2.0, radius * 0.35)
            for (m in listOf(jxx, jxy, jyy)) Imgproc.GaussianBlur(m, m, Size(0.0, 0.0), ts)
            val axx = FloatArray(rn).also { jxx.get(0, 0, it) }
            val axy = FloatArray(rn).also { jxy.get(0, 0, it) }
            val ayy = FloatArray(rn).also { jyy.get(0, 0, it) }
            jxx.release(); jxy.release(); jyy.release()
            // tangent field in double-angle form (tangent = perpendicular to the dominant gradient):
            // can be interpolated between pixels, so the integral follows the line smoothly
            // instead of jumping with every pixel (which made the result jagged)
            val c2 = FloatArray(rn) { i -> ayy[i] - axx[i] }
            val s2 = FloatArray(rn) { i -> -2f * axy[i] }
            val field = FloatArray(rn).also { pm.get(0, 0, it) }
            pm.release()

            fun sample(a: FloatArray, x: Float, y: Float): Float {
                val xi = x.toInt().coerceIn(0, rw - 2)
                val yi = y.toInt().coerceIn(0, rh - 2)
                val fx = (x - xi).coerceIn(0f, 1f)
                val fy = (y - yi).coerceIn(0f, 1f)
                val i = yi * rw + xi
                return (a[i] * (1 - fx) + a[i + 1] * fx) * (1 - fy) + (a[i + rw] * (1 - fx) + a[i + rw + 1] * fx) * fy
            }

            // 3. line integral along the direction field (both ways), Gaussian weighted
            val steps = len.roundToInt()
            val sigma = len / 2.0
            val wts = FloatArray(steps + 1) { k -> kotlin.math.exp(-(k * k) / (2 * sigma * sigma)).toFloat() }
            val ring = Mat()
            Imgproc.dilate(stRoi, ring, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(5.0, 5.0)))
            val near = ByteArray(rn).also { ring.get(0, 0, it) }
            ring.release()
            /** Unit tangent from double-angle components, or null where there is no direction. */
            fun tangent(c: Float, s: Float, into: FloatArray): Boolean {
                val r = kotlin.math.sqrt(c * c + s * s)
                if (r < 1e-6f) return false
                val cn = c / r
                into[0] = kotlin.math.sqrt(((1 + cn) / 2).coerceAtLeast(0f))
                into[1] = kotlin.math.sqrt(((1 - cn) / 2).coerceAtLeast(0f)) * (if (s < 0) -1f else 1f)
                return true
            }

            val out = ByteArray(rn)
            val avg = FloatArray(rn)
            val t = FloatArray(2)
            for (y in 0 until rh) for (x in 0 until rw) {
                val i = y * rw + x
                if (near[i].toInt() == 0) continue
                var sum = field[i] * wts[0]
                var wsum = wts[0]
                if (tangent(c2[i], s2[i], t)) {
                    val t0x = t[0]; val t0y = t[1]
                    for (dir in intArrayOf(1, -1)) {
                        var px = x.toFloat(); var py = y.toFloat()
                        var dx = t0x * dir; var dy = t0y * dir
                        for (k in 1..steps) {
                            px += dx; py += dy
                            if (px < 0 || py < 0 || px > rw - 1 || py > rh - 1) break
                            sum += sample(field, px, py) * wts[k]
                            wsum += wts[k]
                            // follow the curve: direction interpolated here, kept pointing forward
                            if (tangent(sample(c2, px, py), sample(s2, px, py), t)) {
                                var nx = t[0]; var ny = t[1]
                                if (nx * dx + ny * dy < 0) { nx = -nx; ny = -ny }
                                dx = nx; dy = ny
                            }
                        }
                    }
                }
                // 4. half level = the edge
                avg[i] = sum / wsum
                if (avg[i] >= 0.5f) out[i] = -1
            }
            val line = Mat(rh, rw, CvType.CV_8UC1).apply { put(0, 0, out) }

            // blobs completely inside the brush are specks (a line runs out of it)
            val outsideBrush = Mat()
            Core.bitwise_not(stRoi, outsideBrush)
            val inkOut = Mat()
            Core.bitwise_and(inkRoi, outsideBrush, inkOut)
            val both = Mat()
            Core.bitwise_or(line, inkOut, both)
            val cc = Mat()
            val count = Imgproc.connectedComponents(both, cc, 8, CvType.CV_32S)
            val ccv = IntArray(rn).also { cc.get(0, 0, it) }
            cc.release(); both.release()
            val ob = ByteArray(rn).also { inkOut.get(0, 0, it) }
            val touches = BooleanArray(count)
            for (i in 0 until rn) if (ob[i].toInt() != 0) touches[ccv[i]] = true
            for (i in 0 until rn) if (out[i].toInt() != 0 && !touches[ccv[i]]) out[i] = 0
            line.put(0, 0, out)
            outsideBrush.release(); inkOut.release()

            // anti-aliased line: the smoothed level ramped around the half level (sub-pixel edge),
            // only next to the kept line (removed specks stay gone)
            val keptNear = Mat()
            Imgproc.dilate(line, keptNear, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
            val kn = ByteArray(rn).also { keptNear.get(0, 0, it) }
            keptNear.release()
            val cov = ByteArray(rn) { i ->
                if (kn[i].toInt() == 0) 0
                else (((avg[i] - 0.5f) * 3.5f + 0.5f).coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            }
            val soft = Mat.zeros(h, w, CvType.CV_8UC1)
            soft.submat(roi).let { it.put(0, 0, cov); it.release() }

            // full-size line: rebuilt inside the brush, the ink as it is elsewhere
            val full = rawInk.clone()
            val fullRoi = full.submat(roi)
            val keepOut = Mat()
            Core.bitwise_not(stRoi, keepOut)
            Core.bitwise_and(inkRoi, keepOut, keepOut)
            val inBrush = Mat()
            Core.bitwise_and(line, stRoi, inBrush)
            Core.bitwise_or(keepOut, inBrush, keepOut)
            keepOut.copyTo(fullRoi)
            listOf(keepOut, inBrush, line, fullRoi, stRoi, inkRoi).forEach { it.release() }

            val specks = Mat()
            Core.subtract(rawInk, full, specks)
            Core.bitwise_and(specks, stroke, specks)
            return LineRepair(full, specks, soft)
        }

        /**
         * Selection with the line under [stroke] repaired ([refineLines]): selected parts under the
         * brush that are not the cleaned line and reach the transparent area without crossing it
         * (specks, bumps on the outside of the outline) are removed; the cleaned line is added
         * (small dents filled). The inside of the outline is never touched.
         */
        fun lineRepair(cur: Mat, stroke: Mat): Mat {
            val rep = refineLines(stroke)
            val barrier = rep.line.clone()
            val notCur = Mat()
            Core.bitwise_not(cur, notCur)
            val loose = Mat()
            Core.bitwise_and(cur, stroke, loose)
            Core.subtract(loose, barrier, loose)
            val remove = reachedFrom(notCur, loose)
            val out = Mat()
            Core.subtract(cur, remove, out)
            val add = Mat()
            Core.bitwise_and(rep.line, stroke, add)
            Core.bitwise_or(out, add, out)
            listOf(barrier, notCur, loose, remove, add).forEach { it.release() }
            rep.close()
            return out
        }

        /**
         * Aggressive cleanup for drawings with black outlines around the colors:
         *  1. keep only what the (gap-bridged) dark outlines enclose -> color splats and paper
         *     outside the outline disappear;
         *  2. remove narrow paper slivers that are only "enclosed" because a gap was bridged
         *     (they connect to the outside through raw paper), e.g. between an arm and the body;
         *  3. drop leftover specks.
         * Wide enclosed paper (e.g. a white body with an open outline) is kept.
         * [inner]: holes inside the selection count as "outside" too, so splats and slivers
         * along the edges of holes are cleaned the same way.
         */
        fun outlineCleanup(cur: Mat, inner: Boolean = false): Mat {
            // transparent areas enclosed by the selection (not connected to the image border)
            val holes: Mat? = if (!inner) null else {
                val notCur = Mat(); Core.bitwise_not(cur, notCur)
                val out = connectedToBorder(notCur)
                Core.subtract(notCur, out, notCur)
                out.release()
                if (Core.countNonZero(notCur) == 0) { notCur.release(); null } else notCur
            }
            /** [m] pixels connected to the image border, or (inner) to a hole. */
            fun reachOutside(m: Mat): Mat {
                val r = connectedToBorder(m)
                if (holes != null) {
                    val fromHoles = reachedFrom(holes, m)
                    Core.bitwise_or(r, fromHoles, r)
                    fromHoles.release()
                }
                return r
            }
            // 1. dark outline (neutral dark + very dark colored ink), gaps bridged
            val dark = darkMask(flat, p.tolerance, anyHueBelow = 0.38)
            val protect = outlineProtect(dark)
            val closed = if (p.gapRadius >= 1f) closeByDistance(dark, p.gapRadius) else dark.clone()
            val open = Mat()
            Core.bitwise_not(closed, open)
            closed.release()
            val outside = reachOutside(open)
            open.release()
            val res = Mat()
            Core.bitwise_not(outside, res)
            outside.release()
            // dark strokes themselves always stay (hatching inside an open outline, ...), including
            // where a speck covers the line and its soft edge
            Core.bitwise_or(res, protect, res)
            Core.bitwise_and(res, cur, res)

            // 2. narrow paper slivers connected to the outside through raw paper
            val rawPaper = Mat()
            Core.bitwise_not(rawInk, rawPaper)
            val notRes = Mat()
            Core.bitwise_not(res, notRes)
            val through = Mat()
            Core.bitwise_or(rawPaper, notRes, through)
            notRes.release()
            val reach = reachOutside(through)
            through.release()
            holes?.release()
            val cand = Mat()
            Core.bitwise_and(res, rawPaper, cand)
            Core.bitwise_and(cand, reach, cand)
            reach.release(); rawPaper.release()
            val rn = max(2.0, p.gapRadius * 0.6)
            val wide = openByDistance(cand, rn.toFloat())
            Core.subtract(cand, wide, cand) // = narrow parts
            Core.subtract(cand, protect, cand)
            Core.subtract(res, cand, res)
            cand.release(); wide.release()

            // 3. small leftovers that are not dark strokes (color splats, paper crumbs)
            val labels = Mat(); val stats = Mat(); val cent = Mat()
            val count = Imgproc.connectedComponentsWithStats(res, labels, stats, cent, 8, CvType.CV_32S)
            if (count > 1) {
                val lab = Labels(labels, count)
                val darkCount = lab.countIn(protect)
                val minArea = max(8, (n * 0.002f).roundToInt())
                val remove = BooleanArray(count) { i ->
                    val area = stats.get(i, Imgproc.CC_STAT_AREA)[0].toInt()
                    i > 0 && area < minArea && darkCount[i] < area / 2
                }
                if (remove.any { it }) {
                    val gone = lab.maskOf { remove[it] }
                    Core.subtract(res, gone, res)
                    gone.release()
                }
            }
            listOf(labels, stats, cent, dark, protect).forEach { it.release() }
            return res
        }

        /**
         * Cleanup brush: a gentle, local outline cleanup. Only removes, only inside [stroke]:
         *  - selected non-outline pixels under the brush that connect to the already transparent
         *    area *without crossing a (gap-bridged) outline* and *without leaving the stroke*
         *    -> color splats / paper outside the outline go, but a leak through an outline gap can
         *    never run off into the drawing's interior. Very dark colored lines (brown, dark blue)
         *    count as outline too;
         *  - narrow raw-paper slivers (judged on the whole image) that lie *between* outline parts
         *    (close to dark lines) and touch the transparent area;
         *  - finally small bites along the new edge are filled back (closing), so the edge stays
         *    smooth instead of dented.
         * Dark strokes are never removed.
         */
        fun brushCleanup(cur: Mat, stroke: Mat): Mat {
            val dark = darkMask(flat, p.tolerance, anyHueBelow = 0.38)
            val protect = outlineProtect(dark)
            val closed = if (p.gapRadius >= 1f) closeByDistance(dark, p.gapRadius) else dark.clone()
            val notCur = Mat(); Core.bitwise_not(cur, notCur)

            // 1. splats: flood from the transparent area through stroke minus outline
            val passable = Mat()
            Core.bitwise_not(closed, passable)
            Core.bitwise_and(passable, stroke, passable)
            Core.bitwise_and(passable, cur, passable)
            val remove = reachedFrom(notCur, passable)

            // 2. narrow raw-paper slivers between outline parts
            val rawPaper = Mat(); Core.bitwise_not(rawInk, rawPaper)
            val cand = Mat(); Core.bitwise_and(rawPaper, cur, cand)
            val rn = max(1.5, p.gapRadius * 0.3)
            val wide = openByDistance(cand, rn.toFloat())
            Core.subtract(cand, wide, cand)          // narrow paper only
            // ...and only right next to dark lines (a real gap between outline parts)
            val notDark = Mat(); Core.bitwise_not(dark, notDark)
            val dist = Mat()
            Imgproc.distanceTransform(notDark, dist, Imgproc.DIST_L2, 3)
            val nearDark = Mat()
            Imgproc.threshold(dist, nearDark, rn * 2.0, 255.0, Imgproc.THRESH_BINARY_INV)
            nearDark.convertTo(nearDark, CvType.CV_8UC1)
            Core.bitwise_and(cand, nearDark, cand)
            Core.bitwise_and(cand, stroke, cand)
            val slivers = reachedFrom(notCur, cand)
            Core.bitwise_or(remove, slivers, remove)
            Core.subtract(remove, protect, remove)

            val out = Mat()
            Core.subtract(cur, remove, out)

            // 3. fill back small bites: closing of the result, only where something was removed
            val rc = max(2.0, min(w, h) * 0.005)
            val smooth = closeByDistance(out, rc.toFloat())
            Core.bitwise_and(smooth, remove, smooth)
            Core.bitwise_or(out, smooth, out)

            listOf(dark, protect, closed, notCur, passable, rawPaper, cand, wide, notDark, dist, nearDark, slivers, remove, smooth)
                .forEach { it.release() }
            return out
        }

        /**
         * What the cleanup tools must never remove: the dark outline including the parts where a
         * colored speck covers or touches it. Those pixels are dark but colorful, so they fail the
         * neutral "black line" test; here every *dark-valued* pixel (any hue, brightest channel
         * below ~0.5) that is connected to the black line counts as line. Bright specks and paper
         * are not dark-valued, so they are still removed and no paper gap gets bridged.
         * Plus a 1 px rim for the line's soft (anti-aliased) edge.
         */
        private fun outlineProtect(dark: Mat): Mat {
            val darkish = valueBelow(flat, 0.52 - 0.12 * p.tolerance)
            val line = reachedFrom(dark, darkish)
            darkish.release()
            Core.bitwise_or(line, dark, line)
            val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(3.0, 3.0))
            Imgproc.dilate(line, line, k)
            k.release()
            return line
        }

        /** Pixels of [through] 4-connected (via [through]) to a pixel of [seed]. */
        private fun reachedFrom(seed: Mat, through: Mat): Mat {
            val both = Mat(); Core.bitwise_or(seed, through, both)
            val labels = labelsOf(both, 4)
            both.release()
            val hit = labels.touching(seed)
            val out = labels.maskOf { hit[it] }
            labels.release()
            Core.bitwise_and(out, through, out)
            return out
        }

        /** 255 where [m] is 255 and 4-connected to the image border. */
        private fun connectedToBorder(m: Mat): Mat {
            val padded = Mat()
            Core.copyMakeBorder(m, padded, 1, 1, 1, 1, Core.BORDER_CONSTANT, Scalar(255.0))
            val floodMask = Mat.zeros(h + 4, w + 4, CvType.CV_8UC1)
            Imgproc.floodFill(padded, floodMask, Point(0.0, 0.0), Scalar(128.0), Rect(), Scalar(0.0), Scalar(0.0), 4)
            floodMask.release()
            val inner = padded.submat(1, h + 1, 1, w + 1)
            val out = Mat()
            Core.compare(inner, Scalar(128.0), out, Core.CMP_EQ)
            inner.release(); padded.release()
            return out
        }

        fun polygonMask(poly: List<Point>?): Mat {
            val m = Mat.zeros(h, w, CvType.CV_8UC1)
            if (poly != null && poly.size >= 3) {
                val mp = MatOfPoint(*poly.toTypedArray())
                Imgproc.fillPoly(m, listOf(mp), Scalar(255.0))
                mp.release()
            } else {
                m.setTo(Scalar(255.0))
            }
            return m
        }

        private fun paperAnalysis(): Pair<Labels, BooleanArray> {
            val pl = paperLabels ?: labelsOf(paper, 4).also { paperLabels = it }
            val enc = paperEnclosed ?: run {
                // areas touching the image border are not enclosed
                val e = BooleanArray(pl.count) { true }
                e[0] = false
                val row = IntArray(w)
                pl.mat.get(0, 0, row); for (l in row) e[l] = false
                pl.mat.get(h - 1, 0, row); for (l in row) e[l] = false
                for (y in 0 until h) { e[pl.at(0, y)] = false; e[pl.at(w - 1, y)] = false }
                e
            }.also { paperEnclosed = it }
            return pl to enc
        }

        override fun close() {
            ink.release(); rawInk.release(); paper.release(); autoMask?.release()
            autoLabels?.release(); inkLabels?.release(); paperLabels?.release()
        }
    }

    /** Binary mask -> anti-aliased alpha (new Mat). */
    fun antiAlias(bin: Mat): Mat = Mat().also { Imgproc.GaussianBlur(bin, it, Size(0.0, 0.0), 0.8) }

    /**
     * Morphological closing with a round structuring element of radius [r], computed with two
     * distance transforms: O(pixels) no matter how large r is, so even sketchy outlines with big
     * gaps can be bridged quickly. Returns a new 8UC1 mask.
     */
    fun closeByDistance(mask: Mat, r: Float): Mat = closeByDistanceImpl(mask, r)

    /**
     * Morphological opening with a round element of radius [r] (removes parts narrower than 2r),
     * via two distance transforms: O(pixels) for any r. Returns a new 8UC1 mask.
     */
    fun openByDistance(mask: Mat, r: Float): Mat {
        val d1 = Mat()
        Imgproc.distanceTransform(mask, d1, Imgproc.DIST_L2, 5)        // distance to the outside
        val eroded = Mat()
        Imgproc.threshold(d1, eroded, r.toDouble(), 255.0, Imgproc.THRESH_BINARY)
        eroded.convertTo(eroded, CvType.CV_8UC1)
        val inv = Mat()
        Core.bitwise_not(eroded, inv)
        val d2 = Mat()
        Imgproc.distanceTransform(inv, d2, Imgproc.DIST_L2, 5)          // distance to the eroded core
        val opened = Mat()
        Imgproc.threshold(d2, opened, r.toDouble(), 255.0, Imgproc.THRESH_BINARY_INV)
        opened.convertTo(opened, CvType.CV_8UC1)
        Core.bitwise_and(opened, mask, opened)
        listOf(d1, eroded, inv, d2).forEach { it.release() }
        return opened
    }

    private fun closeByDistanceImpl(mask: Mat, r: Float): Mat {
        val inv = Mat()
        Core.bitwise_not(mask, inv)
        val d1 = Mat()
        Imgproc.distanceTransform(inv, d1, Imgproc.DIST_L2, 5)          // distance to the ink
        val dilated = Mat()
        Imgproc.threshold(d1, dilated, r.toDouble(), 255.0, Imgproc.THRESH_BINARY_INV)
        dilated.convertTo(dilated, CvType.CV_8UC1)
        val d2 = Mat()
        Imgproc.distanceTransform(dilated, d2, Imgproc.DIST_L2, 5)      // distance to outside of dilation
        val closed = Mat()
        Imgproc.threshold(d2, closed, r.toDouble(), 255.0, Imgproc.THRESH_BINARY)
        closed.convertTo(closed, CvType.CV_8UC1)
        listOf(inv, d1, dilated, d2).forEach { it.release() }
        return closed
    }

    /**
     * 255 where the flattened image is a neutral dark stroke (black / gray marker), not colorful ink.
     * With [anyHueBelow] > 0, pixels darker than that (luma 0..1) count regardless of their color.
     */
    fun darkMask(flatLin: Mat, tolerance: Float, anyHueBelow: Double = 0.0): Mat {
        val g = Mat()
        Core.min(flatLin, Scalar(1.0, 1.0, 1.0), g)
        Core.max(g, Scalar(0.0, 0.0, 0.0), g)
        Core.pow(g, 1.0 / LinearColor.GAMMA, g)
        val gray = Mat()
        Imgproc.cvtColor(g, gray, Imgproc.COLOR_RGB2GRAY)
        val ch = ArrayList<Mat>(3)
        Core.split(g, ch)
        g.release()
        val mx = Mat(); val mn = Mat()
        Core.max(ch[0], ch[1], mx); Core.max(mx, ch[2], mx)
        Core.min(ch[0], ch[1], mn); Core.min(mn, ch[2], mn)
        ch.forEach { it.release() }
        val out = Mat()
        // tolerance 0.5 -> luma < 0.57; less paper tolerance = lighter grays count as outline
        Core.compare(gray, Scalar(0.72 - 0.30 * tolerance), out, Core.CMP_LT)
        // neutral: (mx - mn) < 0.3 * mx
        val diff = Mat(); Core.subtract(mx, mn, diff)
        Core.multiply(mx, Scalar(0.30), mx)
        val neutral = Mat(); Core.compare(diff, mx, neutral, Core.CMP_LT)
        Core.bitwise_and(out, neutral, out)
        if (anyHueBelow > 0.0) {
            // very dark lines count whatever their hue (dark brown / blue outlines)
            val deep = Mat()
            Core.compare(gray, Scalar(anyHueBelow), deep, Core.CMP_LT)
            Core.bitwise_or(out, deep, out)
            deep.release()
        }
        listOf(gray, mx, mn, diff, neutral).forEach { it.release() }
        return out
    }

    /**
     * Suggested crop around the drawing: bounding box of the ink (on a small, light-corrected
     * copy) ignoring specks and anything touching the image border (table, paper edges),
     * plus a margin. Normalized (l, t, r, b), or null if nothing was found.
     */
    fun suggestCrop(bmp: android.graphics.Bitmap): FloatArray? {
        val small = com.subspace.stickercreator.image.BitmapIO.scaleToMax(bmp, 512)
        val lin = LinearColor.bitmapToLinear(small)
        val illum = PaperIllumination.estimate(lin)
        val flat = PaperIllumination.flatten(lin, illum, 1f)
        val ink = inkMask(flat, 0.5f)
        lin.release(); illum.release(); flat.release()
        val w = ink.cols(); val h = ink.rows()
        val labels = Mat(); val stats = Mat(); val cent = Mat()
        val count = Imgproc.connectedComponentsWithStats(ink, labels, stats, cent, 8, CvType.CV_32S)
        val minArea = (w * h * 0.0005).coerceAtLeast(6.0)
        var l = w; var t = h; var r = -1; var b = -1
        for (i in 1 until count) {
            val x = stats.get(i, Imgproc.CC_STAT_LEFT)[0].toInt()
            val y = stats.get(i, Imgproc.CC_STAT_TOP)[0].toInt()
            val cw = stats.get(i, Imgproc.CC_STAT_WIDTH)[0].toInt()
            val ch = stats.get(i, Imgproc.CC_STAT_HEIGHT)[0].toInt()
            val area = stats.get(i, Imgproc.CC_STAT_AREA)[0]
            if (area < minArea) continue
            if (x <= 1 || y <= 1 || x + cw >= w - 1 || y + ch >= h - 1) continue
            l = min(l, x); t = min(t, y); r = max(r, x + cw); b = max(b, y + ch)
        }
        listOf(ink, labels, stats, cent).forEach { it.release() }
        if (r < 0) return null
        val m = 0.05f * max(r - l, b - t)
        return floatArrayOf(
            ((l - m) / w).coerceIn(0f, 1f), ((t - m) / h).coerceIn(0f, 1f),
            ((r + m) / w).coerceIn(0f, 1f), ((b + m) / h).coerceIn(0f, 1f),
        )
    }

    /** 255 where the brightest channel (gamma space, 0..1) of the flattened image is below [thr]: dark in any hue. */
    fun valueBelow(flatLin: Mat, thr: Double): Mat {
        val g = Mat()
        Core.min(flatLin, Scalar(1.0, 1.0, 1.0), g)
        Core.max(g, Scalar(0.0, 0.0, 0.0), g)
        Core.pow(g, 1.0 / LinearColor.GAMMA, g)
        val ch = ArrayList<Mat>(3)
        Core.split(g, ch)
        g.release()
        val mx = Mat()
        Core.max(ch[0], ch[1], mx); Core.max(mx, ch[2], mx)
        ch.forEach { it.release() }
        val out = Mat()
        Core.compare(mx, Scalar(thr), out, Core.CMP_LT)
        mx.release()
        return out
    }

    /** 255 where the flattened image is not paper-like (dark or colorful). */
    fun inkMask(flatLin: Mat, tolerance: Float): Mat {
        // Work in gamma space for perceptual thresholds.
        val g = Mat()
        Core.min(flatLin, Scalar(1.0, 1.0, 1.0), g)
        Core.max(g, Scalar(0.0, 0.0, 0.0), g)
        Core.pow(g, 1.0 / LinearColor.GAMMA, g)
        val ch = ArrayList<Mat>(3)
        Core.split(g, ch)
        g.release()
        val mx = Mat(); val mn = Mat()
        Core.max(ch[0], ch[1], mx); Core.max(mx, ch[2], mx)
        Core.min(ch[0], ch[1], mn); Core.min(mn, ch[2], mn)
        ch.forEach { it.release() }

        val vThr = 0.88 - 0.25 * tolerance
        val sThr = 0.10 + 0.25 * tolerance
        val dark = Mat()
        Core.compare(mx, Scalar(vThr), dark, Core.CMP_LT)
        // saturation = (mx - mn) / mx  >  sThr   <=>   mx - mn > sThr * mx
        val diff = Mat()
        Core.subtract(mx, mn, diff)
        val scaled = Mat()
        Core.multiply(mx, Scalar(sThr), scaled)
        val colorful = Mat()
        Core.compare(diff, scaled, colorful, Core.CMP_GT)
        val ink = Mat()
        Core.bitwise_or(dark, colorful, ink)
        listOf(mx, mn, dark, diff, scaled, colorful).forEach { it.release() }
        return ink
    }

    /** Removes components smaller (keepLarge=true) or larger-or-equal (keepLarge=false) than [minArea]. In place. */
    private fun removeComponents(mask: Mat, minArea: Int, keepLarge: Boolean) {
        val labels = Mat(); val stats = Mat(); val centroids = Mat()
        val count = Imgproc.connectedComponentsWithStats(mask, labels, stats, centroids, 8, CvType.CV_32S)
        if (count > 1) {
            val remove = BooleanArray(count)
            var any = false
            for (i in 1 until count) {
                val area = stats.get(i, Imgproc.CC_STAT_AREA)[0].toInt()
                remove[i] = if (keepLarge) area < minArea else area >= minArea
                any = any or remove[i]
            }
            if (any) {
                val gone = Labels(labels, count).maskOf { remove[it] }
                Core.subtract(mask, gone, mask)
                gone.release()
            }
        }
        labels.release(); stats.release(); centroids.release()
    }

    /**
     * Smooth round sticker border of [radiusPx] around [mask] (8UC1), including the mask area.
     * @param bridgePx fills slits and inner corners narrower than ~2x this (closing of the shape):
     *   cleaner contour, sturdier physical stickers
     * @param fillInside fills every transparent area the sticker shape encloses
     */
    fun border(mask: Mat, radiusPx: Float, bridgePx: Float = 0f, fillInside: Boolean = false): Mat {
        if (radiusPx < 0.5f && bridgePx < 0.5f && !fillInside) {
            return Mat.zeros(mask.rows(), mask.cols(), CvType.CV_8UC1) // no border at all
        }
        val shaped = if (bridgePx < 0.5f && !fillInside) roundBorder(mask, radiusPx) else {
            val b = roundBorder(mask, radiusPx)
            val bin = Mat()
            Imgproc.threshold(b, bin, 127.0, 255.0, Imgproc.THRESH_BINARY)
            b.release()
            var shape = bin
            if (bridgePx >= 0.5f) {
                shape = closeByDistance(bin, bridgePx)
                bin.release()
            }
            if (fillInside) {
                val open = Mat()
                Core.bitwise_not(shape, open)
                val outside = floodFromBorder(open)
                open.release()
                Core.bitwise_not(outside, shape)
                outside.release()
            }
            antiAlias(shape).also { shape.release() }
        }
        Core.max(shaped, mask, shaped)
        return shaped
    }

    /** 255 where [m] is 255 and 4-connected to the image border. */
    private fun floodFromBorder(m: Mat): Mat {
        val h = m.rows(); val w = m.cols()
        val padded = Mat()
        Core.copyMakeBorder(m, padded, 1, 1, 1, 1, Core.BORDER_CONSTANT, Scalar(255.0))
        val floodMask = Mat.zeros(h + 4, w + 4, CvType.CV_8UC1)
        Imgproc.floodFill(padded, floodMask, Point(0.0, 0.0), Scalar(128.0), Rect(), Scalar(0.0), Scalar(0.0), 4)
        floodMask.release()
        val inner = padded.submat(1, h + 1, 1, w + 1)
        val out = Mat()
        Core.compare(inner, Scalar(128.0), out, Core.CMP_EQ)
        inner.release(); padded.release()
        return out
    }

    private fun roundBorder(mask: Mat, radiusPx: Float): Mat {
        val out = Mat()
        if (radiusPx < 0.5f) {
            mask.copyTo(out)
            return out
        }
        val bin = Mat()
        Imgproc.threshold(mask, bin, 127.0, 255.0, Imgproc.THRESH_BINARY_INV)
        val dist = Mat()
        // distance from every pixel to the nearest foreground (zero in `bin`) pixel
        Imgproc.distanceTransform(bin, dist, Imgproc.DIST_L2, 5)
        // alpha = clamp(r + 0.5 - d, 0, 1) * 255  (1px anti-aliased edge)
        dist.convertTo(out, CvType.CV_8UC1, -255.0, (radiusPx + 0.5) * 255.0)
        Core.max(out, mask, out)
        bin.release(); dist.release()
        return out
    }
}
