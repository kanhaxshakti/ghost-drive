package com.ghostsensei.drive.player.subs

import com.ghostsensei.drive.player.SubBgStyle
import kotlin.math.roundToInt

/** v2.9.10: where the subtitle line sits horizontally. */
enum class SubAlign { LEFT, CENTER, RIGHT }

/** v2.9.10: system fonts only (no bundled font files, APK stays small). Devanagari renders in every one of them. */
enum class SubFont { DEFAULT, SANS, SERIF, MONO, CONDENSED, MEDIUM, CASUAL, CURSIVE }

/**
 * v2.9.10 (Kanha 9:06 PM, "MX jaisa, sab live"): the complete look of the subtitle line. One renderer
 * (SubtitleLine) draws real cues AND the sample line from this, so whatever the panel shows is what plays.
 * Pure data + a tiny text codec so it can be unit-tested without Android.
 */
data class SubStyle(
    val align: SubAlign = SubAlign.CENTER,
    /** Distance of the line from the bottom of the video (or screen when fitToVideo is off), dp. */
    val bottomMarginDp: Float = 24f,
    /** Keep subtitles inside the picture (above the black bar) instead of the screen bottom. */
    val fitToVideo: Boolean = true,
    val font: SubFont = SubFont.DEFAULT,
    val sizeSp: Float = 20f,
    /** Extra scale on top of size, percent. */
    val scalePct: Int = 100,
    val color: Int = WHITE,
    val bold: Boolean = false,
    val bgOn: Boolean = false,
    val bgColor: Int = 0x99000000.toInt(),
    val borderOn: Boolean = true,
    val borderColor: Int = BLACK,
    /** Outline width in dp. */
    val borderWidth: Float = 2f,
    val shadowOn: Boolean = false,
    val shadowColor: Int = BLACK,
    /** Letter spacing in em (0 = normal). */
    val letterSpacing: Float = 0f,
    /** Line height multiplier. */
    val lineSpacing: Float = 1.15f,
    /** Text opacity 0.2..1. */
    val opacity: Float = 1f,
) {
    /** Final font size in sp (size × scale); PiP draws it smaller so it fits the small window. */
    fun effectiveSizeSp(pip: Boolean = false): Float {
        val s = sizeSp * scalePct / 100f
        return if (pip) (s * 0.55f).coerceAtLeast(9f) else s
    }

    /** The quick look chip that matches this style (null = a custom mix). */
    fun preset(): SubBgStyle? = when {
        bgOn && !borderOn && !shadowOn -> SubBgStyle.BOX
        borderOn && !bgOn && !shadowOn -> SubBgStyle.OUTLINE
        shadowOn && !bgOn && !borderOn -> SubBgStyle.SHADOW
        !bgOn && !borderOn && !shadowOn -> SubBgStyle.NONE
        else -> null
    }

    /** Applies a quick look chip (Outline / Shadow / Dark box / None) without touching size, colour, position. */
    fun withPreset(p: SubBgStyle): SubStyle = when (p) {
        SubBgStyle.OUTLINE -> copy(borderOn = true, shadowOn = false, bgOn = false)
        SubBgStyle.SHADOW -> copy(borderOn = false, shadowOn = true, bgOn = false)
        SubBgStyle.BOX -> copy(borderOn = false, shadowOn = false, bgOn = true)
        SubBgStyle.NONE -> copy(borderOn = false, shadowOn = false, bgOn = false)
    }

    /** Every value forced into its allowed range (old or hand-edited prefs never break the renderer). */
    fun clamped(): SubStyle = copy(
        bottomMarginDp = bottomMarginDp.coerceIn(0f, MARGIN_MAX),
        sizeSp = sizeSp.coerceIn(SIZE_MIN, SIZE_MAX),
        scalePct = scalePct.coerceIn(SCALE_MIN, SCALE_MAX),
        borderWidth = borderWidth.coerceIn(0.5f, 6f),
        letterSpacing = letterSpacing.coerceIn(-0.05f, 0.3f),
        lineSpacing = lineSpacing.coerceIn(0.9f, 2f),
        opacity = opacity.coerceIn(0.2f, 1f),
    )

    fun encode(): String = listOf(
        "v" to "1",
        "al" to align.name, "mb" to fmt(bottomMarginDp), "fit" to b(fitToVideo), "font" to font.name,
        "sz" to fmt(sizeSp), "sc" to scalePct.toString(), "col" to color.toString(), "bold" to b(bold),
        "bg" to b(bgOn), "bgc" to bgColor.toString(), "bd" to b(borderOn), "bdc" to borderColor.toString(),
        "bdw" to fmt(borderWidth), "sh" to b(shadowOn), "shc" to shadowColor.toString(),
        "ls" to fmt(letterSpacing), "lh" to fmt(lineSpacing), "op" to fmt(opacity),
    ).joinToString(";") { "${it.first}=${it.second}" }

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val SIZE_MIN = 12f
        const val SIZE_MAX = 42f
        const val SCALE_MIN = 50
        const val SCALE_MAX = 200
        const val MARGIN_MAX = 150f

        /** The colour row: MX-like swatches (white, yellow, cyan, green, pink, orange, light grey, black). */
        val SWATCHES: List<Int> = listOf(
            WHITE, 0xFFFFEB3B.toInt(), 0xFF00E5FF.toInt(), 0xFF76FF03.toInt(),
            0xFFFF80AB.toInt(), 0xFFFFA726.toInt(), 0xFFBDBDBD.toInt(), BLACK,
        )

        fun decode(s: String?): SubStyle? {
            if (s.isNullOrBlank()) return null
            val m = s.split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()
            if (m["v"] == null) return null
            val d = SubStyle()
            return SubStyle(
                align = m["al"]?.let { v -> SubAlign.entries.firstOrNull { it.name == v } } ?: d.align,
                bottomMarginDp = m["mb"]?.toFloatOrNull() ?: d.bottomMarginDp,
                fitToVideo = m["fit"]?.let { it == "1" } ?: d.fitToVideo,
                font = m["font"]?.let { v -> SubFont.entries.firstOrNull { it.name == v } } ?: d.font,
                sizeSp = m["sz"]?.toFloatOrNull() ?: d.sizeSp,
                scalePct = m["sc"]?.toIntOrNull() ?: d.scalePct,
                color = m["col"]?.toIntOrNull() ?: d.color,
                bold = m["bold"]?.let { it == "1" } ?: d.bold,
                bgOn = m["bg"]?.let { it == "1" } ?: d.bgOn,
                bgColor = m["bgc"]?.toIntOrNull() ?: d.bgColor,
                borderOn = m["bd"]?.let { it == "1" } ?: d.borderOn,
                borderColor = m["bdc"]?.toIntOrNull() ?: d.borderColor,
                borderWidth = m["bdw"]?.toFloatOrNull() ?: d.borderWidth,
                shadowOn = m["sh"]?.let { it == "1" } ?: d.shadowOn,
                shadowColor = m["shc"]?.toIntOrNull() ?: d.shadowColor,
                letterSpacing = m["ls"]?.toFloatOrNull() ?: d.letterSpacing,
                lineSpacing = m["lh"]?.toFloatOrNull() ?: d.lineSpacing,
                opacity = m["op"]?.toFloatOrNull() ?: d.opacity,
            ).clamped()
        }

        /** 2.9.9 settings (size, colour, Outline/Shadow/Box/None, bottom padding) carried into the new style once. */
        fun fromLegacy(sizeSp: Float, color: Int, bg: String?, bottomPadDp: Float): SubStyle {
            val preset = runCatching { SubBgStyle.valueOf(bg ?: "") }.getOrDefault(SubBgStyle.OUTLINE)
            return SubStyle(sizeSp = sizeSp, color = color, bottomMarginDp = bottomPadDp).withPreset(preset).clamped()
        }

        private fun b(v: Boolean) = if (v) "1" else "0"
        private fun fmt(f: Float): String = ((f * 1000).roundToInt() / 1000f).toString()
    }
}
