package com.ghostsensei.drive.ai.chat

import java.util.Locale

/** One file as the model sees it. */
data class FileFact(
    val name: String,
    val kind: String,
    val size: Long,
    val folder: String,
    val date: String,
    val durationSec: Long? = null,
    val resolution: String? = null,
    val mime: String? = null,
    val extra: String? = null,
)

/**
 * v2.7 drive grounding: a compact block of facts built before every model call — totals, counts by type, folders,
 * recent files, the attached / last-referenced file in full (with labels/OCR when it's a photo) and the result of the
 * data-engine query the message implies. The model answers from this block only. Pure, JVM-tested.
 */
object Grounding {
    fun bytes(n: Long): String {
        if (n < 1024) return "$n B"
        val u = listOf("KB", "MB", "GB", "TB")
        var v = n / 1024.0; var i = 0
        while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
        return String.format(Locale.US, if (v >= 100) "%.0f %s" else "%.1f %s", v, u[i])
    }

    fun dur(s: Long): String = if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%d:%02d", s / 60, s % 60)

    fun line(f: FileFact): String = buildString {
        append(f.name).append(" | ").append(f.kind.lowercase(Locale.ROOT)).append(" | ").append(bytes(f.size))
        f.durationSec?.takeIf { it > 0 }?.let { append(" | ").append(dur(it)) }
        f.resolution?.let { append(" | ").append(it) }
        append(" | folder: ").append(f.folder.ifBlank { "My Drive" }).append(" | ").append(f.date)
    }

    fun build(
        all: List<FileFact>,
        folders: List<String>,
        recent: List<FileFact>,
        focus: List<FileFact>,
        queryAnswer: String?,
        budget: Int,
    ): String {
        val sb = StringBuilder()
        sb.append("DRIVE FACTS (the user's own cloud drive; use only these, never invent files or numbers):\n")
        sb.append("Total: ${all.size} files, ${bytes(all.sumOf { it.size })}, ${folders.size} folders.\n")
        if (all.isNotEmpty()) {
            sb.append("By type: ").append(all.groupBy { it.kind.lowercase(Locale.ROOT) }.entries.sortedByDescending { it.value.size }
                .joinToString(", ") { (k, l) -> "$k ${l.size} (${bytes(l.sumOf { it.size })})" }).append(".\n")
        }
        if (focus.isNotEmpty()) {
            sb.append(if (focus.size == 1) "THE FILE THE USER MEANS (\"this photo/video/file\"):\n" else "THE FILES THE USER MEANS (attached/this):\n")
            focus.forEach { f ->
                sb.append("- ").append(line(f))
                f.mime?.let { sb.append(" | ").append(it) }
                sb.append("\n")
                f.extra?.takeIf { it.isNotBlank() }?.let { sb.append("  seen on the phone: ").append(it.replace('\n', ' ').take(600)).append("\n") }
            }
        }
        queryAnswer?.takeIf { it.isNotBlank() }?.let { sb.append("RESULT FOR THIS QUESTION (from the drive index, exact):\n").append(it.take(budget / 2)).append("\n") }
        if (folders.isNotEmpty() && sb.length < budget) sb.append("Folders: ").append(folders.take(40).joinToString(", ")).append(if (folders.size > 40) ", …" else "").append(".\n")
        if (recent.isNotEmpty() && sb.length < budget) {
            sb.append("Recent files:\n")
            for (f in recent) { if (sb.length > budget) break; sb.append("- ").append(line(f)).append("\n") }
        }
        return sb.toString().let { if (it.length > budget + 400) it.take(budget + 400) + "…\n" else it }
    }

    /** Names (≥ 4 chars, with or without extension) of [candidates] that the reply actually mentions — only those get file cards. */
    fun mentioned(reply: String, candidates: List<String>): List<String> {
        val r = reply.lowercase(Locale.ROOT)
        return candidates.filter { n ->
            val full = n.lowercase(Locale.ROOT)
            val base = full.substringBeforeLast('.')
            (full.length >= 4 && r.contains(full)) || (base.length >= 6 && r.contains(base))
        }.distinct()
    }
}
