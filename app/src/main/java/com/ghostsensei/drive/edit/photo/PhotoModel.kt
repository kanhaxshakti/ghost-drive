package com.ghostsensei.drive.edit.photo

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure (Android-free) photo-editor logic: colour matrices, filters, tone curve, pixel kernels, crop / straighten /
 * frame / text-box geometry, the undo stack and the editor state itself. Everything here is unit-tested on the JVM
 * (PhotoEditorLogicTest); the Android side (PhotoRenderer, PhotoEditorScreen) only draws what this describes.
 */

// ───────────────────────── colour matrices (4×5 row-major, offsets in 0..255, same layout as android ColorMatrix) ──

object ColorMath {
    fun identity() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

    /** Apply [first], then [then] — the same result as android `ColorMatrix(first).postConcat(ColorMatrix(then))`. */
    fun concat(first: FloatArray, then: FloatArray): FloatArray {
        val r = FloatArray(20)
        for (i in 0 until 4) {
            for (j in 0 until 5) {
                var s = 0f
                for (k in 0 until 4) s += then[i * 5 + k] * first[k * 5 + j]
                if (j == 4) s += then[i * 5 + 4]
                r[i * 5 + j] = s
            }
        }
        return r
    }

    fun chain(vararg ms: FloatArray): FloatArray = ms.fold(identity()) { acc, m -> concat(acc, m) }

    fun saturation(s: Float): FloatArray {
        val ir = 0.213f * (1 - s); val ig = 0.715f * (1 - s); val ib = 0.072f * (1 - s)
        return floatArrayOf(ir + s, ig, ib, 0f, 0f, ir, ig + s, ib, 0f, 0f, ir, ig, ib + s, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    }

    fun contrast(c: Float): FloatArray { val t = (1f - c) * 128f; return floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f) }
    fun offset(r: Float, g: Float, b: Float) = floatArrayOf(1f, 0f, 0f, 0f, r, 0f, 1f, 0f, 0f, g, 0f, 0f, 1f, 0f, b, 0f, 0f, 0f, 1f, 0f)
    fun scale(r: Float, g: Float, b: Float) = floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    fun levels(scale: Float, offset: Float) = floatArrayOf(scale, 0f, 0f, 0f, offset, 0f, scale, 0f, 0f, offset, 0f, 0f, scale, 0f, offset, 0f, 0f, 0f, 1f, 0f)
    fun sepia() = floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    fun invert() = floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)

    /** identity + (m − identity)·k : intensity 0 = untouched, 1 = full filter. */
    fun lerp(m: FloatArray, k: Float): FloatArray {
        val id = identity(); val kk = k.coerceIn(0f, 1f)
        return FloatArray(20) { id[it] + (m[it] - id[it]) * kk }
    }

    /** One RGB pixel through the matrix, clamped to 0..255 (for tests and the colour picker). */
    fun applyRgb(m: FloatArray, r: Int, g: Int, b: Int): IntArray = IntArray(3) { i ->
        (m[i * 5] * r + m[i * 5 + 1] * g + m[i * 5 + 2] * b + m[i * 5 + 3] * 255f + m[i * 5 + 4]).roundToInt().coerceIn(0, 255)
    }

    fun isIdentity(m: FloatArray, eps: Float = 1e-4f): Boolean { val id = identity(); return m.indices.all { abs(m[it] - id[it]) < eps } }
}

// ───────────────────────── filters (24 looks, each with an intensity) ─────────────────────────

enum class PhotoFilter(val en: String, val hi: String) {
    NONE("Original", "मूल"), VIVID("Vivid", "विविड"), POP("Pop", "पॉप"), BRIGHT("Bright", "ब्राइट"), WARM("Warm", "वॉर्म"),
    COOL("Cool", "कूल"), GOLDEN("Golden", "गोल्डन"), TEAL_ORANGE("Teal & Orange", "टील-ऑरेंज"), ROSE("Rose", "रोज़"),
    EMERALD("Emerald", "एमराल्ड"), DUSK("Dusk", "डस्क"), FADE("Fade", "फ़ेड"), MATTE("Matte", "मैट"), SOFT("Soft", "सॉफ़्ट"),
    AIRY("Airy", "एयरी"), FILM("Film", "फ़िल्म"), VINTAGE("Vintage", "विंटेज"), RETRO("Retro", "रेट्रो"), LOMO("Lomo", "लोमो"),
    CINEMA("Cinema", "सिनेमा"), DRAMA("Drama", "ड्रामा"), MONO("B&W", "ब्लैक-व्हाइट"), NOIR("Noir", "न्वार"),
    MOON("Moon", "मून"), SEPIA("Sepia", "सेपिया"), POLAR("Polar", "पोलर"), INVERT("Negative", "नेगेटिव"),
    // v2.7 looks
    CINEMATIC("Cinematic", "सिनेमैटिक"), ANIME_POP("Anime Pop", "एनीमे पॉप"), VINTAGE_WARM("Vintage Warm", "विंटेज वॉर्म"),
    VINTAGE_FADE("Vintage Fade", "विंटेज फ़ेड"), BW_HIGH("B&W Strong", "ब्लैक-व्हाइट तेज़"), BW_SOFT("B&W Soft", "ब्लैक-व्हाइट सॉफ़्ट"),
    BW_SEPIA("Sepia Tone", "सेपिया टोन"), FADE_COOL("Fade Cool", "फ़ेड कूल"), ICE("Ice", "आइस"), SUNSET("Sunset", "सनसेट");

    /** The full-strength 4×5 matrix. */
    fun matrix(): FloatArray = with(ColorMath) {
        when (this@PhotoFilter) {
            NONE -> identity()
            VIVID -> chain(saturation(1.45f), contrast(1.1f))
            POP -> chain(saturation(1.7f), contrast(1.18f), offset(0f, 0f, 4f))
            BRIGHT -> chain(contrast(1.08f), offset(18f, 18f, 18f), saturation(1.15f))
            WARM -> chain(scale(1.08f, 1.02f, 0.9f), offset(12f, 4f, -8f))
            COOL -> chain(scale(0.92f, 1f, 1.1f), offset(-6f, 2f, 14f))
            GOLDEN -> chain(scale(1.1f, 1.04f, 0.82f), offset(16f, 8f, -6f), saturation(1.1f))
            TEAL_ORANGE -> chain(contrast(1.12f), floatArrayOf(1.12f, 0f, -0.08f, 0f, 6f, 0f, 1.0f, 0.04f, 0f, 0f, -0.06f, 0.08f, 1.08f, 0f, 10f, 0f, 0f, 0f, 1f, 0f))
            ROSE -> chain(scale(1.08f, 0.96f, 1.02f), offset(14f, 0f, 8f))
            EMERALD -> chain(scale(0.94f, 1.08f, 0.98f), offset(-4f, 10f, 2f), saturation(1.1f))
            DUSK -> chain(scale(1.02f, 0.92f, 1.1f), offset(8f, -4f, 18f), contrast(1.05f))
            FADE -> chain(saturation(0.75f), floatArrayOf(0.85f, 0f, 0f, 0f, 30f, 0f, 0.85f, 0f, 0f, 30f, 0f, 0f, 0.85f, 0f, 34f, 0f, 0f, 0f, 1f, 0f))
            MATTE -> chain(contrast(0.88f), levels(0.9f, 22f), saturation(0.9f))
            SOFT -> chain(contrast(0.92f), offset(10f, 10f, 12f), saturation(0.9f))
            AIRY -> chain(contrast(0.9f), offset(26f, 26f, 30f), saturation(0.85f))
            FILM -> chain(contrast(1.08f), scale(1.04f, 1.0f, 0.94f), offset(8f, 4f, 10f), saturation(0.9f))
            VINTAGE -> chain(lerp(sepia(), 0.55f), contrast(0.95f), offset(10f, 6f, -4f))
            RETRO -> chain(saturation(0.8f), scale(1.1f, 1.0f, 0.8f), offset(4f, 6f, 24f), contrast(0.95f))
            LOMO -> chain(saturation(1.35f), contrast(1.3f), scale(1.05f, 1.05f, 0.92f))
            CINEMA -> chain(contrast(1.15f), saturation(0.8f), floatArrayOf(1.02f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 4f, 0f, 0f, 1.06f, 0f, 12f, 0f, 0f, 0f, 1f, 0f))
            DRAMA -> chain(saturation(0.85f), contrast(1.35f))
            MONO -> chain(saturation(0f), contrast(1.08f))
            NOIR -> chain(saturation(0f), contrast(1.5f), offset(-10f, -10f, -10f))
            MOON -> chain(saturation(0f), contrast(1.1f), scale(0.96f, 1f, 1.08f), offset(6f, 8f, 16f))
            SEPIA -> sepia()
            POLAR -> chain(saturation(0.6f), scale(0.95f, 1.02f, 1.12f), offset(10f, 16f, 28f))
            INVERT -> invert()
            CINEMATIC -> chain(contrast(1.18f), saturation(0.92f), floatArrayOf(1.16f, 0f, -0.12f, 0f, 4f, -0.02f, 1.02f, 0.02f, 0f, 0f, -0.1f, 0.06f, 1.14f, 0f, 14f, 0f, 0f, 0f, 1f, 0f))
            ANIME_POP -> chain(saturation(1.9f), contrast(1.25f), offset(6f, 4f, 8f))
            VINTAGE_WARM -> chain(lerp(sepia(), 0.4f), scale(1.08f, 1.0f, 0.86f), offset(16f, 8f, -6f), contrast(0.92f))
            VINTAGE_FADE -> chain(lerp(sepia(), 0.3f), saturation(0.7f), levels(0.82f, 34f))
            BW_HIGH -> chain(saturation(0f), contrast(1.65f))
            BW_SOFT -> chain(saturation(0f), contrast(0.85f), offset(14f, 14f, 14f))
            BW_SEPIA -> chain(saturation(0f), sepia(), contrast(1.05f))
            FADE_COOL -> chain(saturation(0.7f), levels(0.84f, 28f), offset(-6f, 4f, 16f))
            ICE -> chain(saturation(0.8f), scale(0.9f, 1.0f, 1.15f), offset(0f, 10f, 24f), contrast(1.06f))
            SUNSET -> chain(scale(1.14f, 0.98f, 0.86f), offset(20f, 2f, 10f), saturation(1.15f), contrast(1.06f))
        }
    }

    fun matrix(intensity: Float): FloatArray = ColorMath.lerp(matrix(), intensity)

    companion object {
        fun of(name: String?): PhotoFilter = entries.firstOrNull { it.name == name } ?: NONE
    }
}

// ───────────────────────── adjustments ─────────────────────────

/** All in −1..1 (0 = untouched) except sharpen / blur / vignette (0..1). */
data class Adjustments(
    val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f, val warmth: Float = 0f, val tint: Float = 0f,
    val highlights: Float = 0f, val shadows: Float = 0f, val vignette: Float = 0f, val sharpen: Float = 0f, val blur: Float = 0f,
) {
    val isNeutral get() = this == Adjustments()

    /** The part that is a pure colour matrix (brightness, contrast, saturation, warmth, tint). */
    fun matrix(): FloatArray = with(ColorMath) {
        chain(
            saturation(1f + saturation),                          // 0..2
            contrast(1f + contrast * (if (contrast > 0) 0.6f else 0.5f)), // 0.5..1.6
            offset(brightness * 80f + warmth * 30f + tint * 12f, brightness * 80f - tint * 25f, brightness * 80f - warmth * 30f + tint * 12f),
        )
    }

    val needsToneCurve get() = abs(highlights) > 1e-3f || abs(shadows) > 1e-3f
    val blurRadius: Int get() = (blur * 24f).roundToInt()        // fraction of a 1000-px reference, scaled by the renderer
}

object ToneCurve {
    private const val K = 0.14f   // keeps the curve monotonic for every highlights/shadows in −1..1

    /** 256-entry LUT; shadows lifts/drops the darks (peak at 1/3), highlights the brights (peak at 2/3). */
    fun lut(highlights: Float, shadows: Float): IntArray = IntArray(256) { x ->
        val v = x / 255f
        val fs = v * (1 - v) * (1 - v) * 6.75f
        val fh = v * v * (1 - v) * 6.75f
        ((v + K * (shadows * fs + highlights * fh)) * 255f).roundToInt().coerceIn(0, 255)
    }

    fun apply(px: IntArray, lut: IntArray) {
        for (i in px.indices) {
            val c = px[i]
            px[i] = (c and -0x1000000) or (lut[c shr 16 and 255] shl 16) or (lut[c shr 8 and 255] shl 8) or lut[c and 255]
        }
    }
}

/** Pixel kernels on packed ARGB arrays (alpha kept). */
object Kernels {
    /** Separable box blur, [passes] times (3 ≈ gaussian). Returns a new array. */
    fun boxBlur(src: IntArray, w: Int, h: Int, radius: Int, passes: Int = 2): IntArray {
        if (radius < 1 || w <= 0 || h <= 0) return src.copyOf()
        var a = src.copyOf(); var b = IntArray(a.size)
        repeat(passes) {
            blurPass(a, b, w, h, radius, horizontal = true)
            blurPass(b, a, w, h, radius, horizontal = false)
        }
        return a
    }

    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (line in 0 until lines) {
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            fun at(i: Int): Int { val k = i.coerceIn(0, len - 1); return if (horizontal) src[line * w + k] else src[k * w + line] }
            for (i in -r..r) { val c = at(i); sa += c ushr 24; sr += c shr 16 and 255; sg += c shr 8 and 255; sb += c and 255 }
            for (i in 0 until len) {
                val o = if (horizontal) line * w + i else i * w + line
                dst[o] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = at(i + r + 1); val rem = at(i - r)
                sa += (add ushr 24) - (rem ushr 24); sr += (add shr 16 and 255) - (rem shr 16 and 255)
                sg += (add shr 8 and 255) - (rem shr 8 and 255); sb += (add and 255) - (rem and 255)
            }
        }
    }

    /** Unsharp mask: out = src + amount·(src − blur(src)). */
    fun sharpen(src: IntArray, w: Int, h: Int, amount: Float, radius: Int = 1): IntArray {
        if (amount <= 0f) return src.copyOf()
        val bl = boxBlur(src, w, h, radius, passes = 1)
        val out = IntArray(src.size)
        for (i in src.indices) {
            val c = src[i]; val d = bl[i]
            fun ch(sh: Int): Int { val s = c shr sh and 255; return (s + amount * (s - (d shr sh and 255))).roundToInt().coerceIn(0, 255) }
            out[i] = (c and -0x1000000) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        return out
    }

    /** Mosaic: every [block]×[block] cell becomes its average colour. */
    fun pixelate(src: IntArray, w: Int, h: Int, block: Int): IntArray {
        val out = src.copyOf()
        if (block < 2) return out
        var y = 0
        while (y < h) {
            var x = 0
            val bh = min(block, h - y)
            while (x < w) {
                val bw = min(block, w - x)
                var sa = 0L; var sr = 0L; var sg = 0L; var sb = 0L
                for (yy in y until y + bh) for (xx in x until x + bw) { val c = src[yy * w + xx]; sa += c ushr 24; sr += c shr 16 and 255; sg += c shr 8 and 255; sb += c and 255 }
                val n = (bw * bh).toLong()
                val avg = ((sa / n).toInt() shl 24) or ((sr / n).toInt() shl 16) or ((sg / n).toInt() shl 8) or (sb / n).toInt()
                for (yy in y until y + bh) for (xx in x until x + bw) out[yy * w + xx] = avg
                x += block
            }
            y += block
        }
        return out
    }

    /** Vignette factor (multiplier 0..1) at a pixel; [strength] 0..1. */
    fun vignette(x: Float, y: Float, w: Float, h: Float, strength: Float): Float {
        val dx = (x - w / 2) / (w / 2); val dy = (y - h / 2) / (h / 2)
        val d = sqrt(dx * dx + dy * dy) / sqrt(2f)            // 0 centre … 1 corner
        val t = ((d - 0.35f) / 0.65f).coerceIn(0f, 1f)
        return 1f - strength.coerceIn(0f, 1f) * 0.85f * t * t
    }
}

// ───────────────────────── geometry: crop, straighten, fit, frames ─────────────────────────

/** A rectangle in 0..1 coordinates of an image. */
data class NRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    fun isFull(eps: Float = 1e-3f) = l < eps && t < eps && r > 1 - eps && b > 1 - eps
    fun contains(x: Float, y: Float) = x in l..r && y in t..b
    companion object { val FULL = NRect(0f, 0f, 1f, 1f) }
}

enum class AspectPreset(val label: String, val ratio: Float?) {
    FREE("Free", null), ORIGINAL("Original", -1f), SQUARE("1:1", 1f), P4_5("4:5", 4f / 5f), P3_4("3:4", 3f / 4f),
    P9_16("9:16", 9f / 16f), L16_9("16:9", 16f / 9f), L4_3("4:3", 4f / 3f);

    /** Pixel ratio (w/h) for an image, null = free. */
    fun ratioFor(imgW: Int, imgH: Int): Float? = when {
        ratio == null -> null
        ratio < 0f -> if (imgH > 0) imgW.toFloat() / imgH else 1f
        else -> ratio
    }
}

enum class Handle { TL, TR, BL, BR, L, T, R, B, MOVE }

object CropMath {
    const val MIN = 0.06f   // smallest side, as a fraction of the shorter image side

    /** Largest rect of pixel ratio [ratio] centred on [around] that fits inside the image. */
    fun fitAspect(ratio: Float?, imgW: Int, imgH: Int, around: NRect = NRect.FULL): NRect {
        if (ratio == null || imgW <= 0 || imgH <= 0) return around
        val W = imgW.toFloat(); val H = imgH.toFloat()
        var w = W; var h = W / ratio
        if (h > H) { h = H; w = H * ratio }
        val cx = (around.cx * W).coerceIn(w / 2, W - w / 2)
        val cy = (around.cy * H).coerceIn(h / 2, H - h / 2)
        return NRect((cx - w / 2) / W, (cy - h / 2) / H, (cx + w / 2) / W, (cy + h / 2) / H)
    }

    /** Which handle (if any) a touch at normalized (x, y) grabs; [tol] in normalized units of the shorter side. */
    fun hit(rect: NRect, x: Float, y: Float, imgW: Int, imgH: Int, tol: Float = 0.06f): Handle? {
        val ar = if (imgH > 0) imgW.toFloat() / imgH else 1f
        val tx = if (ar >= 1f) tol / ar else tol; val ty = if (ar >= 1f) tol else tol * ar
        val nearL = abs(x - rect.l) < tx; val nearR = abs(x - rect.r) < tx
        val nearT = abs(y - rect.t) < ty; val nearB = abs(y - rect.b) < ty
        val inX = x > rect.l - tx && x < rect.r + tx; val inY = y > rect.t - ty && y < rect.b + ty
        return when {
            nearL && nearT -> Handle.TL; nearR && nearT -> Handle.TR; nearL && nearB -> Handle.BL; nearR && nearB -> Handle.BR
            nearL && inY -> Handle.L; nearR && inY -> Handle.R; nearT && inX -> Handle.T; nearB && inX -> Handle.B
            rect.contains(x, y) -> Handle.MOVE
            else -> null
        }
    }

    /** Drags [handle] by (dx, dy) normalized; keeps [ratio] (pixel w/h) when set; result always inside the image. */
    fun drag(rect: NRect, handle: Handle, dx: Float, dy: Float, ratio: Float?, imgW: Int, imgH: Int): NRect {
        val W = max(1, imgW).toFloat(); val H = max(1, imgH).toFloat()
        var l = rect.l * W; var t = rect.t * H; var r = rect.r * W; var b = rect.b * H
        val mx = dx * W; val my = dy * H
        val minPx = MIN * min(W, H)
        when (handle) {
            Handle.MOVE -> {
                val w = r - l; val h = b - t
                l = (l + mx).coerceIn(0f, W - w); t = (t + my).coerceIn(0f, H - h); r = l + w; b = t + h
            }
            Handle.TL, Handle.TR, Handle.BL, Handle.BR -> {
                val right = handle == Handle.TR || handle == Handle.BR   // moving corner is right of the anchor
                val down = handle == Handle.BL || handle == Handle.BR
                val ax = if (right) l else r; val ay = if (down) t else b
                val px = (if (right) r else l) + mx; val py = (if (down) b else t) + my
                var w = (if (right) px - ax else ax - px)
                var h = (if (down) py - ay else ay - py)
                val maxW = if (right) W - ax else ax; val maxH = if (down) H - ay else ay
                if (ratio != null) {
                    if (w / max(h, 1e-3f) > ratio) w = h * ratio else h = w / ratio
                    val minW = max(minPx, minPx * ratio); if (w < minW) { w = minW; h = w / ratio }
                    if (w > maxW) { w = maxW; h = w / ratio }
                    if (h > maxH) { h = maxH; w = h * ratio }
                } else {
                    w = w.coerceIn(min(minPx, maxW), maxW); h = h.coerceIn(min(minPx, maxH), maxH)
                }
                if (right) { l = ax; r = ax + w } else { r = ax; l = ax - w }
                if (down) { t = ay; b = ay + h } else { b = ay; t = ay - h }
            }
            Handle.L, Handle.R -> {
                if (handle == Handle.L) l = (l + mx).coerceIn(0f, r - minPx) else r = (r + mx).coerceIn(l + minPx, W)
                if (ratio != null) {
                    var w = r - l; var h = w / ratio
                    if (h > H) { h = H; w = h * ratio; if (handle == Handle.L) l = r - w else r = l + w }
                    val cy = ((t + b) / 2).coerceIn(h / 2, H - h / 2); t = cy - h / 2; b = cy + h / 2
                }
            }
            Handle.T, Handle.B -> {
                if (handle == Handle.T) t = (t + my).coerceIn(0f, b - minPx) else b = (b + my).coerceIn(t + minPx, H)
                if (ratio != null) {
                    var h = b - t; var w = h * ratio
                    if (w > W) { w = W; h = w / ratio; if (handle == Handle.T) t = b - h else b = t + h }
                    val cx = ((l + r) / 2).coerceIn(w / 2, W - w / 2); l = cx - w / 2; r = cx + w / 2
                }
            }
        }
        return NRect((l / W).coerceIn(0f, 1f), (t / H).coerceIn(0f, 1f), (r / W).coerceIn(0f, 1f), (b / H).coerceIn(0f, 1f))
    }

    /** Integer pixel crop box for an image, never empty and never outside. */
    fun pixels(rect: NRect, w: Int, h: Int): IntArray {
        val x = (rect.l * w).roundToInt().coerceIn(0, max(0, w - 1))
        val y = (rect.t * h).roundToInt().coerceIn(0, max(0, h - 1))
        val cw = ((rect.r - rect.l) * w).roundToInt().coerceIn(1, w - x)
        val ch = ((rect.b - rect.t) * h).roundToInt().coerceIn(1, h - y)
        return intArrayOf(x, y, cw, ch)
    }

    /** After a 90° turn the old crop maps to the turned image (clockwise when [cw]). */
    fun rotate90(rect: NRect, cw: Boolean): NRect =
        if (cw) NRect(1 - rect.b, rect.l, 1 - rect.t, rect.r) else NRect(rect.t, 1 - rect.r, rect.b, 1 - rect.l)

    fun flipH(rect: NRect) = NRect(1 - rect.r, rect.t, 1 - rect.l, rect.b)
    fun flipV(rect: NRect) = NRect(rect.l, 1 - rect.b, rect.r, 1 - rect.t)
}

object StraightenMath {
    /** Zoom needed so a w×h image rotated by [deg] still covers its own w×h frame (no empty corners). */
    fun coverScale(w: Int, h: Int, deg: Float): Float {
        if (w <= 0 || h <= 0) return 1f
        val a = Math.toRadians(abs(deg).toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        return max((w * c + h * s) / w, (w * s + h * c) / h)
    }
}

/** Where content of cw×ch lands when fitted (letterboxed) into bw×bh: [left, top, width, height]. */
fun fitRect(cw: Float, ch: Float, bw: Float, bh: Float): FloatArray {
    if (cw <= 0 || ch <= 0 || bw <= 0 || bh <= 0) return floatArrayOf(0f, 0f, 0f, 0f)
    val k = min(bw / cw, bh / ch)
    val w = cw * k; val h = ch * k
    return floatArrayOf((bw - w) / 2, (bh - h) / 2, w, h)
}

enum class FrameStyle {
    NONE, THIN, THICK, ROUNDED, POLAROID, FILM,
    // v2.7 (all drawn in code)
    DOUBLE, GRADIENT, NEON, VIGNETTE, TORN, FILMSTRIP, CARD, INSTANT, STAMP, CORNERS, GOLD, BRUSH;
    /** Frames whose colour comes from the swatch row. */
    val usesColor get() = this != NONE && this != FILM && this != FILMSTRIP && this != GRADIENT && this != VIGNETTE && this != GOLD
}

/** Canvas size and photo placement for a frame: outW, outH, photoL, photoT, cornerRadius (all px). */
data class FrameLayout(val outW: Int, val outH: Int, val left: Int, val top: Int, val corner: Float)

object FrameMath {
    fun layout(style: FrameStyle, w: Int, h: Int): FrameLayout {
        val m = min(w, h).toFloat()
        fun px(f: Float) = (m * f).roundToInt()
        return when (style) {
            FrameStyle.NONE -> FrameLayout(w, h, 0, 0, 0f)
            FrameStyle.THIN -> { val p = px(0.025f); FrameLayout(w + 2 * p, h + 2 * p, p, p, 0f) }
            FrameStyle.THICK -> { val p = px(0.08f); FrameLayout(w + 2 * p, h + 2 * p, p, p, 0f) }
            FrameStyle.ROUNDED -> { val p = px(0.05f); FrameLayout(w + 2 * p, h + 2 * p, p, p, m * 0.06f) }
            FrameStyle.POLAROID -> { val p = px(0.055f); val bottom = px(0.24f); FrameLayout(w + 2 * p, h + p + bottom, p, p, 0f) }
            FrameStyle.FILM -> { val side = px(0.03f); val tb = px(0.11f); FrameLayout(w + 2 * side, h + 2 * tb, side, tb, 0f) }
            FrameStyle.DOUBLE -> { val p = px(0.07f); FrameLayout(w + 2 * p, h + 2 * p, p, p, 0f) }
            FrameStyle.GRADIENT -> { val p = px(0.06f); FrameLayout(w + 2 * p, h + 2 * p, p, p, m * 0.03f) }
            FrameStyle.NEON -> { val p = px(0.07f); FrameLayout(w + 2 * p, h + 2 * p, p, p, m * 0.04f) }
            FrameStyle.VIGNETTE -> FrameLayout(w, h, 0, 0, 0f)
            FrameStyle.TORN -> { val p = px(0.06f); FrameLayout(w + 2 * p, h + 2 * p, p, p, 0f) }
            FrameStyle.FILMSTRIP -> { val side = px(0.11f); val tb = px(0.03f); FrameLayout(w + 2 * side, h + 2 * tb, side, tb, 0f) }
            FrameStyle.CARD -> { val p = px(0.08f); FrameLayout(w + 2 * p, h + 2 * p, p, p, m * 0.035f) }
            FrameStyle.INSTANT -> { val p = px(0.07f); val bottom = px(0.3f); FrameLayout(w + 2 * p, h + p + bottom, p, p, 0f) }
            FrameStyle.STAMP -> { val p = px(0.07f); FrameLayout(w + 2 * p, h + 2 * p, p, p, 0f) }
            FrameStyle.CORNERS -> { val p = px(0.06f); FrameLayout(w + 2 * p, h + 2 * p, p, p, 0f) }
            FrameStyle.GOLD -> { val p = px(0.075f); FrameLayout(w + 2 * p, h + 2 * p, p, p, 0f) }
            FrameStyle.BRUSH -> { val p = px(0.05f); FrameLayout(w + 2 * p, h + 2 * p, p, p, m * 0.02f) }
        }
    }
}

/** Bitmap budget: the largest long side we can render with ~[copies] ARGB copies in [availBytes]. */
object RenderBudget {
    fun maxSide(availBytes: Long, w: Int, h: Int, copies: Int = 6, cap: Int = 4096, floor: Int = 1024): Int {
        if (w <= 0 || h <= 0) return floor
        val long = max(w, h).toDouble(); val short = min(w, h).toDouble()
        val pixels = availBytes.toDouble() / (4.0 * copies)
        val side = sqrt(pixels * long / short)
        return side.toInt().coerceIn(floor, cap).coerceAtMost(max(w, h).coerceAtLeast(floor))
    }
}

// ───────────────────────── text / sticker boxes ─────────────────────────

/** Placement of a text or sticker box on the photo: centre (0..1), size = font size as a fraction of the shorter side. */
data class BoxTransform(val cx: Float = 0.5f, val cy: Float = 0.5f, val size: Float = 0.08f, val rotation: Float = 0f) {
    fun fontPx(w: Int, h: Int) = size * min(w, h)

    /** One gesture step: pan in px of the shown photo (pw×ph), zoom factor, rotation in degrees. */
    fun gesture(panX: Float, panY: Float, zoom: Float, rotateDeg: Float, pw: Float, ph: Float): BoxTransform {
        val ncx = if (pw > 0) (cx + panX / pw).coerceIn(0f, 1f) else cx
        val ncy = if (ph > 0) (cy + panY / ph).coerceIn(0f, 1f) else cy
        val nr = ((rotation + rotateDeg) % 360f + 360f) % 360f
        return copy(cx = ncx, cy = ncy, size = (size * zoom).coerceIn(0.015f, 0.8f), rotation = nr)
    }

    /** Is (x, y) (px on the shown photo) inside the rotated box of bw×bh px? [slop] widens small boxes. */
    fun hit(x: Float, y: Float, bw: Float, bh: Float, pw: Float, ph: Float, slop: Float = 12f): Boolean {
        val px = cx * pw; val py = cy * ph
        val a = Math.toRadians(-rotation.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val dx = x - px; val dy = y - py
        val lx = dx * c - dy * s; val ly = dx * s + dy * c
        return abs(lx) <= bw / 2 + slop && abs(ly) <= bh / 2 + slop
    }
}

object TextBoxMath {
    /** Box (w, h) around lines of the given widths at [lineHeight], with padding of [pad]·lineHeight on every side. */
    fun box(lineWidths: List<Float>, lineHeight: Float, pad: Float = 0.25f): Pair<Float, Float> {
        val n = max(1, lineWidths.size)
        val p = lineHeight * pad
        return ((lineWidths.maxOrNull() ?: 0f) + 2 * p) to (n * lineHeight + 2 * p)
    }

    /** Baseline y (relative to box top) of line [i]; [ascent] is positive. */
    fun baseline(i: Int, lineHeight: Float, ascent: Float, pad: Float = 0.25f): Float = lineHeight * pad + i * lineHeight + ascent
}

// ───────────────────────── editor state + layers ─────────────────────────

enum class FontKind(val family: String, val label: String) {
    DEFAULT("sans-serif", "Sans"), SERIF("serif", "Serif"), MONO("monospace", "Mono"), CURSIVE("cursive", "Script"),
    CASUAL("casual", "Casual"), CONDENSED("sans-serif-condensed", "Condensed"), SMALLCAPS("sans-serif-smallcaps", "Caps")
}

sealed interface Layer { val id: Long }

/** A drawn stroke: points are x,y pairs in 0..1 of the photo; width is a fraction of the shorter side. */
data class StrokeLayer(
    override val id: Long, val points: List<Float>, val width: Float, val color: Int, val opacity: Float, val eraser: Boolean,
) : Layer

/** A blurred / pixelated area: a rectangle, or a brush path ([points] + [width]). */
data class RegionLayer(
    override val id: Long, val pixelate: Boolean, val rect: NRect?, val points: List<Float>, val width: Float, val strength: Float,
) : Layer

data class TextLayer(
    override val id: Long, val text: String, val sticker: Boolean = false, val font: FontKind = FontKind.DEFAULT,
    val bold: Boolean = false, val italic: Boolean = false, val color: Int = -0x1, val stroke: Boolean = false,
    val strokeColor: Int = -0x1000000, val shadow: Boolean = true, val background: Boolean = false, val t: BoxTransform = BoxTransform(),
    /** v2.7: neon / gradient / meme / box … styles, layer opacity (watermark) and a second colour for gradients. */
    val effect: TextEffect = TextEffect.NONE, val alpha: Float = 1f, val color2: Int = -0xff3301,
) : Layer {
    /** A vector shape sticker ("§shape:ARROW") instead of text / emoji. */
    val shape: ShapeKind? get() = if (sticker) ShapeKind.fromText(text) else null
}

sealed interface BgMode {
    data object Keep : BgMode
    data object Transparent : BgMode
    data class Solid(val color: Int) : BgMode
    data class Blur(val strength: Float = 0.6f) : BgMode
    data class Picture(val uri: String) : BgMode
}

data class PhotoEditState(
    val rotation: Int = 0,               // 0/90/180/270 clockwise
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val straighten: Float = 0f,          // −45..45
    val crop: NRect = NRect.FULL,
    val aspect: AspectPreset = AspectPreset.FREE,
    val filter: PhotoFilter = PhotoFilter.NONE,
    val filterIntensity: Float = 1f,
    val adjust: Adjustments = Adjustments(),
    val autoEnhance: Boolean = false,
    val bg: BgMode = BgMode.Keep,
    val layers: List<Layer> = emptyList(),
    val frame: FrameStyle = FrameStyle.NONE,
    val frameColor: Int = -0x1,
) {
    val hasBgEdit get() = bg != BgMode.Keep
    val needsPng get() = bg == BgMode.Transparent

    /** Filter × adjust (× auto-enhance levels when given) — the matrix part, applied after the pixel kernels. */
    fun colorMatrix(enhance: FloatArray? = null): FloatArray {
        var m = filter.matrix(filterIntensity)
        if (autoEnhance && enhance != null) m = ColorMath.concat(enhance, m)
        return ColorMath.concat(m, adjust.matrix())
    }

    /** Turns what is shown by 90°. With exactly one mirror on, the stored rotation runs the other way (F∘R90 = R−90∘F). */
    fun turn(cw: Boolean): PhotoEditState {
        val oneFlip = flipH != flipV
        val step = if (cw != oneFlip) 90 else 270
        return copy(rotation = (rotation + step) % 360, crop = CropMath.rotate90(crop, cw))
    }
    fun mirror(horizontal: Boolean): PhotoEditState =
        if (horizontal) copy(flipH = !flipH, crop = CropMath.flipH(crop)) else copy(flipV = !flipV, crop = CropMath.flipV(crop))

    fun withLayer(l: Layer) = copy(layers = layers + l)
    fun replaceLayer(l: Layer) = copy(layers = layers.map { if (it.id == l.id) l else it })
    fun removeLayer(id: Long) = copy(layers = layers.filterNot { it.id == id })
    fun bringToFront(id: Long): PhotoEditState { val l = layers.firstOrNull { it.id == id } ?: return this; return copy(layers = layers.filterNot { it.id == id } + l) }

    val isUntouched get() = this == PhotoEditState()
}

/** Bounded undo/redo of whole (small, bitmap-free) states. */
class UndoStack<T>(initial: T, private val limit: Int = 60) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    var present: T = initial
        private set

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val undoCount get() = past.size

    /** Records [next] as a new step (no-op when equal to the present). */
    fun push(next: T): Boolean {
        if (next == present) return false
        past.addLast(present)
        while (past.size > limit) past.removeFirst()
        present = next
        future.clear()
        return true
    }

    fun undo(): T { if (past.isNotEmpty()) { future.addLast(present); present = past.removeLast() }; return present }
    fun redo(): T { if (future.isNotEmpty()) { past.addLast(present); present = future.removeLast() }; return present }
    fun reset(value: T) { past.clear(); future.clear(); present = value }
}

/** Auto-enhance levels from a luminance histogram: stretch the 0.5 %…99.5 % range, small saturation lift. */
object AutoLevels {
    fun matrix(hist: IntArray): FloatArray {
        val total = hist.sum().coerceAtLeast(1)
        fun pct(p: Float): Int { var acc = 0; for (i in hist.indices) { acc += hist[i]; if (acc >= total * p) return i }; return 255 }
        val lo = pct(0.005f); val hi = pct(0.995f)
        val range = (hi - lo).coerceAtLeast(32)
        val scale = (255f / range).coerceIn(1f, 2.2f)
        val offset = -lo * scale
        return ColorMath.concat(ColorMath.levels(scale, offset), ColorMath.saturation(1.12f))
    }
}
