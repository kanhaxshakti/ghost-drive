package com.ghostsensei.drive

import androidx.media3.datasource.cache.CacheSpan
import com.ghostsensei.drive.player.SessionCachePins
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCachePinsTest {

    private val key = "tg://stream/11/222"
    private val size = 700L * 1024 * 1024 // 700 MB video

    private var now = 1_000_000L

    @After fun cleanup() = SessionCachePins.reset()

    private fun pin() {
        SessionCachePins.clockMs = { now }
    }

    private fun span(id: Long, key: String, pos: Long, len: Long, touch: Long): CacheSpan =
        CacheSpan(key, pos, len, touch, java.io.File("span$id"))

    @Test fun openVideoEveryDownloadedSpanIsPinnedNotOnlyHeadAndTail() {
        pin()
        SessionCachePins.register(key, size)
        assertTrue(SessionCachePins.isPinned(key, 0L, 16_384L))
        assertTrue(SessionCachePins.isPinned(key, size / 2, 1024L))           // watched middle: rewind never re-downloads
        assertTrue(SessionCachePins.isPinned(key, size - 1010L, 1010L))
    }

    @Test fun dataSourceCloseDoesNotUnpinOnlySessionReleaseDoes() {
        pin()
        SessionCachePins.register(key, size)
        // (data source closed here: no unregister call exists on that path)
        assertTrue(SessionCachePins.isPinned(key, size - 1010L, 1010L))
    }

    @Test fun releaseKeepsSpansPinnedForThirtySecondsThenLapses() {
        pin()
        SessionCachePins.register(key, size)
        SessionCachePins.releaseSession()
        // Back pressed by mistake: reopening within 30 s reuses everything.
        assertTrue(SessionCachePins.isPinned(key, 0L, 16_384L))
        now += SessionCachePins.GRACE_MS - 1
        assertTrue(SessionCachePins.isPinned(key, size / 2, 1024L))
        now += 2
        assertFalse(SessionCachePins.isPinned(key, 0L, 16_384L))
        assertFalse(SessionCachePins.isPinned(key, size / 2, 1024L))
    }

    @Test fun reopenInsideGraceCancelsTheLapse() {
        pin()
        SessionCachePins.register(key, size)
        SessionCachePins.releaseSession()
        now += 20_000L                                    // back for 20 s
        SessionCachePins.register(key, size)              // same video opened again
        now += 20_000L                                    // 40 s after the original release
        assertTrue(SessionCachePins.isPinned(key, size / 2, 1024L))
    }

    @Test fun repeatedOpensOfSameVideoDoNotLeakRegistrations() {
        pin()
        SessionCachePins.register(key, size)
        SessionCachePins.register(key, size)
        SessionCachePins.register(key, size)
        assertEquals(1, SessionCachePins.pinnedCount())
    }

    @Test fun probeOfAnotherKeyDoesNotAffectThePlayingVideo() {
        pin()
        SessionCachePins.register(key, size)
        SessionCachePins.register("tg://stream/11/222?probe=1", size)
        assertEquals(2, SessionCachePins.pinnedCount())
        assertTrue(SessionCachePins.isPinned(key, 0L, 16_384L))
    }

    @Test fun unknownKeyIsNeverPinned() {
        pin()
        assertFalse(SessionCachePins.isPinned("tg://stream/9/9", 0L, 100L))
    }

    @Test fun evictionSkipsPinnedSpansAndTakesLeastRecentlyUsed() {
        pin()
        SessionCachePins.register(key, size)
        val spans = listOf(
            span(1, key, 0L, 2L * 1024 * 1024, 1L),
            span(2, "tg://stream/33/444", 100L * 1024 * 1024, 1024L, 2L),   // LRU victim (other video, unpinned)
            span(3, key, size - 5L * 1024 * 1024, 5L * 1024 * 1024, 3L),
        )
        assertEquals(spans[1], SessionCachePins.evictVictim(spans))
    }

    @Test fun evictionReturnsNoVictimWhenAllSpansArePinned() {
        pin()
        SessionCachePins.register(key, size)
        val spans = listOf(
            span(1, key, 0L, 2L * 1024 * 1024, 1L),
            span(2, key, size - 5L * 1024 * 1024, 5L * 1024 * 1024, 2L),
        )
        assertEquals(null, SessionCachePins.evictVictim(spans))
    }

    @Test fun spansOfOtherVideosAreNotPinned() {
        pin()
        SessionCachePins.register(key, size)
        assertFalse(SessionCachePins.isPinned("tg://stream/33/444", 0L, 16_384L))
    }
}
