package com.ghostsensei.drive.viewer

import com.ghostsensei.drive.core.PartMap
import com.ghostsensei.drive.player.FileStreamGateway

/** Virtual [FileStreamGateway] that maps byte-range reads across multi-part split PDFs without full-file assembly. */
internal class SplitPdfGateway(
    private val delegate: FileStreamGateway,
    private val partFileIds: List<Int>,
    partSizes: List<Long>,
) : FileStreamGateway {
    private val map = PartMap(partSizes)
    @Volatile private var activePart = 0
    init { require(partFileIds.size == partSizes.size && partFileIds.all { it > 0 }) }
    private fun locate(offset: Long): Pair<Int, Long> = map.locate(offset).also { activePart = it.first }

    override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {
        val (idx, inPart) = locate(offset)
        val fid = partFileIds.getOrNull(idx) ?: return
        val partRemaining = (map.sizes[idx] - inPart).coerceAtLeast(0L)
        val partLimit = if (limit > 0) minOf(limit, partRemaining) else partRemaining
        delegate.requestDownload(fid, inPart, force, partLimit)
    }

    override fun availableFrom(fileId: Int, offset: Long): Long {
        if (offset >= map.total) return 0L
        val (idx, inPart) = locate(offset)
        val fid = partFileIds.getOrNull(idx) ?: return 0L
        return minOf(delegate.availableFrom(fid, inPart), (map.sizes[idx] - inPart).coerceAtLeast(0L))
    }

    override fun read(fileId: Int, offset: Long, count: Int): ByteArray {
        val (idx, inPart) = locate(offset)
        val fid = partFileIds.getOrNull(idx) ?: return ByteArray(0)
        val maxInPart = minOf(count.toLong(), (map.sizes[idx] - inPart).coerceAtLeast(0L)).toInt()
        return delegate.read(fid, inPart, minOf(count, maxInPart))
    }

    override fun size(fileId: Int): Long = map.total
    override fun isComplete(fileId: Int): Boolean = partFileIds.all { delegate.isComplete(it) }
    override fun isDownloading(fileId: Int): Boolean = partFileIds.getOrNull(activePart)?.let { delegate.isDownloading(it) } ?: false
    override fun isFullDownload(fileId: Int): Boolean = partFileIds.getOrNull(activePart)?.let { delegate.isFullDownload(it) } ?: false
    override fun downloadOffset(fileId: Int): Long {
        val idx = activePart
        val fid = partFileIds.getOrNull(idx) ?: return -1L
        val off = delegate.downloadOffset(fid)
        return if (off >= 0L) map.starts[idx] + off else -1L
    }
    override fun downloadedSize(fileId: Int): Long = partFileIds.sumOf { delegate.downloadedSize(it) }
    override fun awaitChange(fileId: Int, timeoutMs: Long) {
        val activeFid = partFileIds.getOrNull(activePart) ?: return
        delegate.awaitChange(activeFid, timeoutMs)
    }
}
