package com.ghostsensei.drive

import com.ghostsensei.drive.player.FileStreamGateway
import com.ghostsensei.drive.viewer.SplitPdfGateway
import com.ghostsensei.drive.core.Mp4Faststart
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ReturnedSourceRegressionTest {
    private class Gateway : FileStreamGateway {
        var file = 0
        var offset = 0L
        var limit = 0L
        var want = 0
        var waitingFile = 0
        override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) { file = fileId; this.offset = offset; this.limit = limit }
        override fun availableFrom(fileId: Int, offset: Long) = Long.MAX_VALUE
        override fun read(fileId: Int, offset: Long, count: Int): ByteArray { want = count; file = fileId; this.offset = offset; return ByteArray(count) }
        override fun size(fileId: Int) = 3_000_000_000L
        override fun isComplete(fileId: Int) = false
        override fun isDownloading(fileId: Int) = true
        override fun isFullDownload(fileId: Int) = fileId == 22
        override fun downloadOffset(fileId: Int) = 3L
        override fun awaitChange(fileId: Int, timeoutMs: Long) { waitingFile = fileId }
    }
    @Test fun splitPdfClipsBeforeIntConversionAboveTwoGb() {
        val g = Gateway()
        val split = SplitPdfGateway(g, listOf(11, 22), listOf(3_000_000_000L, 8L))
        assertEquals(16, split.read(1, 0, 16).size)
        assertEquals(16, g.want)
        assertEquals(11, g.file)
    }
    @Test fun splitPdfReadsNeverCrossPartBoundaryOrWaitForWrongPart() {
        val g = Gateway()
        val split = SplitPdfGateway(g, listOf(11, 22), listOf(10L, 8L))
        assertEquals(2L, split.availableFrom(1, 8L))
        assertEquals(2, split.read(1, 8L, 10).size)
        split.requestDownload(1, 12L, true, 50L)
        assertEquals(22, g.file); assertEquals(2L, g.offset); assertEquals(6L, g.limit)
        assertEquals(13L, split.downloadOffset(1)); assertTrue(split.isFullDownload(1))
        split.awaitChange(1, 100); assertEquals(22, g.waitingFile)
    }
    @Test fun splitPdfRejectsUnresolvedParts() {
        try { SplitPdfGateway(Gateway(), listOf(0), listOf(10L)); fail("unresolved part") }
        catch (_: IllegalArgumentException) {}
    }
    @Test fun legacyFaststartCompatibilityStillRelocatesSamples() {
        val src = File(javaClass.classLoader!!.getResource("moov_at_end.mp4")!!.toURI())
        val out = File.createTempFile("gd-returned-faststart", ".mp4")
        try {
            assertTrue(Mp4Faststart.process(src, out))
            assertEquals(src.length(), out.length()); assertTrue(Mp4Faststart.isFaststart(out))
            assertFalse(Mp4Faststart.process(out, File(out.path + ".again")))
        } finally { out.delete() }
    }
}
