package com.ghostsensei.drive

import com.ghostsensei.drive.viewer.PdfDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.42: the error screen's newest-first block must surface the terminal lines without scrolling. */
class PdfDiagnosticsTest {

    private var t = 0L
    private fun diag(): PdfDiagnostics {
        t = 0L
        return PdfDiagnostics { t.also { t += 10 } }
    }

    @Test fun tailSummaryPutsTerminalFailureFirst() {
        val d = diag()
        d.record(PdfDiagnostics.Stage.RESOLVE)
        d.record(PdfDiagnostics.Stage.PROXY_OPEN)
        d.record(PdfDiagnostics.Stage.RENDERER_OPEN)
        d.record(PdfDiagnostics.Stage.RANGE_READ, offset = 0L, count = 2048L)
        d.failure(PdfDiagnostics.Stage.FAILED, java.io.IOException("synthetic"))
        val lines = d.tailSummary().lines()
        assertEquals("Latest events (newest first):", lines.first())
        assertTrue(lines[1].contains("FAILED error=io"))
        assertTrue(lines.last().contains("RESOLVE"))
    }

    @Test fun tailSummaryIsBoundedAndKeepsNewest() {
        val d = diag()
        repeat(20) { d.record(PdfDiagnostics.Stage.RANGE_READ, offset = it.toLong(), count = 1L) }
        val lines = d.tailSummary(maxLines = 8).lines()
        assertEquals(1 + 8, lines.size)
        assertTrue(lines[1].contains("offset=19"))
    }

    @Test fun tailSummaryAddsNoContentBeyondFixedLabels() {
        val d = diag()
        d.record(PdfDiagnostics.Stage.RESOLVE)
        d.telegramFailure("download", 400)
        val tail = d.tailSummary()
        assertTrue(tail.contains("TD_download code=400"))
        // Same no-leak rule as summary(): no exception text, paths or identity - only fixed labels and numbers.
        assertTrue(tail.lines().all { it.matches(Regex("[A-Za-z0-9_ =().:]+")) })
    }
}
