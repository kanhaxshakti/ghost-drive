package com.ghostsensei.drive.player

/** A useful, moving request is not canceled merely to extend its future window. */
class ActiveTransferProgress(private val graceMs: Long = 2500L) {
    private var bytes = -1L
    private var progressedAt = 0L
    fun reset(downloaded: Long, now: Long) { bytes = downloaded; progressedAt = now }
    fun progressing(downloaded: Long, now: Long): Boolean {
        if (downloaded > bytes || bytes < 0) { bytes = downloaded; progressedAt = now }
        return now - progressedAt < graceMs
    }
}
