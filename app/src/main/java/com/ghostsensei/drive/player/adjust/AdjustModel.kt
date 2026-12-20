package com.ghostsensei.drive.player.adjust

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v2.9.9 Smart Adjust — pure parameter model (no Android). Every value is in "slider units":
 * -100..100 for two-sided tools, 0..100 for one-sided ones. [AdjustMath] turns them into colour maths, the GPU
 * shader ([SmartAdjustGlEffect]) uses exactly the same formulas, so thumbnails and the live video agree.
 */
data class AdjustParams(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val fade: Float = 0f,          // 0..100
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val temperature: Float = 0f,   // + warm, - cool
    val tint: Float = 0f,          // + magenta, - green
    val hue: Float = 0f,           // ±100 = ±180°
    val vignette: Float = 0f,      // + dark edges, - light edges
    val sharpen: Float = 0f,       // 0..100
    val grain: Float = 0f,         // 0..100
    val filmGrain: Float = 0f,     // 0..100
    val gamma: Float = 0f,         // + brighter mids (presets only)
    val splitShadowHue: Float = 0f,     // degrees 0..360 (presets: Duo / teal-orange)
    val splitHighlightHue: Float = 0f,  // degrees 0..360
    val splitAmount: Float = 0f,        // 0..100
    /** HSL per colour band (v2.9.10: 8 bands) — see [HslBands]: red, orange, yellow, green, cyan, blue, purple, magenta. */
    val hslHue: List<Float> = ZERO8,
    val hslSat: List<Float> = ZERO8,
    val hslLum: List<Float> = ZERO8,
    /** v2.9.10 Curve: + S-curve (punchier mid-tones), - flatter. */
    val curve: Float = 0f,
    /** v2.9.10 clarity (wide-radius local contrast, 0..100) — used by AI Enhance "HD Boost". */
    val clarity: Float = 0f,
) {
    val isNeutral: Boolean get() = this == NEUTRAL

    /** Whether one tool (for the "dot" under its icon) holds a non-zero value. */
    fun isToolActive(tool: AdjustTool): Boolean = when (tool) {
        AdjustTool.BRIGHTNESS -> brightness != 0f
        AdjustTool.CONTRAST -> contrast != 0f
        AdjustTool.SATURATION -> saturation != 0f
        AdjustTool.HSL -> (hslHue + hslSat + hslLum).any { it != 0f }
        AdjustTool.FADE -> fade != 0f
        AdjustTool.HIGHLIGHT -> highlights != 0f
        AdjustTool.SHADOW -> shadows != 0f
        AdjustTool.COLOR -> temperature != 0f || tint != 0f
        AdjustTool.HUE -> hue != 0f
        AdjustTool.VIGNETTE -> vignette != 0f
        AdjustTool.SHARPEN -> sharpen != 0f
        AdjustTool.GRAIN -> grain != 0f
        AdjustTool.FILM_GRAIN -> filmGrain != 0f
        AdjustTool.AUTO -> false
        AdjustTool.AI -> false
        AdjustTool.WARMTH -> temperature != 0f
        AdjustTool.TINT -> tint != 0f
        AdjustTool.CURVE -> curve != 0f
        AdjustTool.TONE -> splitAmount != 0f
    }

    companion object {
        val ZERO8: List<Float> = List(HSL_BAND_COUNT) { 0f }
        @Deprecated("v2.9.10 has 8 HSL bands", ReplaceWith("ZERO8"))
        val ZERO6: List<Float> get() = ZERO8
        val NEUTRAL = AdjustParams()
    }
}

/**
 * v2.9.10: 8 HSL colour bands like photo editors (red, orange, yellow, green, cyan, blue, purple, magenta).
 * Weights are a piecewise-linear partition of unity around the hue circle (every hue is split between its two
 * neighbouring band centres, weights sum to 1). The GPU shader uses the same centres and gaps.
 */
object HslBands {
    val CENTERS = floatArrayOf(0f, 30f, 60f, 120f, 180f, 240f, 280f, 320f)
    /** Gap to the previous / next centre (degrees, circular). */
    val LEFT = FloatArray(8) { i -> ((CENTERS[i] - CENTERS[(i + 7) % 8]) + 360f) % 360f }
    val RIGHT = FloatArray(8) { i -> ((CENTERS[(i + 1) % 8] - CENTERS[i]) + 360f) % 360f }
    val NAMES = listOf("Red", "Orange", "Yellow", "Green", "Cyan", "Blue", "Purple", "Magenta")

    /** Weight of band [i] for hue [h] (degrees). */
    fun weight(i: Int, h: Float): Float {
        var d = ((h - CENTERS[i]) % 360f + 540f) % 360f - 180f   // signed circular difference, -180..180
        return if (d >= 0f) (1f - d / RIGHT[i]).coerceAtLeast(0f) else (1f + d / LEFT[i]).coerceAtLeast(0f)
    }

    /** Old 6-band order (red, yellow, green, cyan, blue, magenta) → new 8-band positions. */
    val FROM_SIX = intArrayOf(0, 2, 3, 4, 5, 7)
    fun migrateSix(old: List<Float>): List<Float> = MutableList(8) { 0f }.also { out -> old.take(6).forEachIndexed { i, v -> out[FROM_SIX[i]] = v } }
}

/** Sub-channel picked inside a tool that carries more than one value (Color: temp/tint; HSL: H/S/L). */
enum class SubChannel { TEMP, TINT, H, S, L, TONE_SH, TONE_HL }

enum class AdjustTool(val min: Float, val max: Float) {
    BRIGHTNESS(-100f, 100f), CONTRAST(-100f, 100f), SATURATION(-100f, 100f), HSL(-100f, 100f),
    FADE(0f, 100f), HIGHLIGHT(-100f, 100f), SHADOW(-100f, 100f), COLOR(-100f, 100f), HUE(-100f, 100f),
    VIGNETTE(-100f, 100f), SHARPEN(0f, 100f), GRAIN(0f, 100f), FILM_GRAIN(0f, 100f), AUTO(0f, 0f),
    // v2.9.10 (reference layout): AI Enhance, Warmth / Tint as their own tools, Curve, Color (= colour toning)
    AI(0f, 100f), WARMTH(-100f, 100f), TINT(-100f, 100f), CURVE(-100f, 100f), TONE(0f, 100f);

    val hasSlider: Boolean get() = this != AUTO

    companion object {
        /** The Adjust tab's tool row, in the reference order (COLOR = old temp/tint pair, kept for saved data only). */
        val ROW: List<AdjustTool> = listOf(
            AI, AUTO, BRIGHTNESS, CONTRAST, WARMTH, TINT, SATURATION, CURVE, HSL, FADE, HIGHLIGHT, SHADOW,
            TONE, HUE, VIGNETTE, SHARPEN, GRAIN, FILM_GRAIN,
        )
    }
}

const val HSL_BAND_COUNT = 8

/** Reads / writes the one value a tool's slider shows. */
object ToolValues {
    fun get(p: AdjustParams, tool: AdjustTool, sub: SubChannel = SubChannel.TEMP, band: Int = 0): Float = when (tool) {
        AdjustTool.BRIGHTNESS -> p.brightness
        AdjustTool.CONTRAST -> p.contrast
        AdjustTool.SATURATION -> p.saturation
        AdjustTool.HSL -> when (sub) {
            SubChannel.H -> p.hslHue.getOrElse(band.coerceIn(0, HSL_BAND_COUNT - 1)) { 0f }
            SubChannel.L -> p.hslLum.getOrElse(band.coerceIn(0, HSL_BAND_COUNT - 1)) { 0f }
            else -> p.hslSat.getOrElse(band.coerceIn(0, HSL_BAND_COUNT - 1)) { 0f }
        }
        AdjustTool.FADE -> p.fade
        AdjustTool.HIGHLIGHT -> p.highlights
        AdjustTool.SHADOW -> p.shadows
        AdjustTool.COLOR -> if (sub == SubChannel.TINT) p.tint else p.temperature
        AdjustTool.HUE -> p.hue
        AdjustTool.VIGNETTE -> p.vignette
        AdjustTool.SHARPEN -> p.sharpen
        AdjustTool.GRAIN -> p.grain
        AdjustTool.FILM_GRAIN -> p.filmGrain
        AdjustTool.AUTO -> 0f
        AdjustTool.AI -> 0f
        AdjustTool.WARMTH -> p.temperature
        AdjustTool.TINT -> p.tint
        AdjustTool.CURVE -> p.curve
        AdjustTool.TONE -> p.splitAmount
    }

    fun set(p: AdjustParams, tool: AdjustTool, value: Float, sub: SubChannel = SubChannel.TEMP, band: Int = 0): AdjustParams {
        val v = value.coerceIn(tool.min, tool.max)
        val b = band.coerceIn(0, HSL_BAND_COUNT - 1)
        fun List<Float>.with(i: Int, x: Float) = List(HSL_BAND_COUNT) { k -> if (k == i) x else getOrElse(k) { 0f } }
        return when (tool) {
            AdjustTool.BRIGHTNESS -> p.copy(brightness = v)
            AdjustTool.CONTRAST -> p.copy(contrast = v)
            AdjustTool.SATURATION -> p.copy(saturation = v)
            AdjustTool.HSL -> when (sub) {
                SubChannel.H -> p.copy(hslHue = p.hslHue.with(b, v))
                SubChannel.L -> p.copy(hslLum = p.hslLum.with(b, v))
                else -> p.copy(hslSat = p.hslSat.with(b, v))
            }
            AdjustTool.FADE -> p.copy(fade = v)
            AdjustTool.HIGHLIGHT -> p.copy(highlights = v)
            AdjustTool.SHADOW -> p.copy(shadows = v)
            AdjustTool.COLOR -> if (sub == SubChannel.TINT) p.copy(tint = v) else p.copy(temperature = v)
            AdjustTool.HUE -> p.copy(hue = v)
            AdjustTool.VIGNETTE -> p.copy(vignette = v)
            AdjustTool.SHARPEN -> p.copy(sharpen = v)
            AdjustTool.GRAIN -> p.copy(grain = v)
            AdjustTool.FILM_GRAIN -> p.copy(filmGrain = v)
            AdjustTool.AUTO -> p
            AdjustTool.AI -> p
            AdjustTool.WARMTH -> p.copy(temperature = v)
            AdjustTool.TINT -> p.copy(tint = v)
            AdjustTool.CURVE -> p.copy(curve = v)
            AdjustTool.TONE -> p.copy(splitAmount = v, splitShadowHue = if (p.splitAmount == 0f && p.splitShadowHue == 0f && p.splitHighlightHue == 0f) ToneColors.DEFAULT_SHADOW else p.splitShadowHue,
                splitHighlightHue = if (p.splitAmount == 0f && p.splitShadowHue == 0f && p.splitHighlightHue == 0f) ToneColors.DEFAULT_HIGHLIGHT else p.splitHighlightHue)
        }
    }
}

/** What the user chose: a filter (+ strength) and their own manual adjustments on top. */
data class AdjustState(
    val filterId: String? = null,
    val intensity: Int = 80,
    val manual: AdjustParams = AdjustParams.NEUTRAL,
    /** v2.9.10 AI Enhance: off / same look for the whole video / re-tuned per scene ("HD Boost"). */
    val aiMode: AiMode = AiMode.OFF,
    val aiIntensity: Int = 70,
    /** The AI layer (per-scene mode only; recomputed live, never saved). Same-look mode writes into [manual]. */
    val ai: AdjustParams = AdjustParams.NEUTRAL,
    /** v2.9.11 AI Enhance "HD Boost" (detail sharpening + deband) on top of the auto-grade. */
    val hdBoost: Boolean = true,
) {
    /** v2.9.11: AI Enhance on (its look lives on the GPU, not in [ai]) also counts as "something applied". */
    val isNeutral: Boolean get() = (filterId == null || intensity == 0) && manual.isNeutral && ai.isNeutral && aiMode == AiMode.OFF

    /** The parameters the engine renders: filter interpolated from neutral by intensity, plus AI layer + manual values. */
    fun effective(): AdjustParams = PresetMath.combine(Presets.byId(filterId)?.params, intensity, PresetMath.add(ai, manual))

    companion object { val NEUTRAL = AdjustState() }
}

enum class AiMode { OFF, SAME, PER_SCENE }

/** v2.9.10 Color (toning) tool: hue swatches for shadows / highlights. */
object ToneColors {
    val HUES = listOf(0f, 30f, 50f, 120f, 180f, 210f, 260f, 300f)
    const val DEFAULT_SHADOW = 210f
    const val DEFAULT_HIGHLIGHT = 35f
}

object PresetMath {
    private fun lerp(v: Float, k: Float) = v * k

    /** Two parameter layers added (each value clamped to its tool range). Used for AI layer + manual. */
    fun add(a: AdjustParams, b: AdjustParams): AdjustParams {
        if (a.isNeutral) return b
        if (b.isNeutral) return a
        return combine(a, 100, b)
    }

    /** Preset scaled by intensity (0..100) from neutral, then manual added, each clamped to its tool range. */
    fun combine(preset: AdjustParams?, intensity: Int, manual: AdjustParams): AdjustParams {
        val k = (intensity.coerceIn(0, 100)) / 100f
        val p = preset ?: AdjustParams.NEUTRAL
        fun two(a: Float, b: Float) = (lerp(a, k) + b).coerceIn(-100f, 100f)
        fun one(a: Float, b: Float) = (lerp(a, k) + b).coerceIn(0f, 100f)
        fun list(a: List<Float>, b: List<Float>) = List(HSL_BAND_COUNT) { i -> two(a.getOrElse(i) { 0f }, b.getOrElse(i) { 0f }) }
        val presetSplit = lerp(p.splitAmount, k)
        val useManualSplit = manual.splitAmount > 0f && presetSplit == 0f
        return AdjustParams(
            brightness = two(p.brightness, manual.brightness),
            contrast = two(p.contrast, manual.contrast),
            saturation = two(p.saturation, manual.saturation),
            fade = one(p.fade, manual.fade),
            highlights = two(p.highlights, manual.highlights),
            shadows = two(p.shadows, manual.shadows),
            temperature = two(p.temperature, manual.temperature),
            tint = two(p.tint, manual.tint),
            hue = two(p.hue, manual.hue),
            vignette = two(p.vignette, manual.vignette),
            sharpen = one(p.sharpen, manual.sharpen),
            grain = one(p.grain, manual.grain),
            filmGrain = one(p.filmGrain, manual.filmGrain),
            gamma = two(p.gamma, manual.gamma),
            splitShadowHue = if (useManualSplit) manual.splitShadowHue else p.splitShadowHue,
            splitHighlightHue = if (useManualSplit) manual.splitHighlightHue else p.splitHighlightHue,
            splitAmount = (presetSplit + manual.splitAmount).coerceIn(0f, 100f),
            hslHue = list(p.hslHue.map { lerp(it, k) }, manual.hslHue).let { it },
            hslSat = list(p.hslSat.map { lerp(it, k) }, manual.hslSat),
            hslLum = list(p.hslLum.map { lerp(it, k) }, manual.hslLum),
            curve = two(p.curve, manual.curve),
            clarity = one(p.clarity, manual.clarity),
        )
    }
}

/**
 * Colour maths shared by the CPU thumbnails and (re-written in GLSL) the GPU shader. Works in 0..1 RGB.
 * Sharpen and grain are GPU-only (spatial / random), the CPU path leaves them out.
 */
object AdjustMath {
    private fun clamp01(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x
    private fun smoothstep(e0: Float, e1: Float, x: Float): Float { val t = clamp01((x - e0) / (e1 - e0)); return t * t * (3f - 2f * t) }
    fun luma(r: Float, g: Float, b: Float) = 0.299f * r + 0.587f * g + 0.114f * b

    /** Uniform values the shader receives — computed once per change, not per pixel. */
    data class Coeffs(
        val bright: Float, val contrast: Float, val sat: Float, val temp: Float, val tint: Float,
        val gammaExp: Float, val shadows: Float, val highlights: Float, val hueRad: Float, val fade: Float,
        val vignette: Float, val sharpen: Float, val grain: Float, val filmGrain: Float,
        val splitShadow: FloatArray, val splitHighlight: FloatArray, val split: Float,
        val hslHue: FloatArray, val hslSat: FloatArray, val hslLum: FloatArray, val hslOn: Boolean,
        val curve: Float = 0f, val clarity: Float = 0f,
    )

    fun coeffs(p: AdjustParams): Coeffs = Coeffs(
        bright = p.brightness / 100f * 0.25f,
        contrast = 1f + p.contrast / 100f * 0.5f,
        sat = 1f + p.saturation / 100f,
        temp = p.temperature / 100f * 0.12f,
        tint = p.tint / 100f * 0.10f,
        gammaExp = Math.pow(2.0, (-p.gamma / 100f).toDouble()).toFloat(),
        shadows = p.shadows / 100f * 0.25f,
        highlights = p.highlights / 100f * 0.25f,
        hueRad = (p.hue / 100f * Math.PI).toFloat(),
        fade = p.fade / 100f,
        vignette = p.vignette / 100f,
        sharpen = p.sharpen / 100f * 1.5f,
        grain = p.grain / 100f * 0.10f,
        filmGrain = p.filmGrain / 100f * 0.16f,
        splitShadow = hueToRgb(p.splitShadowHue),
        splitHighlight = hueToRgb(p.splitHighlightHue),
        split = p.splitAmount / 100f * 0.22f,
        hslHue = FloatArray(HSL_BAND_COUNT) { p.hslHue.getOrElse(it) { 0f } / 100f * 30f },        // degrees of shift per band
        hslSat = FloatArray(HSL_BAND_COUNT) { p.hslSat.getOrElse(it) { 0f } / 100f },
        hslLum = FloatArray(HSL_BAND_COUNT) { p.hslLum.getOrElse(it) { 0f } / 100f * 0.2f },
        hslOn = (p.hslHue + p.hslSat + p.hslLum).any { it != 0f },
        curve = p.curve / 100f * 0.8f,
        clarity = p.clarity / 100f * 0.6f,
    )

    /** v2.9.10 Curve: + blends toward an S-curve (smoothstep), - away from it (flatter). Same in the shader. */
    fun curveOf(x: Float, k: Float): Float = if (k == 0f) x else x + k * (x * x * (3f - 2f * x) - x)

    /** Fully saturated colour for a hue in degrees (split toning). */
    fun hueToRgb(deg: Float): FloatArray {
        val h = ((deg % 360f) + 360f) % 360f / 60f
        val x = 1f - abs(h % 2f - 1f)
        return when (h.toInt()) {
            0 -> floatArrayOf(1f, x, 0f); 1 -> floatArrayOf(x, 1f, 0f); 2 -> floatArrayOf(0f, 1f, x)
            3 -> floatArrayOf(0f, x, 1f); 4 -> floatArrayOf(x, 0f, 1f); else -> floatArrayOf(1f, 0f, x)
        }
    }

    /** Applies everything except spatial effects (sharpen, grain). [vx],[vy] = position 0..1 for the vignette. */
    fun apply(rgb: FloatArray, c: Coeffs, vx: Float = 0.5f, vy: Float = 0.5f): FloatArray {
        var r = rgb[0]; var g = rgb[1]; var b = rgb[2]
        // white balance
        r += c.temp + c.tint * 0.5f; b += -c.temp + c.tint * 0.5f; g -= c.tint
        // brightness + contrast
        r = (r + c.bright - 0.5f) * c.contrast + 0.5f
        g = (g + c.bright - 0.5f) * c.contrast + 0.5f
        b = (b + c.bright - 0.5f) * c.contrast + 0.5f
        r = clamp01(r); g = clamp01(g); b = clamp01(b)
        // gamma
        if (c.gammaExp != 1f) { r = Math.pow(r.toDouble(), c.gammaExp.toDouble()).toFloat(); g = Math.pow(g.toDouble(), c.gammaExp.toDouble()).toFloat(); b = Math.pow(b.toDouble(), c.gammaExp.toDouble()).toFloat() }
        // curve
        if (c.curve != 0f) { r = clamp01(curveOf(r, c.curve)); g = clamp01(curveOf(g, c.curve)); b = clamp01(curveOf(b, c.curve)) }
        // shadows / highlights
        var l = luma(r, g, b)
        val ws = 1f - smoothstep(0f, 0.55f, l)
        val wh = smoothstep(0.45f, 1f, l)
        val sh = c.shadows * ws + c.highlights * wh
        r += sh; g += sh; b += sh
        // saturation
        l = luma(r, g, b)
        r = l + (r - l) * c.sat; g = l + (g - l) * c.sat; b = l + (b - l) * c.sat
        r = clamp01(r); g = clamp01(g); b = clamp01(b)
        // HSL bands
        if (c.hslOn) {
            val hsv = rgbToHsv(r, g, b)
            var hShift = 0f; var sMul = 0f; var vAdd = 0f
            for (i in 0 until HSL_BAND_COUNT) {
                val wgt = HslBands.weight(i, hsv[0])
                hShift += wgt * c.hslHue[i]; sMul += wgt * c.hslSat[i]; vAdd += wgt * c.hslLum[i]
            }
            val s0 = hsv[1]
            val out = hsvToRgb(hsv[0] + hShift, clamp01(s0 * (1f + sMul)), clamp01(hsv[2] + vAdd * s0))
            r = out[0]; g = out[1]; b = out[2]
        }
        // global hue (YIQ rotation)
        if (c.hueRad != 0f) {
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            val i0 = 0.596f * r - 0.274f * g - 0.322f * b
            val q0 = 0.211f * r - 0.523f * g + 0.312f * b
            val cs = Math.cos(c.hueRad.toDouble()).toFloat(); val sn = Math.sin(c.hueRad.toDouble()).toFloat()
            val i1 = i0 * cs - q0 * sn; val q1 = i0 * sn + q0 * cs
            r = y + 0.956f * i1 + 0.621f * q1; g = y - 0.272f * i1 - 0.647f * q1; b = y - 1.106f * i1 + 1.703f * q1
        }
        // split toning
        if (c.split > 0f) {
            l = luma(clamp01(r), clamp01(g), clamp01(b))
            val s2 = 1f - smoothstep(0f, 0.6f, l); val h2 = smoothstep(0.4f, 1f, l)
            r += (c.splitShadow[0] - 0.5f) * c.split * s2 + (c.splitHighlight[0] - 0.5f) * c.split * h2
            g += (c.splitShadow[1] - 0.5f) * c.split * s2 + (c.splitHighlight[1] - 0.5f) * c.split * h2
            b += (c.splitShadow[2] - 0.5f) * c.split * s2 + (c.splitHighlight[2] - 0.5f) * c.split * h2
        }
        // fade (lifted blacks, softer whites)
        if (c.fade > 0f) {
            r += (r * 0.78f + 0.12f - r) * c.fade; g += (g * 0.78f + 0.12f - g) * c.fade; b += (b * 0.78f + 0.12f - b) * c.fade
        }
        // vignette
        if (c.vignette != 0f) {
            val dx = vx - 0.5f; val dy = vy - 0.5f
            val d = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat() * 1.4142f
            val wv = smoothstep(0.3f, 1f, d)
            if (c.vignette > 0f) { val m = 1f - c.vignette * 0.75f * wv; r *= m; g *= m; b *= m }
            else { val m = -c.vignette * 0.5f * wv; r += (1f - r) * m; g += (1f - g) * m; b += (1f - b) * m }
        }
        rgb[0] = clamp01(r); rgb[1] = clamp01(g); rgb[2] = clamp01(b)
        return rgb
    }

    fun rgbToHsv(r: Float, g: Float, b: Float): FloatArray {
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h, if (mx == 0f) 0f else d / mx, mx)
    }

    fun hsvToRgb(h0: Float, s: Float, v: Float): FloatArray {
        val h = ((h0 % 360f) + 360f) % 360f
        val c = v * s; val x = c * (1f - abs((h / 60f) % 2f - 1f)); val m = v - c
        val (r, g, b) = when ((h / 60f).toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        return floatArrayOf(r + m, g + m, b + m)
    }

    /** CPU render of a small ARGB thumbnail (in place on a copy). Cheap: ~5k pixels for an 80×60 thumb. */
    fun applyArgb(src: IntArray, width: Int, height: Int, p: AdjustParams): IntArray {
        val c = coeffs(p); val out = IntArray(src.size); val px = FloatArray(3)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x; val a = src[i]
            px[0] = ((a shr 16) and 0xFF) / 255f; px[1] = ((a shr 8) and 0xFF) / 255f; px[2] = (a and 0xFF) / 255f
            apply(px, c, (x + 0.5f) / width, (y + 0.5f) / height)
            out[i] = (a and 0xFF000000.toInt()) or ((px[0] * 255f).roundToInt() shl 16) or ((px[1] * 255f).roundToInt() shl 8) or (px[2] * 255f).roundToInt()
        }
        return out
    }
}

/** Auto: frame luma histogram → brightness / contrast / mild saturation + shadow lift. */
object AutoAdjust {
    /** 256-bin luma histogram of ARGB pixels (alpha ignored). */
    fun histogram(argb: IntArray): IntArray {
        val h = IntArray(256)
        for (a in argb) {
            val l = (0.299f * ((a shr 16) and 0xFF) + 0.587f * ((a shr 8) and 0xFF) + 0.114f * (a and 0xFF)).roundToInt().coerceIn(0, 255)
            h[l]++
        }
        return h
    }

    private fun percentile(h: IntArray, total: Long, q: Double): Float {
        val target = total * q; var acc = 0L
        for (i in 0 until 256) { acc += h[i]; if (acc >= target) return i / 255f }
        return 1f
    }

    /** Returns manual params (only brightness/contrast/saturation/shadows set). Neutral for empty/black frames. */
    fun fromHistogram(h: IntArray): AdjustParams {
        val total = h.fold(0L) { s, v -> s + v }
        if (total == 0L) return AdjustParams.NEUTRAL
        var sum = 0.0; for (i in 0 until 256) sum += i * h[i].toDouble()
        val mean = (sum / total / 255.0).toFloat()
        val lo = percentile(h, total, 0.01); val hi = percentile(h, total, 0.99)
        if (hi < 0.04f) return AdjustParams.NEUTRAL            // black frame (fade-in / credits) — leave it
        val range = (hi - lo).coerceAtLeast(0.05f)
        // stretch [lo,hi] to about [0.04,0.96]: out = (x + b - 0.5) * c + 0.5
        val c = (0.92f / range).coerceIn(0.8f, 1.5f)
        val b = (0.5f - (lo + hi) / 2f).coerceIn(-0.15f, 0.15f)
        val contrast = ((c - 1f) / 0.5f * 100f).coerceIn(-30f, 60f)
        val brightness = (b / 0.25f * 100f).coerceIn(-60f, 60f)
        val meanAfter = (mean + b - 0.5f) * c + 0.5f
        val shadows = ((0.45f - meanAfter) * 150f).coerceIn(0f, 40f)
        val saturation = (contrast * 0.2f + if (range < 0.6f) 6f else 0f).coerceIn(0f, 15f)
        fun r(x: Float) = (x * 10f).roundToInt() / 10f
        return AdjustParams(brightness = r(brightness), contrast = r(contrast), saturation = r(saturation), shadows = r(shadows))
    }
}

/** JSON (kotlinx.serialization.json, no plugin needed) — tolerant of missing / unknown fields. */
object AdjustJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(s: AdjustState): String = buildJsonObject {
        put("v", 2)
        s.filterId?.let { put("filter", it) }
        put("intensity", s.intensity)
        val p = s.manual; val n = AdjustParams.NEUTRAL
        fun f(k: String, v: Float, d: Float) { if (v != d) put(k, v) }
        f("brightness", p.brightness, n.brightness); f("contrast", p.contrast, n.contrast); f("saturation", p.saturation, n.saturation)
        f("fade", p.fade, n.fade); f("highlights", p.highlights, n.highlights); f("shadows", p.shadows, n.shadows)
        f("temperature", p.temperature, n.temperature); f("tint", p.tint, n.tint); f("hue", p.hue, n.hue)
        f("vignette", p.vignette, n.vignette); f("sharpen", p.sharpen, n.sharpen); f("grain", p.grain, n.grain)
        f("filmGrain", p.filmGrain, n.filmGrain); f("gamma", p.gamma, n.gamma)
        f("splitShadowHue", p.splitShadowHue, 0f); f("splitHighlightHue", p.splitHighlightHue, 0f); f("splitAmount", p.splitAmount, 0f)
        f("curve", p.curve, 0f); f("clarity", p.clarity, 0f)
        if (s.aiMode != AiMode.OFF) put("aiMode", s.aiMode.name)
        if (s.aiIntensity != 70) put("aiIntensity", s.aiIntensity)
        if (!s.hdBoost) put("hdBoost", false)
        if (s.aiMode == AiMode.SAME && !s.ai.isNeutral) put("ai", json.parseToJsonElement(encode(AdjustState(null, 80, s.ai))))
        if (p.hslHue.any { it != 0f }) put("hslHue", JsonArray(p.hslHue.map { JsonPrimitive(it) }))
        if (p.hslSat.any { it != 0f }) put("hslSat", JsonArray(p.hslSat.map { JsonPrimitive(it) }))
        if (p.hslLum.any { it != 0f }) put("hslLum", JsonArray(p.hslLum.map { JsonPrimitive(it) }))
    }.toString()

    fun decode(text: String?): AdjustState? {
        if (text.isNullOrBlank()) return null
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        fun f(k: String, d: Float = 0f): Float = runCatching { o[k]?.jsonPrimitive?.floatOrNull }.getOrNull()?.takeIf { !it.isNaN() } ?: d
        val version = runCatching { o["v"]?.jsonPrimitive?.intOrNull }.getOrNull() ?: 1
        fun l(k: String): List<Float> {
            val arr = o[k] as? JsonArray ?: return AdjustParams.ZERO8
            val read = List(arr.size.coerceAtMost(HSL_BAND_COUNT)) { i -> runCatching { arr.getOrNull(i)?.jsonPrimitive?.floatOrNull }.getOrNull()?.coerceIn(-100f, 100f) ?: 0f }
            // v2.9.9 saved 6 bands (red, yellow, green, cyan, blue, magenta): move them to the 8-band positions
            if (version < 2 && arr.size == 6) return HslBands.migrateSix(read)
            return List(HSL_BAND_COUNT) { i -> read.getOrElse(i) { 0f } }
        }
        val filter = runCatching { (o["filter"] as? JsonPrimitive)?.takeIf { it.isString }?.content }.getOrNull()?.takeIf { Presets.byId(it) != null }
        val intensity = runCatching { o["intensity"]?.jsonPrimitive?.intOrNull }.getOrNull()?.coerceIn(0, 100) ?: 80
        @Suppress("UNUSED_VARIABLE") val unused = runCatching { o["remember"]?.jsonPrimitive?.booleanOrNull }.getOrNull()
        val two = -100f..100f; val one = 0f..100f
        fun Float.c(r: ClosedFloatingPointRange<Float>) = coerceIn(r.start, r.endInclusive)
        val p = AdjustParams(
            brightness = f("brightness").c(two), contrast = f("contrast").c(two), saturation = f("saturation").c(two),
            fade = f("fade").c(one), highlights = f("highlights").c(two), shadows = f("shadows").c(two),
            temperature = f("temperature").c(two), tint = f("tint").c(two), hue = f("hue").c(two),
            vignette = f("vignette").c(two), sharpen = f("sharpen").c(one), grain = f("grain").c(one),
            filmGrain = f("filmGrain").c(one), gamma = f("gamma").c(two),
            splitShadowHue = f("splitShadowHue").c(0f..360f), splitHighlightHue = f("splitHighlightHue").c(0f..360f),
            splitAmount = f("splitAmount").c(one),
            hslHue = l("hslHue"), hslSat = l("hslSat"), hslLum = l("hslLum"),
            curve = f("curve").c(two), clarity = f("clarity").c(one),
        )
        val aiMode = runCatching { AiMode.valueOf(o["aiMode"]?.jsonPrimitive?.content ?: "OFF") }.getOrDefault(AiMode.OFF)
        val aiIntensity = runCatching { o["aiIntensity"]?.jsonPrimitive?.intOrNull }.getOrNull()?.coerceIn(0, 100) ?: 70
        val aiLayer = if (aiMode == AiMode.SAME) (o["ai"] as? JsonObject)?.let { decode(it.toString())?.manual } ?: AdjustParams.NEUTRAL else AdjustParams.NEUTRAL
        val hdBoost = runCatching { o["hdBoost"]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: true
        return AdjustState(filter, intensity, p, aiMode, aiIntensity, aiLayer, hdBoost)
    }
}

/** 1080p processing cap: short side ≤ 1080, even sizes, aspect kept. Null = no cap needed / unknown size. */
object VideoCap {
    fun capSize(w: Int, h: Int, maxShort: Int = 1080): Pair<Int, Int>? {
        if (w <= 0 || h <= 0) return null
        val short = minOf(w, h)
        if (short <= maxShort) return null
        val s = maxShort.toDouble() / short
        fun even(x: Double) = (Math.round(x / 2.0) * 2).toInt().coerceAtLeast(2)
        return even(w * s) to even(h * s)
    }
}
