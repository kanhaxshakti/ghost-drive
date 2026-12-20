package com.ghostsensei.drive

import com.ghostsensei.drive.player.FileStreamGateway
import com.ghostsensei.drive.viewer.PdfRangeReader
import java.io.IOException
import java.io.InterruptedIOException
import org.junit.Assert.*
import org.junit.Test

class PdfRangeReaderTest {
    private class Gateway(val content: ByteArray) : FileStreamGateway {
        var readyStart = 0L
        var readyEnd = 0L
        var requests = mutableListOf<Pair<Long, Long>>()
        var serve = true
        var now = 0L
        var reads = 0
        var active = false
        var forced = false
        override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {
            requests += offset to limit
            forced = force
            if (serve) { readyStart = offset; readyEnd = minOf(offset + limit, content.size.toLong()) }
        }
        override fun availableFrom(fileId: Int, offset: Long) = if (offset in readyStart until readyEnd) readyEnd - offset else 0L
        override fun read(fileId: Int, offset: Long, count: Int): ByteArray {
            check(availableFrom(fileId, offset) >= count)
            reads++
            return content.copyOfRange(offset.toInt(), offset.toInt() + minOf(count, 3))
        }
        override fun size(fileId: Int) = content.size.toLong()
        override fun isComplete(fileId: Int) = false
        override fun isDownloading(fileId: Int) = active
        override fun downloadOffset(fileId: Int) = readyStart
        override fun awaitChange(fileId: Int, timeoutMs: Long) { now += timeoutMs }
    }
    @Test fun tailIndexIsFetchedWithoutDownloadingPrefixAndShortReadsAreCompleted() {
        val g = Gateway(ByteArray(100) { it.toByte() })
        val r = PdfRangeReader(g, 1, 100, clock = { g.now })
        val out = ByteArray(10)
        assertEquals(10, r.read(90, 10, out))
        assertArrayEquals(g.content.copyOfRange(90, 100), out)
        assertEquals(90L to 10L, g.requests.single())
        assertEquals(4, g.reads)
    }
    @Test fun cachedRangeDoesNotRestartDownload() {
        val g = Gateway(ByteArray(100) { it.toByte() }).apply { readyEnd = 100 }
        assertEquals(4, PdfRangeReader(g, 1, 100).read(4, 4, ByteArray(4)))
        assertTrue(g.requests.isEmpty())
    }
    @Test fun eofClampsWithoutOutOfBoundsRead() {
        val g = Gateway(ByteArray(10))
        val r = PdfRangeReader(g, 1, 10)
        assertEquals(2, r.read(8, 8, ByteArray(8)))
        assertEquals(0, r.read(10, 1, ByteArray(1)))
    }
    @Test fun unavailableBytesTimeoutInsteadOfReturningSparseZeros() {
        val g = Gateway(ByteArray(20)).apply { serve = false }
        try {
            PdfRangeReader(g, 1, 20, timeoutMs = 500, clock = { g.now }).read(0, 10, ByteArray(10))
            fail("Expected timeout")
        } catch (_: IOException) { assertEquals(0, g.reads) }
    }
    @Test fun closedReaderDoesNotFetch() {
        val g = Gateway(ByteArray(10))
        val r = PdfRangeReader(g, 1, 10)
        r.close()
        try { r.read(0, 1, ByteArray(1)); fail("Expected closed read failure") }
        catch (_: InterruptedIOException) { assertTrue(g.requests.isEmpty()) }
    }
    @Test fun tailSeekMovesDownloadFromUnrelatedRegion() {
        val g = Gateway(ByteArray(1_000_000)).apply { active = true }
        PdfRangeReader(g, 1, 1_000_000, clock = { g.now }).read(900_000, 4, ByteArray(4))
        assertTrue(g.forced)
        assertEquals(900_000L, g.requests.single().first)
    }
    @Test(timeout = 2000) fun viewportCancellationReachesProxyThreadAndReaderRemainsReusable() {
        val entered = java.util.concurrent.CountDownLatch(1)
        val g = object : FileStreamGateway {
            @Volatile var ready = false
            override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {}
            override fun availableFrom(fileId: Int, offset: Long): Long = if (ready) 10L - offset else 0
            override fun read(fileId: Int, offset: Long, count: Int) = ByteArray(count) { 42 }
            override fun size(fileId: Int) = 10L
            override fun isComplete(fileId: Int) = false
            override fun isDownloading(fileId: Int) = false
            override fun awaitChange(fileId: Int, timeoutMs: Long) { entered.countDown(); Thread.sleep(10) }
        }
        val reader = PdfRangeReader(g, 1, 10)
        var interrupted = false
        val proxy = Thread { try { reader.read(0, 4, ByteArray(4)) } catch (_: InterruptedIOException) { interrupted = true } }
        proxy.start(); assertTrue(entered.await(1, java.util.concurrent.TimeUnit.SECONDS))
        reader.interruptPending(); proxy.join(500)
        assertFalse("callback must not wait for30s timeout", proxy.isAlive); assertTrue(interrupted)
        g.ready = true
        assertEquals(4, reader.read(0, 4, ByteArray(4)))
    }

}
