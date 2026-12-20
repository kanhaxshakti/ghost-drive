package com.ghostsensei.drive.player.adjust

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v2.9.10 AI Enhance — on the phone, no network, pure maths on small frame grabs (≈64×36 … 160×90).
 *
 *  - "Ek jaisa" (SAME): one analysis of the original frame → one tuned set of Adjust values for the whole video.
 *  - "Har scene" (PER_SCENE, "HD Boost"): ~1.6 grabs per second of the shown picture; a scene change is detected
 *    from the luma + hue histogram distance; after a cut the values are re-tuned over the next few grabs
 *    (closed loop on the shown frame, so no flash of the original) and eased over ~300 ms. Adds a gentle
 *    edge-aware sharpen + clarity + a touch of curve for a crisper look. Never claims real 4K / upscaling.
 */
object AiEnhance {
    const val TICK_MS = 600L
    const val EASE_MS = 300L
    const val RETUNE_TICKS = 3
    const val GAIN = 0.6f

    class FrameStats(
        val hist: IntArray,            // 256-bin luma
        val meanR: Float, val meanG: Float, val meanB: Float,   // mid-tone averages 0..1 (white balance)
        val meanSat: Float,            // 0..1
        val sharpness: Float,          // mean |laplacian| of luma, 0..1
        val signature: FloatArray,     // 16 luma bins + 8 hue bins, each part sums to 1 (scene detection)
    )

    fun analyze(argb: IntArray, w: Int, h: Int): FrameStats {
        val hist = IntArray(256); val lum = FloatArray(argb.size)
        val sig = FloatArray(24)
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var nMid = 0
        var satSum = 0.0; var hueW = 0f
        for (i in argb.indices) {
            val a = argb[i]
            val r = ((a shr 16) and 0xFF) / 255f; val g = ((a shr 8) and 0xFF) / 255f; val b = (a and 0xFF) / 255f
            val l = AdjustMath.luma(r, g, b); lum[i] = l
            hist[(l * 255f).roundToInt().coerceIn(0, 255)]++
            sig[(l * 16f).toInt().coerceIn(0, 15)] += 1f
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            val s = if (mx <= 0f) 0f else (mx - mn) / mx
            satSum += s
            if (l in 0.12f..0.88f) { sr += r; sg += g; sb += b; nMid++ }
            if (s > 0.15f && mx > 0.1f) {
                val hsv = AdjustMath.rgbToHsv(r, g, b)
                sig[16 + (hsv[0] / 45f).toInt().coerceIn(0, 7)] += s; hueW += s
            }
        }
        val n = argb.size.coerceAtLeast(1)
        for (k in 0 until 16) sig[k] /= n
        if (hueW > 0f) for (k in 16 until 24) sig[k] /= hueW
        var lap = 0.0; var cnt = 0
        if (w >= 3 && h >= 3) for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            lap += abs(4f * lum[i] - lum[i - 1] - lum[i + 1] - lum[i - w] - lum[i + w]); cnt++
        }
        val m = nMid.coerceAtLeast(1)
        return FrameStats(
            hist, (sr / m).toFloat().takeIf { nMid > 0 } ?: 0.5f, (sg / m).toFloat().takeIf { nMid > 0 } ?: 0.5f,
            (sb / m).toFloat().takeIf { nMid > 0 } ?: 0.5f, (satSum / n).toFloat(), if (cnt > 0) (lap / cnt).toFloat() else 0f, sig,
        )
    }

    private fun r1(x: Float) = (x * 10f).roundToInt() / 10f

    /**
     * What the frame still needs (exposure / contrast / white balance / saturation / shadows), with dead zones so a
     * good frame needs ~nothing. Used once (SAME) and as the error term of the per-scene loop.
     */
    fun correction(s: FrameStats): AdjustParams {
        val a = AutoAdjust.fromHistogram(s.hist)
        fun dz(v: Float, zone: Float) = if (abs(v) <= zone) 0f else v - zone * kotlin.math.sign(v)
        val temp = (((s.meanB - s.meanR) / 2f) / 0.12f * 100f * 0.5f).coerceIn(-25f, 25f)
        val gEx = s.meanG - (s.meanR + s.meanB) / 2f
        val tint = (gEx / 0.15f * 100f * 0.5f).coerceIn(-20f, 20f)
        val sat = when {
            s.meanSat < 0.03f -> 0f                      // black & white footage: leave it
            s.meanSat < 0.22f -> (0.22f - s.meanSat) * 120f
            s.meanSat > 0.55f -> -(s.meanSat - 0.55f) * 60f
            else -> 0f
        }.coerceIn(-10f, 18f)
        return AdjustParams(
            brightness = r1(dz(a.brightness, 4f)), contrast = r1(dz(a.contrast, 5f)).coerceAtMost(40f),
            temperature = r1(dz(temp, 3f)), tint = r1(dz(tint, 3f)), saturation = r1(sat), shadows = r1(dz(a.shadows, 3f)),
        )
    }

    /** Fixed detail boost per mode (sharpen less when the picture is already sharp). */
    fun boost(s: FrameStats?, mode: AiMode): AdjustParams {
        val soft = s == null || s.sharpness < 0.03f
        return when (mode) {
            AiMode.OFF -> AdjustParams.NEUTRAL
            AiMode.SAME -> AdjustParams(sharpen = if (soft) 18f else 8f)
            AiMode.PER_SCENE -> AdjustParams(sharpen = if (soft) 35f else 22f, clarity = 30f, curve = 10f)
        }
    }

    /** One-shot tuning (SAME): correction + boost, at 100 %. */
    fun tune(s: FrameStats, mode: AiMode): AdjustParams = merge(correction(s), boost(s, mode))

    /** Per-scene loop step: current AI values + GAIN × what the shown frame still needs; boost kept. */
    fun step(current: AdjustParams, shown: FrameStats, mode: AiMode = AiMode.PER_SCENE): AdjustParams {
        val c = correction(shown); val b = boost(shown, mode)
        fun s(x: Float, d: Float, lim: Float) = r1((x + GAIN * d).coerceIn(-lim, lim))
        return current.copy(
            brightness = s(current.brightness, c.brightness, 40f), contrast = s(current.contrast, c.contrast, 30f),
            temperature = s(current.temperature, c.temperature, 25f), tint = s(current.tint, c.tint, 20f),
            saturation = s(current.saturation, c.saturation, 20f), shadows = s(current.shadows, c.shadows, 30f),
            sharpen = b.sharpen, clarity = b.clarity, curve = b.curve,
        )
    }

    private fun merge(a: AdjustParams, b: AdjustParams) = a.copy(sharpen = b.sharpen, clarity = b.clarity, curve = b.curve)

    /** Scales an AI layer by the AI intensity slider (0..100). */
    fun scale(p: AdjustParams, intensity: Int): AdjustParams {
        val k = intensity.coerceIn(0, 100) / 100f
        if (k == 1f) return p
        return PresetMath.combine(p, intensity.coerceIn(0, 100), AdjustParams.NEUTRAL)
    }

    /** Smooth transition between two AI layers, t in 0..1 (smoothstep — no visible jump). */
    fun ease(a: AdjustParams, b: AdjustParams, t: Float): AdjustParams {
        val k = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        fun l(x: Float, y: Float) = r1(x + (y - x) * k)
        fun ll(x: List<Float>, y: List<Float>) = List(HSL_BAND_COUNT) { i -> l(x.getOrElse(i) { 0f }, y.getOrElse(i) { 0f }) }
        return AdjustParams(
            brightness = l(a.brightness, b.brightness), contrast = l(a.contrast, b.contrast), saturation = l(a.saturation, b.saturation),
            fade = l(a.fade, b.fade), highlights = l(a.highlights, b.highlights), shadows = l(a.shadows, b.shadows),
            temperature = l(a.temperature, b.temperature), tint = l(a.tint, b.tint), hue = l(a.hue, b.hue),
            vignette = l(a.vignette, b.vignette), sharpen = l(a.sharpen, b.sharpen), grain = l(a.grain, b.grain),
            filmGrain = l(a.filmGrain, b.filmGrain), gamma = l(a.gamma, b.gamma),
            splitShadowHue = b.splitShadowHue, splitHighlightHue = b.splitHighlightHue, splitAmount = l(a.splitAmount, b.splitAmount),
            hslHue = ll(a.hslHue, b.hslHue), hslSat = ll(a.hslSat, b.hslSat), hslLum = ll(a.hslLum, b.hslLum),
            curve = l(a.curve, b.curve), clarity = l(a.clarity, b.clarity),
        )
    }

    /** Low-end fallback: per-scene analysis only on phones with enough memory / cores. */
    fun perSceneAllowed(lowRam: Boolean, totalMemMb: Long, cores: Int): Boolean = !lowRam && totalMemMb >= 3000 && cores >= 4
}

/**
 * Scene-change detector on [AiEnhance.FrameStats.signature]: half the L1 distance of the luma part plus a smaller
 * weight on the hue part (0 = same picture, 1 = completely different). A cut needs [threshold] and at least
 * [minGapMs] since the previous cut (no flicker on flashes / fast pans). Memory only — nothing is stored.
 */
class SceneDetector(private val threshold: Float = 0.33f, private val minGapMs: Long = 1000L) {
    private var last: FloatArray? = null
    private var lastCutMs = Long.MIN_VALUE / 2
    private var ignoreUntilMs = Long.MIN_VALUE / 2

    companion object {
        fun distance(a: FloatArray, b: FloatArray): Float {
            var dl = 0f; var dh = 0f
            for (i in 0 until 16) dl += abs(a[i] - b[i])
            for (i in 16 until minOf(24, a.size, b.size)) dh += abs(a[i] - b[i])
            return (0.7f * dl / 2f + 0.3f * dh / 2f).coerceIn(0f, 1f)
        }
    }

    /** Our own value change re-shapes the shown histogram: ignore it as a "cut" for a moment. */
    fun ignoreFor(nowMs: Long, ms: Long) { ignoreUntilMs = nowMs + ms }

    /** True when [sig] starts a new scene (the very first frame counts as one). */
    fun feed(sig: FloatArray, nowMs: Long): Boolean {
        val prev = last; last = sig
        if (prev == null) { lastCutMs = nowMs; return true }
        if (nowMs < ignoreUntilMs) return false
        if (nowMs - lastCutMs < minGapMs) return false
        if (distance(prev, sig) < threshold) return false
        lastCutMs = nowMs
        return true
    }

    fun reset() { last = null; lastCutMs = Long.MIN_VALUE / 2; ignoreUntilMs = Long.MIN_VALUE / 2 }
}
