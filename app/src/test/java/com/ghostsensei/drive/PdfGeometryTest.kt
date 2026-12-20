package com.ghostsensei.drive

import com.ghostsensei.drive.viewer.PdfBoxParser
import com.ghostsensei.drive.viewer.PdfPageGeometry
import com.ghostsensei.drive.viewer.PdfPageStates
import com.ghostsensei.drive.viewer.withLoadCleanup
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Page-geometry parser + anchor/state logic for the continuous PDF reader.
 * Fixtures in resources/pdf are synthetic (genpdf.py), classic-xref, non-encrypted.
 */
class PdfGeometryTest {

    private fun fixture(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/pdf/$name")) { "missing fixture $name" }.readBytes()

    private fun parse(name: String, pages: Int) = fixture(name).let { bytes ->
        PdfBoxParser.parse({ off, len ->
            val o = off.toInt()
            when {
                o >= bytes.size -> ByteArray(0)
                o + len <= bytes.size -> bytes.copyOfRange(o, o + len)
                else -> bytes.copyOfRange(o, bytes.size)
            }
        }, bytes.size.toLong(), pages)
    }

    @Test fun parsesSmallDocument() {
        val dims = parse("f10.pdf", 10)
        assertNotNull(dims)
        assertEquals(10, dims!!.size)
        dims.forEach { assertEquals(842f / 595f, it.ratio, 0.001f) }
    }

    @Test fun parsesMediumAndLargeDocuments() {
        assertEquals(100, parse("f100.pdf", 100)!!.size)
        assertEquals(500, parse("f500.pdf", 500)!!.size)
    }

    @Test fun parsesImageHeavyDocument() {
        val dims = parse("f100img.pdf", 100)
        assertNotNull(dims)
        assertEquals(100, dims!!.size)
    }

    @Test fun parsesMangaStripRatios() {
        val dims = parse("f20strip.pdf", 20)
        assertNotNull(dims)
        assertEquals(12000f / 800f, dims!![0].ratio, 0.001f)
    }

    @Test fun inheritedMediaBoxFromPagesNode() {
        val dims = parse("f10inherit.pdf", 10)
        assertNotNull("inherited /MediaBox must resolve", dims)
        assertEquals(10, dims!!.size)
        dims.forEach { assertEquals(842f / 595f, it.ratio, 0.001f) }
    }

    @Test fun wrongPageCountRejected() {
        assertNull(parse("f10.pdf", 11))
    }

    @Test fun nonPdfRejected() {
        val junk = "not a pdf at all, just text ".repeat(100).toByteArray()
        assertNull(PdfBoxParser.parse({ off, len ->
            val o = off.toInt()
            if (o >= junk.size) ByteArray(0) else junk.copyOfRange(o, minOf(o + len, junk.size))
        }, junk.size.toLong(), 5))
    }

    // ---- PdfPageGeometry anchor math ----

    @Test fun anchorCompensationOnlyAboveViewport() {
        val g = PdfPageGeometry(50)
        g.seedAll(List(50) { com.ghostsensei.drive.viewer.PdfPageDims(595f, 842f) })
        // Page 3 above the viewport corrects from A4-ish to a tall strip: delta is the gained height.
        val d = g.recordAndDelta(3, 12000f / 800f, 360f, aboveViewport = true)
        assertEquals((12000f / 800f - 842f / 595f) * 360f, d, 0.01f)
        // Same correction below the viewport: no compensation.
        assertEquals(0f, g.recordAndDelta(40, 12000f / 800f, 360f, aboveViewport = false), 0.01f)
    }

    @Test fun firstMeasurementHasNoDelta() {
        val g = PdfPageGeometry(10)
        assertEquals(0f, g.recordAndDelta(2, 1.5f, 360f, aboveViewport = true), 0.01f)
        assertEquals(1.5f, g.ratio(2)!!, 0.001f)
    }

    @Test fun nearestRatioFindsMeasuredNeighbour() {
        val g = PdfPageGeometry(10)
        g.recordAndDelta(5, 2.0f, 100f, aboveViewport = false)
        assertEquals(2.0f, g.nearestRatio(7)!!, 0.001f)
        assertEquals(2.0f, g.nearestRatio(0)!!, 0.001f)
        assertNull(PdfPageGeometry(10).nearestRatio(4))
    }

    // ---- PdfPageStates ----

    @Test fun pageStatesBoundedRetryNoInfiniteLoop() {
        val s = PdfPageStates()
        assertTrue(s.beginLoad(0))
        assertFalse("duplicate request blocked while loading", s.beginLoad(0))
        repeat(PdfPageStates.MAX_AUTO_FAILURES) {
            s.markFailed(0)
            assertTrue(s.phaseOf(0).phase == PdfPageStates.Phase.FAILED)
        }
        assertFalse("auto retry budget exhausted", s.autoRetryAllowed(0))
        assertEquals(PdfPageStates.MAX_AUTO_FAILURES, s.phaseOf(0).failures)
        s.manualRetry(0)
        assertTrue(s.autoRetryAllowed(0))
        s.beginLoad(0); s.markReady(0)
        assertFalse(s.beginLoad(0))
        assertEquals(PdfPageStates.Phase.READY, s.phaseOf(0).phase)
    }

    @Test fun cancelledScrollReleasesPageForRevisit() = runBlocking {
        val s = PdfPageStates()
        var rescheduled = false
        val started = CompletableDeferred<Unit>()
        val task = launch {
            assertTrue(s.beginLoad(3))
            s.withLoadCleanup(3, onAbandoned = { rescheduled = true }) {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        task.cancelAndJoin()
        assertTrue(rescheduled)
        assertEquals(PdfPageStates.Phase.QUEUED, s.phaseOf(3).phase)
        assertEquals(0, s.phaseOf(3).failures)
        assertTrue(s.shouldRender(3, false))
        assertTrue(s.beginLoad(3))
        s.withLoadCleanup(3) { s.markReady(3) }
        assertEquals(PdfPageStates.Phase.READY, s.phaseOf(3).phase)
    }

    @Test fun readyPageCanRenderAgainAfterBitmapEviction() {
        val s = PdfPageStates()
        s.beginLoad(2); s.markReady(2)
        assertFalse(s.shouldRender(2, true))
        assertTrue("READY without cached pixels must not spin forever", s.shouldRender(2, false))
        s.manualRetry(2)
        assertTrue(s.beginLoad(2))
        assertFalse(s.shouldRender(2, false))
    }

    @Test fun cancellationPreservesFailureBudgetAndReadyPixels() = runBlocking {
        val s = PdfPageStates()
        s.beginLoad(1); s.markFailed(1)
        s.beginLoad(1)
        assertTrue(s.cancelLoad(1))
        assertEquals(1, s.phaseOf(1).failures)
        s.beginLoad(1)
        s.withLoadCleanup(1, onAbandoned = { fail("ready page was abandoned") }) { s.markReady(1) }
        assertFalse(s.cancelLoad(1))
        assertEquals(PdfPageStates.Phase.READY, s.phaseOf(1).phase)
    }

    @Test fun backoffGrowsAndClamps() {
        assertTrue(PdfPageStates.backoffFor(1) < PdfPageStates.backoffFor(2))
        assertEquals(PdfPageStates.backoffFor(99), PdfPageStates.BACKOFF_MS.last())
    }

    @Test fun parsesXrefStreamDocument() {
        // PDF 1.5: no classic xref table; the xref is a FlateDecode stream object.
        val dims = parse("f10xrefstm.pdf", 10)
        assertNotNull("xref-stream documents must parse", dims)
        assertEquals(10, dims!!.size)
        dims.forEach { assertEquals(792f / 612f, it.ratio, 0.001f) }
    }

    @Test fun parsesObjectStreamDocument() {
        // Page tree + page dicts live inside a compressed object stream.
        val dims = parse("f10objstm.pdf", 10)
        assertNotNull("object-stream documents must parse", dims)
        assertEquals(10, dims!!.size)
        dims.forEach { assertEquals(792f / 612f, it.ratio, 0.001f) }
    }

    @Test fun cropBoxAndRotateProduceDisplayedDims() {
        // f10crop: even pages have /CropBox [36 36 576 756] (540x720), pages 0/3/6/9 add /Rotate 90.
        val dims = parse("f10crop.pdf", 10)
        assertNotNull(dims)
        val d = dims!!
        for (i in 0 until 10) {
            val crop = i % 2 == 0
            val rot = i % 3 == 0
            var w = if (crop) 540f else 612f
            var h = if (crop) 720f else 792f
            if (rot) { val tmp = w; w = h; h = tmp }
            assertEquals("page $i width", w, d[i].widthPts, 0.01f)
            assertEquals("page $i height", h, d[i].heightPts, 0.01f)
        }
    }

    // ---------- defensive behavior: malformed / hostile inputs fail safe (null), never crash ----------

    private fun parseBytes(bytes: ByteArray, pages: Int, active: () -> Boolean = { true }) =
        PdfBoxParser.parse({ off, len ->
            val o = off.toInt()
            when {
                o >= bytes.size -> ByteArray(0)
                o + len <= bytes.size -> bytes.copyOfRange(o, o + len)
                else -> bytes.copyOfRange(o, bytes.size)
            }
        }, bytes.size.toLong(), pages, active)

    @Test fun garbageInputFailsSafe() {
        assertNull(parseBytes("not a pdf at all".toByteArray(), 3))
        assertNull(parseBytes(ByteArray(0), 3))
        assertNull(parseBytes(ByteArray(4096) { 0x25 }, 3))   // '%' flood
    }

    @Test fun truncatedDocumentFailsSafe() {
        val full = fixture("f10.pdf")
        val s = String(full, Charsets.ISO_8859_1)
        val xrefAt = s.indexOf("xref\n")
        val trailerAt = s.indexOf("trailer")
        val startxrefAt = s.lastIndexOf("startxref")
        // Cuts: tiny header only / mid file / inside the xref table / before trailer / before startxref.
        for (cut in listOf(16, full.size / 2, xrefAt + 8, trailerAt + 4, startxrefAt - 2)) {
            assertNull("truncated at $cut must not parse", parseBytes(full.copyOf(cut), 10))
        }
    }

    @Test fun corruptOffsetsFailSafe() {
        val full = fixture("f10.pdf")
        // Point startxref beyond EOF.
        val s = String(full, Charsets.ISO_8859_1)
        val broken = s.replace(Regex("startxref\\s+\\d+"), "startxref 99999999").toByteArray(Charsets.ISO_8859_1)
        assertNull(parseBytes(broken, 10))
        // Zero the xref offset.
        val broken2 = s.replace(Regex("startxref\\s+\\d+"), "startxref 0").toByteArray(Charsets.ISO_8859_1)
        assertNull(parseBytes(broken2, 10))
    }

    @Test fun cyclicPageTreeFailsSafe() {
        // Minimal doc whose /Pages node lists itself as a kid: must not loop forever.
        val objs = StringBuilder()
        val offs = linkedMapOf(1 to 0, 2 to 0)
        val body1 = "<< /Type /Catalog /Pages 2 0 R >>"
        val body2 = "<< /Type /Pages /Count 1 /Kids [2 0 R] /MediaBox [0 0 100 100] >>"
        val out = StringBuilder("%PDF-1.4\n")
        offs[1] = out.length; out.append("1 0 obj\n").append(body1).append("\nendobj\n")
        offs[2] = out.length; out.append("2 0 obj\n").append(body2).append("\nendobj\n")
        val xref = out.length
        out.append("xref\n0 3\n0000000000 65535 f \n")
        out.append(String.format("%010d 00000 n \n", offs[1]))
        out.append(String.format("%010d 00000 n \n", offs[2]))
        out.append("trailer\n<< /Size 3 /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n")
        assertNull("cycle must be detected", parseBytes(out.toString().toByteArray(Charsets.ISO_8859_1), 1))
    }

    @Test fun cancellationAbortsParse() {
        val full = fixture("f500.pdf")
        assertNull("inactive parse must abort", parseBytes(full, 500) { false })
        var calls = 0
        val dims = parseBytes(full, 500) { calls++ < 1_000_000 }   // never cancels early
        assertNotNull(dims)
    }
}
