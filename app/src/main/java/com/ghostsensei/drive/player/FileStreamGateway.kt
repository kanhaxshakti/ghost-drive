package com.ghostsensei.drive.player

/** Verified byte-range access shared by media playback and remote document readers. */
interface FileStreamGateway {
    /** Fresh file id for (messageId, fileId) — TDLib ids can change after a re-login. */
    fun resolve(messageId: Long, fileId: Int): Int = fileId
    /**
     * Start (or move) the download of [fileId] so it begins at [offset] at top priority.
     * [limit]: bytes to fetch from [offset] (v2.7: a ~10 s window, see [StreamWindow]); 0 = to the end of the file.
     * A new request for the same file replaces the old one, so a seek stops fetching the old region.
     * [force]: TDLib kept downloading somewhere else — stop that first, then restart exactly at [offset].
     */
    fun requestDownload(fileId: Int, offset: Long, force: Boolean = false, limit: Long = 0L)
    /** How many bytes are already on the phone, contiguous, starting at [offset]. */
    fun availableFrom(fileId: Int, offset: Long): Long
    /** Reads [count] bytes at [offset]; only called for bytes [availableFrom] reported. */
    fun read(fileId: Int, offset: Long, count: Int): ByteArray
    /** Total file size in bytes, or <= 0 when not known yet. */
    fun size(fileId: Int): Long
    fun isComplete(fileId: Int): Boolean
    /** True while TDLib is actively downloading this file. */
    fun isDownloading(fileId: Int): Boolean
    /** Where TDLib's current download of [fileId] starts (its download_offset), or -1 when unknown. */
    fun downloadOffset(fileId: Int): Long = -1L
    /** Bytes of this file downloaded so far (any position); growth counts as progress. */
    fun downloadedSize(fileId: Int): Long = 0L
    /** Blocks until there is news about [fileId] (more bytes, a state change) or [timeoutMs] passes. */
    @Throws(InterruptedException::class)
    fun awaitChange(fileId: Int, timeoutMs: Long)
    /**
     * v2.9.5 "Download karke chalao": the whole file is being downloaded from the start (offset 0, no limit).
     * While true the data source never moves TDLib to a window at the playhead (that would cancel the full download).
     */
    fun isFullDownload(fileId: Int): Boolean = false
    /**
     * v2.9.46: the playhead jumped away from a player-owned whole-file download's frontier (a seek, or a
     * non-faststart tail probe): restart that full download at [offset] (TDLib keeps every part it already has).
     * No-op for downloads owned by offline save / other full-file readers.
     */
    fun moveFullDownload(fileId: Int, offset: Long) {}
}
