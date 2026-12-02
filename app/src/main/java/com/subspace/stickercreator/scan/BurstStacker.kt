package com.subspace.stickercreator.scan

import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.image.LinearColor
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Detail burst: many hand-held frames of the same view -> one higher-resolution, low-noise image
 * (multi-frame super-resolution, "shift and add").
 *
 * Natural hand tremor shifts every frame by a fraction of a pixel, so together the frames sample
 * the drawing more finely than one frame can. Each frame is aligned onto a [scale]x upscaled
 * copy of the sharpest frame (homography + dense flow, see [FrameAligner]) and resampled *once*
 * from its original pixels onto that finer grid; the average of all of them recovers detail
 * between the sensor's pixels and removes noise. Blurry frames (motion) get a much lower weight
 * or are skipped. A very light unsharp mask compensates the resampling softness only.
 */
object BurstStacker {

    class Result(val image: Mat, val focalPx: Double, val used: Int, val total: Int)

    /**
     * @param files JPEG frames in sensor orientation
     * @param rotationDegrees clockwise rotation that makes them upright
     * @param onProgress (step, total steps, message)
     */
    fun stack(
        files: List<File>,
        rotationDegrees: Int,
        lens: LensCalibration,
        maxSize: Int,
        onProgress: (Int, Int, String) -> Unit,
    ): Result {
        require(files.isNotEmpty())
        val undistort = UndistortCache()
        val steps = files.size * 2

        // 1. sharpness of every frame (motion blur check)
        val sharp = DoubleArray(files.size)
        var focal = 0.0
        files.forEachIndexed { i, f ->
            onProgress(i, steps, "Checking frame ${i + 1}/${files.size}")
            val (img, fp) = load(f, rotationDegrees, lens, undistort)
            sharp[i] = Project.sharpness(img)
            focal = fp
            img.release()
        }
        val best = sharp.indices.maxBy { sharp[it] }
        val maxSharp = sharp[best]

        // 2. reference = sharpest frame, upscaled
        val (base, _) = load(files[best], rotationDegrees, lens, undistort)
        val scale = min(2.0, maxSize.toDouble() / max(base.cols(), base.rows())).coerceAtLeast(1.0)
        val ref = Mat()
        Imgproc.resize(base, ref, Size(base.cols() * scale, base.rows() * scale), 0.0, 0.0, Imgproc.INTER_CUBIC)
        base.release()

        val sum = Mat()
        ref.convertTo(sum, CvType.CV_32FC3)
        val wsum = Mat(ref.rows(), ref.cols(), CvType.CV_32FC1, Scalar(1.0))
        var used = 1
        FrameAligner(ref).use { aligner ->
            val order = sharp.indices.filter { it != best }.sortedByDescending { sharp[it] }
            order.forEachIndexed { n, i ->
                onProgress(files.size + n, steps, "Merging frame ${n + 2}/${files.size}")
                val ratio = (sharp[i] / maxSharp).toFloat()
                if (ratio < MIN_SHARPNESS) return@forEachIndexed // motion-blurred: would only soften
                val (img, _) = load(files[i], rotationDegrees, lens, undistort)
                val (res, _) = aligner.align(img)
                img.release()
                if (res == null) return@forEachIndexed
                val w = (ratio * ratio).toDouble()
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
                res.warped.release(); res.valid.release()
                used++
            }
        }
        onProgress(steps, steps, "Finishing")

        val w3 = Mat()
        Core.merge(listOf(wsum, wsum, wsum), w3)
        Core.divide(sum, w3, sum)
        w3.release(); wsum.release()

        // light unsharp mask (resampling softness only; stronger would just amplify noise)
        val blur = Mat()
        Imgproc.GaussianBlur(sum, blur, Size(0.0, 0.0), 0.5 * scale)
        Core.addWeighted(sum, 1.0 + SHARPEN, blur, -SHARPEN, 0.0, sum)
        blur.release()

        val out = Mat()
        sum.convertTo(out, CvType.CV_8UC3) // saturating
        sum.release(); ref.release()
        return Result(out, focal * scale, used, files.size)
    }

    /** JPEG (sensor orientation) -> undistorted, upright 8UC3 + focal length in px. */
    private fun load(f: File, rotationDegrees: Int, lens: LensCalibration, cache: UndistortCache): Pair<Mat, Double> {
        val bmp = BitmapIO.decode(f, Int.MAX_VALUE)
        var rgb = LinearColor.bitmapToRgb8(bmp)
        bmp.recycle()
        val focal = lens.focalPx(rgb.cols(), rgb.rows())
        if (lens.needsSoftwareUndistort) {
            val u = lens.undistort(rgb, cache)
            rgb.release(); rgb = u
        }
        val code = when (((rotationDegrees % 360) + 360) % 360) {
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> -1
        }
        if (code >= 0) {
            val r = Mat()
            Core.rotate(rgb, r, code)
            rgb.release(); rgb = r
        }
        return rgb to focal
    }

    /** Frames less sharp than this fraction of the sharpest one are skipped. */
    private const val MIN_SHARPNESS = 0.45f
    private const val SHARPEN = 0.3
}
