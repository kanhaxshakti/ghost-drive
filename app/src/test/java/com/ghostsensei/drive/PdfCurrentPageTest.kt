package com.ghostsensei.drive

import com.ghostsensei.drive.viewer.PdfZoom
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfCurrentPageTest {
    private fun page(vararg items: Triple<Int, Int, Int>, vpStart: Int, vpEnd: Int, fallback: Int, count: Int): Int =
        PdfZoom.currentPage(
            IntArray(items.size) { items[it].first },
            IntArray(items.size) { items[it].second },
            IntArray(items.size) { items[it].third },
            vpStart, vpEnd, fallback, count,
        )

    @Test fun middleOfViewportPicksThePageBeingRead() {
        // Two 1000px pages in a 1000px viewport, scrolled halfway into page 2 (index 1).
        assertEquals(2, page(Triple(0, -500, 1000), Triple(1, 500, 1000), vpStart = 0, vpEnd = 1000, fallback = 0, count = 20))
    }

    @Test fun topSliverDoesNotStealTheCounter() {
        // A 1-pixel sliver of page 3 at the top while page 4 fills the rest: the reader is on page 4.
        assertEquals(4, page(Triple(2, -999, 1000), Triple(3, 1, 1000), vpStart = 0, vpEnd = 1000, fallback = 2, count = 20))
    }

    @Test fun gapInMiddleFallsBackToFirstVisible() {
        // Middle lands between items (spacing / height correction): keep the old behavior.
        assertEquals(6, page(Triple(5, 0, 100), vpStart = 0, vpEnd = 1000, fallback = 5, count = 20))
    }

    @Test fun neverAbovePageCountOrBelowOne() {
        assertEquals(20, page(Triple(24, 0, 1000), vpStart = 0, vpEnd = 1000, fallback = 24, count = 20))
        assertEquals(1, page(vpStart = 0, vpEnd = 1000, fallback = -1, count = 20))
    }
}
