package com.ghostsensei.drive.viewer

import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** One failed descriptor read can leave native PDF object state incomplete. Reopen, never cache it. */
class PdfReadIntegrity {
    private val failures = AtomicLong(0)
    fun failedRead() { failures.incrementAndGet() }
    fun isHealthy(): Boolean = failures.get() == 0L
    fun requireHealthy() { if (!isHealthy()) throw IOException("PDF source read failed; retry live pages") }
}
