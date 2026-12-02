package com.subspace.stickercreator.scan

import org.opencv.core.CvType
import org.opencv.core.Mat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Incremental, sensor-style image stacking: like a camera accumulating light, only running sums
 * are kept (not every frame), so any number of frames costs the same memory.
 *
 * Frames arrive aligned to the reference and flat-fielded (paper = 1.0, linear light), so frames
 * shot under different lights are directly comparable. Two running sums are kept per pixel:
 *
 *  - average:   w_f * rgb                         (unbiased, best noise reduction)
 *  - soft-min:  w_f * exp(-k * luma) * clip * rgb (glare-rejecting)
 *
 * Reflections on brush strokes / marker ink are always *brighter* than the true color, so the
 * exp(-k*luma) weight acts as a soft minimum: frames where a spot is glare-free dominate it.
 * It is order-independent, so glare in the reference frame is removed as well as in later ones.
 * The final value uses the soft-min only where it is clearly darker than the average (= glare
 * was present), and the plain average elsewhere, which avoids the slight dark bias of a
 * soft-min on clean areas.
 */
class StackAccumulator(val width: Int, val height: Int) {
    private val n = width * height
    private val softSum = FloatArray(n * 3)
    private val softW = FloatArray(n)
    private val avgSum = FloatArray(n * 3)
    private val avgW = FloatArray(n)
    private val count = ShortArray(n)
    var frames = 0
        private set

    /**
     * @param flatLin 32FC3 linear, flat-fielded frame in reference geometry
     * @param valid 8UC1 coverage mask
     * @param glare 0..1 glare rejection strength
     * @param sign +1 to add a frame, -1 to remove exactly the contribution it added before
     * @param detail optional 32FC1 per-pixel weight (detail mode: local sharpness), same size
     */
    fun add(flatLin: Mat, valid: Mat, weight: Float, glare: Float, sign: Float = 1f, detail: Mat? = null) {
        require(flatLin.cols() == width && flatLin.rows() == height)
        val baseWeight = weight * sign
        val countStep = if (sign >= 0f) 1 else -1
        val px = FloatArray(n * 3)
        flatLin.get(0, 0, px)
        val v = ByteArray(n)
        valid.get(0, 0, v)
        val d = detail?.let { FloatArray(n).also { a -> it.get(0, 0, a) } }
        val k = glare * GLARE_SCALE
        for (i in 0 until n) {
            if (v[i].toInt() == 0) continue
            val frameWeight = if (d != null) baseWeight * d[i] else baseWeight
            val r = min(px[i * 3], 1.2f)
            val g = min(px[i * 3 + 1], 1.2f)
            val b = min(px[i * 3 + 2], 1.2f)
            avgSum[i * 3] += frameWeight * r
            avgSum[i * 3 + 1] += frameWeight * g
            avgSum[i * 3 + 2] += frameWeight * b
            avgW[i] += frameWeight

            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            var w = frameWeight * exp(-k * luma)
            if (max(r, max(g, b)) > 1.08f) w *= 0.15f // brighter than paper white: specular
            softSum[i * 3] += w * r
            softSum[i * 3 + 1] += w * g
            softSum[i * 3 + 2] += w * b
            softW[i] += w
            count[i] = (count[i] + countStep).coerceIn(0, Short.MAX_VALUE.toInt()).toShort()
        }
        frames += countStep
    }

    /** Current stacked image as 32FC3 linear; uncovered pixels are paper white. */
    fun result(): Mat {
        val out = FloatArray(n * 3)
        for (i in 0 until n) {
            val aw = avgW[i]
            // (after removing frames, float round-off can leave tiny residues)
            if (aw <= 1e-5f) {
                out[i * 3] = 1f; out[i * 3 + 1] = 1f; out[i * 3 + 2] = 1f
                continue
            }
            val ar = avgSum[i * 3] / aw; val ag = avgSum[i * 3 + 1] / aw; val ab = avgSum[i * 3 + 2] / aw
            val sw = softW[i]
            if (sw <= 1e-9f) {
                out[i * 3] = ar; out[i * 3 + 1] = ag; out[i * 3 + 2] = ab
                continue
            }
            val sr = softSum[i * 3] / sw; val sg = softSum[i * 3 + 1] / sw; val sb = softSum[i * 3 + 2] / sw
            val d = (0.2126f * ar + 0.7152f * ag + 0.0722f * ab) - (0.2126f * sr + 0.7152f * sg + 0.0722f * sb)
            val t = ((d - 0.02f) / 0.06f).coerceIn(0f, 1f)
            val m = t * t * (3 - 2 * t)
            out[i * 3] = ar + (sr - ar) * m
            out[i * 3 + 1] = ag + (sg - ag) * m
            out[i * 3 + 2] = ab + (sb - ab) * m
        }
        return Mat(height, width, CvType.CV_32FC3).apply { put(0, 0, out) }
    }

    /** Average number of frames per cell on a cols x rows grid (for the coverage overlay). */
    fun coverage(cols: Int, rows: Int): FloatArray {
        val out = FloatArray(cols * rows)
        val cnt = IntArray(cols * rows)
        for (y in 0 until height) {
            val gy = y * rows / height
            for (x in 0 until width) {
                val gi = gy * cols + x * cols / width
                out[gi] += count[y * width + x].toFloat()
                cnt[gi]++
            }
        }
        for (i in out.indices) out[i] = if (cnt[i] > 0) out[i] / cnt[i] else 0f
        return out
    }

    // ---- checkpoints ----

    /**
     * Writes the accumulator to [file] atomically; the previous checkpoint is kept as a backup
     * (`<name>.prev`) so a crash while writing never loses the scan.
     */
    fun save(file: File) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        RandomAccessFile(tmp, "rw").use { raf ->
            raf.setLength(0)
            val ch = raf.channel
            val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
            header.putInt(MAGIC).putInt(width).putInt(height).putInt(frames).flip()
            while (header.hasRemaining()) ch.write(header)
            writeFloats(ch, softSum)
            writeFloats(ch, softW)
            writeFloats(ch, avgSum)
            writeFloats(ch, avgW)
            val sb = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
            sb.asShortBuffer().put(count)
            while (sb.hasRemaining()) ch.write(sb)
            ch.force(true)
        }
        val prev = File(file.parentFile, file.name + ".prev")
        if (file.exists()) {
            prev.delete()
            file.renameTo(prev)
        }
        check(tmp.renameTo(file)) { "Could not write checkpoint $file" }
    }

    companion object {
        private const val MAGIC = 0x53544B32 // "STK2"
        private const val HEADER = 16
        private const val GLARE_SCALE = 8f

        /** Loads [file], falling back to its `.prev` backup if it is missing or damaged. */
        fun load(file: File): StackAccumulator? {
            for (f in listOf(file, File(file.parentFile, file.name + ".prev"))) {
                if (!f.exists()) continue
                runCatching { return read(f) }
            }
            return null
        }

        private fun read(f: File): StackAccumulator {
            RandomAccessFile(f, "r").use { raf ->
                val ch = raf.channel
                val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
                while (header.hasRemaining()) check(ch.read(header) >= 0) { "truncated" }
                header.flip()
                check(header.int == MAGIC) { "bad magic" }
                val w = header.int; val h = header.int; val frames = header.int
                val acc = StackAccumulator(w, h)
                val n = w.toLong() * h
                check(raf.length() == HEADER + n * (3 + 1 + 3 + 1) * 4 + n * 2) { "size mismatch" }
                readFloats(ch, acc.softSum)
                readFloats(ch, acc.softW)
                readFloats(ch, acc.avgSum)
                readFloats(ch, acc.avgW)
                val sb = ByteBuffer.allocate(acc.n * 2).order(ByteOrder.LITTLE_ENDIAN)
                while (sb.hasRemaining()) check(ch.read(sb) >= 0) { "truncated" }
                sb.flip()
                sb.asShortBuffer().get(acc.count)
                acc.frames = frames
                return acc
            }
        }

        private fun writeFloats(ch: FileChannel, data: FloatArray) {
            val chunk = 1 shl 20
            val buf = ByteBuffer.allocate(chunk * 4).order(ByteOrder.LITTLE_ENDIAN)
            var off = 0
            while (off < data.size) {
                val len = min(chunk, data.size - off)
                buf.clear()
                buf.asFloatBuffer().put(data, off, len)
                buf.limit(len * 4)
                while (buf.hasRemaining()) ch.write(buf)
                off += len
            }
        }

        private fun readFloats(ch: FileChannel, out: FloatArray) {
            val chunk = 1 shl 20
            val buf = ByteBuffer.allocate(chunk * 4).order(ByteOrder.LITTLE_ENDIAN)
            var off = 0
            while (off < out.size) {
                val len = min(chunk, out.size - off)
                buf.clear(); buf.limit(len * 4)
                while (buf.hasRemaining()) check(ch.read(buf) >= 0) { "truncated" }
                buf.flip()
                buf.asFloatBuffer().get(out, off, len)
                off += len
            }
        }
    }
}
