package com.ghostsensei.drive.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.Color

/**
 * Small Markdown → styled text for chat bubbles: **bold**, __bold__, *italic*, _italic_, `code`,
 * "- " / "* " / "• " bullets, "1. " lists and "# " headings. No literal asterisks left behind.
 */
object Markdown {
    fun render(md: String): AnnotatedString = buildAnnotatedString {
        val lines = md.replace("\r", "").split("\n")
        lines.forEachIndexed { idx, raw ->
            var line = raw
            val trimmed = line.trimStart()
            val indent = line.length - trimmed.length
            when {
                Regex("^#{1,6}\\s+").containsMatchIn(trimmed) -> {
                    val t = trimmed.replace(Regex("^#{1,6}\\s+"), "")
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold)); inline(this, t); pop()
                    line = ""
                }
                Regex("^[-*•+]\\s+").containsMatchIn(trimmed) -> {
                    append(" ".repeat(indent)); append("•  ")
                    inline(this, trimmed.replace(Regex("^[-*•+]\\s+"), ""))
                    line = ""
                }
                Regex("^\\d{1,3}[.)]\\s+").containsMatchIn(trimmed) -> {
                    val num = Regex("^(\\d{1,3})[.)]\\s+").find(trimmed)!!.groupValues[1]
                    append(" ".repeat(indent)); append("$num. ")
                    inline(this, trimmed.replace(Regex("^\\d{1,3}[.)]\\s+"), ""))
                    line = ""
                }
                else -> inline(this, line)
            }
            if (idx < lines.lastIndex) append("\n")
        }
    }

    /** Plain text with the markers removed (notifications, copy). */
    fun strip(md: String): String = render(md).text

    private fun inline(b: AnnotatedString.Builder, s: String) {
        var i = 0
        while (i < s.length) {
            val rest = s.substring(i)
            val link = LINK.find(rest)?.takeIf { it.range.first == 0 }
            if (link != null) {
                // v2.5: [name](gd:m:<id>) / [name](gd:f:<id>) — a tappable file/folder inside the answer
                b.pushStringAnnotation(LINK_TAG, link.groupValues[2])
                b.pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = LINK_COLOR, textDecoration = TextDecoration.Underline))
                b.append(link.groupValues[1])
                b.pop(); b.pop()
                i += link.value.length
                continue
            }
            val m = BOLD.find(rest)?.takeIf { it.range.first == 0 }
                ?: ITALIC.find(rest)?.takeIf { it.range.first == 0 }
                ?: CODE.find(rest)?.takeIf { it.range.first == 0 }
            if (m != null) {
                val whole = m.value
                val inner = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: ""
                when {
                    whole.startsWith("**") || whole.startsWith("__") -> { b.pushStyle(SpanStyle(fontWeight = FontWeight.Bold)); inline(b, inner); b.pop() }
                    whole.startsWith("`") -> { b.pushStyle(SpanStyle(fontFamily = FontFamily.Monospace)); b.append(inner); b.pop() }
                    else -> { b.pushStyle(SpanStyle(fontStyle = FontStyle.Italic)); inline(b, inner); b.pop() }
                }
                i += whole.length
            } else {
                b.append(s[i]); i++
            }
        }
    }

    const val LINK_TAG = "gd"
    private val LINK = Regex("\\[([^\\]\\n]+)\\]\\((gd:[mf]:[^)\\s]+)\\)")
    private val LINK_COLOR = Color(0xFF8B7CFF)

    /** The "m:<id>" / "f:<id>" key of a tappable name at [offset], if any. */
    fun linkAt(text: AnnotatedString, offset: Int): String? =
        text.getStringAnnotations(LINK_TAG, offset, offset).firstOrNull()?.item?.removePrefix("gd:")

    /** All tappable keys in the order they appear. */
    fun linkKeys(md: String): List<String> = LINK.findAll(md).map { it.groupValues[2].removePrefix("gd:") }.toList()

    private val BOLD = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__")
    private val ITALIC = Regex("\\*(?!\\s)(.+?)(?<!\\s)\\*|(?<![\\p{L}\\d])_(?!\\s)(.+?)(?<!\\s)_(?![\\p{L}\\d])")
    private val CODE = Regex("`([^`]+)`")
}
