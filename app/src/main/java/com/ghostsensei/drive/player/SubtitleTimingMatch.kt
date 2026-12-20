package com.ghostsensei.drive.player

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/** End-of-file timing evidence, deliberately separate from filename similarity and dialogue sync. */
object SubtitleTimingMatch {
    const val EARLY_ALLOWANCE_MS = 60_000L
    const val LATE_ALLOWANCE_MS = 60_000L
    const val MAX_FILE_BYTES = 8L * 1024 * 1024

    enum class Status { PARSED, EMPTY, TOO_LARGE, UNKNOWN_SIZE, FAILED }
    data class Evidence(val status: Status, val endMs: Long? = null)
    data class Key(val messageId: Long, val fileId: Int, val date: Long, val size: Long, val name: String)

    fun endOf(cues: List<SubtitleCue>): Long? = cues.asSequence()
        .filter { it.startMs >= 0L && it.endMs > it.startMs && it.text.isNotBlank() }
        .maxOfOrNull { it.endMs }

    fun matches(videoMs: Long, endMs: Long?, earlyMs: Long = EARLY_ALLOWANCE_MS, lateMs: Long = LATE_ALLOWANCE_MS): Boolean {
        require(earlyMs >= 0L && lateMs >= 0L)
        if (videoMs <= 0L || endMs == null || endMs <= 0L) return false
        // Subtraction cannot overflow: both operands are positive.
        val delta = endMs - videoMs
        return delta >= -earlyMs && delta <= lateMs
    }

    fun matches(videoMs: Long, evidence: Evidence?): Boolean =
        evidence?.status == Status.PARSED && matches(videoMs, evidence.endMs)

    /** Every timing match goes first. Name is only a deterministic secondary ordering. */
    fun <T> rank(items: List<T>, videoMs: Long, evidenceOf: (T) -> Evidence?, nameOf: (T) -> String): List<T> =
        items.sortedWith(compareByDescending<T> { matches(videoMs, evidenceOf(it)) }
            .thenBy { nameOf(it).lowercase(Locale.ROOT) })

    /** Caller does IO and handles cancellation. Never reads more than the declared safe bound. */
    fun inspect(file: File, name: String): Evidence {
        if (file.length() > MAX_FILE_BYTES) return Evidence(Status.TOO_LARGE)
        val bytes = file.inputStream().use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var count = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                if (count > MAX_FILE_BYTES) return Evidence(Status.TOO_LARGE)
                output.write(buffer, 0, n)
            }
            output.toByteArray()
        }
        val end = endOf(SubtitleParser.parse(SubtitleText.decode(bytes), name))
        return if (end == null) Evidence(Status.EMPTY) else Evidence(Status.PARSED, end)
    }

    fun label(videoMs: Long, evidence: Evidence?, checking: Boolean = false): String {
        if (evidence == null) return if (checking) "Timing not checked yet" else "Timing not checked"
        return when (evidence.status) {
            Status.UNKNOWN_SIZE -> "Timing not checked: file size unavailable"
            Status.TOO_LARGE -> "Timing not checked: file over 8 MB"
            Status.FAILED -> "Timing check failed. Reopen to retry"
            Status.EMPTY -> "No valid subtitle timestamps"
            Status.PARSED -> {
                val end = evidence.endMs ?: return "No valid subtitle timestamps"
                val ending = "Last cue ${clock(end)}"
                if (videoMs <= 0L) "$ending · waiting for video duration"
                else {
                    val delta = end - videoMs
                    val sign = if (delta < 0L) "-" else "+"
                    "$ending · ${sign}${clock(kotlin.math.abs(delta))} from video end"
                }
            }
        }
    }

    private fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0L) / 1000L
        val base = "%d:%02d:%02d".format(Locale.ROOT, s / 3600L, s / 60L % 60L, s % 60L)
        val fraction = ms.coerceAtLeast(0L) % 1000L
        return if (fraction == 0L) base else base + ".%03d".format(Locale.ROOT, fraction)
    }
}
