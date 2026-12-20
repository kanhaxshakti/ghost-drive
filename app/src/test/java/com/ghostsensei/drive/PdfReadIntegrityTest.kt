package com.ghostsensei.drive

import com.ghostsensei.drive.viewer.PdfReadIntegrity
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PdfReadIntegrityTest {
    @Test fun healthySourceCanOpenAndRender() {
        val guard = PdfReadIntegrity()
        assertTrue(guard.isHealthy())
        guard.requireHealthy()
    }
    @Test fun failedCallbackStaysInvalidEvenAfterBytesBecomeAvailable() {
        val guard = PdfReadIntegrity()
        guard.failedRead()
        assertFalse(guard.isHealthy())
        try { guard.requireHealthy(); fail("failed source must reopen") }
        catch (_: IOException) { }
        assertFalse(guard.isHealthy())
        assertTrue("new live attempt gets new integrity state", PdfReadIntegrity().isHealthy())
    }
    @Test fun concurrentProxyFailuresCannotEraseInvalidation() {
        val guard = PdfReadIntegrity()
        val threads = (1..8).map { Thread { repeat(1000) { guard.failedRead() } } }
        threads.forEach { it.start() }; threads.forEach { it.join() }
        assertFalse(guard.isHealthy())
    }
}
