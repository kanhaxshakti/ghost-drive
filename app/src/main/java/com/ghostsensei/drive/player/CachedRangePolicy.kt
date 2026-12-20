package com.ghostsensei.drive.player

/** Cache decisions do not depend on file size or guessed MP4 index positions. */
object CachedRangePolicy {
    fun requestAtOpen(complete: Boolean, contiguousBytes: Long): Boolean = !complete && contiguousBytes <= 0

    /** A confirmed cached span is a usable window, not a reason to restart TDLib at its beginning. */
    fun cachedEnd(position: Long, contiguousBytes: Long, fileSize: Long): Long {
        val room = Long.MAX_VALUE - position.coerceAtLeast(0)
        val end = position.coerceAtLeast(0) + contiguousBytes.coerceIn(0, room)
        return if (fileSize > 0) minOf(end, fileSize) else end
    }
}
