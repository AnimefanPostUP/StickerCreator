package com.subspace.stickercreator.scan

import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.util.stream.IntStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Glare removal by per-pixel robust stacking, with the reference as the master image.
 *
 * Glare (reflections on paper, marker or paint) only ever makes a pixel *brighter*. For every
 * pixel the frames covering it are compared by brightness:
 *  - center = lower median of the frame values (2 frames: the darker one),
 *  - frames brighter than center + threshold are glare and are dropped completely,
 *  - frames far darker than it (misalignment, shadow of the hand) are dropped too.
 *
 * The reference (frame 0, typically a high-resolution detail burst) is kept wherever it is not
 * the bright outlier, so its detail is not averaged away; only where it has glare is it replaced
 * by the weighted mean of the frames that passed. The replacement mask is feathered so
 * no seams appear. Unlike a weighted average, a frame contributes nothing at its glare spots, so
 * more shots never add glare.
 *
 * Frames are kept compactly in native memory: the flat-fielded image as 8-bit gamma of
 * value / [RANGE], the coverage mask and an optional 8-bit sharpness map.
 */
class RobustStack(val width: Int, val height: Int) : AutoCloseable {

    class Frame(val id: Int, val flat8: Mat, val valid: Mat?, val weight: Float, val detail8: Mat?) {
        fun release() { flat8.release(); valid?.release(); detail8?.release() }
    }

    private val frames = ArrayList<Frame>()
    val size get() = frames.size
    val ids get() = frames.map { it.id }

    /** The first frame added is the reference. */
    fun add(f: Frame) { frames += f }

    fun remove(id: Int) {
        frames.removeAll { (it.id == id).also { m -> if (m) it.release() } }
    }

    /**
     * @param strength 0..1 glare rejection (0 = plain weighted average of all frames)
     * @return 32FC3 linear, flat-fielded (paper = 1)
     */
    fun result(strength: Float): Mat {
        val k = frames.size
        val robust = Mat(height, width, CvType.CV_32FC3)
        val replace = Mat(height, width, CvType.CV_32FC1) // 1 = reference rejected here
        val rowsPerStrip = 32
        val strips = (height + rowsPerStrip - 1) / rowsPerStrip
        val tolMul = 2.0f - 1.5f * strength.coerceIn(0f, 1f)
        val reject = strength > 0.03f
        IntStream.range(0, strips).parallel().forEach { s ->
            val y0 = s * rowsPerStrip
            val rows = min(rowsPerStrip, height - y0)
            val m = rows * width
            val px = Array(k) { ByteArray(m * 3) }
            val vd = Array(k) { ByteArray(m) }
            val dt = Array(k) { ByteArray(m) }
            for (j in 0 until k) {
                val f = frames[j]
                f.flat8.submat(y0, y0 + rows, 0, width).let { sub -> sub.get(0, 0, px[j]); sub.release() }
                if (f.valid != null) f.valid.submat(y0, y0 + rows, 0, width).let { sub -> sub.get(0, 0, vd[j]); sub.release() }
                else vd[j].fill(-1)
                f.detail8?.submat(y0, y0 + rows, 0, width)?.let { sub -> sub.get(0, 0, dt[j]); sub.release() }
            }
            val out = FloatArray(m * 3)
            val rep = FloatArray(m)
            val lum = FloatArray(k)
            val idx = IntArray(k)
            val sorted = FloatArray(k)
            for (i in 0 until m) {
                var c = 0
                for (j in 0 until k) {
                    if (vd[j][i].toInt() == 0) continue
                    lum[c] = luma(px[j], i)
                    idx[c] = j
                    c++
                }
                if (c == 0) { out[i * 3] = 1f; out[i * 3 + 1] = 1f; out[i * 3 + 2] = 1f; continue }
                var center = 0f
                val test = reject && c >= 2
                if (test) {
                    for (q in 0 until c) sorted[q] = lum[q]
                    java.util.Arrays.sort(sorted, 0, c)
                    center = sorted[(c - 1) / 2] // lower median; 2 frames -> darker one
                }
                val thr = (0.03f + 0.15f * center) * tolMul
                var sr = 0f; var sg = 0f; var sb = 0f; var sw = 0f
                var refKept = false
                for (q in 0 until c) {
                    if (test && (lum[q] > center + thr || lum[q] < center - 2.5f * thr)) continue
                    val j = idx[q]
                    if (j == 0) refKept = true
                    var w = frames[j].weight
                    if (frames[j].detail8 != null) {
                        val d = (dt[j][i].toInt() and 255).toFloat()
                        w *= d * d / 400f
                    }
                    if (w <= 0f) w = 1e-6f
                    sr += w * LUT[px[j][i * 3].toInt() and 255]
                    sg += w * LUT[px[j][i * 3 + 1].toInt() and 255]
                    sb += w * LUT[px[j][i * 3 + 2].toInt() and 255]
                    sw += w
                }
                out[i * 3] = sr / sw; out[i * 3 + 1] = sg / sw; out[i * 3 + 2] = sb / sw
                // Replace the reference only where it is the *bright* outlier (glare). Where the
                // other shots are darker (their own glare halos, shadows) it stays untouched.
                rep[i] = if (test && !refKept && vd[0][i].toInt() != 0 && luma(px[0], i) > center + thr) 1f else 0f
            }
            robust.put(y0, 0, out)
            replace.put(y0, 0, rep)
        }

        // Feathered blend: reference where it is clean, robust mean where it had glare.
        val sigma = max(1.5, max(width, height) / 1500.0)
        Imgproc.dilate(replace, replace, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(5.0, 5.0)))
        Imgproc.GaussianBlur(replace, replace, Size(0.0, 0.0), sigma)
        // out = ref + (robust - ref) * m, in strips (no extra full-size float images)
        val refFlat = frames[0].flat8
        IntStream.range(0, strips).parallel().forEach { s ->
            val y0 = s * rowsPerStrip
            val rows = min(rowsPerStrip, height - y0)
            val m = rows * width
            val rb = FloatArray(m * 3); val mb = FloatArray(m); val pb = ByteArray(m * 3)
            robust.get(y0, 0, rb)
            replace.get(y0, 0, mb)
            refFlat.submat(y0, y0 + rows, 0, width).let { sub -> sub.get(0, 0, pb); sub.release() }
            for (i in 0 until m) {
                val a = mb[i]
                for (c in 0 until 3) {
                    val r = LUT[pb[i * 3 + c].toInt() and 255]
                    rb[i * 3 + c] = r + (rb[i * 3 + c] - r) * a
                }
            }
            robust.put(y0, 0, rb)
        }
        replace.release()
        return robust
    }

    /** Average number of frames per cell on a cols x rows grid (coverage overlay). */
    fun coverage(cols: Int, rows: Int): FloatArray {
        val out = FloatArray(cols * rows)
        val cell = Mat()
        for (f in frames) {
            if (f.valid == null) { for (i in out.indices) out[i] += 1f; continue }
            Imgproc.resize(f.valid, cell, Size(cols.toDouble(), rows.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            val b = ByteArray(cols * rows)
            cell.get(0, 0, b)
            for (i in out.indices) out[i] += (b[i].toInt() and 255) / 255f
        }
        cell.release()
        return out
    }

    override fun close() {
        frames.forEach { it.release() }
        frames.clear()
    }

    companion object {
        /** Flat-fielded values are stored as 8-bit gamma of value / RANGE (paper = 1 fits). */
        const val RANGE = 1.25f
        private val LUT = FloatArray(256) { RANGE * (it / 255f).toDouble().pow(2.2).toFloat() }

        private fun luma(px: ByteArray, i: Int) =
            0.2126f * LUT[px[i * 3].toInt() and 255] +
                0.7152f * LUT[px[i * 3 + 1].toInt() and 255] +
                0.0722f * LUT[px[i * 3 + 2].toInt() and 255]

        /** How many frames (incl. the reference) fit the memory budget at this size. */
        fun maxFrames(width: Int, height: Int): Int {
            val perFrame = width.toLong() * height * 4 // flat8 (3) + valid (1)
            return (360L * 1024 * 1024 / perFrame).toInt().coerceIn(4, 14)
        }
    }
}
