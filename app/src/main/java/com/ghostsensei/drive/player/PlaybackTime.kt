package com.ghostsensei.drive.player

/** Unknown duration is not a zero-length movie. Elapsed time remains independently useful. */
object PlaybackTime {
    fun knownDuration(durationMs: Long) = durationMs > 0L && durationMs < Long.MAX_VALUE
    fun total(durationMs: Long): String = if (knownDuration(durationMs)) clock(durationMs) else "--:--"
    fun elapsed(positionMs: Long): String = clock(positionMs.coerceAtLeast(0L))
    private fun clock(ms: Long): String {
        val seconds=ms/1000L
        val hours=seconds/3600L
        val minutes=seconds/60L%60L
        val rest=seconds%60L
        return if(hours>0L) "%d:%02d:%02d".format(java.util.Locale.ROOT,hours,minutes,rest)
        else "%02d:%02d".format(java.util.Locale.ROOT,minutes,rest)
    }
}
