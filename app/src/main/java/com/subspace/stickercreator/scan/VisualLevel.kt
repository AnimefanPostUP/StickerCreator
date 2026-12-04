package com.subspace.stickercreator.scan

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Visual leveling: the table's true angle to the camera, from photos of the scene.
 *
 * The phone photographs the (flat) table / drawing, is moved (shifted, a little tilted) and
 * photographs it again. Matching scene points (ORB) give the homography between the two views of
 * the plane, H ~ K (R + t n^T / d) K^-1. With the rotation R between the shots known from the
 * phone's orientation sensor, its decomposition leaves the plane normal n in the first camera's
 * frame: how the camera really looks at the table. Compared with what gravity says (which
 * assumes a level table and an exact sensor), the difference is the offset to correct: the
 * sensor's own error and the table's slope together, which is what photos at this table need.
 *
 * Camera frame (OpenCV): x right, y down, z forward. Device frame (portrait): x right, y up, z out
 * of the screen; the back camera looks along -z, so camera = S * device with S = diag(1, -1, -1)
 * (the same convention as [PerspectiveCorrection]).
 */
object VisualLevel {

    /** One photo, prepared for matching: upright gray image, its intrinsics, the sensor state. */
    class Frame(
        val gray: Mat,
        /** fx, fy, cx, cy of [gray]. */
        val k: DoubleArray,
        /** Raw gravity (device frame, m/s², pointing up) when it was taken. */
        val gravity: FloatArray,
        /** Game rotation vector quaternion [w, x, y, z] (device -> world), null = no sensor. */
        val rotation: FloatArray?,
    ) : AutoCloseable {
        // features, found once (the first photo is matched against every later one)
        private var kp: MatOfKeyPoint? = null
        private var desc: Mat? = null

        fun features(orb: ORB): Pair<MatOfKeyPoint, Mat> {
            val k = kp; val d = desc
            if (k != null && d != null) return k to d
            val nk = MatOfKeyPoint(); val nd = Mat()
            orb.detectAndCompute(gray, Mat(), nk, nd)
            kp = nk; desc = nd
            return nk to nd
        }

        override fun close() {
            gray.release(); kp?.release(); desc?.release()
        }
    }

    /** Plane normal (toward the plane, camera frame of the first photo) from one photo pair. */
    class PairResult(val normal: DoubleArray, val inliers: Int, val baseline: Double)

    class Failure(val reason: String)

    /**
     * Live feedback: a spread-out sample of the first photo's points and where they are in the
     * newer one: found again ([TrackPoint.found]) or lost (shown where they should be, when the
     * views could still be related). Coordinates in the upright photo ([width] x [height]).
     */
    class Track(val width: Int, val height: Int, val points: List<TrackPoint>, val total: Int = points.size) {
        val found get() = points.count { it.found }
    }

    class TrackPoint(val x: Float, val y: Float, val found: Boolean)

    /** One pair's outcome: a plane normal or why not, and the tracking sample (null = no view of it). */
    class PairOutcome(val result: PairResult?, val failure: Failure?, val track: Track?)

    /** Sampled points per grid cell: the strongest one in each of [SAMPLE_COLS] x [SAMPLE_ROWS]. */
    private const val SAMPLE_COLS = 6
    private const val SAMPLE_ROWS = 8

    /** Matching works at this long edge (enough detail, quick). */
    private const val WORK_EDGE = 1280
    private const val MIN_INLIERS = 40
    /** Camera movement between the photos relative to the distance to the table, at least. */
    private const val MIN_BASELINE = 0.08

    /** Camera capture (sensor orientation, [rotationDegrees] to upright) -> [Frame]. */
    fun prepare(raw: Bitmap, rotationDegrees: Int, lens: LensCalibration, undistort: UndistortCache, gravity: FloatArray, rotation: FloatArray?): Frame {
        val s = min(1.0, WORK_EDGE.toDouble() / max(raw.width, raw.height))
        val rgba = Mat()
        Utils.bitmapToMat(raw, rgba)
        var gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        if (s < 1.0) {
            val small = Mat()
            Imgproc.resize(gray, small, Size(gray.cols() * s, gray.rows() * s), 0.0, 0.0, Imgproc.INTER_AREA)
            gray.release(); gray = small
        }
        val w = gray.cols(); val h = gray.rows()
        // intrinsics of the sensor-oriented image (undistortion keeps them)
        val (fx, fy, cx, cy) = lens.intrinsicsFor(w, h).toList()
        if (lens.needsSoftwareUndistort) {
            val u = lens.undistort(gray, undistort)
            gray.release(); gray = u
        }
        // upright, and the intrinsics with it
        val rot = ((rotationDegrees % 360) + 360) % 360
        val k = when (rot) {
            90 -> doubleArrayOf(fy, fx, h - 1 - cy, cx)
            180 -> doubleArrayOf(fx, fy, w - 1 - cx, h - 1 - cy)
            270 -> doubleArrayOf(fy, fx, cy, w - 1 - cx)
            else -> doubleArrayOf(fx, fy, cx, cy)
        }
        val code = when (rot) { 90 -> Core.ROTATE_90_CLOCKWISE; 180 -> Core.ROTATE_180; 270 -> Core.ROTATE_90_COUNTERCLOCKWISE; else -> -1 }
        if (code >= 0) {
            val r = Mat()
            Core.rotate(gray, r, code)
            gray.release(); gray = r
        }
        return Frame(gray, k, gravity.copyOf(), rotation?.copyOf())
    }

    /** The table's normal in [a]'s camera frame, from the scene points [a] and [b] share. */
    fun planeNormal(a: Frame, b: Frame): PairOutcome {
        var track: Track? = null
        fun fail(reason: String) = PairOutcome(null, Failure(reason), track)
        val orb = ORB.create(3000)
        val (ka, da) = a.features(orb)
        val (kb, db) = b.features(orb)
        if (da.empty() || db.empty()) return fail("No detail found – aim at the drawing / a textured surface")
        val knn = ArrayList<MatOfDMatch>()
        BFMatcher.create(Core.NORM_HAMMING, false).knnMatch(da, db, knn, 2)
        val pa = ka.toArray(); val pb = kb.toArray()
        val src = ArrayList<Point>(); val dst = ArrayList<Point>()
        // first-photo point -> its match (index into src / dst)
        val matchOf = HashMap<Int, Int>()
        for (m in knn) {
            val x = m.toArray()
            if (x.size >= 2 && x[0].distance < 0.75f * x[1].distance) {
                matchOf[x[0].queryIdx] = src.size
                src += pa[x[0].queryIdx].pt
                dst += pb[x[0].trainIdx].pt
            }
            m.release()
        }
        val sample = sampleIndices(pa, a.gray.cols(), a.gray.rows())
        // no relation of the views yet: every sampled point counts as lost (no position to show)
        track = Track(b.gray.cols(), b.gray.rows(), emptyList(), sample.size)
        // (the features belong to the frames and are released with them)
        if (src.size < MIN_INLIERS) return fail("Only ${src.size} matching points – keep the same area in view")

        val mask = Mat()
        val srcM = MatOfPoint2f(*src.toTypedArray())
        val dstM = MatOfPoint2f(*dst.toTypedArray())
        val h = Calib3d.findHomography(srcM, dstM, Calib3d.RANSAC, 2.0, mask)
        srcM.release(); dstM.release()
        if (h.empty()) return fail("The views could not be matched")
        val inl = ByteArray(mask.rows()).also { mask.get(0, 0, it) }
        mask.release()
        // the sample: found again (an inlier match) or lost (where the homography puts it)
        val hv = DoubleArray(9).also { h.get(0, 0, it) }
        track = Track(b.gray.cols(), b.gray.rows(), sample.mapNotNull { i ->
            val j = matchOf[i]
            if (j != null && inl[j] != 0.toByte()) TrackPoint(dst[j].x.toFloat(), dst[j].y.toFloat(), true)
            else {
                val p = pa[i].pt
                val w = hv[6] * p.x + hv[7] * p.y + hv[8]
                if (w <= 1e-9) null
                else TrackPoint(((hv[0] * p.x + hv[1] * p.y + hv[2]) / w).toFloat(), ((hv[3] * p.x + hv[4] * p.y + hv[5]) / w).toFloat(), false)
            }
        }, sample.size)
        val inlierPts = src.filterIndexed { i, _ -> inl[i] != 0.toByte() }
        if (inlierPts.size < MIN_INLIERS) return fail("Only ${inlierPts.size} consistent points – is the surface flat and in view?")

        val kMat = Mat(3, 3, CvType.CV_64F).apply { put(0, 0, a.k[0], 0.0, a.k[2], 0.0, a.k[1], a.k[3], 0.0, 0.0, 1.0) }
        val rs = ArrayList<Mat>(); val ts = ArrayList<Mat>(); val ns = ArrayList<Mat>()
        val count = Calib3d.decomposeHomographyMat(h, kMat, rs, ts, ns)
        h.release(); kMat.release()

        // the rotation between the shots as the orientation sensor saw it (camera frame)
        val rImu = relativeCameraRotation(a.rotation, b.rotation)
        val down = gravityDown(a.gravity)
        var best: PairResult? = null
        var bestScore = Double.MAX_VALUE
        for (i in 0 until count) {
            val r = DoubleArray(9).also { rs[i].get(0, 0, it) }
            val t = DoubleArray(3).also { ts[i].get(0, 0, it) }
            val n = DoubleArray(3).also { ns[i].get(0, 0, it) }
            // the plane lies in front of the camera: n points toward it for the seen points
            val visible = inlierPts.count { p ->
                val mx = (p.x - a.k[2]) / a.k[0]; val my = (p.y - a.k[3]) / a.k[1]
                n[0] * mx + n[1] * my + n[2] > 0
            }
            if (visible < inlierPts.size * 0.9) continue
            val rotErr = if (rImu != null) rotationAngle(r, rImu) else 0.0
            // without an orientation sensor: the normal closest to gravity's "down"
            val score = rotErr + 0.2 * angleBetween(n, down)
            if (score < bestScore) {
                bestScore = score
                best = PairResult(normalize(n), inlierPts.size, sqrt(t[0] * t[0] + t[1] * t[1] + t[2] * t[2]))
            }
        }
        (rs + ts + ns).forEach { it.release() }
        val res = best ?: return fail("The geometry did not fit – try again with a bigger movement")
        if (res.baseline < MIN_BASELINE) return fail("Moved too little – move further from the starting point")
        if (rImu != null && bestScore > Math.toRadians(8.0)) {
            return fail("The views and the motion sensor disagree – move more slowly")
        }
        return PairOutcome(res, null, track)
    }

    /** A spread-out sample of keypoints: the strongest in each cell of a grid over the image. */
    private fun sampleIndices(kp: Array<org.opencv.core.KeyPoint>, w: Int, h: Int): List<Int> {
        val best = HashMap<Int, Int>()
        kp.forEachIndexed { i, k ->
            val cx = (k.pt.x / w * SAMPLE_COLS).toInt().coerceIn(0, SAMPLE_COLS - 1)
            val cy = (k.pt.y / h * SAMPLE_ROWS).toInt().coerceIn(0, SAMPLE_ROWS - 1)
            val cell = cy * SAMPLE_COLS + cx
            val cur = best[cell]
            if (cur == null || kp[cur].response < k.response) best[cell] = i
        }
        return best.values.toList()
    }

    /**
     * Visual result: the mean table normal from all photo pairs, against the first photo's
     * gravity. Returns the offset to subtract from the gravity reading (device x / y, m/s²), the
     * angle between where gravity says "down" and where the table really is, and the spread of the
     * pairs (degrees, a quality measure).
     */
    class Offset(val biasX: Float, val biasY: Float, val offsetDeg: Float, val spreadDeg: Float, val pairs: Int)

    fun offset(first: Frame, all: List<DoubleArray>): Offset {
        // robust mean: pairs far off the others (a blurred or badly matched photo) are dropped
        var normals = all
        var m = mean(normals)
        while (normals.size > 3) {
            val worst = normals.maxBy { angleBetween(it, m) }
            if (angleBetween(worst, m) < Math.toRadians(1.0)) break
            normals = normals - worst
            m = mean(normals)
        }
        val spread = normals.maxOf { angleBetween(it, m) }
        val g = first.gravity
        val gn = sqrt((g[0] * g[0] + g[1] * g[1] + g[2] * g[2]).toDouble())
        // gravity that a level table would give: up = -(table direction), in device axes (S)
        val bx = (g[0] + gn * m[0]).toFloat()
        val by = (g[1] - gn * m[1]).toFloat()
        val deg = Math.toDegrees(angleBetween(m, gravityDown(g))).toFloat()
        return Offset(bx, by, deg, Math.toDegrees(spread).toFloat(), normals.size)
    }

    private fun mean(v: List<DoubleArray>) = normalize(DoubleArray(3) { i -> v.sumOf { it[i] } })

    /** "Down" in camera coordinates from the device gravity (which points up). */
    private fun gravityDown(g: FloatArray): DoubleArray =
        normalize(doubleArrayOf(-g[0].toDouble(), g[1].toDouble(), g[2].toDouble()))

    /** Rotation from camera A to camera B: S * Mb^T * Ma * S (M = device -> world). */
    private fun relativeCameraRotation(qa: FloatArray?, qb: FloatArray?): DoubleArray? {
        if (qa == null || qb == null) return null
        val ma = quatToMat(qa); val mb = quatToMat(qb)
        val r = DoubleArray(9)
        for (i in 0..2) for (j in 0..2) {
            var sum = 0.0
            for (k in 0..2) sum += mb[k * 3 + i] * ma[k * 3 + j] // (Mb^T Ma)_ij
            r[i * 3 + j] = sum
        }
        val s = doubleArrayOf(1.0, -1.0, -1.0)
        return DoubleArray(9) { idx -> s[idx / 3] * r[idx] * s[idx % 3] }
    }

    private fun quatToMat(q: FloatArray): DoubleArray {
        val w = q[0].toDouble(); val x = q[1].toDouble(); val y = q[2].toDouble(); val z = q[3].toDouble()
        return doubleArrayOf(
            1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
            2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
            2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y),
        )
    }

    /** Angle (radians) of the rotation between two rotation matrices. */
    private fun rotationAngle(a: DoubleArray, b: DoubleArray): Double {
        // trace(A^T B)
        var tr = 0.0
        for (i in 0..2) for (k in 0..2) tr += a[k * 3 + i] * b[k * 3 + i]
        return acos(((tr - 1) / 2).coerceIn(-1.0, 1.0))
    }

    private fun angleBetween(a: DoubleArray, b: DoubleArray): Double {
        val na = normalize(a); val nb = normalize(b)
        return acos((na[0] * nb[0] + na[1] * nb[1] + na[2] * nb[2]).coerceIn(-1.0, 1.0))
    }

    private fun normalize(v: DoubleArray): DoubleArray {
        val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-12)
        return doubleArrayOf(v[0] / n, v[1] / n, v[2] / n)
    }
}
