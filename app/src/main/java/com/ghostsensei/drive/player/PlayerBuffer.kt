package com.ghostsensei.drive.player

import java.util.Locale

/** Measured queued media time, never inferred from file size, downloaded bytes, or a configured target. */
object PlayerBuffer {
    data class Snapshot(val aheadMs: Long, val targetMs: Long) {
        fun label(): String = String.format(Locale.US, "Buffered ahead: %.1fs / %.1fs target", aheadMs / 1000.0, targetMs / 1000.0)
    }

    fun snapshot(positionMs: Long, bufferedPositionMs: Long, durationMs: Long, configuredTargetMs: Long): Snapshot {
        val position = positionMs.coerceAtLeast(0L)
        val remaining = if (durationMs > 0L) (durationMs - position).coerceAtLeast(0L) else Long.MAX_VALUE
        val ahead = (bufferedPositionMs.coerceAtLeast(position) - position).coerceAtMost(remaining)
        return Snapshot(ahead, configuredTargetMs.coerceAtLeast(0L).coerceAtMost(remaining))
    }

    /** "Ready till mm:ss" - the measured buffered position (never below the playhead). */
    fun untilLabel(positionMs: Long, bufferedPositionMs: Long): String {
        val t = maxOf(positionMs, bufferedPositionMs).coerceAtLeast(0L) / 1000L
        val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
        return if (h > 0) String.format(Locale.US, "Ready till %d:%02d:%02d", h, m, sec) else String.format(Locale.US, "Ready till %02d:%02d", m, sec)
    }
}
