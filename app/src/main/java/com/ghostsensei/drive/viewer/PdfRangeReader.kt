package com.ghostsensei.drive.viewer

import com.ghostsensei.drive.player.FileStreamGateway
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Blocking random access for a remote 60MB+ PDF via incremental byte-range streaming.
 * No byte is returned before its range is confirmed local, and Page 1 renders immediately without waiting
 * for the entire PDF file to download.
 */
class PdfRangeReader(
    private val gateway: FileStreamGateway,
    private val fileId: Int,
    val size: Long,
    private val timeoutMs: Long = 30_000,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val diagnostics: PdfDiagnostics? = null,
) : AutoCloseable {
    companion object {
        /** 2 MB range chunk window for fast incremental PDF page and xref table streaming. */
        const val RANGE_WINDOW_BYTES: Long = 2L * 1024 * 1024
        /** Head bytes pre-fetched on open so PDF header + linear page 1 object stream are ready immediately. */
        const val HEADER_PREFETCH_BYTES: Long = 1L * 1024 * 1024
    }

    private val closed = AtomicBoolean(false)
    private val generation = java.util.concurrent.atomic.AtomicLong(0L)
    fun interruptPending() { generation.incrementAndGet() }

    // v2.9.45: page-geometry metadata reads (xref/page tree) share this file's single TDLib download
    // window with the visible pages. Structural reads are LOW priority: they never start while a page
    // read is active or waiting, and abort mid-wait when one arrives, so parsing a big document's index
    // can never stall the page on screen.
    private val prioLock = Object()
    private val readGate = java.util.concurrent.locks.ReentrantLock()
    private var highWaiting = 0
    private var highActive = 0

    init { require(size > 0) { "PDF size must be known" } }

    /**
     * Kicks off an initial non-blocking head range pre-fetch (first 1 MB) when none is cached yet,
     * so `PdfRenderer` header sniffing starts immediately without downloading the full 60MB+ file.
     */
    fun prefetchHeadIfNeeded() {
        if (closed.get() || gateway.isComplete(fileId)) return
        if (gateway.availableFrom(fileId, 0L) <= 0L && !gateway.isDownloading(fileId)) {
            val len = minOf(HEADER_PREFETCH_BYTES, size)
            diagnostics?.record(PdfDiagnostics.Stage.RANGE_REQUEST, 0L, len)
            gateway.requestDownload(fileId, 0L, force = false, limit = len)
        }
    }

    /** Mirrors ProxyFileDescriptorCallback: return the full requested range, except at EOF. High priority. */
    fun read(offset: Long, requested: Int, destination: ByteArray): Int {
        synchronized(prioLock) { highWaiting++ }
        readGate.lock()
        try {
            synchronized(prioLock) { highWaiting--; highActive++ }
            return readInternal(offset, requested, destination, yieldToPages = false)
        } finally {
            synchronized(prioLock) { highActive-- }
            readGate.unlock()
        }
    }

    /**
     * Low-priority structural read for page-geometry parsing: waits for page traffic to go quiet and
     * yields mid-download when a page read arrives. Throws IOException when starved (~10 s) so the
     * parser can retry later instead of competing with the visible page.
     */
    fun readLowPriority(offset: Long, requested: Int): ByteArray {
        val dst = ByteArray(minOf(requested.toLong(), maxOf(0L, size - offset)).toInt())
        if (dst.isEmpty()) return dst
        var starved = 0
        while (true) {
            checkOpen()
            val busy = synchronized(prioLock) { highWaiting > 0 || highActive > 0 }
            if (!busy && readGate.tryLock()) {
                try {
                    val n = readInternal(offset, dst.size, dst, yieldToPages = true)
                    return if (n == dst.size) dst else dst.copyOf(n)
                } finally {
                    readGate.unlock()
                }
            }
            try { Thread.sleep(40) }
            catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException("PDF geometry read interrupted") }
            if (++starved > 250) throw IOException("PDF geometry read starved by page traffic")
        }
    }

    /** Mirrors ProxyFileDescriptorCallback: return the full requested range, except at EOF. */
    private fun readInternal(offset: Long, requested: Int, destination: ByteArray, yieldToPages: Boolean): Int {
        require(offset >= 0 && requested >= 0 && requested <= destination.size)
        checkOpen()
        if (requested == 0 || offset >= size) return 0
        val wanted = minOf(requested.toLong(), size - offset).toInt()
        diagnostics?.record(PdfDiagnostics.Stage.RANGE_READ, offset, wanted.toLong())
        val epoch = generation.get()
        var copied = 0
        var lastProgress = clock()
        var lastRequest = Long.MIN_VALUE
        while (copied < wanted) {
            checkOpen()
            if (generation.get() != epoch) throw InterruptedIOException("PDF viewport changed")
            val at = offset + copied
            val available = gateway.availableFrom(fileId, at)
            diagnostics?.record(PdfDiagnostics.Stage.RANGE_AVAILABLE, at, (wanted - copied).toLong(), available)
            if (available > 0) {
                val count = minOf(available, (wanted - copied).toLong()).toInt()
                val bytes = gateway.read(fileId, at, count)
                if (bytes.isNotEmpty()) {
                    val n = minOf(bytes.size, count)
                    bytes.copyInto(destination, copied, 0, n)
                    copied += n
                    lastProgress = clock()
                    continue
                }
            }
            val now = clock()
            if (yieldToPages && synchronized(prioLock) { highWaiting > 0 }) {
                throw IOException("PDF geometry read yielded to page traffic")
            }
            if (now - lastProgress >= timeoutMs) {
                diagnostics?.record(PdfDiagnostics.Stage.RANGE_TIMEOUT, at, (wanted - copied).toLong(), available)
                throw IOException("PDF range download timed out")
            }
            if (lastRequest == Long.MIN_VALUE || now - lastRequest >= 1_000) {
                // A PDF may seek to its xref index at the end before rendering page one. Fetch that byte-range chunk
                // directly without downloading the entire 60MB+ prefix.
                val previous = gateway.downloadOffset(fileId)
                val move = !gateway.isFullDownload(fileId) && gateway.isDownloading(fileId) && (previous < 0 || previous > at || at - previous > 512L * 1024)
                val reqLimit = minOf(RANGE_WINDOW_BYTES, size - at)
                diagnostics?.record(PdfDiagnostics.Stage.RANGE_REQUEST, at, reqLimit)
                gateway.requestDownload(fileId, at, force = move, limit = reqLimit)
                lastRequest = now
            }
            try { gateway.awaitChange(fileId, 100) }
            catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("PDF range read interrupted")
            }
        }
        return copied
    }

    private fun checkOpen() {
        if (closed.get() || Thread.currentThread().isInterrupted) throw InterruptedIOException("PDF range reader closed")
    }

    override fun close() { closed.set(true) }
}
