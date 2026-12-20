package com.ghostsensei.drive.player

import com.ghostsensei.drive.core.Mp4Faststart

/**
 * v2.9.51 (Shakti, Nov 20): pure decision for the smart moov tail prefetch wired into
 * PlayerScreen.loadOriginal. Kept pure so the exact invocation decision is unit tested,
 * not only the unchanged stream math around it.
 */
object StreamPrefetch {

    sealed interface Prefetch {
        data object None : Prefetch
        data class Tail(val fileId: Int, val offset: Long, val limit: Long) : Prefetch
    }

    /** MP4-family containers carry a moov index; other formats (mkv/webm, ts) do not use this path. */
    fun isMp4Family(mime: String): Boolean =
        mime.contains("mp4", ignoreCase = true) || mime.contains("quicktime", ignoreCase = true)

    /**
     * Fetch the 5MB tail ONLY when the video is streamed (not an offline local file), is MP4-family
     * and the head sniff PROVED the index sits at the end. AT_START / UNKNOWN / non-MP4 / offline /
     * unknown ids or sizes: no extra request, ever - today's reactive extractor path covers them.
     */
    fun plan(mime: String, offline: Boolean, status: Mp4Faststart.MoovStatus, tailFileId: Int, tailFileSize: Long): Prefetch {
        if (offline || !isMp4Family(mime)) return Prefetch.None
        if (status != Mp4Faststart.MoovStatus.AT_TAIL_NEEDED) return Prefetch.None
        if (tailFileId <= 0 || tailFileSize <= 0L) return Prefetch.None
        return Prefetch.Tail(tailFileId, Mp4Faststart.tailRangeOffset(tailFileSize), Mp4Faststart.TAIL_READ_BYTES)
    }
}
