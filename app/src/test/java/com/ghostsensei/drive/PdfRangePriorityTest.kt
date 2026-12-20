package com.ghostsensei.drive

import com.ghostsensei.drive.player.FileStreamGateway
import com.ghostsensei.drive.viewer.PdfRangeReader
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v2.9.45: low-priority page-GEOMETRY reads must never stall visible-page reads over the single
 * TDLib download window - they wait for page traffic to go quiet and yield when a page read arrives.
 */
class PdfRangePriorityTest {

    /** In-memory gateway; ranges become "available" only when the test releases them. */
    private class FakeGateway(val data: ByteArray) : FileStreamGateway {
        @Volatile var released = true
        val requested = AtomicBoolean(false)
        override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) { requested.set(true) }
        override fun availableFrom(fileId: Int, offset: Long): Long =
            if (released && offset < data.size) (data.size - offset) else 0L
        override fun read(fileId: Int, offset: Long, count: Int): ByteArray {
            val o = offset.toInt()
            val n = minOf(count, data.size - o)
            return data.copyOfRange(o, o + n)
        }
        override fun size(fileId: Int): Long = data.size.toLong()
        override fun isComplete(fileId: Int): Boolean = released
        override fun isDownloading(fileId: Int): Boolean = !released
        override fun awaitChange(fileId: Int, timeoutMs: Long) { Thread.sleep(10) }
    }

    @Test fun lowPriorityReadReturnsCorrectBytes() {
        val gw = FakeGateway(ByteArray(8192) { (it % 251).toByte() })
        val r = PdfRangeReader(gw, fileId = 1, size = gw.data.size.toLong())
        val got = r.readLowPriority(100, 500)
        assertArrayEquals(gw.data.copyOfRange(100, 600), got)
    }

    @Test fun lowPriorityReadYieldsWhenPageReadArrives() {
        val gw = FakeGateway(ByteArray(8192) { (it % 251).toByte() })
        gw.released = false   // nothing local yet: reads must wait for the "network"
        val r = PdfRangeReader(gw, fileId = 1, size = gw.data.size.toLong(), timeoutMs = 60_000)

        val lowError = java.util.concurrent.atomic.AtomicReference<Throwable>()
        val lowThread = Thread {
            try { r.readLowPriority(0, 100) } catch (t: Throwable) { lowError.set(t) }
        }
        lowThread.start()
        // Wait until the low-priority read is inside its wait loop (it triggered a download request).
        val deadline = System.currentTimeMillis() + 5_000
        while (!gw.requested.get() && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertTrue("low-priority read should be waiting on the range", gw.requested.get())

        // A visible-page read arrives: it parks on the gate the low read holds (highWaiting++ happens
        // BEFORE readGate.lock in PdfRangeReader.read), so the low read must abort with a yield error.
        val highResult = java.util.concurrent.atomic.AtomicReference<Int>()
        val highError = java.util.concurrent.atomic.AtomicReference<Throwable>()
        val highThread = Thread {
            try { highResult.set(r.read(0, 100, ByteArray(100))) } catch (t: Throwable) { highError.set(t) }
        }
        highThread.start()
        lowThread.join(10_000)
        assertFalse("low-priority read must end once a page read arrives", lowThread.isAlive)
        val err = lowError.get()
        assertTrue("expected a yield IOException, got $err", err is IOException && err.message!!.contains("yield"))

        // Bytes arrive: the parked page read completes.
        gw.released = true
        highThread.join(10_000)
        assertFalse("page read must complete once bytes arrive", highThread.isAlive)
        assertNull(highError.get())
        assertEquals(100, highResult.get())
    }
}
