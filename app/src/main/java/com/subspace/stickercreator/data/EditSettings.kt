package com.subspace.stickercreator.data

import com.subspace.stickercreator.image.DetailEnhance
import kotlinx.serialization.Serializable

@Serializable
enum class RenderMode(val label: String) {
    /** Natural colors, paper lighting corrected. */
    COLOR("Color"),
    /** Colors kept, ink crushed to pure black and paper pushed to pure white. */
    HIGH_CONTRAST("High contrast"),
    /** Smooth black/white line art (blur + soft threshold gives clean, vector-like curves). */
    LINE_ART("Line art"),
}

/** What the edge fix lays onto the pixels along the cut edge. */
@Serializable
enum class EdgeColor(val label: String) { NONE("None"), BLACK("Black"), WHITE("White"), CUSTOM("Color") }

/** What the edge fix does along one outline. */
@Serializable
enum class EdgeMode(val label: String) {
    /** Lays a color onto the band along the edge (and / or softens it). */
    ADD("Add edge"),
    /** Fades the chosen pixels in the band out (the outline gets thinner). */
    REMOVE("Remove edge"),
    /** Only the white fringe between the line and the transparent area: removed or painted. */
    FILTER("Filter edge"),
}

/** Edge fix in remove mode: which pixels along the edge become transparent. */
@Serializable
enum class EdgeRemove(val label: String) { LIGHT("Light"), DARK("Dark"), ALL("All") }

/**
 * Edge fix for one kind of outline (outer silhouette, or the edges of holes inside).
 * [width] 0..1 band width, [strength] 0..1 how much of [color] is laid on, [soften] 0..1 blur
 * inside the band.
 */
@Serializable
data class EdgeStyle(
    val width: Float = 0.3f,
    val strength: Float = 1f,
    val soften: Float = 0f,
    val color: EdgeColor = EdgeColor.BLACK,
    val colorArgb: Int = 0xFF000000.toInt(),
    /** (older documents) remove instead of paint; see [effectiveMode]. */
    val remove: Boolean = false,
    val mode: EdgeMode? = null,
    /** Filter edge: paint the white fringe ([color]) instead of removing it. */
    val filterPaint: Boolean = false,
    /** Filter edge: 0..1, higher = grayer pixels count as fringe too. */
    val tolerance: Float = 0.5f,
    /** Remove mode: which pixels go (light = paper fringe). */
    val removeWhat: EdgeRemove = EdgeRemove.LIGHT,
) {
    val effectiveMode: EdgeMode get() = mode ?: if (remove) EdgeMode.REMOVE else EdgeMode.ADD

    /** Whether this side makes pixels transparent (changes the mask). */
    val changesMask: Boolean
        get() = effectiveMode == EdgeMode.REMOVE || (effectiveMode == EdgeMode.FILTER && !filterPaint)
}

/** How the ink color is combined with the colors below it (Color / High contrast). */
@Serializable
enum class InkBlend(val label: String) {
    NORMAL("Normal"), MULTIPLY("Multiply"), SCREEN("Screen"), OVERLAY("Overlay"),
    DARKEN("Darken"), LIGHTEN("Lighten"), ADD("Additive"), SUBTRACT("Subtract"),
    DIFFERENCE("Difference"), SOFT_LIGHT("Soft light"), HARD_LIGHT("Hard light"),
    COLOR_DODGE("Color dodge"), COLOR_BURN("Color burn"),
}

/**
 * Keys for effects that can be switched off without losing their value ([EditSettings.off]).
 * `g:` keys switch off a whole category.
 */
object Fx {
    const val TONE = "g:tone"
    const val COLOR = "g:color"
    const val DETAIL = "g:detail"
    const val BORDER = "g:border"
    const val RETOUCH = "g:retouch"

    const val EXPOSURE = "exposure"
    const val CONTRAST = "contrast"
    const val SHADOWS = "shadows"
    const val HIGHLIGHTS = "highlights"
    const val PAPER = "paperFlatten"
    const val TEMPERATURE = "temperature"
    const val TINT = "tint"
    const val HUE = "hue"
    const val SATURATION = "saturation"
    const val COLOR_SMOOTH = "colorSmooth"
    const val COLOR_LEVELS = "colorLevels"
    const val SHARPEN = "sharpen"
    const val CLARITY = "clarity"
    const val TEXTURE = "texture"
    const val DENOISE = "denoiseLuma"
    const val COLOR_NOISE = "denoiseColor"
    const val LINE_SMOOTH = "lineSmoothing"
    const val INK_OVERLAY = "inkOverlay"
    const val GAPS = "gapClose"
    const val EDGE_SMOOTH = "edgeSmooth"
    const val SPECKS = "minSpeck"
    const val BORDER_WIDTH = "borderWidth"
    const val BORDER_BRIDGE = "borderBridge"
}

/**
 * All user-adjustable parameters. Size-dependent values are stored resolution independent
 * (0..1 sliders) and converted to pixels by [toPixels] so preview and full-res export match.
 *
 * GPU (shader) parameters re-render instantly; CPU parameters (marked) trigger a re-segmentation.
 */
@Serializable
data class EditSettings(
    val mode: RenderMode = RenderMode.COLOR,

    // --- Tone (shader) ---
    val exposure: Float = 0f,       // -2..2 EV
    val contrast: Float = 0f,       // -1..1
    val shadows: Float = 0f,        // -1..1  ("dark spots": + lifts, - deepens)
    val highlights: Float = 0f,     // -1..1

    // --- Color (shader) ---
    val temperature: Float = 0f,    // -1 (cool) .. 1 (warm)
    val tint: Float = 0f,           // -1 (green) .. 1 (magenta)
    val hue: Float = 0f,            // -180..180 degrees
    val saturation: Float = 0f,     // -1..1
    /** CPU: edge-preserving color smoothing, 0..1 (flattens paper grain / marker streaks). */
    val colorSmooth: Float = 0f,
    /** CPU: reduce to this many flat colors; 0 = off. */
    val colorLevels: Int = 0,

    // --- Detail (CPU): sharpening, local contrast, noise reduction of the colors ---
    val sharpenAmount: Float = 0f,     // 0..2
    val sharpenRadius: Float = 1f,     // 0.5..3 (px at ~1400 px short side)
    val sharpenMasking: Float = 0f,    // 0..1: 0 = sharpen everything, 1 = edges only
    val clarity: Float = 0f,           // -1..1 large-scale local contrast
    val texture: Float = 0f,           // -1..1 medium-scale detail
    val denoiseLuma: Float = 0f,       // 0..1
    val denoiseColor: Float = 0f,      // 0..1

    // --- Ink / line art (shader, except lineSmoothing) ---
    val inkThreshold: Float = 0.45f,   // luminance below which a pixel counts as ink
    val inkSoftness: Float = 0.08f,    // width of the soft threshold (anti-aliasing)
    val lineSmoothing: Float = 0.35f,  // CPU: pre-blur before threshold, 0..1
    val lineArtTransparentPaper: Boolean = false,
    val inkColorArgb: Int = 0xFF000000.toInt(),
    /** Color / high contrast: the line-art ink layer multiplied onto the colors (0..1). */
    val inkOverlay: Float = 0f,
    /**
     * Expect crisp black lines: ink gets a sharp ~1 px anti-aliased edge regardless of photo blur,
     * the blurry dark halo around lines is replaced by the neighboring colors, and in Color / High
     * contrast the ink is drawn opaque on top.
     */
    val crispInk: Boolean = false,
    /** The ink layer samples the edited colors (tone, color, detail); false = the plain photo. */
    val inkFromEdited: Boolean = true,

    // --- Paper & cutout (CPU) ---
    val paperFlatten: Float = 1f,      // 0..1 strength of white-paper lighting correction
    val cutout: Boolean = true,
    val paperTolerance: Float = 0.5f,  // 0..1 how forgiving "is this paper?" is
    val gapClose: Float = 0.3f,        // 0..1 bridges gaps in the black outline
    val edgeSmooth: Float = 0.3f,      // 0..1 smooths the cut edge, removes thin pencil lines
    val fillHoles: Boolean = true,     // keep paper enclosed by the outline (else punch it out)
    val minSpeck: Float = 0.3f,        // 0..1 removes small detached dots

    // --- Sticker border (CPU mask, shader color) ---
    val borderWidth: Float = 0f,       // 0..1
    val borderColorArgb: Int = 0xFFFFFFFF.toInt(),
    /** Fill every transparent area enclosed by the sticker (holes, gaps the border closed). */
    val borderFillInside: Boolean = false,
    val borderBridge: Float = 0f,      // 0..1 fills narrow slits / inner corners of the outline
    /** Color of the filled inside (holes, enclosed gaps) away from the outer edge; null = border color. */
    val borderFillColorArgb: Int? = null,
    /** How the ink color is laid onto the colors. */
    val inkBlend: InkBlend = InkBlend.NORMAL,
    /** Effects / categories switched off (see [Fx]); their values are kept. */
    val off: Set<String> = emptySet(),

    // --- Edge fix (Retouch tab, CPU): recolor / soften the pixels along the cut edge ---
    val edgeFix: Boolean = false,
    val edgeOuter: EdgeStyle = EdgeStyle(),
    val edgeInner: EdgeStyle = EdgeStyle(),
    /** Inner outlines (edges of holes) use [edgeInner]; otherwise both use [edgeOuter]. */
    val edgeSeparate: Boolean = false,
) {
    /** Style used for the edges of holes inside the sticker. */
    val edgeInnerStyle: EdgeStyle get() = if (edgeSeparate) edgeInner else edgeOuter

    /** Whether effect [key] (in category [group]) is on. */
    fun isOn(key: String, group: String? = null) = key !in off && (group == null || group !in off)

    /** The settings actually rendered: switched-off effects at their neutral value. */
    fun effective(): EditSettings {
        if (off.isEmpty()) return this
        fun on(k: String, g: String? = null) = isOn(k, g)
        return copy(
            exposure = if (on(Fx.EXPOSURE, Fx.TONE)) exposure else 0f,
            contrast = if (on(Fx.CONTRAST, Fx.TONE)) contrast else 0f,
            shadows = if (on(Fx.SHADOWS, Fx.TONE)) shadows else 0f,
            highlights = if (on(Fx.HIGHLIGHTS, Fx.TONE)) highlights else 0f,
            paperFlatten = if (on(Fx.PAPER, Fx.TONE)) paperFlatten else 0f,
            temperature = if (on(Fx.TEMPERATURE, Fx.COLOR)) temperature else 0f,
            tint = if (on(Fx.TINT, Fx.COLOR)) tint else 0f,
            hue = if (on(Fx.HUE, Fx.COLOR)) hue else 0f,
            saturation = if (on(Fx.SATURATION, Fx.COLOR)) saturation else 0f,
            colorSmooth = if (on(Fx.COLOR_SMOOTH, Fx.COLOR)) colorSmooth else 0f,
            colorLevels = if (on(Fx.COLOR_LEVELS, Fx.COLOR)) colorLevels else 0,
            sharpenAmount = if (on(Fx.SHARPEN, Fx.DETAIL)) sharpenAmount else 0f,
            clarity = if (on(Fx.CLARITY, Fx.DETAIL)) clarity else 0f,
            texture = if (on(Fx.TEXTURE, Fx.DETAIL)) texture else 0f,
            denoiseLuma = if (on(Fx.DENOISE, Fx.DETAIL)) denoiseLuma else 0f,
            denoiseColor = if (on(Fx.COLOR_NOISE, Fx.DETAIL)) denoiseColor else 0f,
            lineSmoothing = if (on(Fx.LINE_SMOOTH)) lineSmoothing else 0f,
            inkOverlay = if (on(Fx.INK_OVERLAY)) inkOverlay else 0f,
            gapClose = if (on(Fx.GAPS)) gapClose else 0f,
            edgeSmooth = if (on(Fx.EDGE_SMOOTH)) edgeSmooth else 0f,
            minSpeck = if (on(Fx.SPECKS)) minSpeck else 0f,
            borderWidth = if (on(Fx.BORDER_WIDTH, Fx.BORDER)) borderWidth else 0f,
            borderBridge = if (on(Fx.BORDER_BRIDGE, Fx.BORDER)) borderBridge else 0f,
            borderFillInside = borderFillInside && on(Fx.BORDER),
            edgeFix = edgeFix && on(Fx.RETOUCH),
            off = emptySet(),
        )
    }

    /** Switches [key] on or off; switching on also switches its category [group] on. */
    fun toggled(key: String, on: Boolean, group: String? = null): EditSettings =
        copy(off = if (on) off - key - setOfNotNull(group) else off + key)

    /** Pixel values for an image whose shorter side is [shortSide] px. */
    fun toPixels(shortSide: Int) = PixelParams(
        // Quadratic: fine control for small gaps, up to 8% of the image for sketchy open outlines.
        gapRadius = gapClose * gapClose * shortSide * 0.08f,
        edgeSigma = (edgeSmooth * shortSide * 0.004f).toDouble(),
        lineSigma = (lineSmoothing * shortSide * 0.0025f).toDouble(),
        borderPx = borderWidth * shortSide * 0.06f,
        bridgePx = borderBridge * borderBridge * shortSide * 0.06f,
        minSpeckFraction = minSpeck * minSpeck * 0.002f,
        colorSmoothPx = colorSmooth * colorSmooth * shortSide * 0.03f,
        detail = DetailEnhance.Params(
            sharpenAmount = sharpenAmount,
            sharpenSigma = (sharpenRadius * shortSide * 0.0007f).toDouble(),
            sharpenMasking = sharpenMasking,
            clarity = clarity,
            claritySigma = (shortSide * 0.03f).toDouble(),
            texture = texture,
            textureSigma = (shortSide * 0.004f).toDouble(),
            lumaNoise = denoiseLuma,
            colorNoise = denoiseColor,
            colorSigma = (0.5f + denoiseColor * shortSide * 0.004f).toDouble(),
        ),
    )

    /** Key over everything that affects the CPU mask (the shader stage does not need it). */
    fun maskKey() = listOf(cutout, paperTolerance, gapClose, edgeSmooth, fillHoles, minSpeck)
}

data class PixelParams(
    val gapRadius: Float,
    val edgeSigma: Double,
    val lineSigma: Double,
    val borderPx: Float,
    val bridgePx: Float,
    val minSpeckFraction: Float,
    val colorSmoothPx: Float,
    val detail: DetailEnhance.Params,
)
