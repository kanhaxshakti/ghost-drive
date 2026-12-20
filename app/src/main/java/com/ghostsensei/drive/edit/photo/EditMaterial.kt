package com.ghostsensei.drive.edit.photo

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * v2.7 editing material — pure (Android-free) logic: text effects, shape stickers, the emoji catalog, the straighten
 * dial, the rotate/flip animation maths, watermark placement and collage layouts. Unit-tested in EditMaterial*Test.
 */

enum class TextEffect(val en: String, val hi: String) {
    NONE("Plain", "सादा"), NEON("Neon", "नियॉन"), GRADIENT("Gradient", "ग्रेडिएंट"), MEME("Meme", "मीम"),
    OUTLINE("Outline", "आउटलाइन"), HARD_SHADOW("Hard shadow", "गहरी छाया"), LONG_SHADOW("Long shadow", "लंबी छाया"),
    BOX("Box", "बॉक्स"), PILL("Pill", "पिल"), GLOW("Glow", "ग्लो");
}

/** Vector stickers drawn in code. Stored in a TextLayer as "§shape:NAME". */
enum class ShapeKind(val label: String) {
    ARROW("→"), ARROW_CURVE("↪"), CIRCLE("◯"), RING("◎"), STAR("★"), HEART("♥"), SPEECH("💬"), THOUGHT("💭"),
    LABEL("🏷"), RECT("▭"), CHECK("✔"), CROSS("✖"), BURST("✸"), LINE("—");

    val text get() = PREFIX + name

    companion object {
        const val PREFIX = "§shape:"
        fun fromText(t: String): ShapeKind? = if (t.startsWith(PREFIX)) entries.firstOrNull { it.name == t.removePrefix(PREFIX) } else null
    }
}

object StickerCatalog {
    data class Pack(val en: String, val hinglish: String, val hi: String, val items: List<String>)

    val packs: List<Pack> = listOf(
        Pack("Smileys", "Smiley", "स्माइली", listOf("😀", "😂", "🤣", "😍", "😘", "😎", "🤩", "🥳", "😇", "😜", "🤔", "😴", "😭", "😡", "🥺", "🤯", "😱", "🤫", "🙄", "😏", "🤗", "😈", "🥶", "🥵")),
        Pack("Love", "Pyaar", "प्यार", listOf("❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "💔", "💕", "💖", "💘", "💝", "💋", "😻", "🌹", "💐", "💌")),
        Pack("Hands", "Haath", "हाथ", listOf("👍", "👎", "👏", "🙏", "💪", "✌️", "🤞", "👌", "🤟", "🤘", "👋", "🫶", "👊", "☝️", "👉", "👈")),
        Pack("Party", "Party", "पार्टी", listOf("🎉", "🎊", "🎂", "🎁", "🎈", "🥂", "🍾", "🪔", "🎆", "🎇", "🏆", "🥇", "👑", "💎", "✨", "🎶")),
        Pack("Nature", "Nature", "प्रकृति", listOf("🔥", "⭐", "🌟", "⚡", "❄️", "🌈", "☀️", "🌙", "☁️", "🌊", "🌸", "🌺", "🍀", "🌴", "🍁", "🌻")),
        Pack("Food", "Khana", "खाना", listOf("🍕", "🍔", "🍟", "🌮", "🍩", "🍦", "🍫", "☕", "🧋", "🍵", "🥭", "🍉", "🍓", "🍿", "🍜", "🍰")),
        Pack("Fun", "Masti", "मस्ती", listOf("👻", "💀", "🤖", "👽", "🎃", "🦄", "🐶", "🐱", "🐼", "🦁", "🐸", "🙈", "💯", "💥", "💢", "💤")),
        Pack("Sports & stuff", "Khel", "खेल", listOf("⚽", "🏏", "🏀", "🎮", "🎧", "🎵", "📸", "🎬", "🚀", "🚗", "🏍️", "✈️", "📱", "💻", "🕶️", "🧢")),
        Pack("India", "India", "भारत", listOf("🇮🇳", "🪔", "🛕", "🕉️", "🙏", "🥭", "🏏", "🐘", "🦚", "🌶️", "🍛", "🫖", "🪁", "🎆", "🌼", "📿")),
    )

    val shapes: List<ShapeKind> = ShapeKind.entries.toList()
    val allEmoji: List<String> get() = packs.flatMap { it.items }.distinct()
}

/** The ruler-style straighten dial: snapping, haptic ticks and the angle label. */
object StraightenDialMath {
    const val MIN = -45f
    const val MAX = 45f
    const val SNAP_ZONE = 1.0f
    const val TICK_EVERY = 15f

    /** Raw finger angle → stored angle: 0 inside the snap zone, else rounded to 0.5°, clamped to ±45. */
    fun snap(raw: Float): Float {
        val v = raw.coerceIn(MIN, MAX)
        if (abs(v) < SNAP_ZONE) return 0f
        return ((v * 2f).roundToInt() / 2f).coerceIn(MIN, MAX)
    }

    /** True when moving from [prev] to [next] lands on or passes 0° or a multiple of 15° (a haptic tick). */
    fun crossedTick(prev: Float, next: Float): Boolean {
        if (prev == next) return false
        if (next % TICK_EVERY == 0f) return true
        return floor(prev / TICK_EVERY) != floor(next / TICK_EVERY)
    }

    /** Drag of [dxPx] (finger moving right turns the ruler right, i.e. the angle goes down). */
    fun dragTo(raw: Float, dxPx: Float, pxPerDeg: Float): Float = (raw - dxPx / max(0.1f, pxPerDeg)).coerceIn(MIN, MAX)

    fun label(v: Float): String = if (v == 0f) "0°" else (if (v > 0) "+" else "−") + "%.1f°".format(abs(v))
}

/** The 250 ms rotate / flip animation of the crop preview. */
object TurnAnimMath {
    /** Fit scale of content cw×ch in a bw×bh box. */
    fun fit(cw: Float, ch: Float, bw: Float, bh: Float): Float = if (cw <= 0 || ch <= 0) 1f else min(bw / cw, bh / ch)

    /**
     * Extra scale to apply while turning a photo that currently shows at fit(cw, ch) by [deg] (0..±90): at 90° the
     * turned photo fills the box as the turned bitmap will once it is rendered.
     */
    fun turnScale(cw: Float, ch: Float, bw: Float, bh: Float, deg: Float): Float {
        val k0 = fit(cw, ch, bw, bh); val k1 = fit(ch, cw, bw, bh)
        val t = (abs(deg) / 90f).coerceIn(0f, 1f)
        return 1f + (k1 / k0 - 1f) * t
    }

    fun lerp(a: NRect, b: NRect, t: Float): NRect {
        val k = t.coerceIn(0f, 1f)
        return NRect(a.l + (b.l - a.l) * k, a.t + (b.t - a.t) * k, a.r + (b.r - a.r) * k, a.b + (b.b - a.b) * k)
    }
}

/** 9-grid watermark placement. */
object WatermarkMath {
    /** Box centre (0..1) for grid cell 0..8 (row-major, 0 = top-left) of a box bw×bh (fractions of the photo), with a margin. */
    fun centre(cell: Int, bw: Float, bh: Float, margin: Float = 0.03f): Pair<Float, Float> {
        val c = cell.coerceIn(0, 8)
        val col = c % 3; val row = c / 3
        val hw = (bw / 2).coerceAtMost(0.5f); val hh = (bh / 2).coerceAtMost(0.5f)
        val x = when (col) { 0 -> margin + hw; 1 -> 0.5f; else -> 1f - margin - hw }
        val y = when (row) { 0 -> margin + hh; 1 -> 0.5f; else -> 1f - margin - hh }
        return x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
    }

    const val DEFAULT_CELL = 8
}

/** Collage layouts: cells as fractions of the canvas (before spacing). */
object CollageMath {
    data class Cell(val l: Float, val t: Float, val r: Float, val b: Float) { val w get() = r - l; val h get() = b - t }

    private fun grid(cols: Int, rows: Int, n: Int): List<Cell> {
        val out = ArrayList<Cell>()
        for (i in 0 until n) { val c = i % cols; val r = i / cols; out += Cell(c / cols.toFloat(), r / rows.toFloat(), (c + 1) / cols.toFloat(), (r + 1) / rows.toFloat()) }
        return out
    }
    private fun rowsOf(vararg counts: Int): List<Cell> {
        val rows = counts.size; val out = ArrayList<Cell>()
        counts.forEachIndexed { r, n -> for (c in 0 until n) out += Cell(c / n.toFloat(), r / rows.toFloat(), (c + 1) / n.toFloat(), (r + 1) / rows.toFloat()) }
        return out
    }
    private fun colsOf(vararg counts: Int): List<Cell> = rowsOf(*counts).map { Cell(it.t, it.l, it.b, it.r) }

    /** Layouts for [n] photos (2..9); each is a list of exactly n cells. */
    fun layouts(n: Int): List<List<Cell>> = when (n.coerceIn(2, 9)) {
        2 -> listOf(grid(2, 1, 2), grid(1, 2, 2), listOf(Cell(0f, 0f, 0.62f, 1f), Cell(0.62f, 0f, 1f, 1f)), listOf(Cell(0f, 0f, 1f, 0.62f), Cell(0f, 0.62f, 1f, 1f)))
        3 -> listOf(grid(3, 1, 3), grid(1, 3, 3), rowsOf(1, 2), rowsOf(2, 1), colsOf(1, 2), colsOf(2, 1))
        4 -> listOf(grid(2, 2, 4), grid(4, 1, 4), grid(1, 4, 4), rowsOf(1, 3), colsOf(1, 3), rowsOf(3, 1))
        5 -> listOf(rowsOf(2, 3), rowsOf(3, 2), colsOf(2, 3), rowsOf(1, 4), rowsOf(1, 2, 2))
        6 -> listOf(grid(3, 2, 6), grid(2, 3, 6), rowsOf(1, 2, 3), rowsOf(3, 3), colsOf(3, 3))
        7 -> listOf(rowsOf(3, 4), rowsOf(1, 3, 3), rowsOf(2, 3, 2), colsOf(3, 4))
        8 -> listOf(grid(4, 2, 8), grid(2, 4, 8), rowsOf(3, 2, 3), rowsOf(1, 3, 4))
        else -> listOf(grid(3, 3, 9), rowsOf(2, 3, 4), rowsOf(4, 1, 4), colsOf(4, 1, 4))
    }

    /** Cell rect in px on a w×h canvas with [spacing] px between cells and around the edge. */
    fun cellPx(c: Cell, w: Int, h: Int, spacing: Float): FloatArray {
        val s2 = spacing / 2f
        val l = c.l * w + if (c.l <= 0f) spacing else s2
        val t = c.t * h + if (c.t <= 0f) spacing else s2
        val r = c.r * w - if (c.r >= 1f) spacing else s2
        val b = c.b * h - if (c.b >= 1f) spacing else s2
        return floatArrayOf(l, t, max(l + 1f, r), max(t + 1f, b))
    }

    /** Centre-crop source rect (x, y, w, h) of an sw×sh image to fill a cell of cw×ch. */
    fun cover(sw: Int, sh: Int, cw: Float, ch: Float): IntArray {
        if (sw <= 0 || sh <= 0 || cw <= 0 || ch <= 0) return intArrayOf(0, 0, max(1, sw), max(1, sh))
        val k = max(cw / sw, ch / sh)
        val w = (cw / k).roundToInt().coerceIn(1, sw); val h = (ch / k).roundToInt().coerceIn(1, sh)
        return intArrayOf((sw - w) / 2, (sh - h) / 2, w, h)
    }

    /** Output canvas size for an aspect ratio (w/h) with a long side of [long]. */
    fun canvas(ratio: Float, long: Int = 2048): Pair<Int, Int> =
        if (ratio >= 1f) long to max(2, (long / ratio).roundToInt()) else max(2, (long * ratio).roundToInt()) to long
}

/** Meme text: upper-cased, top and bottom positions. */
object MemeMath {
    fun text(s: String) = s.trim().uppercase()
    const val TOP_Y = 0.1f
    const val BOTTOM_Y = 0.9f
}
