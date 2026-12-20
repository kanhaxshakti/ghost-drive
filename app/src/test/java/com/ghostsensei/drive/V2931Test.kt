package com.ghostsensei.drive

import com.ghostsensei.drive.ui.ViewerStack
import com.ghostsensei.drive.viewer.PdfPageCache
import com.ghostsensei.drive.viewer.PdfPrefetch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.31 (Kanha 2:10 PM): five pages before and after the one on screen, rendered ahead; the page cache stays in budget. */
class V2931Test {
    @Test fun windowIsCurrentThenNearestFirstAndFiveEachSide() {
        assertEquals(listOf(5, 6, 4, 7, 3, 8, 2, 9, 1, 10, 0), PdfPrefetch.window(5, 20, 5))
        assertEquals(11, PdfPrefetch.window(10, 50, 5).size)
        assertEquals(10, PdfPrefetch.RADIUS)   // v2.9.33: about 10 pages either side (Kanha)
    }

    @Test fun windowClampsAtTheEdgesOfTheDocument() {
        assertEquals(listOf(0, 1, 2), PdfPrefetch.window(0, 3, 5))
        assertEquals(listOf(19, 18, 17, 16, 15, 14), PdfPrefetch.window(19, 20, 5))
        assertEquals(listOf(2, 1, 0), PdfPrefetch.window(99, 3))
    }

    @Test fun emptyDocumentPrefetchesNothing() {
        assertTrue(PdfPrefetch.window(0, 0).isEmpty())
    }

    @Test fun zoomedPagesPrefetchOnlyTheNeighbours() {
        assertEquals(10, PdfPrefetch.radiusFor(1))
        assertEquals(1, PdfPrefetch.radiusFor(2))
        assertEquals(1, PdfPrefetch.radiusFor(3))
    }

    @Test fun cacheEvictsLeastRecentlyUsedWithinBudget() {
        val c = PdfPageCache<String, Int>(budgetBytes = 10L) { it.toLong() }
        c.put("a", 4); c.put("b", 4)
        assertTrue(c.get("a") != null)           // a is now the most recent
        c.put("c", 4)                             // over budget: b goes
        assertTrue(c.contains("a"))
        assertFalse(c.contains("b"))
        assertTrue(c.contains("c"))
        assertTrue(c.bytes() <= 10L)
    }

    @Test fun valueLargerThanBudgetIsNotKept() {
        val c = PdfPageCache<String, Int>(budgetBytes = 5L) { it.toLong() }
        c.put("x", 9)
        assertEquals(0, c.count())
        assertEquals(0L, c.bytes())
    }

    @Test fun replacingAKeyKeepsTheByteCountRight() {
        val c = PdfPageCache<String, Int>(budgetBytes = 100L) { it.toLong() }
        c.put("a", 4); c.put("a", 6)
        assertEquals(1, c.count())
        assertEquals(6L, c.bytes())
        c.clear()
        assertEquals(0, c.count())
        assertEquals(0L, c.bytes())
    }

    @Test fun backReturnsToTheViewerTheOneOpenedOver() {
        val s = ViewerStack<String>()
        // list -> photo -> video opened from the photo -> back -> back
        assertEquals("photo", s.push(null, "photo"))
        assertEquals("video", s.push("photo", "video"))
        assertEquals(1, s.depth())
        assertEquals("photo", s.pop())
        assertEquals(0, s.depth())
        assertEquals(null, s.pop())
    }

    @Test fun openingFromTheListForgetsOlderViewers() {
        val s = ViewerStack<String>()
        s.push(null, "a"); s.push("a", "b")
        assertEquals("c", s.push(null, "c"))   // the list was on screen: nothing is left to return to
        assertEquals(0, s.depth())
        assertEquals(null, s.pop())
    }
}
