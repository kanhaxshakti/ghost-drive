package com.ghostsensei.drive.player.adjust

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * v2.9.11 AI Enhance — a real one-tap auto-grade, all on the phone (GPU + a little maths, no network).
 *
 * Kanha (10:05 PM, Nov 3): "AI Enhance / Auto sirf brightness badha deta hai" → it now analyses the picture and
 * manages shadows, highlights, lighting, contrast and colour, plus an "HD Boost" detail pass.
 *
 *  1. The GPU copies a small picture of the ORIGINAL frame (a 96×54 whole-frame view + a 64×64 full-resolution
 *     centre crop) every ~0.6 s — straight from the effect chain, so the shown picture never flickers to the
 *     original for a grab ([FrameTap], written by [GradePrepEffect]).
 *  2. [AutoGrade.analyze] reads it: luma histogram + percentiles, mean saturation, the colour cast of near-neutral
 *     mid-tones, a noise estimate (Immerkær) and a blur estimate on the full-res crop, and a scene signature.
 *  3. [AutoGrade.lookFor] turns that into a [GradeLook] (GPU-ready numbers): auto levels from the 0.5 / 99.5 %
 *     points (clamped), local tone mapping (shadow lift / highlight recovery on a blurred base, so detail is kept —
 *     never a global brightness push), adaptive mid gamma, local contrast (clarity), adaptive S-curve, gray-world
 *     white balance (limited), vibrance with skin protection, light denoise when the source is noisy, and HD Boost
 *     (edge-aware, halo-clamped sharpening + deband dither, stronger on 480p / 720p sources).
 *  4. The AI slider (0–100) scales the whole look ([AutoGrade.scale]); guards keep it natural ([AutoGrade.guard]).
 *  5. The GL thread eases from the shown look to the target every frame ([GradeSmoother]) — slow inside a scene,
 *     quicker on a cut, instant when paused — so there is no flicker.
 *
 * Never says or does "4K": nothing invents detail that is not in the source.
 */
data class GradeLook(
    /** Auto levels: black / white points (0..1, original scale). */
    val black: Float = 0f,
    val white: Float = 1f,
    /** Adaptive mid gamma (exponent; < 1 opens mids, > 1 deepens). */
    val gamma: Float = 1f,
    /** Local tone mapping strengths (0..1). */
    val shadowLift: Float = 0f,
    val highlightRecover: Float = 0f,
    /** Wide-radius local contrast (clarity), 0..1. */
    val localContrast: Float = 0f,
    /** Adaptive contrast S-curve, 0..1. */
    val sCurve: Float = 0f,
    /** White balance gains (luma-neutral). */
    val wbR: Float = 1f,
    val wbG: Float = 1f,
    val wbB: Float = 1f,
    /** Vibrance (boosts muted colours more than vivid ones), 0..1; skin protection 0..1. */
    val vibrance: Float = 0f,
    val skinProtect: Float = 0f,
    /** Light edge-preserving denoise, 0..1. */
    val denoise: Float = 0f,
    /** HD Boost: edge-aware sharpening 0..1 and deband / dither 0..1. */
    val sharpen: Float = 0f,
    val deband: Float = 0f,
) {
    val isIdentity: Boolean get() = this == IDENTITY

    companion object {
        val IDENTITY = GradeLook()
        const val FIELDS = 15
    }

    fun toArray(): FloatArray = floatArrayOf(black, white, gamma, shadowLift, highlightRecover, localContrast, sCurve, wbR, wbG, wbB, vibrance, skinProtect, denoise, sharpen, deband)
}

fun gradeLookOf(a: FloatArray): GradeLook = GradeLook(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9], a[10], a[11], a[12], a[13], a[14])

/** Rendering path: FULL on normal phones, LITE (fewer blur taps, no denoise, slower analysis) on low-end ones. */
enum class GradeQuality { FULL, LITE;
    companion object {
        /**
         * LITE when the phone says it is low-RAM, has < 3 GB, < 4 cores or only OpenGL ES 2 ([glEsVersion] as in
         * ConfigurationInfo.reqGlEsVersion, e.g. 0x30000 for ES 3.0; 0 = unknown → trust the other signals).
         */
        fun select(lowRam: Boolean, totalMemMb: Long, cores: Int, glEsVersion: Int): GradeQuality =
            if (lowRam || totalMemMb in 1 until 3000 || cores in 1 until 4 || (glEsVersion in 1 until 0x30000)) LITE else FULL
    }
}

/** What the analysis read from one original frame. */
class GradeStats(
    val hist: IntArray,
    /** Darkest / brightest channel per pixel (levels use these, so saturated colours never clip). */
    val histMin: IntArray,
    val histMax: IntArray,
    /** p005 = 0.5 % of the darkest channel, p995 = 99.5 % of the brightest channel; the rest are luma percentiles. */
    val p005: Float, val p01: Float, val p10: Float, val p50: Float, val p90: Float, val p99: Float, val p995: Float,
    val meanLuma: Float,
    val meanSat: Float,
    /** Mid-tone means of near-neutral pixels (white balance). */
    val castR: Float, val castG: Float, val castB: Float,
    /** Noise sigma (0..1 units) and detail (mean gradient) on the full-resolution crop. */
    val noise: Float,
    val detail: Float,
    /** Scene signature: 16 luma bins + 8 hue bins (same layout as [AiEnhance.FrameStats.signature]). */
    val signature: FloatArray,
)

/** One GPU frame sample: whole frame scaled down + a full-resolution centre crop, ARGB ints. */
class FrameSample(val wide: IntArray, val wideW: Int, val wideH: Int, val crop: IntArray, val cropW: Int, val cropH: Int, val seq: Long)

/**
 * Hand-off between the GL thread (writes) and the controller (reads). [wantEveryMs] > 0 = keep sampling at that
 * rate; [requestOnce] = one sample as soon as a frame renders (paused frames too).
 */
class FrameTap {
    @Volatile var wantEveryMs: Long = 0L
    val requestOnce = AtomicBoolean(false)
    val latest = AtomicReference<FrameSample?>(null)
    @Volatile var seq: Long = 0L

    /** GL thread: is a sample due now? */
    fun due(nowMs: Long, lastMs: Long): Boolean {
        if (requestOnce.get()) return true
        val every = wantEveryMs
        return every > 0L && nowMs - lastMs >= every
    }

    fun publish(s: FrameSample) { latest.set(s); requestOnce.set(false) }
}

/** Eases the shown look towards the target, per frame on the GL thread. Pure, unit-tested. */
object GradeSmoother {
    /** A gap longer than this (paused redraw, first frame, resume) snaps straight to the target. */
    const val SNAP_GAP_MS = 400L

    fun step(shown: GradeLook, target: GradeLook, dtMs: Long, tauMs: Long): GradeLook {
        if (shown == target) return target
        if (dtMs <= 0L) return shown
        if (dtMs >= SNAP_GAP_MS || tauMs <= 0L) return target
        val a = (1.0 - exp(-dtMs.toDouble() / tauMs.toDouble())).toFloat()
        val s = shown.toArray(); val t = target.toArray()
        var close = true
        for (i in s.indices) {
            s[i] += (t[i] - s[i]) * a
            if (abs(t[i] - s[i]) > 0.004f) close = false
        }
        return if (close) target else gradeLookOf(s)
    }

    /**
     * Largest change per second for each [GradeLook] field (its full allowed span in ~0.6 s), used by "Per scene"
     * so a new scene's look can never jump in one frame, whatever the frame rate.
     */
    val MAX_RATE_PER_S: FloatArray = floatArrayOf(
        0.15f, 0.20f, 0.55f, 0.80f, 0.80f, 0.60f, 0.50f, 0.30f, 0.30f, 0.30f, 0.45f, 1f, 0.70f, 1f, 1f,
    ).let { span -> FloatArray(span.size) { i -> span[i] / 0.6f } }

    /** [step] plus a per-frame clamp ([MAX_RATE_PER_S]); a paused redraw / first frame still snaps. */
    fun stepLimited(shown: GradeLook, target: GradeLook, dtMs: Long, tauMs: Long): GradeLook {
        if (shown == target) return target
        if (dtMs <= 0L) return shown
        if (dtMs >= SNAP_GAP_MS || tauMs <= 0L) return target
        val a = (1.0 - exp(-dtMs.toDouble() / tauMs.toDouble())).toFloat()
        val s = shown.toArray(); val t = target.toArray()
        var close = true
        for (i in s.indices) {
            val lim = MAX_RATE_PER_S[i] * dtMs / 1000f
            s[i] += ((t[i] - s[i]) * a).coerceIn(-lim, lim)
            if (abs(t[i] - s[i]) > 0.004f) close = false
        }
        return if (close) target else gradeLookOf(s)
    }
}

object AutoGrade {
    /** Analysis interval while "Per scene" is on (FULL / LITE). */
    const val TICK_MS = 600L
    const val TICK_MS_LITE = 1000L
    /** Easing time constants: inside a scene (slow drift) and right after a cut. */
    const val TAU_SCENE_MS = 1200L
    const val TAU_CUT_MS = 350L
    /** Slider / HD Boost changes: quick but not a jump. */
    const val TAU_SLIDER_MS = 120L
    /** How often the controller looks for a new GPU sample. */
    const val POLL_MS = 150L
    /** Inside one scene the target moves only this much towards each new analysis (no pumping). */
    const val SCENE_BLEND = 0.3f
    /** Auto button = the same engine at this fixed strength. */
    const val AUTO_PRESET = 60
    /** Slider value that gives exactly the designed "natural" look. */
    const val NATURAL_AT = 70

    const val WIDE_W = 96
    const val WIDE_H = 54
    const val CROP = 64

    private fun luma(r: Float, g: Float, b: Float) = 0.299f * r + 0.587f * g + 0.114f * b

    /** Percentile (0..1) of a 256-bin histogram, as a 0..1 value. Empty histogram → [empty]. */
    fun percentile(hist: IntArray, q: Float, empty: Float = 0.5f): Float {
        var total = 0L; for (v in hist) total += v
        if (total <= 0L) return empty
        val target = (q.coerceIn(0f, 1f) * total).toDouble()
        var acc = 0L
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target && acc > 0) return i / 255f
        }
        return 1f
    }

    /** Fraction of the histogram strictly below / above a 0..1 value. */
    fun fractionBelow(hist: IntArray, v: Float): Float {
        var total = 0L; var below = 0L
        val cut = (v * 255f).toInt().coerceIn(0, 256)
        for (i in hist.indices) { total += hist[i]; if (i < cut) below += hist[i] }
        return if (total <= 0L) 0f else below.toFloat() / total
    }

    fun fractionAbove(hist: IntArray, v: Float): Float {
        var total = 0L; var above = 0L
        val cut = (v * 255f).toInt().coerceIn(-1, 255)
        for (i in hist.indices) { total += hist[i]; if (i > cut) above += hist[i] }
        return if (total <= 0L) 0f else above.toFloat() / total
    }

    /** Immerkær fast noise estimate on a luma plane (0..1 units). */
    fun noiseSigma(lum: FloatArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        var sum = 0.0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val v = lum[i - w - 1] - 2f * lum[i - w] + lum[i - w + 1] - 2f * lum[i - 1] + 4f * lum[i] - 2f * lum[i + 1] +
                lum[i + w - 1] - 2f * lum[i + w] + lum[i + w + 1]
            sum += abs(v)
        }
        return (sqrt(Math.PI / 2.0) * sum / (6.0 * (w - 2) * (h - 2))).toFloat()
    }

    /** Mean gradient magnitude (detail / sharpness), 0..1 units. */
    fun detail(lum: FloatArray, w: Int, h: Int): Float {
        if (w < 2 || h < 2) return 0f
        var s = 0.0; var n = 0
        for (y in 0 until h - 1) for (x in 0 until w - 1) {
            val i = y * w + x
            s += abs(lum[i + 1] - lum[i]) + abs(lum[i + w] - lum[i]); n++
        }
        return if (n == 0) 0f else (s / n).toFloat()
    }

    fun analyze(s: FrameSample): GradeStats = analyze(s.wide, s.wideW, s.wideH, s.crop, s.cropW, s.cropH)

    fun analyze(wide: IntArray, ww: Int, wh: Int, crop: IntArray? = null, cw: Int = 0, ch: Int = 0): GradeStats {
        val hist = IntArray(256); val hMin = IntArray(256); val hMax = IntArray(256)
        val sig = FloatArray(24)
        var sumL = 0.0; var satSum = 0.0; var hueW = 0f
        var nr = 0.0; var ng = 0.0; var nb = 0.0; var nN = 0
        var mr = 0.0; var mg = 0.0; var mb = 0.0; var nM = 0
        val n = minOf(wide.size, ww * wh).coerceAtLeast(0)
        for (i in 0 until n) {
            val a = wide[i]
            val r = ((a shr 16) and 0xFF) / 255f; val g = ((a shr 8) and 0xFF) / 255f; val b = (a and 0xFF) / 255f
            val l = luma(r, g, b)
            hist[(l * 255f + 0.5f).toInt().coerceIn(0, 255)]++
            sig[(l * 16f).toInt().coerceIn(0, 15)] += 1f
            sumL += l
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            hMin[(mn * 255f + 0.5f).toInt().coerceIn(0, 255)]++; hMax[(mx * 255f + 0.5f).toInt().coerceIn(0, 255)]++
            val sat = if (mx <= 0f) 0f else (mx - mn) / mx
            satSum += sat
            if (l in 0.15f..0.85f) {
                mr += r; mg += g; mb += b; nM++
                if (sat < 0.35f) { nr += r; ng += g; nb += b; nN++ }
            }
            if (sat > 0.15f && mx > 0.1f) {
                val hsv = AdjustMath.rgbToHsv(r, g, b)
                sig[16 + (hsv[0] / 45f).toInt().coerceIn(0, 7)] += sat; hueW += sat
            }
        }
        val nn = n.coerceAtLeast(1)
        for (k in 0 until 16) sig[k] /= nn
        if (hueW > 0f) for (k in 16 until 24) sig[k] /= hueW
        // near-neutral mids when there are enough of them, else all mids (gray world)
        val (cr, cg, cb) = when {
            nN >= nn / 20 && nN > 0 -> Triple((nr / nN).toFloat(), (ng / nN).toFloat(), (nb / nN).toFloat())
            nM > 0 -> Triple((mr / nM).toFloat(), (mg / nM).toFloat(), (mb / nM).toFloat())
            else -> Triple(0.5f, 0.5f, 0.5f)
        }
        var noise = 0f; var det = 0f
        val cpx = crop ?: wide; val cW = if (crop != null) cw else ww; val cH = if (crop != null) ch else wh
        if (cW >= 3 && cH >= 3 && cpx.size >= cW * cH) {
            val lum = FloatArray(cW * cH) { i -> val a = cpx[i]; luma(((a shr 16) and 0xFF) / 255f, ((a shr 8) and 0xFF) / 255f, (a and 0xFF) / 255f) }
            noise = noiseSigma(lum, cW, cH); det = detail(lum, cW, cH)
        }
        return GradeStats(
            hist, hMin, hMax, percentile(hMin, 0.005f, 0f), percentile(hist, 0.01f, 0f), percentile(hist, 0.10f, 0.1f), percentile(hist, 0.5f),
            percentile(hist, 0.90f, 0.9f), percentile(hist, 0.99f, 1f), percentile(hMax, 0.995f, 1f),
            (sumL / nn).toFloat(), (satSum / nn).toFloat(), cr, cg, cb, noise, det, sig,
        )
    }

    /**
     * The designed look for these stats at full ("natural") strength. [sourceHeight] = the video's own short side
     * (HD Boost is stronger on 480p / 720p); [hdBoost] off = no sharpening / deband.
     */
    fun lookFor(s: GradeStats, hdBoost: Boolean, sourceHeight: Int, quality: GradeQuality = GradeQuality.FULL): GradeLook {
        // 1. Auto levels — black / white points from the 0.5 / 99.5 % points, with dead zones and clamps.
        var black = if (s.p005 > 0.02f) (s.p005 - 0.01f).coerceIn(0f, MAX_BLACK) else 0f
        var white = if (s.p995 < 0.96f) (s.p995 + 0.01f).coerceIn(MIN_WHITE, 1f) else 1f
        if (white - black < MIN_RANGE) { val mid = (white + black) / 2f; black = (mid - MIN_RANGE / 2f).coerceAtLeast(0f); white = (black + MIN_RANGE).coerceAtMost(1f) }
        val range = (white - black).coerceAtLeast(0.01f)
        fun mapped(v: Float) = ((v - black) / range).coerceIn(0f, 1f)
        val m50 = mapped(s.p50)
        // 2. Adaptive mid gamma: pull the median part of the way towards 0.45 (night stays night: limited range).
        val gRaw = if (m50 in 0.02f..0.98f) (ln(0.45) / ln(m50.toDouble())).toFloat() else 1f
        val lowKey = s.p99 < 0.45f   // genuinely dark scene (night): only a gentle opening
        var gamma = 1f + 0.55f * (gRaw - 1f)
        gamma = gamma.coerceIn(if (lowKey) 0.88f else 0.80f, 1.18f)
        if (abs(gamma - 1f) < 0.03f) gamma = 1f
        // 3. Local tone mapping: lift shadows / recover highlights by how much of the picture lives there.
        val darkFrac = fractionBelow(s.hist, black + 0.18f * range)
        val brightFrac = fractionAbove(s.hist, black + 0.88f * range)
        val shadowLift = (0.12f + (darkFrac - 0.08f) * 1.2f).coerceIn(0.08f, 0.6f)
        val highlightRecover = (0.08f + (brightFrac - 0.03f) * 2.5f).coerceIn(0.05f, 0.6f)
        // 4. Adaptive S-curve: flat pictures get more, punchy ones almost none.
        val spread = ((s.p90 - s.p10) / range).coerceIn(0f, 1f)
        val sCurve = (0.06f + (0.62f - spread) * 0.7f).coerceIn(0.04f, 0.35f)
        // 5. Noise / detail → denoise and how much local contrast / sharpening the source can take.
        val denoise = if (quality == GradeQuality.LITE) 0f else ((s.noise - 0.010f) * 35f).coerceIn(0f, 0.6f)
        val noisy = ((s.noise - 0.008f) * 40f).coerceIn(0f, 1f)
        val localContrast = (0.28f * (1f - 0.6f * noisy)).coerceIn(0.08f, 0.4f)
        // 6. White balance: gray world on near-neutral mids, limited, weaker on strong (likely intended) casts.
        val y = luma(s.castR, s.castG, s.castB).coerceAtLeast(0.02f)
        val cast = maxOf(abs(s.castR - y), abs(s.castG - y), abs(s.castB - y)) / y
        val wbStrength = when {
            s.meanSat < 0.03f -> 0f                               // black & white: leave it
            cast < 0.015f -> 0f                                   // already neutral
            cast < 0.10f -> 0.6f
            else -> (0.6f - (cast - 0.10f) * 3f).coerceAtLeast(0.2f)   // sunset / stage light: keep the mood
        }
        var gr = 1f + wbStrength * (y / s.castR.coerceAtLeast(0.02f) - 1f)
        var gg = 1f + wbStrength * (y / s.castG.coerceAtLeast(0.02f) - 1f)
        var gb = 1f + wbStrength * (y / s.castB.coerceAtLeast(0.02f) - 1f)
        gr = gr.coerceIn(MIN_GAIN, MAX_GAIN); gg = gg.coerceIn(MIN_GAIN, MAX_GAIN); gb = gb.coerceIn(MIN_GAIN, MAX_GAIN)
        val norm = luma(gr, gg, gb).coerceAtLeast(0.01f)
        gr /= norm; gg /= norm; gb /= norm
        // 7. Vibrance (muted colours more), off for black & white.
        val vibrance = if (s.meanSat < 0.03f) 0f else (0.32f - s.meanSat * 0.55f).coerceIn(0.05f, 0.3f)
        // 8. HD Boost — by source resolution, softer sources get more, noisy ones less.
        val (sh, db) = if (!hdBoost) 0f to 0f else {
            val base = when {
                sourceHeight in 1..540 -> 0.70f
                sourceHeight in 541..760 -> 0.55f
                sourceHeight in 761..1100 -> 0.38f
                sourceHeight > 1100 -> 0.28f
                else -> 0.45f                                       // unknown size
            }
            val soft = if (s.detail in 0.0001f..0.035f) 1.2f else 1f
            (base * soft * (1f - 0.5f * noisy)).coerceIn(0f, 0.85f) to (if (sourceHeight in 1..760) 0.8f else 0.5f)
        }
        return guard(GradeLook(black, white, gamma, shadowLift, highlightRecover, localContrast, sCurve, gr, gg, gb, vibrance, 0.8f, denoise, sh, db))
    }

    /** Gentle look used before the first analysis lands (no pop when it does — the GL thread eases). */
    fun startLook(hdBoost: Boolean, sourceHeight: Int): GradeLook = GradeLook(
        shadowLift = 0.12f, highlightRecover = 0.08f, localContrast = 0.15f, sCurve = 0.08f, vibrance = 0.12f, skinProtect = 0.8f,
        sharpen = if (hdBoost) (if (sourceHeight in 1..760) 0.45f else 0.3f) else 0f, deband = if (hdBoost) 0.5f else 0f,
    )

    /**
     * The AI slider (0..100) scales every part of the look from identity; [NATURAL_AT] = the designed look,
     * 100 ≈ 1.4× (bolder), always inside [guard].
     */
    fun scale(look: GradeLook, slider: Int): GradeLook {
        val k = slider.coerceIn(0, 100) / NATURAL_AT.toFloat()
        if (k == 0f) return GradeLook.IDENTITY
        val id = GradeLook.IDENTITY.toArray(); val v = look.toArray()
        val out = FloatArray(v.size) { i -> id[i] + (v[i] - id[i]) * k }
        // levels never go past the analysed 0.5 / 99.5 % points, however high the slider (no extra clipping)
        val kl = minOf(k, 1f)
        out[0] = id[0] + (v[0] - id[0]) * kl; out[1] = id[1] + (v[1] - id[1]) * kl
        out[11] = v[11]   // skin protection is a guard, not an effect: never scaled
        return guard(gradeLookOf(out))
    }

    const val MAX_BLACK = 0.15f
    const val MIN_WHITE = 0.80f
    const val MIN_RANGE = 0.55f
    const val MIN_GAIN = 0.88f
    const val MAX_GAIN = 1.12f

    /** Clip guards: no crushed blacks, no blown whites, no halos, no neon colours. */
    fun guard(l: GradeLook): GradeLook {
        var black = l.black.coerceIn(0f, MAX_BLACK)
        var white = l.white.coerceIn(MIN_WHITE, 1f)
        if (white - black < MIN_RANGE) black = (white - MIN_RANGE).coerceAtLeast(0f)
        if (white - black < MIN_RANGE) white = (black + MIN_RANGE).coerceAtMost(1f)
        return GradeLook(
            black, white, l.gamma.coerceIn(0.75f, 1.3f), l.shadowLift.coerceIn(0f, 0.8f), l.highlightRecover.coerceIn(0f, 0.8f),
            l.localContrast.coerceIn(0f, 0.6f), l.sCurve.coerceIn(0f, 0.5f),
            l.wbR.coerceIn(0.85f, 1.15f), l.wbG.coerceIn(0.85f, 1.15f), l.wbB.coerceIn(0.85f, 1.15f),
            l.vibrance.coerceIn(0f, 0.45f), l.skinProtect.coerceIn(0f, 1f), l.denoise.coerceIn(0f, 0.7f),
            l.sharpen.coerceIn(0f, 1f), l.deband.coerceIn(0f, 1f),
        )
    }

    /** Inside one scene: move the target only part of the way to the new analysis; a cut takes it whole. */
    fun follow(prev: GradeLook?, fresh: GradeLook, cut: Boolean): GradeLook {
        if (prev == null || cut) return fresh
        val a = prev.toArray(); val b = fresh.toArray()
        return gradeLookOf(FloatArray(a.size) { i -> a[i] + (b[i] - a[i]) * SCENE_BLEND })
    }

    /* ---------- CPU reference of the shader's per-pixel tone stage (thumbnails / tests) ---------- */

    /** Local tone curve applied to the blurred base (0..1 → 0..1, monotonic for every allowed strength). */
    fun toneCurve(b: Float, shadowLift: Float, highlightRecover: Float): Float {
        val x = b.coerceIn(0f, 1f)
        val om = 1f - x
        return x + shadowLift * 2.37f * x * om * om * om - highlightRecover * 1.9f * om * x * x * x
    }

    private fun sCurveOf(x: Float, k: Float): Float = x + k * (x * x * (3f - 2f * x) - x)

    /** Soft knee: values above 0.9 roll off towards 1 instead of clipping. */
    fun softClip(x: Float): Float = if (x <= 0.9f) x else 0.9f + 0.1f * (1f - exp(-(x - 0.9f) / 0.1f))

    /**
     * One pixel through the tone + colour part of the grade (no neighbourhood: sharpen / denoise / deband are GPU
     * only). [base] = the blurred local luma of the original (equal to the pixel's luma on flat areas).
     */
    fun applyPixel(l: GradeLook, r0: Float, g0: Float, b0: Float, base0: Float = luma(r0, g0, b0)): FloatArray {
        val inv = 1f / (l.white - l.black).coerceAtLeast(0.01f)
        var r = (r0 * l.wbR - l.black) * inv; var g = (g0 * l.wbG - l.black) * inv; var b = (b0 * l.wbB - l.black) * inv
        r = r.coerceIn(0f, 1.5f); g = g.coerceIn(0f, 1.5f); b = b.coerceIn(0f, 1.5f)
        val y = luma(r, g, b)
        val bm = ((base0 * luma(l.wbR, l.wbG, l.wbB) - l.black) * inv).coerceIn(0f, 1f)
        val d = y - bm
        val atten = 1f - smooth(0.12f, 0.35f, abs(d))
        var y2 = toneCurve(bm, l.shadowLift, l.highlightRecover) + d * (1f + l.localContrast * atten)
        y2 = y2.coerceIn(0f, 1.2f)
        if (l.gamma != 1f) y2 = Math.pow(y2.coerceAtLeast(0f).toDouble(), l.gamma.toDouble()).toFloat()
        y2 = sCurveOf(y2.coerceIn(0f, 1f), l.sCurve * 0.6f)
        val ratio = y2 / y.coerceAtLeast(0.02f)
        val w = smooth(0.02f, 0.2f, y)
        r = mixf(r + (y2 - y), r * ratio, w); g = mixf(g + (y2 - y), g * ratio, w); b = mixf(b + (y2 - y), b * ratio, w)
        // vibrance with skin protection
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        val sat = if (mx <= 0f) 0f else (mx - mn) / mx
        val skin = skinWeight(r, g, b)
        val amt = l.vibrance * (1f - sat) * (1f - sat) * (1f - skin * l.skinProtect)
        val yy = luma(r, g, b)
        r = yy + (r - yy) * (1f + amt); g = yy + (g - yy) * (1f + amt); b = yy + (b - yy) * (1f + amt)
        return floatArrayOf(softClip(r).coerceIn(0f, 1f), softClip(g).coerceIn(0f, 1f), softClip(b).coerceIn(0f, 1f))
    }

    /** Skin-tone weight (warm hue, moderate saturation): r > g > b, hue ≈ 10–50°. */
    fun skinWeight(r: Float, g: Float, b: Float): Float {
        if (!(r > g && g > b)) return 0f
        val h = (g - b) / (r - b + 1e-4f)            // 0 = red, 1 = yellow (hue / 60°)
        val s = (r - b) / (r + 1e-4f)
        return (smooth(0.12f, 0.25f, h) * (1f - smooth(0.7f, 0.9f, h)) * smooth(0.12f, 0.2f, s) * (1f - smooth(0.6f, 0.8f, s))).coerceIn(0f, 1f)
    }

    private fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    private fun mixf(a: Float, b: Float, t: Float) = a + (b - a) * t
}
