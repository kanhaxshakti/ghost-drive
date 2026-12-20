package com.ghostsensei.drive.player

import com.ghostsensei.drive.core.Mp4Faststart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamPrefetchTest {

    private val tailNeeded = Mp4Faststart.MoovStatus.AT_TAIL_NEEDED

    @Test
    fun `mp4 with index at end prefetches the 5MB tail`() {
        val p = StreamPrefetch.plan("video/mp4", offline = false, status = tailNeeded, tailFileId = 42, tailFileSize = 100L * 1024 * 1024)
        assertEquals(StreamPrefetch.Prefetch.Tail(42, 95L * 1024 * 1024, Mp4Faststart.TAIL_READ_BYTES), p)
    }

    @Test
    fun `quicktime counts as mp4 family`() {
        assertTrue(StreamPrefetch.isMp4Family("video/quicktime"))
        val p = StreamPrefetch.plan("video/quicktime", offline = false, status = tailNeeded, tailFileId = 7, tailFileSize = 50L * 1024 * 1024)
        assertTrue(p is StreamPrefetch.Prefetch.Tail)
    }

    @Test
    fun `tail never starts before byte 0 on small files`() {
        val p = StreamPrefetch.plan("video/mp4", offline = false, status = tailNeeded, tailFileId = 3, tailFileSize = 2L * 1024 * 1024)
        assertEquals(StreamPrefetch.Prefetch.Tail(3, 0L, Mp4Faststart.TAIL_READ_BYTES), p)
    }

    @Test
    fun `index at start means no prefetch`() {
        val p = StreamPrefetch.plan("video/mp4", offline = false, status = Mp4Faststart.MoovStatus.AT_START, tailFileId = 42, tailFileSize = 100L * 1024 * 1024)
        assertEquals(StreamPrefetch.Prefetch.None, p)
    }

    @Test
    fun `unknown sniff means no prefetch`() {
        val p = StreamPrefetch.plan("video/mp4", offline = false, status = Mp4Faststart.MoovStatus.UNKNOWN, tailFileId = 42, tailFileSize = 100L * 1024 * 1024)
        assertEquals(StreamPrefetch.Prefetch.None, p)
    }

    @Test
    fun `non mp4 containers never prefetch`() {
        for (mime in listOf("video/x-matroska", "video/webm", "video/mp2t", "")) {
            val p = StreamPrefetch.plan(mime, offline = false, status = tailNeeded, tailFileId = 42, tailFileSize = 100L * 1024 * 1024)
            assertEquals("mime=$mime", StreamPrefetch.Prefetch.None, p)
        }
    }

    @Test
    fun `offline local files never prefetch`() {
        val p = StreamPrefetch.plan("video/mp4", offline = true, status = tailNeeded, tailFileId = 42, tailFileSize = 100L * 1024 * 1024)
        assertEquals(StreamPrefetch.Prefetch.None, p)
    }

    @Test
    fun `unknown file id or size never prefetch`() {
        assertEquals(StreamPrefetch.Prefetch.None,
            StreamPrefetch.plan("video/mp4", offline = false, status = tailNeeded, tailFileId = 0, tailFileSize = 100L * 1024 * 1024))
        assertEquals(StreamPrefetch.Prefetch.None,
            StreamPrefetch.plan("video/mp4", offline = false, status = tailNeeded, tailFileId = 42, tailFileSize = 0L))
    }
}
