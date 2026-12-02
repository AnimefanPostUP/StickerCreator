package com.subspace.stickercreator.scan

import android.graphics.Bitmap
import com.subspace.stickercreator.data.EditorDoc
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.image.LinearColor
import com.subspace.stickercreator.image.PaperIllumination
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.max
import kotlin.math.min

@Serializable
data class FrameRecord(
    val id: Int,
    val time: Long,
    val weight: Float,
    val inliers: Int = 0,
    val tilesRefined: Int = 0,
    val angleDeg: Float? = null,
)

@Serializable
data class ProjectManifest(
    val id: String,
    val createdAt: Long,
    val refWidth: Int = 0,
    val refHeight: Int = 0,
    val lens: LensCalibration? = null,
    val tiltCorrectedDeg: Float = 0f,
    val referenceRotation: List<Float>? = null,
    val referenceSharpness: Double = 0.0,
    val glareRejection: Float = 0.6f,
    /** Detail mode: per-pixel weighting by local sharpness (close-ups add detail). */
    val detailMode: Boolean = false,
    /** Extra frames stacked onto the reference (the reference itself is not listed). */
    val frames: List<FrameRecord> = emptyList(),
    val nextFrameId: Int = 1,
    /** How many of [frames] are contained in stack.bin. */
    val checkpointFrames: Int = 0,
    val rejected: Int = 0,
    /** Incremented whenever source.jpg changes, so the editor knows to reload. */
    val version: Int = 0,
    val doc: EditorDoc = EditorDoc(),
)

/**
 * Everything that belongs to one drawing, in its own folder:
 *
 *  - manifest.json        metadata, frame log, editor state (settings + selection ops)
 *  - reference.jpg        the global reference (undistorted, perspective-corrected)
 *  - frames/f_N.png       every extra frame, already aligned to the reference (+ _v validity)
 *  - stack.bin(.prev)     accumulator checkpoint + previous one as backup
 *  - source.jpg           current best image = what the editor works on
 *  - mask.png             the editor's selection: tells stacking what the important part is
 *  - preview.jpg          thumbnail
 *
 * Because aligned frames are kept, the last frame can be discarded exactly and the whole stack
 * can be rebuilt (e.g. with a different glare setting); the checkpoint just makes reopening fast.
 * Not thread safe: callers serialize access.
 */
class Project private constructor(val dir: File, manifest: ProjectManifest) : AutoCloseable {
    var manifest: ProjectManifest = manifest
        private set

    private var reference: Mat? = null
    private var refIllum: Mat? = null
    private var aligner: FrameAligner? = null
    private var acc: StackAccumulator? = null
    private var focus: Mat? = null
    private var focusLoaded = false
    private val undistortCache = UndistortCache()
    private var lastFrame: CachedFrame? = null

    private class CachedFrame(val id: Int, val flat: Mat, val valid: Mat, val weight: Float, val detail: Mat?) {
        fun release() { flat.release(); valid.release(); detail?.release() }
    }

    data class Outcome(val accepted: Boolean, val message: String)

    val hasReference get() = manifest.refWidth > 0
    val frameCount get() = manifest.frames.size

    // ---------------- reference ----------------

    /** Camera capture (sensor orientation) -> undistorted, upright, angle-corrected reference. */
    fun setReferenceFromCamera(raw: Bitmap, rotationDegrees: Int, motion: MotionSnapshot, lens: LensCalibration): Outcome {
        var (img, focal) = preprocess(raw, rotationDegrees, lens)
        var tilt = 0f
        PerspectiveCorrection.rectify(img, motion.gravity, focal)?.let {
            img.release(); img = it.image; tilt = it.tiltDeg
        }
        saveReference(img, lens, tilt, motion.rotation?.toList())
        val tiltMsg = if (tilt > 0f) "angle corrected by %.0f°".format(tilt) else "no angle correction needed"
        return Outcome(true, "Reference set ($tiltMsg).")
    }

    fun setReferenceFromImage(bmp: Bitmap) {
        val scaled = BitmapIO.scaleToMax(bmp, PROJECT_MAX)
        saveReference(LinearColor.bitmapToRgb8(scaled), lens = null, tilt = 0f, rotation = null)
    }

    private fun saveReference(img0: Mat, lens: LensCalibration?, tilt: Float, rotation: List<Float>?) {
        var img = img0
        if (max(img.cols(), img.rows()) > PROJECT_MAX) {
            val s = PROJECT_MAX.toDouble() / max(img.cols(), img.rows())
            val r = Mat()
            Imgproc.resize(img, r, Size(img.cols() * s, img.rows() * s), 0.0, 0.0, Imgproc.INTER_AREA)
            img.release(); img = r
        }
        resetStack()
        File(dir, FRAMES).deleteRecursively()
        BitmapIO.saveJpeg(LinearColor.rgb8ToBitmap(img), File(dir, REFERENCE), 97)
        reference?.release()
        reference = img
        manifest = manifest.copy(
            refWidth = img.cols(), refHeight = img.rows(), lens = lens, tiltCorrectedDeg = tilt,
            referenceRotation = rotation, referenceSharpness = sharpness(img),
            frames = emptyList(), checkpointFrames = 0, rejected = 0,
        )
        writeSource()
    }

    // ---------------- frames ----------------

    fun addFrame(raw: Bitmap, rotationDegrees: Int, motion: MotionSnapshot, lens: LensCalibration): Outcome {
        val (img, _) = preprocess(raw, rotationDegrees, lens)
        val angle = motion.angleTo(manifest.referenceRotation?.toFloatArray())
        val sharp = sharpness(img)
        val (res, fail) = ensureAligner().align(img)
        img.release()
        if (res == null) {
            manifest = manifest.copy(rejected = manifest.rejected + 1)
            writeManifest()
            return Outcome(false, fail?.reason ?: "Alignment failed")
        }
        val a = ensureStack()
        val refSharp = manifest.referenceSharpness.takeIf { it > 0 } ?: sharp
        val weight = (sharp / refSharp).toFloat().coerceIn(0.25f, 1f) *
            (0.4f + 0.6f * motion.score) *
            (res.inliers / 200f).coerceIn(0.4f, 1f)

        val id = manifest.nextFrameId
        val fd = File(dir, FRAMES).apply { mkdirs() }
        BitmapIO.savePng(LinearColor.rgb8ToBitmap(res.warped), File(fd, "f_$id.png"))
        BitmapIO.savePng(LinearColor.maskToBitmap(res.valid), File(fd, "f_${id}_v.png"))

        val flat = flatFor(res.warped)
        val detail = detailWeights(res.warped, res.valid)
        a.add(flat, res.valid, weight, manifest.glareRejection, detail = detail)
        res.warped.release()
        lastFrame?.release()
        lastFrame = CachedFrame(id, flat, res.valid, weight, detail)

        val rec = FrameRecord(id, System.currentTimeMillis(), weight, res.inliers, res.tilesRefined, angle)
        manifest = manifest.copy(frames = manifest.frames + rec, nextFrameId = id + 1)
        if (manifest.frames.size - manifest.checkpointFrames >= CHECKPOINT_EVERY) checkpoint()
        writeSource()
        return Outcome(true, "Frame added · ${res.inliers} matches · ${res.tilesRefined}/${res.tilesTotal} tiles refined")
    }

    /** Removes the most recent frame and everything it contributed. */
    fun discardLast(): Boolean {
        val last = manifest.frames.lastOrNull() ?: return false
        val a = ensureStack()
        manifest = manifest.copy(frames = manifest.frames.dropLast(1))
        val lf = lastFrame
        if (lf != null && lf.id == last.id) {
            a.add(lf.flat, lf.valid, lf.weight, manifest.glareRejection, sign = -1f, detail = lf.detail) // exact inverse
            lf.release()
            lastFrame = null
        } else {
            rebuild()
        }
        File(dir, "$FRAMES/f_${last.id}.png").delete()
        File(dir, "$FRAMES/f_${last.id}_v.png").delete()
        if (manifest.checkpointFrames > manifest.frames.size) checkpoint()
        writeSource()
        return true
    }

    /** Rebuilds the whole stack from the stored frames with a new glare-rejection strength. */
    fun restack(glare: Float) {
        manifest = manifest.copy(glareRejection = glare)
        if (manifest.frames.isEmpty()) { writeManifest(); return }
        rebuild()
        checkpoint()
        writeSource()
    }

    /** Switches detail mode (per-pixel sharpness weighting) and rebuilds the stack. */
    fun setDetailMode(on: Boolean) {
        manifest = manifest.copy(detailMode = on)
        if (manifest.frames.isEmpty()) { writeManifest(); return }
        rebuild()
        checkpoint()
        writeSource()
    }

    /**
     * Rotates (quarter turns, clockwise) and crops the reference. Only before extra shots were
     * added, since stored frames are aligned to the reference geometry.
     * @param l,t,r,b crop rectangle, normalized to the rotated image
     */
    fun reframeReference(quarterTurns: Int, l: Float, t: Float, r: Float, b: Float): Boolean {
        if (manifest.frames.isNotEmpty() || !hasReference) return false
        var img = referenceMat().clone()
        repeat(((quarterTurns % 4) + 4) % 4) {
            val rot = Mat()
            Core.rotate(img, rot, Core.ROTATE_90_CLOCKWISE)
            img.release(); img = rot
        }
        val x0 = (l.coerceIn(0f, 1f) * img.cols()).toInt()
        val y0 = (t.coerceIn(0f, 1f) * img.rows()).toInt()
        val x1 = (r.coerceIn(0f, 1f) * img.cols()).toInt().coerceAtLeast(x0 + 16).coerceAtMost(img.cols())
        val y1 = (b.coerceIn(0f, 1f) * img.rows()).toInt().coerceAtLeast(y0 + 16).coerceAtMost(img.rows())
        val sub = img.submat(y0, y1, x0, x1)
        val cropped = sub.clone()
        sub.release(); img.release()
        File(dir, MASK).delete()
        focus?.release(); focus = null; focusLoaded = false
        val m = manifest
        saveReference(cropped, m.lens, m.tiltCorrectedDeg, m.referenceRotation)
        return true
    }

    // ---------------- results ----------------

    /**
     * The current best image. Stacked frames are flat-fielded (paper = white); multiplying by the
     * reference's lighting gives back a photo-like image, so the editor's paper correction slider
     * behaves the same for single shots and stacks — only without glare and with less noise.
     */
    /** The reference image (before stacking), e.g. for cropping. */
    fun referenceBitmap(): Bitmap = LinearColor.rgb8ToBitmap(referenceMat())

    fun resultBitmap(): Bitmap {
        if (manifest.frames.isEmpty()) return LinearColor.rgb8ToBitmap(referenceMat())
        val lin = ensureStack().result()
        Core.multiply(lin, refIllumination(), lin)
        val rgb = LinearColor.linearToSrgb8(lin)
        lin.release()
        return LinearColor.rgb8ToBitmap(rgb).also { rgb.release() }
    }

    fun coverage(cols: Int, rows: Int): FloatArray? =
        if (manifest.frames.isEmpty()) null else ensureStack().coverage(cols, rows)

    fun checkpoint() {
        val a = acc ?: return
        a.save(File(dir, STACK))
        manifest = manifest.copy(checkpointFrames = manifest.frames.size)
        writeManifest()
    }

    // ---------------- internals ----------------

    private fun referenceMat(): Mat = reference ?: LinearColor.bitmapToRgb8(
        BitmapIO.decode(File(dir, REFERENCE), Int.MAX_VALUE),
    ).also { reference = it }

    /** The editor's selection at reference size, or null. */
    private fun focusMask(): Mat? {
        if (focusLoaded) return focus
        focusLoaded = true
        val f = File(dir, MASK)
        if (!f.exists() || !hasReference) return null
        focus = runCatching {
            val rgba = Mat()
            Utils.bitmapToMat(BitmapIO.decode(f, Int.MAX_VALUE), rgba)
            val g = Mat()
            Imgproc.cvtColor(rgba, g, Imgproc.COLOR_RGBA2GRAY)
            rgba.release()
            Imgproc.resize(g, g, Size(manifest.refWidth.toDouble(), manifest.refHeight.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            Imgproc.threshold(g, g, 127.0, 255.0, Imgproc.THRESH_BINARY)
            val frac = Core.countNonZero(g).toDouble() / g.total()
            if (frac in 0.01..0.97) g else { g.release(); null }
        }.getOrNull()
        return focus
    }

    private fun refIllumination(): Mat = refIllum ?: run {
        val lin = LinearColor.srgb8ToLinear(referenceMat())
        PaperIllumination.estimate(lin, focusMask()).also { lin.release() }
    }.also { refIllum = it }

    private fun ensureAligner(): FrameAligner = aligner ?: FrameAligner(referenceMat(), focusMask()).also { aligner = it }

    /**
     * Detail mode: weight = (local sharpness + noise floor)^2. Sharp shots (close-ups, in focus,
     * no motion blur) dominate wherever they are sharper; flat paper areas stay evenly weighted.
     * Near a frame's edge the weight drops to zero (the black border would look "sharp").
     */
    private fun detailWeights(rgb8: Mat, valid: Mat?): Mat? {
        if (!manifest.detailMode) return null
        val gray = Mat()
        Imgproc.cvtColor(rgb8, gray, Imgproc.COLOR_RGB2GRAY)
        val lap = Mat()
        Imgproc.Laplacian(gray, lap, CvType.CV_32F, 3)
        gray.release()
        Core.absdiff(lap, Scalar(0.0), lap)
        Imgproc.GaussianBlur(lap, lap, Size(0.0, 0.0), 3.0)
        Core.add(lap, Scalar(6.0), lap)
        Core.multiply(lap, lap, lap)
        Core.multiply(lap, Scalar(1.0 / 400.0), lap) // keep magnitudes moderate
        if (valid != null) {
            val inner = Mat()
            val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(33.0, 33.0))
            Imgproc.erode(valid, inner, k)
            Core.bitwise_not(inner, inner)
            lap.setTo(Scalar(0.0), inner)
            k.release(); inner.release()
        }
        return lap
    }

    /** rgb8 in reference geometry -> flat-fielded linear frame (paper = 1). */
    private fun flatFor(rgb8: Mat): Mat {
        val lin = LinearColor.srgb8ToLinear(rgb8)
        val illum = PaperIllumination.estimate(lin, focusMask())
        return PaperIllumination.flatten(lin, illum, 1f).also { lin.release(); illum.release() }
    }

    private fun ensureStack(): StackAccumulator {
        acc?.let { return it }
        val ref = referenceMat()
        val loaded = StackAccumulator.load(File(dir, STACK))
        val cp = manifest.checkpointFrames
        if (loaded != null && loaded.width == ref.cols() && loaded.height == ref.rows() &&
            loaded.frames == cp + 1 && cp <= manifest.frames.size
        ) {
            acc = loaded
            // Frames added after the last checkpoint are replayed from disk.
            manifest.frames.drop(cp).forEach { replay(loaded, it) }
        } else {
            rebuild()
        }
        return acc!!
    }

    private fun rebuild() {
        lastFrame?.release()
        lastFrame = null
        val ref = referenceMat()
        val a = StackAccumulator(ref.cols(), ref.rows())
        val valid = Mat(ref.rows(), ref.cols(), CvType.CV_8UC1, Scalar(255.0))
        val flat = flatFor(ref)
        val detail = detailWeights(ref, null)
        a.add(flat, valid, 1f, manifest.glareRejection, detail = detail)
        flat.release(); valid.release(); detail?.release()
        manifest.frames.forEach { replay(a, it) }
        acc = a
    }

    private fun replay(a: StackAccumulator, r: FrameRecord) {
        val fImg = File(dir, "$FRAMES/f_${r.id}.png")
        val fVal = File(dir, "$FRAMES/f_${r.id}_v.png")
        if (!fImg.exists() || !fVal.exists()) return
        val rgb = LinearColor.bitmapToRgb8(BitmapIO.decode(fImg, Int.MAX_VALUE))
        val rgba = Mat()
        Utils.bitmapToMat(BitmapIO.decode(fVal, Int.MAX_VALUE), rgba)
        val valid = Mat()
        Imgproc.cvtColor(rgba, valid, Imgproc.COLOR_RGBA2GRAY)
        val flat = flatFor(rgb)
        val detail = detailWeights(rgb, valid)
        a.add(flat, valid, r.weight, manifest.glareRejection, detail = detail)
        listOf(rgb, rgba, valid, flat).forEach { it.release() }
        detail?.release()
    }

    private fun resetStack() {
        acc = null
        lastFrame?.release(); lastFrame = null
        aligner?.close(); aligner = null
        refIllum?.release(); refIllum = null
        File(dir, STACK).delete()
        File(dir, "$STACK.prev").delete()
    }

    /** Sensor-oriented capture -> upright working image (8UC3) and its focal length in px. */
    private fun preprocess(raw: Bitmap, rotationDegrees: Int, lens: LensCalibration): Pair<Mat, Double> {
        val scaled = BitmapIO.scaleToMax(raw, PROJECT_MAX)
        var rgb = LinearColor.bitmapToRgb8(scaled)
        if (scaled !== raw) scaled.recycle()
        val focal = lens.focalPx(rgb.cols(), rgb.rows())
        if (lens.needsSoftwareUndistort) {
            val u = lens.undistort(rgb, undistortCache)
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

    /** Writes source.jpg + preview.jpg and bumps the version. */
    private fun writeSource() {
        val bmp = resultBitmap()
        BitmapIO.saveJpeg(bmp, File(dir, SOURCE), 97)
        BitmapIO.saveJpeg(BitmapIO.scaleToMax(bmp, 400), File(dir, PREVIEW), 85)
        manifest = manifest.copy(version = manifest.version + 1)
        writeManifest()
    }

    private fun writeManifest() = writeManifest(dir, manifest)

    override fun close() {
        lastFrame?.release(); lastFrame = null
        aligner?.close(); aligner = null
        reference?.release(); reference = null
        refIllum?.release(); refIllum = null
        focus?.release(); focus = null
        acc = null
    }

    companion object {
        /** Working resolution (long edge). Stack accumulators cost ~34 bytes per pixel. */
        const val PROJECT_MAX = 2200
        const val CHECKPOINT_EVERY = 3
        private const val MANIFEST = "manifest.json"
        private const val REFERENCE = "reference.jpg"
        private const val STACK = "stack.bin"
        private const val FRAMES = "frames"
        const val SOURCE = "source.jpg"
        const val PREVIEW = "preview.jpg"
        const val MASK = "mask.png"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun create(projectsDir: File): Project {
            val id = "p_${System.currentTimeMillis()}"
            val dir = File(projectsDir, id).apply { mkdirs() }
            return Project(dir, ProjectManifest(id, System.currentTimeMillis())).also { it.writeManifest() }
        }

        fun open(dir: File): Project? = readManifest(dir)?.let { Project(dir, it) }

        fun readManifest(dir: File): ProjectManifest? = runCatching {
            json.decodeFromString<ProjectManifest>(File(dir, MANIFEST).readText())
        }.getOrNull()

        private fun writeManifest(dir: File, m: ProjectManifest) {
            val tmp = File(dir, "$MANIFEST.tmp")
            tmp.writeText(json.encodeToString(m))
            tmp.renameTo(File(dir, MANIFEST))
        }

        /** Saves the editor state without loading the (heavy) project. */
        @Synchronized
        fun saveDoc(dir: File, doc: EditorDoc) {
            val m = readManifest(dir) ?: return
            writeManifest(dir, m.copy(doc = doc))
        }

        /** Stores the editor's selection so stacking can focus on the drawing. */
        fun saveMask(dir: File, mask: Bitmap) = BitmapIO.savePng(mask, File(dir, MASK))

        fun list(projectsDir: File): List<Pair<File, ProjectManifest>> =
            projectsDir.listFiles { f -> f.isDirectory }.orEmpty()
                .mapNotNull { d -> readManifest(d)?.takeIf { it.refWidth > 0 }?.let { d to it } }
                .sortedByDescending { it.second.createdAt }

        /** Laplacian variance at a fixed small size: a cheap focus / motion-blur measure. */
        fun sharpness(rgb: Mat): Double {
            val s = min(1.0, 800.0 / max(rgb.cols(), rgb.rows()))
            val small = Mat()
            Imgproc.resize(rgb, small, Size(rgb.cols() * s, rgb.rows() * s), 0.0, 0.0, Imgproc.INTER_AREA)
            val g = Mat()
            Imgproc.cvtColor(small, g, Imgproc.COLOR_RGB2GRAY)
            val lap = Mat()
            Imgproc.Laplacian(g, lap, CvType.CV_64F)
            val mean = MatOfDouble(); val std = MatOfDouble()
            Core.meanStdDev(lap, mean, std)
            val sd = std.toArray()[0]
            listOf(small, g, lap, mean, std).forEach { it.release() }
            return sd * sd
        }
    }
}
