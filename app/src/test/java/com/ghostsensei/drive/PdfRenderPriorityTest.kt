package com.ghostsensei.drive

import com.ghostsensei.drive.viewer.PdfPrefetch
import org.junit.Assert.*
import org.junit.Test

class PdfRenderPriorityTest {
    @Test fun jumpRendersBothVisiblePagesBeforeAnyEarlierNeighbour() {
        assertEquals(listOf(18, 19, 17, 20, 16, 21), PdfPrefetch.prioritized(listOf(18, 19), 40, 3).take(6))
    }
    @Test fun pagePlanDoesNotKeepPreviousViewportAheadOfNewOne() {
        assertEquals(35, PdfPrefetch.prioritized(listOf(35, 36), 40).first())
        assertEquals(listOf(10, 11), PdfPrefetch.prioritized(listOf(10, 11), 40).take(2))
    }
    @Test fun duplicateInvalidAndEmptyViewportAreSafe() {
        assertEquals(listOf(0), PdfPrefetch.prioritized(emptyList(), 1))
        assertTrue(PdfPrefetch.prioritized(listOf(1), 0).isEmpty())
        val p = PdfPrefetch.prioritized(listOf(-1, 2, 2, 100), 4)
        assertEquals(2, p.first()); assertEquals(p.size, p.distinct().size); assertTrue(p.all { it in 0..3 })
    }
}
