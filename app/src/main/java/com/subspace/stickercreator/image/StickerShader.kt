package com.subspace.stickercreator.image

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import com.subspace.stickercreator.data.EditSettings
import com.subspace.stickercreator.data.RenderMode

/**
 * AGSL shader doing all per-pixel color work on the GPU:
 * white balance, exposure, shadows/highlights, contrast, saturation, hue, the render mode
 * (color / high contrast / line art), the ink overlay and compositing over the sticker border.
 *
 * Inputs (all the same size, sampled 1:1):
 *  - image:     flattened color image (opaque)
 *  - inkTex:    pre-smoothed copy of it for the ink threshold (line art / ink overlay)
 *  - maskTex:   cutout alpha in .r
 *  - borderTex: border alpha in .r (already includes the mask area)
 */
class StickerShader {

    val shader = RuntimeShader(AGSL)

    fun bind(layers: PreparedLayers, s: EditSettings, maskView: Boolean = false, inkView: Boolean = false) {
        shader.setFloatUniform("maskView", if (maskView) 1f else 0f)
        // local ink sensitivity map (any same-size bitmap when there is none; it is not read then)
        shader.setInputShader("biasTex", BitmapShader(layers.inkBias ?: layers.mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setFloatUniform("hasBias", if (layers.inkBias != null) 1f else 0f)
        shader.setFloatUniform("biasRange", InkBiasComposer.RANGE)
        shader.setFloatUniform("inkView", if (inkView && layers.inkBias != null) 1f else 0f)
        shader.setFloatUniform("crisp", if (s.crispInk) 1f else 0f)
        shader.setFloatUniform("inkAdjust", if (s.inkFromEdited) 1f else 0f)
        shader.setFloatUniform("stripeWidth", maxOf(4f, minOf(layers.base.width, layers.base.height) / 90f))
        shader.setInputShader("image", BitmapShader(layers.base, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setInputShader("inkTex", BitmapShader(layers.ink, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setInputShader("maskTex", BitmapShader(layers.mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setInputShader("borderTex", BitmapShader(layers.border, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setIntUniform("mode", s.mode.ordinal)
        shader.setFloatUniform("exposure", s.exposure)
        shader.setFloatUniform("contrast", s.contrast)
        shader.setFloatUniform("shadows", s.shadows)
        shader.setFloatUniform("highlights", s.highlights)
        shader.setFloatUniform("temperature", s.temperature)
        shader.setFloatUniform("tint", s.tint)
        shader.setFloatUniform("hueShift", Math.toRadians(s.hue.toDouble()).toFloat())
        shader.setFloatUniform("saturation", s.saturation)
        shader.setFloatUniform("inkThreshold", s.inkThreshold)
        shader.setFloatUniform("inkSoftness", s.inkSoftness.coerceAtLeast(0.002f))
        shader.setFloatUniform("inkOverlay", if (s.mode == RenderMode.LINE_ART) 0f else s.inkOverlay)
        shader.setFloatUniform("paperTransparent", if (s.mode == RenderMode.LINE_ART && s.lineArtTransparentPaper) 1f else 0f)
        shader.setColorUniform("inkColor", s.inkColorArgb)
        shader.setColorUniform("borderColor", s.borderColorArgb)
    }

    companion object {
        // Mode ordinals must match RenderMode: 0 COLOR, 1 HIGH_CONTRAST, 2 LINE_ART.
        private const val AGSL = """
uniform shader image;
uniform shader inkTex;
uniform shader maskTex;
uniform shader borderTex;
uniform shader biasTex;
uniform float hasBias;
uniform float biasRange;
uniform float inkView;
uniform float crisp;
uniform float inkAdjust;

uniform int mode;
uniform float exposure;
uniform float contrast;
uniform float shadows;
uniform float highlights;
uniform float temperature;
uniform float tint;
uniform float hueShift;
uniform float saturation;
uniform float inkThreshold;
uniform float inkSoftness;
uniform float inkOverlay;
uniform float paperTransparent;
uniform float maskView;
uniform float stripeWidth;
layout(color) uniform half4 inkColor;
layout(color) uniform half4 borderColor;

const float3 LUMA = float3(0.2126, 0.7152, 0.0722);

float3 hueRotate(float3 c, float a) {
    // Rodrigues rotation around the gray axis keeps luminance roughly constant.
    float3 k = float3(0.57735);
    float ca = cos(a);
    return c * ca + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - ca);
}

/** All tone / color adjustments (applied identically to the image and the ink source). */
float3 adjust(float3 c) {
    // White balance + exposure in (approximately) linear light.
    float3 lin = pow(max(c, float3(0.0)), float3(2.2));
    lin *= float3(1.0 + 0.30 * temperature, 1.0 - 0.15 * tint, 1.0 - 0.30 * temperature);
    lin *= exp2(exposure);
    c = pow(max(lin, float3(0.0)), float3(1.0 / 2.2));

    // Shadows ("dark spots") / highlights: luminance curve with smooth weights.
    float l = dot(c, LUMA);
    float sw = 1.0 - smoothstep(0.0, 0.55, l);
    float hw = smoothstep(0.45, 1.0, l);
    float nl = clamp(l + 0.35 * shadows * sw + 0.35 * highlights * hw, 0.0, 1.5);
    float3 scaled = c * (nl / max(l, 1e-4));
    float3 lifted = c + (nl - l);
    c = mix(lifted, scaled, smoothstep(0.02, 0.10, l));

    // Contrast around mid gray.
    c = (c - 0.5) * (1.0 + contrast) + 0.5;

    // Saturation, hue.
    float l2 = dot(c, LUMA);
    c = mix(float3(l2), c, 1.0 + saturation);
    c = hueRotate(c, hueShift);
    return clamp(c, 0.0, 1.0);
}

/** Luminance of the ink source (with the tone / color edits, if the ink follows them). */
float inkLum(float2 p) {
    float3 c = float3(inkTex.eval(p).rgb);
    if (inkAdjust > 0.5) c = adjust(c);
    return dot(c, LUMA);
}

/** -1..1 painted ink sensitivity (+ = stronger). */
float bias(float2 p) {
    return hasBias > 0.5 ? (float(biasTex.eval(p).r) * 255.0 - 127.5) / 127.5 : 0.0;
}

/** Ink threshold here: the global one, moved by the painted sensitivity. */
float inkThr(float2 p) {
    return clamp(inkThreshold + bias(p) * biasRange, 0.01, 0.99);
}

/**
 * 0 = paper, 1 = ink: soft threshold of the (smoothed) luminance. Crisp: the transition width
 * follows the local gradient, so every edge is ~1.5 px wide no matter how blurry the photo is.
 */
float inkAmount(float2 p) {
    float li = inkLum(p);
    float t = inkThr(p);
    float w = inkSoftness;
    if (crisp > 0.5) {
        float gx = inkLum(p + float2(1.0, 0.0)) - inkLum(p - float2(1.0, 0.0));
        float gy = inkLum(p + float2(0.0, 1.0)) - inkLum(p - float2(0.0, 1.0));
        w = max(0.375 * length(float2(gx, gy)), 0.002);
    }
    return 1.0 - smoothstep(t - w, t + w, li);
}

half4 main(float2 p) {
    float3 c = adjust(float3(image.eval(p).rgb));
    float m = float(maskTex.eval(p).r);
    float b = float(borderTex.eval(p).r);

    float alpha = m;
    float li = dot(c, LUMA);
    if (mode == 1) {
        // High contrast: crush ink to the ink color, push near-white unsaturated paper to white.
        float mx = max(c.r, max(c.g, c.b));
        float mn = min(c.r, min(c.g, c.b));
        float sat = (mx - mn) / max(mx, 1e-4);
        float paper = smoothstep(0.75, 0.92, li) * (1.0 - smoothstep(0.08, 0.22, sat));
        c = mix(c, float3(1.0), paper);
        float t = inkThr(p);
        float ink = crisp > 0.5 ? inkAmount(p) : 1.0 - smoothstep(t - inkSoftness, t + inkSoftness, li);
        c = mix(c, float3(inkColor.rgb), ink);
    } else if (mode == 2) {
        // Line art: soft threshold of a pre-blurred image -> smooth anti-aliased curves.
        float ink = inkAmount(p);
        c = mix(float3(1.0), float3(inkColor.rgb), ink);
        alpha *= mix(1.0, ink, paperTransparent);
    }
    if (crisp > 0.5 && mode == 0) {
        // Crisp black lines: the ink drawn opaque with a sharp edge (the halo was removed on the CPU).
        c = mix(c, float3(inkColor.rgb), inkAmount(p));
    } else if (inkOverlay > 0.0) {
        // Ink overlay: the smooth line-art layer multiplied onto the colors (crisp outlines,
        // colors untouched where there is no ink).
        float3 layer = mix(float3(1.0), float3(inkColor.rgb), inkAmount(p));
        c *= mix(float3(1.0), layer, inkOverlay);
    }

    if (inkView > 0.5) {
        // Ink painting view: green = stronger, magenta = weaker.
        float bv = bias(p);
        float3 tintC = bv > 0.0 ? float3(0.0, 0.75, 0.3) : float3(0.85, 0.1, 0.65);
        c = mix(c, tintC, min(abs(bv), 1.0) * 0.55);
    }

    if (maskView > 0.5) {
        // Selection view: removed areas stay visible, tinted with alternating light/dark red stripes.
        float stripe = step(0.5, fract((p.x + p.y) / (2.0 * stripeWidth)));
        float3 red = mix(float3(1.0, 0.62, 0.62), float3(0.72, 0.08, 0.10), stripe);
        float3 tinted = mix(c, red, 0.6);
        return half4(half3(mix(tinted, c, alpha)), 1.0);
    }

    // Foreground over border: premultiplied "over".
    float outA = alpha + b * (1.0 - alpha);
    float3 outC = c * alpha + float3(borderColor.rgb) * b * (1.0 - alpha);
    return half4(half3(outC), half(outA));
}
"""
    }
}
