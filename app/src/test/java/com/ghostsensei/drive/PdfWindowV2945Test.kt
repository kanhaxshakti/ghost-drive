package com.ghostsensei.drive

import com.ghostsensei.drive.viewer.PdfPrefetch
import org.junit.Assert.*
import org.junit.Test

/** v2.9.45: the reader pre-fetches EXACTLY +5 ahead (Kanha's spec) and keeps -5 behind. */
class PdfWindowV2945Test {

    @Test fun aheadRadiusIsFive() {
        assertEquals(5, PdfPrefetch.AHEAD_RADIUS)
        assertEquals(5, PdfPrefetch.BEHIND_RADIUS)
    }

    @Test fun slidingWindowCoversFiveAheadFiveBehind() {
        val w = PdfPrefetch.slidingWindow(current = 10, count = 100)
        assertTrue(w.containsAll(listOf(11, 12, 13, 14, 15)))
        assertTrue(w.containsAll(listOf(9, 8, 7, 6, 5)))
        assertFalse("page +6 must not be pre-fetched", w.contains(16))
        assertFalse(w.contains(4))
    }

    @Test fun documentEdgesClamp() {
        val start = PdfPrefetch.slidingWindow(current = 0, count = 100)
        assertTrue(start.contains(5))
        assertFalse(start.contains(-1))
        val end = PdfPrefetch.slidingWindow(current = 99, count = 100)
        assertTrue(end.contains(94))
        assertFalse(end.contains(100))
    }

    @Test fun zoomNarrowsPrefetch() {
        assertEquals(5 to 5, PdfPrefetch.slidingRadiiFor(0))
        assertEquals(2 to 1, PdfPrefetch.slidingRadiiFor(3))
    }
}
