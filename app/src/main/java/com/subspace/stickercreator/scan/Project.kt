package com.subspace.stickercreator.scan

import android.graphics.Bitmap
import com.subspace.stickercreator.data.EditorDoc
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.image.LinearColor
import com.subspace.stickercreator.image.PaperIllumination
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.Json
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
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
    /** (legacy, unused) */
    val checkpointFrames: Int = 0,
    /** Frames merged into the reference by a detail burst (0 = single photo / import). */
    val burstFrames: Int = 0,
    /** Identifies what source.jpg was computed from, so reopening can reuse it. */
    val sourceKey: String? = null,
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
 *  - source.jpg           current best image = what the editor works on
 *  - mask.png             the editor's selection: tells stacking what the important part is
 *  - preview.jpg          thumbnail
 *
 * Because aligned frames are kept, the last frame can be discarded exactly and the stack can be
 * recomputed (e.g. with a different glare setting) at any time.
 * Not thread safe: callers serialize access.
 */
class Project private constructor(val dir: File, manifest: ProjectManifest) : AutoCloseable {
    var manifest: ProjectManifest = manifest
        private set

    private var reference: Mat? = null
    private var refIllum: Mat? = null
    private var aligner: FrameAligner? = null
    private var focus: Mat? = null
    private var focusLoaded = false
    private val undistortCache = UndistortCache()
    /** Per-pixel robust stack (frames kept in native memory); null = not loaded yet. */
    private var robust: RobustStack? = null
    private var resultCache: Pair<String, Bitmap>? = null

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

    /**
     * Detail burst result (upright, full resolution) -> lens is already handled by the caller;
     * applies the gravity angle correction and keeps up to [BURST_MAX] px.
     */
    fun setReferenceFromBurst(
        img0: Mat,
        focalPx: Double,
        motion: MotionSnapshot,
        lens: LensCalibration,
        frames: Int,
        principal: Point? = null,
    ): Outcome {
        var img = img0
        var tilt = 0f
        PerspectiveCorrection.rectify(img, motion.gravity, focalPx, principal = principal)?.let {
            img.release(); img = it.image; tilt = it.tiltDeg
        }
        saveReference(img, lens, tilt, motion.rotation?.toList(), maxSize = BURST_MAX, burstFrames = frames)
        return Outcome(true, "High-resolution picture from $frames frames (${manifest.refWidth} x ${manifest.refHeight}).")
    }

    private fun saveReference(
        img0: Mat,
        lens: LensCalibration?,
        tilt: Float,
        rotation: List<Float>?,
        maxSize: Int = PROJECT_MAX,
        burstFrames: Int = manifest.burstFrames,
    ) {
        var img = img0
        if (max(img.cols(), img.rows()) > maxSize) {
            val s = maxSize.toDouble() / max(img.cols(), img.rows())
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
            frames = emptyList(), checkpointFrames = 0, rejected = 0, burstFrames = burstFrames,
        )
        writeSource()
    }

    // ---------------- frames ----------------

    fun addFrame(raw: Bitmap, rotationDegrees: Int, motion: MotionSnapshot, lens: LensCalibration): Outcome {
        // Frames are kept at (up to) the reference's resolution, so a high-resolution reference
        // from a detail burst is matched with as much detail as the camera gives.
        val (img, _) = preprocess(raw, rotationDegrees, lens, max(PROJECT_MAX, max(manifest.refWidth, manifest.refHeight)))
        val angle = motion.angleTo(manifest.referenceRotation?.toFloatArray())
        val sharp = sharpness(img)
        val (res, fail) = ensureAligner().align(img)
        img.release()
        if (res == null) {
            manifest = manifest.copy(rejected = manifest.rejected + 1)
            writeManifest()
            return Outcome(false, fail?.reason ?: "Alignment failed")
        }
        val refSharp = manifest.referenceSharpness.takeIf { it > 0 } ?: sharp
        // Blurrier than the reference (motion / focus blur) counts much less: averaging it in
        // would soften the result.
        val sharpRatio = (sharp / refSharp).toFloat().coerceIn(0f, 1f)
        val weight = (sharpRatio * sharpRatio).coerceAtLeast(0.05f) *
            (0.4f + 0.6f * motion.score) *
            (res.inliers / 200f).coerceIn(0.4f, 1f)

        val id = manifest.nextFrameId
        val fd = File(dir, FRAMES).apply { mkdirs() }
        BitmapIO.savePng(LinearColor.rgb8ToBitmap(res.warped), File(fd, "f_$id.png"))
        BitmapIO.savePng(LinearColor.maskToBitmap(res.valid), File(fd, "f_${id}_v.png"))

        val rec = FrameRecord(id, System.currentTimeMillis(), weight, res.inliers, if (res.refined) 1 else 0, angle)
        robust?.let { rs ->
            if (rs.size >= maxFrames()) {
                // full: drop the weakest extra frame (it stays on disk)
                val weakest = manifest.frames.filter { it.id in rs.ids }.minByOrNull { it.weight }
                if (weakest != null && weakest.weight < weight) rs.remove(weakest.id)
            }
            if (rs.size < maxFrames()) {
                val flat = flatFor(res.warped)
                rs.add(robustFrame(id, res.warped, flat, res.valid.clone(), weight))
                flat.release()
            }
        }
        res.warped.release(); res.valid.release()

        manifest = manifest.copy(frames = manifest.frames + rec, nextFrameId = id + 1)
        writeSource()
        return Outcome(true, "Frame added · ${res.inliers} matches · ${if (res.refined) "fine-aligned" else "no fine alignment needed"}")
    }

    /** Removes the most recent frame and everything it contributed. */
    fun discardLast(): Boolean {
        val last = manifest.frames.lastOrNull() ?: return false
        manifest = manifest.copy(frames = manifest.frames.dropLast(1))
        // (if the stack was full, a frame that was left out may fit again: reload)
        if (manifest.frames.size + 1 >= maxFrames()) { robust?.close(); robust = null } else robust?.remove(last.id)
        File(dir, "$FRAMES/f_${last.id}.png").delete()
        File(dir, "$FRAMES/f_${last.id}_v.png").delete()
        writeSource()
        return true
    }

    /** Rebuilds the whole stack from the stored frames with a new glare-rejection strength. */
    fun restack(glare: Float) {
        manifest = manifest.copy(glareRejection = glare)
        if (manifest.frames.isEmpty()) { writeManifest(); return }
        writeSource()
    }

    /** Switches detail mode (per-pixel sharpness weighting) and rebuilds the stack. */
    fun setDetailMode(on: Boolean) {
        manifest = manifest.copy(detailMode = on)
        robust?.close(); robust = null // sharpness maps depend on the mode
        if (manifest.frames.isEmpty()) { writeManifest(); return }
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
        saveReference(cropped, m.lens, m.tiltCorrectedDeg, m.referenceRotation, maxSize = max(cropped.cols(), cropped.rows()))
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
        val key = resultKey()
        resultCache?.let { (k, b) -> if (k == key && !b.isRecycled) return b }
        // Reopened project: source.jpg already holds exactly this result.
        val src = File(dir, SOURCE)
        if (manifest.sourceKey == key && src.exists()) {
            runCatching { BitmapIO.decode(src, Int.MAX_VALUE) }.getOrNull()?.let {
                resultCache = key to it
                return it
            }
        }
        val lin = ensureRobust().result(manifest.glareRejection)
        Core.multiply(lin, refIllumination(), lin)
        val rgb = LinearColor.linearToSrgb8(lin)
        lin.release()
        return LinearColor.rgb8ToBitmap(rgb).also { rgb.release(); resultCache = key to it }
    }

    /** Shots per cell (only once the stack is loaded; null before that or without extra shots). */
    fun coverage(cols: Int, rows: Int): FloatArray? =
        if (manifest.frames.isEmpty()) null else robust?.coverage(cols, rows)

    private fun resultKey() = listOf(
        manifest.frames.map { it.id }, manifest.glareRejection, manifest.detailMode,
        manifest.refWidth, manifest.refHeight, maxFrames(),
    ).toString()

    private fun maxFrames() = RobustStack.maxFrames(manifest.refWidth, manifest.refHeight)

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
     * Sharpness = blurred |Laplacian| + noise floor, capped (so one crisp highlight edge or noisy
     * frame cannot dominate), 0 near the frame edge. 32FC1 in 0..[DETAIL_CAP], or null when
     * detail mode is off.
     */
    private fun detailBase(rgb8: Mat, valid: Mat?): Mat? {
        if (!manifest.detailMode) return null
        val gray = Mat()
        Imgproc.cvtColor(rgb8, gray, Imgproc.COLOR_RGB2GRAY)
        val lap = Mat()
        Imgproc.Laplacian(gray, lap, CvType.CV_32F, 3)
        gray.release()
        Core.absdiff(lap, Scalar(0.0), lap)
        Imgproc.GaussianBlur(lap, lap, Size(0.0, 0.0), 3.0)
        Core.add(lap, Scalar(6.0), lap)
        Core.min(lap, Scalar(DETAIL_CAP), lap)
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

    /** Loads (lazily) the reference + the best frames that fit the memory budget. */
    private fun ensureRobust(): RobustStack {
        robust?.let { return it }
        val ref = referenceMat()
        val rs = RobustStack(ref.cols(), ref.rows())
        val flat = flatFor(ref)
        rs.add(robustFrame(-1, ref, flat, null, 1f))
        flat.release()
        val chosen = manifest.frames.sortedByDescending { it.weight }.take(maxFrames() - 1).map { it.id }.toSet()
        for (r in manifest.frames) {
            if (r.id !in chosen) continue
            val (rgb, valid) = loadFrame(r) ?: continue
            val f = flatFor(rgb)
            rs.add(robustFrame(r.id, rgb, f, valid, r.weight))
            rgb.release(); f.release()
        }
        robust = rs
        return rs
    }

    /** [valid] is taken over by the frame. */
    private fun robustFrame(id: Int, rgb8: Mat, flat: Mat, valid: Mat?, weight: Float): RobustStack.Frame {
        val scaled = Mat()
        val inv = 1.0 / RobustStack.RANGE
        Core.multiply(flat, Scalar(inv, inv, inv), scaled)
        val flat8 = LinearColor.linearToSrgb8(scaled)
        scaled.release()
        val detail8 = detailBase(rgb8, valid)?.let { d -> Mat().also { d.convertTo(it, CvType.CV_8UC1); d.release() } }
        return RobustStack.Frame(id, flat8, valid, weight, detail8)
    }

    /** Stored aligned frame -> (rgb8, valid) or null if its files are missing. */
    private fun loadFrame(r: FrameRecord): Pair<Mat, Mat>? {
        val fImg = File(dir, "$FRAMES/f_${r.id}.png")
        val fVal = File(dir, "$FRAMES/f_${r.id}_v.png")
        if (!fImg.exists() || !fVal.exists()) return null
        val rgb = LinearColor.bitmapToRgb8(BitmapIO.decode(fImg, Int.MAX_VALUE))
        val rgba = Mat()
        Utils.bitmapToMat(BitmapIO.decode(fVal, Int.MAX_VALUE), rgba)
        val valid = Mat()
        Imgproc.cvtColor(rgba, valid, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        return rgb to valid
    }

    /** rgb8 in reference geometry -> flat-fielded linear frame (paper = 1). */
    private fun flatFor(rgb8: Mat): Mat {
        val lin = LinearColor.srgb8ToLinear(rgb8)
        val illum = PaperIllumination.estimate(lin, focusMask())
        return PaperIllumination.flatten(lin, illum, 1f).also { lin.release(); illum.release() }
    }

    private fun resetStack() {
        robust?.close(); robust = null
        resultCache = null
        aligner?.close(); aligner = null
        refIllum?.release(); refIllum = null
        File(dir, STACK).delete() // (legacy checkpoints)
        File(dir, "$STACK.prev").delete()
    }

    /** Sensor-oriented capture -> upright working image (8UC3) and its focal length in px. */
    private fun preprocess(raw: Bitmap, rotationDegrees: Int, lens: LensCalibration, maxSize: Int = PROJECT_MAX): Pair<Mat, Double> {
        val scaled = BitmapIO.scaleToMax(raw, maxSize)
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
        manifest = manifest.copy(version = manifest.version + 1, sourceKey = if (manifest.frames.isEmpty()) null else resultKey())
        writeManifest()
    }

    private fun writeManifest() = writeManifest(dir, manifest)

    override fun close() {
        robust?.close(); robust = null
        resultCache = null
        aligner?.close(); aligner = null
        reference?.release(); reference = null
        refIllum?.release(); refIllum = null
        focus?.release(); focus = null
    }

    companion object {
        /** Working resolution (long edge) of single photos, imports and glare shots. */
        val PROJECT_MAX: Int get() = com.subspace.stickercreator.data.ResolutionLimit.photo
        /** Long edge of a detail burst result. */
        /** Long side of burst results; matches the editor's export size (more would be dropped there). */
        val BURST_MAX: Int get() = com.subspace.stickercreator.data.ResolutionLimit.max
        private const val MANIFEST = "manifest.json"
        private const val DOC = "doc.json"
        private const val REFERENCE = "reference.jpg"
        private const val DETAIL_CAP = 60.0
        private const val STACK = "stack.bin"
        private const val FRAMES = "frames"
        const val SOURCE = "source.jpg"
        const val PREVIEW = "preview.jpg"
        /** The finished sticker (transparent, fitted into a square) for the project list. */
        const val ICON = "icon.png"
        const val ICON_SIZE = 128
        const val MASK = "mask.png"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        @Synchronized
        fun create(projectsDir: File): Project {
            // (several created in a row: never the same id twice)
            var stamp = System.currentTimeMillis()
            while (File(projectsDir, "p_$stamp").exists()) stamp++
            val id = "p_$stamp"
            val dir = File(projectsDir, id).apply { mkdirs() }
            return Project(dir, ProjectManifest(id, System.currentTimeMillis())).also { it.writeManifest() }
        }

        fun open(dir: File): Project? = readManifest(dir)?.let { Project(dir, it) }

        fun readManifest(dir: File): ProjectManifest? = runCatching {
            json.decodeFromString<ProjectManifest>(File(dir, MANIFEST).readText())
        }.getOrNull()

        /** Gives an imported project (in [dir]) a new id; it is listed as newest. */
        fun assignId(dir: File, id: String) {
            val m = requireNotNull(readManifest(dir)) { "No manifest" }
            writeManifest(dir, m.copy(id = id, createdAt = System.currentTimeMillis()))
        }

        private fun writeManifest(dir: File, m: ProjectManifest) {
            val tmp = File(dir, "$MANIFEST.tmp")
            tmp.writeText(json.encodeToString(m))
            tmp.renameTo(File(dir, MANIFEST))
        }

        /**
         * Saves the editor state to its own file, streamed (no image-sized strings, the manifest
         * is not read or rewritten).
         */
        @OptIn(ExperimentalSerializationApi::class)
        @Synchronized
        fun saveDoc(dir: File, doc: EditorDoc) {
            val tmp = File(dir, "$DOC.tmp")
            tmp.outputStream().buffered().use { json.encodeToStream(EditorDoc.serializer(), doc, it) }
            tmp.renameTo(File(dir, DOC))
        }

        /**
         * The editor state: its own file, or (older projects) the one inside the manifest, which
         * is then moved out so the manifest stays small.
         */
        @OptIn(ExperimentalSerializationApi::class)
        @Synchronized
        fun loadDoc(dir: File, m: ProjectManifest): EditorDoc {
            val f = File(dir, DOC)
            val doc = if (f.exists()) {
                runCatching { f.inputStream().buffered().use { json.decodeFromStream(EditorDoc.serializer(), it) } }
                    .getOrElse { m.doc }
            } else m.doc
            if (m.doc != EditorDoc()) {
                if (!f.exists()) saveDoc(dir, doc)
                writeManifest(dir, m.copy(doc = EditorDoc()))
            }
            return doc
        }

        /** Stores the editor's selection so stacking can focus on the drawing. */
        fun saveMask(dir: File, mask: Bitmap) = BitmapIO.savePng(mask, File(dir, MASK))

        fun list(projectsDir: File): List<Pair<File, ProjectManifest>> =
            projectsDir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty()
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
