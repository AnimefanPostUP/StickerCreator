package com.subspace.stickercreator.scan

import android.util.Log
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Detail burst: many hand-held frames of the same view -> one higher-resolution, low-noise image
 * (multi-frame super-resolution, "shift and add").
 *
 * Natural hand tremor shifts every frame by a fraction of a pixel, so together the frames sample
 * the drawing more finely than one frame can. Each frame is aligned onto an upscaled copy of the
 * reference (homography + dense flow, see [FrameAligner]) and resampled *once* from its original
 * pixels onto that finer grid; the weighted average recovers detail between the sensor's pixels
 * and removes noise. Blurry frames get a lower weight or are skipped.
 *
 * Only the target [box] (the drawing, in the upright reference image) is processed: the reference
 * is cut to it, and every frame is decoded only inside the box plus a [margin] for hand drift.
 * Frames are added with [add] as soon as they are captured (from several coroutines at once),
 * so most of the work is done while the burst is still being taken.
 */
class BurstSession(
    reference: Mat,
    box: Rect,
    /** Size of the full upright frames (= [reference]'s size). */
    private val imageW: Int,
    private val imageH: Int,
    /** Focal length in px of the full frames. */
    private val focalPx: Double,
    maxSize: Int,
    /** Requested upscaling (2..4); limited so the result's long side stays within [maxSize]. */
    upscale: Int = 2,
    /** Extra frame area around the box for hand drift, fraction of the image's long side. */
    driftMargin: Double = 0.06,
    workers: Int = 2,
) : AutoCloseable {

    class Result(
        val image: Mat,
        /** Focal length in px of [image]. */
        val focalPx: Double,
        /** Optical center (center of the full camera image) in [image] coordinates. */
        val principal: Point,
        val used: Int,
        val total: Int,
        val blurry: Int,
        val unmatched: Int,
        /** Upscaling actually used. */
        val scale: Double,
    )

    private val box = BoxFrameLoader.clamp(box, reference.cols(), reference.rows())
    private val scale = min(upscale.toDouble(), maxSize.toDouble() / max(this.box.width, this.box.height)).coerceAtLeast(1.0)

    /** What each frame is decoded / cut to: the box plus drift margin (full-frame coordinates). */
    val frameRect: Rect
    /** The box inside [frameRect] (assuming no drift; used for the sharpness check only). */
    private val inner: Rect

    private val refSharp: Double
    private val ref = Mat()
    private val sum = Mat()
    private val wsum: Mat
    private val lock = Mutex()
    private val aligners = Channel<FrameAligner>(workers)
    private val all = ArrayList<FrameAligner>()

    private val used = AtomicInteger(1)
    private val total = AtomicInteger(1)
    private val blurry = AtomicInteger(0)
    private val unmatched = AtomicInteger(0)

    /** Frames merged so far, including the reference. */
    val merged get() = used.get()

    init {
        val m = (max(imageW, imageH) * driftMargin).roundToInt() + (max(this.box.width, this.box.height) * 0.08).roundToInt()
        frameRect = BoxFrameLoader.clamp(
            Rect(this.box.x - m, this.box.y - m, this.box.width + 2 * m, this.box.height + 2 * m),
            imageW, imageH,
        )
        inner = Rect(this.box.x - frameRect.x, this.box.y - frameRect.y, this.box.width, this.box.height)

        val boxed = reference.submat(this.box)
        refSharp = Project.sharpness(boxed)
        Imgproc.resize(boxed, ref, Size(this.box.width * scale, this.box.height * scale), 0.0, 0.0, Imgproc.INTER_CUBIC)
        boxed.release()
        ref.convertTo(sum, CvType.CV_32FC3)
        wsum = Mat(ref.rows(), ref.cols(), CvType.CV_32FC1, Scalar(1.0))
        repeat(workers) { FrameAligner(ref).also { all += it; aligners.trySend(it) } }
    }

    /** Loads [file] (only [frameRect]) and merges it. Safe to call from several coroutines at once. */
    suspend fun add(file: File, loader: BoxFrameLoader) {
        val t0 = System.nanoTime()
        val frame = loader.loadRegion(file, frameRect)
        addRegion(frame, file.name, t0)
    }

    /**
     * Aligns and merges one frame, already cut to [frameRect] (8UC3; released here).
     * Safe to call from several coroutines at once.
     */
    suspend fun addRegion(frame: Mat, name: String, t0: Long = System.nanoTime()) {
        total.incrementAndGet()
        val t1 = System.nanoTime()
        val innerMat = frame.submat(BoxFrameLoader.clamp(inner, frame.cols(), frame.rows()))
        val ratio = (Project.sharpness(innerMat) / refSharp).toFloat()
        innerMat.release()
        if (ratio < MIN_SHARPNESS) { // motion-blurred: would only soften
            frame.release(); blurry.incrementAndGet()
            Log.d(TAG, "$name: blurry (${"%.2f".format(ratio)}), load ${ms(t0, t1)} ms")
            return
        }
        val aligner = aligners.receive()
        val (res, _) = try { aligner.align(frame) } finally { aligners.send(aligner); frame.release() }
        val t2 = System.nanoTime()
        if (res == null) {
            unmatched.incrementAndGet()
            Log.d(TAG, "$name: no match, load ${ms(t0, t1)} ms, align ${ms(t1, t2)} ms")
            return
        }
        val w = (min(ratio, 1.5f) * min(ratio, 1.5f)).toDouble()
        lock.withLock {
            val f = Mat()
            res.warped.convertTo(f, CvType.CV_32FC3)
            val invalid = Mat()
            Core.bitwise_not(res.valid, invalid)
            f.setTo(Scalar(0.0, 0.0, 0.0), invalid)
            Core.scaleAdd(f, w, sum, sum)
            val vf = Mat()
            res.valid.convertTo(vf, CvType.CV_32FC1, w / 255.0)
            Core.add(wsum, vf, wsum)
            listOf(f, invalid, vf).forEach { it.release() }
            used.incrementAndGet()
        }
        res.warped.release(); res.valid.release()
        Log.d(TAG, "$name: load ${ms(t0, t1)} ms, align ${ms(t1, t2)} ms, merge ${ms(t2, System.nanoTime())} ms")
    }

    /** Average + light unsharp mask (resampling softness only; stronger would amplify noise). */
    suspend fun finish(): Result = lock.withLock {
        val w3 = Mat()
        Core.merge(listOf(wsum, wsum, wsum), w3)
        val avg = Mat()
        Core.divide(sum, w3, avg)
        w3.release()
        val blur = Mat()
        Imgproc.GaussianBlur(avg, blur, Size(0.0, 0.0), 0.5 * scale)
        Core.addWeighted(avg, 1.0 + SHARPEN, blur, -SHARPEN, 0.0, avg)
        blur.release()
        val out = Mat()
        avg.convertTo(out, CvType.CV_8UC3) // saturating
        avg.release()
        val principal = Point((imageW / 2.0 - box.x) * scale, (imageH / 2.0 - box.y) * scale)
        Result(out, focalPx * scale, principal, used.get(), total.get(), blurry.get(), unmatched.get(), scale)
    }

    override fun close() {
        all.forEach { it.close() }
        aligners.close()
        listOf(ref, sum, wsum).forEach { it.release() }
    }

    companion object {
        const val TAG = "Burst"
        /** Frames less sharp than this fraction of the reference are skipped. */
        private const val MIN_SHARPNESS = 0.45f
        private const val SHARPEN = 0.3

        fun ms(a: Long, b: Long) = (b - a) / 1_000_000
    }
}
