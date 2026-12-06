package com.subspace.stickercreator.image

import android.graphics.Bitmap
import com.subspace.stickercreator.data.EditorDoc
import com.subspace.stickercreator.data.RenderMode
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.data.SelectionOp
import org.opencv.core.Point
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * CPU-prepared inputs for [StickerShader]; all ARGB_8888 and the same size.
 * [inkBias]: local ink threshold shift (0.5 = none), null when nothing was painted.
 * [borderInner]: where the border is "filled inside" (away from its outer edge), null = one color.
 * [removed]: outline cleanup review, what the pending cleanup would remove; null otherwise.
 */
class PreparedLayers(
    val base: Bitmap,
    val mask: Bitmap,
    val border: Bitmap,
    val ink: Bitmap,
    val inkBias: Bitmap?,
    val borderInner: Bitmap? = null,
    val removed: Bitmap? = null,
)

/**
 * CPU half of the editor: lighting correction, segmentation context, selection mask, border,
 * line-art pre-blur. Each stage is cached by its inputs, so e.g. changing the border width does
 * not redo the cutout, and a new brush stroke only replays the selection from that stroke on.
 * Not thread safe: use from one coroutine at a time.
 */
class StickerPipeline(source: Bitmap, private val lowMemory: Boolean = false) : AutoCloseable {
    private val w = source.width
    private val h = source.height
    private val shortSide = min(w, h)

    // large (32-bit float, 3 channels); low memory: freed once the colors are prepared
    private var linear: Mat? = LinearColor.bitmapToLinear(source)
    private var illumination: Mat? = PaperIllumination.estimate(linear!!)

    /**
     * The selection always works on the fully light-corrected image, so look settings (paper
     * correction strength, exposure, ...) never change what gets cut out; only the selection's
     * own sensitivity settings do.
     */
    private val maskFlat: Mat = PaperIllumination.flatten(linear!!, illumination!!, 1f)

    private var flatKey: Float? = null
    private var flatRgb8: Mat? = null

    /** The light-corrected image as is (ink source). */
    private var plain: Bitmap? = null
    private var baseKey: Any? = null
    /** Color-smoothed / quantized image (null = same as the flat image). */
    private var simpleKey: Any? = null
    private var simple: Mat? = null
    /** Colors after the CPU edits (smoothing, quantization, detail); [baseOwned] = must be released. */
    private var baseMat: Mat? = null
    private var baseOwned = false
    private var base: Bitmap? = null
    /** The light-corrected photo without any edits (ink source option), made on demand. */
    private var origRgb8: Mat? = null
    private var inkKey: Any? = null
    private var inkMat: Mat? = null
    private var inkOwned = false
    private var ink: Bitmap? = null

    private val inkComposer = InkBiasComposer(if (lowMemory) 1 else 8)
    private var biasKey: Any? = null
    private var biasMat: Mat? = null
    private var biasBmp: Bitmap? = null
    /** Base with the blur halo around lines removed ("crisp black lines"). */
    private var crispKey: Any? = null
    private var crispBmp: Bitmap? = null
    private var crispMat: Mat? = null
    /** Correction layer (Retouch tab) over the colors and over the ink source. */
    private val baseRetouch = Retouch.Cache()
    private val inkRetouch = Retouch.Cache()
    /** Edge fix over the colors and the ink source, and its local strength painting. */
    private val baseEdge = EdgeFix.Cache()
    private val inkEdge = EdgeFix.Cache()
    private val edgeComposer = InkBiasComposer(if (lowMemory) 1 else 8)
    /** Mask with the edge fix's removed pixels faded out (remove mode). */
    private var trimKey: Any? = null
    private var trimMask: Mat? = null
    private var trimBmp: Bitmap? = null

    private var ctxKey: Any? = null
    private var ctx: Segmentation.Context? = null
    /** Contexts for steps with their own sensitivity, by (tolerance, gapRadius); LRU. */
    private val opContexts = LinkedHashMap<Pair<Float, Float>, Segmentation.Context>(8, 0.75f, true)
    private val composer = MaskComposer(if (lowMemory) 1 else 24)

    private var maskKey: Any? = null
    private var mask: Mat? = null
    private var maskBmp: Bitmap? = null

    private var borderKey: Any? = null
    private var borderBmp: Bitmap? = null
    private var innerBmp: Bitmap? = null

    /** Selection outline (marching ants): closed polygons, normalized x,y pairs. */
    private var outline: List<FloatArray> = emptyList()

    /** Outline of the last step's brush area, when that step is an adjustable brush. */
    private var stepKey: Any? = null
    private var stepOutline: List<FloatArray> = emptyList()

    private var cleanupKey: Any? = null
    private var cleanupRaw: Mat? = null
    private var removedKey: Any? = null
    private var removedBmp: Bitmap? = null

    /**
     * @param cleanup an outline cleanup step under review: [PreparedLayers.removed] then shows
     *   what it would remove from the current selection (it is not applied).
     */
    fun prepare(doc: EditorDoc, cleanup: SelectionOp? = null): PreparedLayers {
        val s = doc.settings
        val pp = s.toPixels(shortSide)

        // 1. paper flat-field
        if (flatKey != s.paperFlatten) {
            flatRgb8?.release()
            val f = PaperIllumination.flatten(linear!!, illumination!!, s.paperFlatten)
            flatRgb8 = LinearColor.linearToSrgb8(f)
            f.release() // only the 8-bit colors are used further on
            if (lowMemory) {
                // one-shot (export): the settings do not change, these are not needed again
                linear?.release(); linear = null
                illumination?.release(); illumination = null
            }
            flatKey = s.paperFlatten
            plain = LinearColor.rgb8ToBitmap(flatRgb8!!)
            inkKey = null
            baseKey = null
        }

        // 1b. color smoothing / quantization (the ink layer keeps the unsmoothed image)
        val sk = listOf(flatKey, pp.colorSmoothPx, s.colorSmooth, s.colorLevels)
        if (simpleKey != sk) {
            simple?.release()
            simple = if (pp.colorSmoothPx < 0.5f && s.colorLevels < 2) null
            else ColorSimplify.apply(flatRgb8!!, pp.colorSmoothPx, s.colorSmooth, s.colorLevels)
            simpleKey = sk
        }
        // 1c. detail: denoise, clarity / texture, sharpening
        val bk = listOf(sk, pp.detail)
        if (baseKey != bk) {
            if (baseOwned) baseMat?.release()
            val src = simple ?: flatRgb8!!
            if (!pp.detail.isIdentity) {
                baseMat = DetailEnhance.apply(src, pp.detail)
                baseOwned = true
                base = LinearColor.rgb8ToBitmap(baseMat!!)
            } else {
                baseMat = src
                baseOwned = false
                base = if (simple != null) LinearColor.rgb8ToBitmap(simple!!) else plain
            }
            baseKey = bk
        }

        // 2. ink source: the edited colors or the plain photo, pre-blurred so the soft threshold
        //    yields smooth curves (line art, ink overlay, crisp lines)
        val needsInk = s.mode == RenderMode.LINE_ART || s.inkOverlay > 0f || s.crispInk
        val lineSigma = if (needsInk) pp.lineSigma else 0.0
        val ik = listOf(if (s.inkFromEdited) bk else "original", lineSigma)
        if (inkKey != ik) {
            if (inkOwned) inkMat?.release()
            val src = if (s.inkFromEdited) baseMat!! else original()
            if (lineSigma > 0.3) {
                val blurred = Mat()
                Imgproc.GaussianBlur(src, blurred, Size(0.0, 0.0), lineSigma)
                inkMat = blurred
                inkOwned = true
                ink = LinearColor.rgb8ToBitmap(blurred)
            } else {
                inkMat = src
                inkOwned = false
                ink = if (s.inkFromEdited) base else LinearColor.rgb8ToBitmap(src)
            }
            inkKey = ik
        }

        // 3. segmentation analysis (only depends on the cutout parameters)
        val ck = s.maskKey()
        fun params(tol: Float, gapRadius: Float) = Segmentation.Params(
            tolerance = tol,
            gapRadius = gapRadius,
            edgeSigma = pp.edgeSigma,
            minSpeckFraction = pp.minSpeckFraction,
            fillHoles = s.fillHoles,
        )
        if (ctxKey != ck) {
            ctx?.close()
            opContexts.values.forEach { it.close() }
            opContexts.clear()
            ctx = Segmentation.Context(maskFlat, params(s.paperTolerance, pp.gapRadius))
            ctxKey = ck
            maskKey = null
        }
        val globalCtx = ctx!!
        val ctxFor: (SelectionOp) -> Segmentation.Context = { op ->
            val tol = op.effectiveTolerance(s.paperTolerance)
            val gap = op.effectiveGapClose(s.gapClose)
            val gapRadius = gap * gap * shortSide * 0.08f
            if (tol == s.paperTolerance && gapRadius == pp.gapRadius) globalCtx
            else opContexts.getOrPut(tol to gapRadius) {
                while (opContexts.size >= MAX_OP_CONTEXTS) {
                    val eldest = opContexts.entries.first()
                    eldest.value.close()
                    opContexts.remove(eldest.key)
                }
                Segmentation.Context(maskFlat, params(tol, gapRadius))
            }
        }

        // 4. selection = base (auto cutout or everything) + selection operations
        //    (saving one element: cut to it later, in [prepareClipped]; this stays the whole selection)
        val mk = listOf(ctxKey, s.cutout, doc.ops)
        if (maskKey != mk) {
            val bin = composer.compose(globalCtx, ctxKey!!, s.cutout, doc.ops, ctxFor)
            mask?.release()
            mask = Segmentation.antiAlias(bin)
            maskBmp = LinearColor.maskToBitmap(mask!!)
            outline = contours(bin)
            maskKey = mk
            borderKey = null
        }

        // 4a. the area the last adjustable brush step covered (its sensitivity can still change)
        val lastBrush = doc.ops.lastOrNull()?.takeIf { it.tool == SelectTool.BRUSH && it.isAdjustable }
        val stk = lastBrush?.let { listOf(it.points, it.radius) }
        if (stepKey != stk) {
            stepOutline = lastBrush?.let { op ->
                val pts = op.points.chunked(2).filter { it.size == 2 }.map { Point(it[0] * w.toDouble(), it[1] * h.toDouble()) }
                val m = MaskComposer.strokeMask(w, h, pts, maxOf(1.0, op.radius * shortSide.toDouble()))
                contours(m).also { m.release() }
            } ?: emptyList()
            stepKey = stk
        }

        // 4b. outline cleanup review: what the pending cleanup removes (protected strokes excepted)
        val removed = if (cleanup == null) null else {
            val raw = cleanup.copy(protect = emptyList())
            val rk = listOf(mk, raw)
            if (cleanupKey != rk) {
                val before = composer.compose(globalCtx, ctxKey!!, s.cutout, doc.ops, ctxFor)
                val after = composer.compose(globalCtx, ctxKey!!, s.cutout, doc.ops + raw, ctxFor)
                cleanupRaw?.release()
                cleanupRaw = Mat().also { Core.subtract(before, after, it) }
                cleanupKey = rk
                removedKey = null
            }
            val pk = listOf(rk, cleanup.protect)
            if (removedKey != pk) {
                val r = cleanupRaw!!.clone()
                if (cleanup.protect.isNotEmpty()) {
                    val keep = MaskComposer.protectMask(w, h, cleanup.protect)
                    Core.subtract(r, keep, r)
                    keep.release()
                }
                removedBmp = LinearColor.maskToBitmap(r)
                r.release()
                removedKey = pk
            }
            removedBmp
        }

        // 6. local ink sensitivity painting
        val bik = listOf(ctxKey, doc.inkOps)
        if (biasKey != bik) {
            biasMat = inkComposer.compose(globalCtx, ctxKey!!, doc.inkOps)
            biasBmp = biasMat?.let { InkBiasComposer.toBitmap(it) }
            biasKey = bik
            crispKey = null
        }

        // 7. crisp black lines: remove the blur halo around the ink from the colors
        val shown = if (s.crispInk && s.mode != RenderMode.LINE_ART) {
            val haloPx = shortSide * 0.003f + lineSigma.toFloat()
            // threshold quantized, so dragging the slider does not redo this for every pixel step
            val thrQ = (s.inkThreshold * 100).roundToInt()
            val hk = listOf(bk, ik, biasKey, thrQ, haloPx)
            if (crispKey != hk) {
                val core = CrispInk.core(inkMat!!, thrQ / 100f, biasMat)
                val clean = CrispInk.removeHalo(baseMat!!, core, haloPx)
                crispBmp = LinearColor.rgb8ToBitmap(clean)
                core.release()
                crispMat?.release()
                crispMat = clean
                crispKey = hk
            }
            crispBmp!!
        } else {
            base!!
        }

        // 8. correction layer: retouch strokes over the colors and the ink source
        var shownOut = shown
        var inkOut = ink!!
        val crisp = s.crispInk && s.mode != RenderMode.LINE_ART
        var baseSrc: Mat = if (crisp) crispMat!! else baseMat!!
        var baseSrcKey: Any? = if (crisp) listOf("crisp", crispKey) else listOf("base", bk)
        var inkSrc: Mat = inkMat!!
        var inkSrcKey: Any? = ik
        if (doc.retouch.isNotEmpty()) {
            shownOut = baseRetouch.get(baseSrcKey, baseSrc, doc.retouch)
            baseSrc = baseRetouch.mat!!
            baseSrcKey = listOf(baseSrcKey, doc.retouch)
            if (needsInk) {
                inkOut = inkRetouch.get(inkSrcKey, inkSrc, doc.retouch)
                inkSrc = inkRetouch.mat!!
                inkSrcKey = listOf(inkSrcKey, doc.retouch)
            }
        }

        // saving one element: the rest only around it
        if (doc.clip.isNotEmpty() && cleanup == null) {
            val composed = composer.compose(globalCtx, ctxKey!!, s.cutout, doc.ops, ctxFor)
            return prepareClipped(doc, pp, composed, globalCtx, shownOut, inkOut, baseSrc, inkSrc, needsInk)
        }

        // 9. edge fix: recolor / soften the pixels along the cut edge (outer and holes), or (remove
        //    mode) make them transparent
        var maskOut: Mat = mask!!
        var maskOutBmp: Bitmap = maskBmp!!
        var maskOutKey: Any? = maskKey
        if (s.edgeFix) {
            val bias = edgeComposer.compose(globalCtx, ctxKey!!, doc.edgeOps)
            val ek = listOf(maskKey, s.edgeOuter, s.edgeInnerStyle, ctxKey, doc.edgeOps)
            val m = mask!!
            val bs = baseSrc
            shownOut = baseEdge.get(listOf(baseSrcKey, ek)) { EdgeFix.apply(bs, m, s, bias) }
            if (needsInk) {
                val isrc = inkSrc
                inkOut = inkEdge.get(listOf(inkSrcKey, ek)) { EdgeFix.apply(isrc, m, s, bias) }
            }
            if (EdgeFix.removes(s)) {
                val rk = listOf(baseSrcKey, ek)
                if (trimKey != rk) {
                    trimMask?.release()
                    trimMask = EdgeFix.removeMask(bs, m, s, bias)
                    trimBmp = LinearColor.maskToBitmap(trimMask!!)
                    trimKey = rk
                }
                maskOut = trimMask!!
                maskOutBmp = trimBmp!!
                maskOutKey = rk
            }
        }

        // 10. border (+ where a separate fill color goes: everything farther than the border
        //     width from the outer edge, i.e. filled holes and enclosed gaps), around the final mask
        val twoTone = s.borderFillColorArgb != null && s.borderFillColorArgb != s.borderColorArgb
        val brk = listOf(maskOutKey, pp.borderPx, pp.bridgePx, s.borderFillInside, twoTone)
        if (borderKey != brk) {
            val b = Segmentation.border(maskOut, pp.borderPx, pp.bridgePx, s.borderFillInside)
            borderBmp = LinearColor.maskToBitmap(b)
            innerBmp = if (twoTone) innerFill(b, pp.borderPx) else null
            b.release()
            borderKey = brk
        }
        return PreparedLayers(shownOut, maskOutBmp, borderBmp!!, inkOut, biasBmp, innerBmp, removed)
    }

    /**
     * Steps 9 and 10 (edge fix, border) for one element ([EditorDoc.clip]), only in a crop around
     * it: the selection [composed] cut to the element's loops, everything else cut from the
     * prepared whole-image layers. The layers are crop-sized (the render too); pixel sizes stay
     * those of the whole image. Leaves the editor's cached mask / border / edge fix alone.
     */
    private fun prepareClipped(
        doc: EditorDoc,
        pp: com.subspace.stickercreator.data.PixelParams,
        composed: Mat,
        globalCtx: Segmentation.Context,
        shown: Bitmap,
        inkLayer: Bitmap,
        baseSrc: Mat,
        inkSrc: Mat,
        needsInk: Boolean,
    ): PreparedLayers {
        val s = doc.settings
        // the element's extent (its added loops), plus room for the border and the edge fix
        var nx0 = 1f; var ny0 = 1f; var nx1 = 0f; var ny1 = 0f
        for (sh in doc.clip) {
            if (sh.mode == com.subspace.stickercreator.data.SelectMode.SUBTRACT) continue
            sh.points.chunked(2).filter { it.size == 2 }.forEach { (x, y) ->
                nx0 = min(nx0, x); nx1 = maxOf(nx1, x); ny0 = min(ny0, y); ny1 = maxOf(ny1, y)
            }
        }
        if (nx1 < nx0 || ny1 < ny0) { nx0 = 0f; ny0 = 0f; nx1 = 1f; ny1 = 1f }
        val edgePx = if (!s.edgeFix) 0f else maxOf(s.edgeOuter.width, s.edgeInnerStyle.width) * shortSide * 0.006f + shortSide * 0.01f
        val margin = kotlin.math.ceil(pp.borderPx + pp.bridgePx + edgePx + 6f).toInt()
        val x0 = ((nx0 * w).toInt() - margin).coerceIn(0, w - 1)
        val y0 = ((ny0 * h).toInt() - margin).coerceIn(0, h - 1)
        val x1 = (kotlin.math.ceil(nx1 * w.toDouble()).toInt() + margin).coerceIn(x0 + 1, w)
        val y1 = (kotlin.math.ceil(ny1 * h.toDouble()).toInt() + margin).coerceIn(y0 + 1, h)
        val roi = org.opencv.core.Rect(x0, y0, x1 - x0, y1 - y0)
        fun crop(b: Bitmap) = Bitmap.createBitmap(b, roi.x, roi.y, roi.width, roi.height)
        fun cropMat(m: Mat): Mat = m.submat(roi).let { v -> v.clone().also { v.release() } }

        // selection inside the element
        val bin = ElementShapes.mask(doc.clip, roi.width, roi.height, w, h, roi.x, roi.y)
        val sel = composed.submat(roi)
        Core.bitwise_and(sel, bin, bin)
        sel.release()
        val m = Segmentation.antiAlias(bin)
        bin.release()

        var shownOut = crop(shown)
        var inkOut = crop(inkLayer)
        var maskOut = m
        if (s.edgeFix) {
            val bias = edgeComposer.compose(globalCtx, ctxKey!!, doc.edgeOps)?.let(::cropMat)
            val bs = cropMat(baseSrc)
            shownOut = EdgeFix.apply(bs, m, s, bias, shortSide).let { r -> LinearColor.rgb8ToBitmap(r).also { r.release() } }
            if (needsInk) {
                val isrc = cropMat(inkSrc)
                inkOut = EdgeFix.apply(isrc, m, s, bias, shortSide).let { r -> LinearColor.rgb8ToBitmap(r).also { r.release() } }
                isrc.release()
            }
            if (EdgeFix.removes(s)) maskOut = EdgeFix.removeMask(bs, m, s, bias, shortSide)
            bs.release(); bias?.release()
        }
        val maskBitmap = LinearColor.maskToBitmap(maskOut)
        val twoTone = s.borderFillColorArgb != null && s.borderFillColorArgb != s.borderColorArgb
        val b = Segmentation.border(maskOut, pp.borderPx, pp.bridgePx, s.borderFillInside)
        val borderBitmap = LinearColor.maskToBitmap(b)
        val inner = if (twoTone) innerFill(b, pp.borderPx) else null
        b.release()
        if (maskOut !== m) maskOut.release()
        m.release()
        return PreparedLayers(shownOut, maskBitmap, borderBitmap, inkOut, biasBmp?.let(::crop), inner, null)
    }

    /**
     * The drawing under normalized [x], [y] as the Tap tool finds it (with the Cutout tab's
     * settings of the last [prepare]): binary 8UC1, caller releases. null = not prepared yet.
     */
    fun tapRegion(x: Float, y: Float): Mat? {
        val c = ctx ?: return null
        return MaskComposer.region(c, SelectionOp(SelectTool.AUTO, com.subspace.stickercreator.data.SelectMode.ADD, listOf(x, y)))
    }

    /** The selection outline as closed polygons in normalized coordinates (x,y pairs). */
    fun currentOutline(): List<FloatArray> = outline

    /** Outline of the last adjustable brush step's area (empty if the last step is something else). */
    fun currentStepOutline(): List<FloatArray> = stepOutline

    private fun contours(bin: Mat): List<FloatArray> {
        val list = ArrayList<MatOfPoint>()
        val hier = Mat()
        Imgproc.findContours(bin, list, hier, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        hier.release()
        val out = ArrayList<FloatArray>()
        val minArea = shortSide * shortSide * 2e-5
        for (c in list) {
            if (Imgproc.contourArea(c) < minArea) { c.release(); continue }
            val c2 = MatOfPoint2f(*c.toArray())
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(c2, approx, 0.8, true)
            val pts = approx.toArray()
            out += FloatArray(pts.size * 2) { i -> if (i % 2 == 0) (pts[i / 2].x / w).toFloat() else (pts[i / 2].y / h).toFloat() }
            c.release(); c2.release(); approx.release()
        }
        return out
    }

    /** Inside part of [border] (8UC1): farther than [borderPx] from the transparent outside. */
    private fun innerFill(border: Mat, borderPx: Float): Bitmap {
        val bin = Mat()
        Imgproc.threshold(border, bin, 127.0, 255.0, Imgproc.THRESH_BINARY)
        val dist = Mat()
        Imgproc.distanceTransform(bin, dist, Imgproc.DIST_L2, 5)
        bin.release()
        val inner = Mat()
        Imgproc.threshold(dist, inner, maxOf(1f, borderPx).toDouble() + 0.5, 255.0, Imgproc.THRESH_BINARY)
        dist.release()
        val inner8 = Mat()
        inner.convertTo(inner8, CvType.CV_8UC1)
        inner.release()
        val aa = Segmentation.antiAlias(inner8)
        inner8.release()
        return LinearColor.maskToBitmap(aa).also { aa.release() }
    }

    private fun original(): Mat = origRgb8 ?: LinearColor.linearToSrgb8(maskFlat).also { origRgb8 = it }

    /** The current (anti-aliased) selection mask; valid until the next [prepare]. */
    fun currentMaskBitmap(): Bitmap? = maskBmp

    override fun close() {
        linear?.release(); illumination?.release()
        if (baseOwned) baseMat?.release()
        if (inkOwned) inkMat?.release()
        origRgb8?.release(); inkComposer.close()
        flatRgb8?.release(); simple?.release(); mask?.release(); maskFlat.release()
        cleanupRaw?.release(); crispMat?.release(); trimMask?.release()
        baseRetouch.close(); inkRetouch.close(); edgeComposer.close()
        ctx?.close(); composer.close()
        opContexts.values.forEach { it.close() }
        opContexts.clear()
    }

    companion object {
        /** Preview works on a downscaled copy; export re-runs everything at full size. */
        const val PREVIEW_MAX = 1600
        /** Saving's largest long edge (setting: 4K / 8K). */
        val EXPORT_MAX: Int get() = com.subspace.stickercreator.data.ResolutionLimit.max
        private const val MAX_OP_CONTEXTS = 4
    }
}
