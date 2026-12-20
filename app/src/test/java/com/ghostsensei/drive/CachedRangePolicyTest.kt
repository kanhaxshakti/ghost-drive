package com.ghostsensei.drive

import com.ghostsensei.drive.player.CachedRangePolicy
import org.junit.Assert.*
import org.junit.Test

/** Two-file regression contract, not a playback benchmark or proof of either file's MP4 layout. */
class CachedRangePolicyTest {
    @Test fun bothLargeAndSmallFileStartFromRequestedHeaderNotForcedTail() {
        for (size in listOf(500L * 1024 * 1024, 2L * 1024 * 1024 * 1024)) {
            assertTrue(CachedRangePolicy.requestAtOpen(false, 0))
            assertEquals(2L * 1024 * 1024, CachedRangePolicy.cachedEnd(0, 2L * 1024 * 1024, size))
        }
    }
    @Test fun cachedRewindAndHeaderDoNotRestartNetworkDownload() {
        assertFalse(CachedRangePolicy.requestAtOpen(false, 1))
        assertFalse(CachedRangePolicy.requestAtOpen(false, 45L * 1024 * 1024))
        assertFalse(CachedRangePolicy.requestAtOpen(true, 0))
    }
    @Test fun uncachedTailAndMiddleAreRequestedWithoutSizeSpecificMagic() {
        assertTrue(CachedRangePolicy.requestAtOpen(false, 0))
        assertEquals(2_000_000_000L, CachedRangePolicy.cachedEnd(1_999_999_990L, 50, 2_000_000_000L))
    }
    @Test fun cachedWindowCannotOverflowOrPassKnownEof() {
        assertEquals(Long.MAX_VALUE, CachedRangePolicy.cachedEnd(Long.MAX_VALUE - 10, 100, 0))
        assertEquals(100L, CachedRangePolicy.cachedEnd(90, 100, 100))
    }
}
