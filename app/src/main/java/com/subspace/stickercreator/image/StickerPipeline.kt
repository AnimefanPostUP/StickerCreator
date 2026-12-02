package com.subspace.stickercreator.image

import android.graphics.Bitmap
import com.subspace.stickercreator.data.EditorDoc
import com.subspace.stickercreator.data.RenderMode
import com.subspace.stickercreator.data.SelectionOp
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.min

/** CPU-prepared inputs for [StickerShader]; all ARGB_8888 and the same size. */
class PreparedLayers(val base: Bitmap, val mask: Bitmap, val border: Bitmap, val ink: Bitmap)

/**
 * CPU half of the editor: lighting correction, segmentation context, selection mask, border,
 * line-art pre-blur. Each stage is cached by its inputs, so e.g. changing the border width does
 * not redo the cutout, and a new brush stroke only replays the selection from that stroke on.
 * Not thread safe: use from one coroutine at a time.
 */
class StickerPipeline(source: Bitmap) : AutoCloseable {
    private val w = source.width
    private val h = source.height
    private val shortSide = min(w, h)

    private val linear: Mat = LinearColor.bitmapToLinear(source)
    private val illumination: Mat = PaperIllumination.estimate(linear)

    /**
     * The selection always works on the fully light-corrected image, so look settings (paper
     * correction strength, exposure, ...) never change what gets cut out; only the selection's
     * own sensitivity settings do.
     */
    private val maskFlat: Mat = PaperIllumination.flatten(linear, illumination, 1f)

    private var flatKey: Float? = null
    private var flat: Mat? = null
    private var flatRgb8: Mat? = null

    /** The light-corrected image as is (ink source). */
    private var plain: Bitmap? = null
    private var baseKey: Any? = null
    /** Color-smoothed / quantized image (null = same as the flat image). */
    private var simpleKey: Any? = null
    private var simple: Mat? = null
    /** Colors as shown: [plain], or color-smoothed / quantized. */
    private var base: Bitmap? = null
    private var inkKey: Any? = null
    private var ink: Bitmap? = null

    private var ctxKey: Any? = null
    private var ctx: Segmentation.Context? = null
    /** Contexts for steps with their own sensitivity, by (tolerance, gapRadius); LRU. */
    private val opContexts = LinkedHashMap<Pair<Float, Float>, Segmentation.Context>(8, 0.75f, true)
    private val composer = MaskComposer()

    private var maskKey: Any? = null
    private var mask: Mat? = null
    private var maskBmp: Bitmap? = null

    private var borderKey: Any? = null
    private var borderBmp: Bitmap? = null

    fun prepare(doc: EditorDoc): PreparedLayers {
        val s = doc.settings
        val pp = s.toPixels(shortSide)

        // 1. paper flat-field
        if (flatKey != s.paperFlatten) {
            flat?.release(); flatRgb8?.release()
            val f = PaperIllumination.flatten(linear, illumination, s.paperFlatten)
            flat = f
            flatRgb8 = LinearColor.linearToSrgb8(f)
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
            val src = simple ?: flatRgb8!!
            base = when {
                !pp.detail.isIdentity -> {
                    val m = DetailEnhance.apply(src, pp.detail)
                    LinearColor.rgb8ToBitmap(m).also { m.release() }
                }
                simple != null -> LinearColor.rgb8ToBitmap(simple!!)
                else -> plain
            }
            baseKey = bk
        }

        // 2. ink source: a pre-blurred copy, so the soft threshold yields smooth curves
        //    (line art, ink overlay); otherwise just the base itself
        val needsInk = s.mode == RenderMode.LINE_ART || s.inkOverlay > 0f
        val lineSigma = if (needsInk) pp.lineSigma else 0.0
        val ik = listOf(flatKey, lineSigma)
        if (inkKey != ik) {
            ink = if (lineSigma > 0.3) {
                val blurred = Mat()
                Imgproc.GaussianBlur(flatRgb8!!, blurred, Size(0.0, 0.0), lineSigma)
                LinearColor.rgb8ToBitmap(blurred).also { blurred.release() }
            } else {
                plain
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
        val mk = listOf(ctxKey, s.cutout, doc.ops)
        if (maskKey != mk) {
            val bin = composer.compose(globalCtx, ctxKey!!, s.cutout, doc.ops, ctxFor)
            mask?.release()
            mask = Segmentation.antiAlias(bin)
            maskBmp = LinearColor.maskToBitmap(mask!!)
            maskKey = mk
            borderKey = null
        }

        // 5. border
        val brk = listOf(maskKey, pp.borderPx, pp.bridgePx, s.borderFillInside)
        if (borderKey != brk) {
            val b = Segmentation.border(mask!!, pp.borderPx, pp.bridgePx, s.borderFillInside)
            borderBmp = LinearColor.maskToBitmap(b)
            b.release()
            borderKey = brk
        }
        return PreparedLayers(base!!, maskBmp!!, borderBmp!!, ink!!)
    }

    /** The current (anti-aliased) selection mask; valid until the next [prepare]. */
    fun currentMaskBitmap(): Bitmap? = maskBmp

    override fun close() {
        linear.release(); illumination.release()
        flat?.release(); flatRgb8?.release(); simple?.release(); mask?.release(); maskFlat.release()
        ctx?.close(); composer.close()
        opContexts.values.forEach { it.close() }
        opContexts.clear()
    }

    companion object {
        /** Preview works on a downscaled copy; export re-runs everything at full size. */
        const val PREVIEW_MAX = 1600
        const val EXPORT_MAX = 4096
        private const val MAX_OP_CONTEXTS = 4
    }
}
