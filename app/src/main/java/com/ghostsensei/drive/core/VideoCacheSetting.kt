package com.ghostsensei.drive.core

/** "Cache per video": 500 MB default, a custom MB value, or 0 = the full video. Pure rules. */
object VideoCacheSetting {
    const val DEFAULT_MB = 500
    const val FULL = 0
    const val MIN_MB = 50
    const val MAX_MB = 20_000
    /** Free space that must stay on the phone after caching a whole video. */
    const val RESERVE_BYTES = 1024L * 1024 * 1024
    /** Rolling window used when a full video does not fit on the phone. */
    const val FALLBACK_WINDOW_BYTES = 256L * 1024 * 1024
    /** Head and tail of a streamed file (container header and index) that are never evicted while the video is open. */
    const val PIN_EDGE_BYTES = 10L * 1024 * 1024

    fun clamp(mb: Int): Int = if (mb == FULL) FULL else mb.coerceIn(MIN_MB, MAX_MB)
    fun capBytes(mb: Int): Long = if (mb == FULL) Long.MAX_VALUE else mb.toLong() * 1024 * 1024
    fun label(mb: Int): String = if (mb == FULL) "Full video" else "$mb MB"

    /** True when the whole file can be downloaded and still leave [RESERVE_BYTES] free. */
    fun fits(fileSize: Long, freeBytes: Long): Boolean = fileSize <= 0L || fileSize + RESERVE_BYTES <= freeBytes
}
