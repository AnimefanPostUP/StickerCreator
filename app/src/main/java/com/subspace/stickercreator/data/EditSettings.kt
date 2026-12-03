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
) {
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
