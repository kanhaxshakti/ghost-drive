package com.ghostsensei.drive.player

/**
 * Parses external .srt, .vtt, .ass, and .ssa subtitle files for the MX-style Video Player (A6).
 */
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

object SubtitleParser {
    private val SRT_TIME = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
    private val VTT_SHORT_TIME = Regex("(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{2}):(\\d{2})[,.](\\d{1,3})")
    private val ASS_TIME = Regex("(\\d+):(\\d{2}):(\\d{2})[.](\\d{1,2})")
    private val HTML_TAGS = Regex("<[^>]*>|\\{\\\\[^}]*\\}")

    fun parse(content: String, fileName: String = ""): List<SubtitleCue> {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".ass") || lower.endsWith(".ssa") || content.contains("[Events]") -> parseAss(content)
            else -> parseSrtOrVtt(content)
        }
    }

    private fun parseSrtOrVtt(raw: String): List<SubtitleCue> {
        val out = ArrayList<SubtitleCue>()
        val blocks = raw.replace("\r\n", "\n").replace("\r", "\n").split(Regex("\n\\s*\n"))
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            var timeLineIdx = -1
            var start = 0L
            var end = 0L
            for (i in lines.indices) {
                val m1 = SRT_TIME.find(lines[i])
                if (m1 != null) {
                    timeLineIdx = i
                    start = toMs(m1.groupValues[1], m1.groupValues[2], m1.groupValues[3], m1.groupValues[4])
                    end = toMs(m1.groupValues[5], m1.groupValues[6], m1.groupValues[7], m1.groupValues[8])
                    break
                }
                val m2 = VTT_SHORT_TIME.find(lines[i])
                if (m2 != null) {
                    timeLineIdx = i
                    start = toMs("0", m2.groupValues[1], m2.groupValues[2], m2.groupValues[3])
                    end = toMs("0", m2.groupValues[4], m2.groupValues[5], m2.groupValues[6])
                    break
                }
            }
            if (timeLineIdx >= 0 && timeLineIdx + 1 < lines.size) {
                val text = lines.subList(timeLineIdx + 1, lines.size)
                    .joinToString("\n")
                    .replace(HTML_TAGS, "")
                    .trim()
                if (text.isNotEmpty() && end > start) {
                    out += SubtitleCue(start, end, text)
                }
            }
        }
        return out.sortedBy { it.startMs }
    }

    private fun parseAss(raw: String): List<SubtitleCue> {
        val out = ArrayList<SubtitleCue>()
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) continue
            val parts = trimmed.removePrefix("Dialogue:").removePrefix("dialogue:").split(",", limit = 10)
            if (parts.size < 10) continue
            val start = parseAssTime(parts[1].trim()) ?: continue
            val end = parseAssTime(parts[2].trim()) ?: continue
            val text = parts[9]
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace(HTML_TAGS, "")
                .trim()
            if (text.isNotEmpty() && end > start) {
                out += SubtitleCue(start, end, text)
            }
        }
        return out.sortedBy { it.startMs }
    }

    private fun parseAssTime(s: String): Long? {
        val m = ASS_TIME.find(s) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLongOrNull() ?: 0L
        val sec = m.groupValues[3].toLongOrNull() ?: 0L
        val cs = m.groupValues[4].padEnd(2, '0').take(2).toLongOrNull() ?: 0L
        return ((h * 3600 + min * 60 + sec) * 1000L) + cs * 10L
    }

    private fun toMs(h: String, m: String, s: String, ms: String): Long {
        val hh = h.toLongOrNull() ?: 0L
        val mm = m.toLongOrNull() ?: 0L
        val ss = s.toLongOrNull() ?: 0L
        val millis = ms.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return ((hh * 3600 + mm * 60 + ss) * 1000L) + millis
    }

    fun activeCueText(cues: List<SubtitleCue>, positionMs: Long, delayMs: Long): String {
        if (cues.isEmpty()) return ""
        val effectivePos = positionMs - delayMs
        val active = cues.filter { effectivePos in it.startMs..it.endMs }
        return active.joinToString("\n") { it.text }
    }
}
