package com.ghostsensei.drive

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.ghostsensei.drive.player.FileStreamGateway
import com.ghostsensei.drive.player.StreamMath
import com.ghostsensei.drive.player.StreamWindow
import com.ghostsensei.drive.player.TdDataSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.random.Random

/**
 * Fake TDLib: one file of [content]; requestDownload(offset) runs a background "network" that fills bytes from
 * that offset to the end (DownloadFile with limit 0). [stubborn] = a TDLib that ignores a new offset while it is
 * already downloading (only a cancel + restart moves it) — the suspected cause of v2.1's "Loading 7%".
 */
private class FakeTdFile(
    val content: ByteArray,
    private val bytesPerTick: Int = 64 * 1024,
    private val tickMs: Long = 2,
    private val stubborn: Boolean = false,
) : FileStreamGateway {
    val have = BooleanArray(content.size)
    val requests = ArrayList<Long>()
    val limits = ArrayList<Long>()
    var readCalls = 0
    var forced = 0
    /** v2.9.46: this file is a player-owned whole-file download (isFullDownload), and where it was moved to. */
    @Volatile var full = false
    val fullMoves = ArrayList<Long>()
    @Volatile var offset = -1L
    /** v2.7: end (exclusive) of the requested window; TDLib stops there (limit 0 = to the end). */
    @Volatile var end = Int.MAX_VALUE.toLong()
    @Volatile var network = true
    private val lock = Object()
    private var thread: Thread? = null

    override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {
        synchronized(lock) {
            requests += offset
            limits += limit
            if (force) forced++
            val busy = this.offset >= 0 && !have.all { it }
            if (!stubborn || force || !busy) {
                this.offset = offset
                end = if (limit > 0) offset + limit else Int.MAX_VALUE.toLong()
            }
        }
        if (thread == null) {
            thread = Thread {
                while (!Thread.currentThread().isInterrupted) {
                    try { Thread.sleep(tickMs) } catch (e: InterruptedException) { return@Thread }
                    if (!network) continue
                    synchronized(lock) {
                        var p = this.offset.toInt()
                        if (p < 0) return@synchronized
                        while (p < content.size && have[p]) p++
                        val stop = minOf(content.size.toLong(), this.end).toInt()
                        val end = minOf(stop, p + bytesPerTick)
                        for (i in p until end) have[i] = true
                        lock.notifyAll()
                    }
                }
            }.apply { isDaemon = true; start() }
        }
    }

    override fun availableFrom(fileId: Int, offset: Long): Long = synchronized(lock) {
        var n = 0L
        var i = offset.toInt()
        while (i < content.size && have[i]) { i++; n++ }
        n
    }

    override fun read(fileId: Int, offset: Long, count: Int): ByteArray = synchronized(lock) {
        readCalls++
        for (i in offset until offset + count) check(have[i.toInt()]) { "read of a byte not downloaded yet at $i" }
        content.copyOfRange(offset.toInt(), (offset + count).toInt())
    }

    override fun size(fileId: Int): Long = content.size.toLong()
    override fun isComplete(fileId: Int): Boolean = synchronized(lock) { have.all { it } }
    override fun isDownloading(fileId: Int): Boolean = synchronized(lock) {
        if (!network || offset < 0 || have.all { it }) return@synchronized false
        var p = offset.toInt()
        while (p < content.size && have[p]) p++
        p < minOf(content.size.toLong(), end)
    }
    override fun downloadOffset(fileId: Int): Long = offset
    override fun downloadedSize(fileId: Int): Long = synchronized(lock) { have.count { it }.toLong() }
    override fun awaitChange(fileId: Int, timeoutMs: Long) { synchronized(lock) { lock.wait(timeoutMs) } }
    override fun isFullDownload(fileId: Int): Boolean = full
    override fun moveFullDownload(fileId: Int, offset: Long) {
        synchronized(lock) { fullMoves += offset }
        requestDownload(fileId, offset, true, 0L)
    }
    fun downloadedBefore(pos: Int): Int = synchronized(lock) { (0 until pos).count { have[it] } }
    fun stop() { thread?.interrupt() }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TdDataSourceTest {
    private val uri = TdDataSource.buildUri(55L, 7)
    private val data = Random(42).nextBytes(3 * 1024 * 1024 + 123)

    private fun readAll(ds: TdDataSource, max: Int = Int.MAX_VALUE): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        while (out.size() < max) {
            val n = ds.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun at(pos: Long, len: Long = C.LENGTH_UNSET.toLong()) = DataSpec.Builder().setUri(uri).setPosition(pos).setLength(len).build()

    @Test(timeout = 5_000) fun cachedHeaderOrRewindRangeDoesNotRestartDownload() {
        val fake = FakeTdFile(data)
        // Partial file, not complete: simulate bytes retained from an earlier play.
        for (i in 0 until 300_000) fake.have[i] = true
        val ds = TdDataSource(fake)
        ds.open(at(120_000, 1024))
        assertTrue("cached reopen must not start or move network work", fake.requests.isEmpty())
        assertArrayEquals(data.copyOfRange(120_000, 121_024), readAll(ds))
        assertTrue("completed bounded cache read must not prefetch", fake.requests.isEmpty())
        ds.close(); fake.stop()
    }

    @Test(timeout = 5_000) fun progressingWindowExtendsNormallyBeforeCacheExhaustion() {
        val fake = FakeTdFile(data, tickMs = 60_000, stubborn = true)
        val win = StreamWindow.windowBytes(data.size.toLong(), 400L)
        for (i in 0 until 1_200_000) fake.have[i] = true
        fake.requestDownload(7, 0L, false, win)
        val ds = TdDataSource(fake, transferClock = { 1000L })
        try {
            ds.open(DataSpec(TdDataSource.buildUri(55L, 7, durationSec = 400)))
            assertEquals("open must not perform an ignored extra index read", 0, fake.readCalls)
            assertEquals("cached open must not request again", 1, fake.requests.size)
            assertArrayEquals(data.copyOfRange(0, 300_000), readAll(ds, 300_000))
            assertTrue("normal extension must be issued during grace, not deferred", fake.requests.size > 1)
            assertTrue("extension follows the consumed playhead", fake.requests.last() in 1L..300_000L)
            assertEquals("progressing transfer must not be canceled", 0, fake.forced)
        } finally { ds.close(); fake.stop() }
    }

    @Test(timeout = 5_000) fun extendsActiveWindowBeforeCachedBytesRunOutEvenIfPlainUpdatesAreIgnored() {
        val fake = FakeTdFile(data, tickMs = 60_000, stubborn = true)
        val win = StreamWindow.windowBytes(data.size.toLong(), 400L)
        for (i in 0 until 1_200_000) fake.have[i] = true
        fake.requestDownload(7, 0L, false, win)
        var now = 0L
        val ds = TdDataSource(fake, transferClock = { now })
        try {
            ds.open(DataSpec(TdDataSource.buildUri(55L, 7, durationSec = 400)))
            now = 3000L // frozen transfer has exhausted its progress grace
            assertArrayEquals(data.copyOfRange(0, 300_000), readAll(ds, 300_000))
            assertTrue("extend must move the real active range before cache exhaustion", fake.forced > 0)
            assertTrue("accepted range must grow beyond the original end", fake.end > win)
        } finally { ds.close(); fake.stop() }
    }

    @Test(timeout = 30_000) fun playsWhileDownloadingFromTheStart() {
        val fake = FakeTdFile(data)
        val ds = TdDataSource(fake)
        assertEquals(data.size.toLong(), ds.open(DataSpec(uri)))
        assertEquals(listOf(0L), fake.requests)
        assertTrue("must start before the file is complete", !fake.isComplete(7))
        assertArrayEquals(data, readAll(ds))
        ds.close(); fake.stop()
    }

    /** Camera MP4: header at 0, moov at the very END, then back to the middle — no prefix download needed. */
    @Test(timeout = 30_000) fun randomAccessStartThenTailThenMiddle() {
        val fake = FakeTdFile(data, bytesPerTick = 16 * 1024, tickMs = 3)
        val ds = TdDataSource(fake, stallRetryMs = 200)
        ds.open(at(0, 4096)); assertArrayEquals(data.copyOfRange(0, 4096), readAll(ds)); ds.close()
        val tail = data.size - 200_000L
        ds.open(at(tail)); val t = readAll(ds); ds.close()
        assertArrayEquals(data.copyOfRange(tail.toInt(), data.size), t)
        val mid = 1_500_000L
        ds.open(at(mid, 300_000)); val m = readAll(ds); ds.close()
        assertArrayEquals(data.copyOfRange(mid.toInt(), mid.toInt() + 300_000), m)
        // The bytes between the header and the middle were never needed, and mostly never fetched.
        assertTrue("prefix was downloaded: ${fake.downloadedBefore(mid.toInt())}", fake.downloadedBefore(mid.toInt()) < 600_000)
        fake.stop()
    }

    /** A TDLib that ignores a new offset while busy: the source must force it over to the playhead. */
    @Test(timeout = 30_000) fun stubbornDownloadIsForcedToThePlayhead() {
        val fake = FakeTdFile(data, bytesPerTick = 4 * 1024, tickMs = 5, stubborn = true)
        val ds = TdDataSource(fake, stallRetryMs = 100)
        ds.open(at(0, 1024)); readAll(ds); ds.close()      // TDLib now crawls from 0
        val tail = data.size - 50_000L
        ds.open(at(tail))                                    // plain request ignored by the stubborn fake
        val got = readAll(ds)
        ds.close()
        assertArrayEquals(data.copyOfRange(tail.toInt(), data.size), got)
        assertTrue("must have forced a move", fake.forced >= 1)
        assertTrue("didn't download the whole prefix first", fake.downloadedBefore(tail.toInt()) < tail / 2)
        fake.stop()
    }

    @Test(timeout = 30_000) fun seekMovesTheDownloadToTheNewOffset() {
        val fake = FakeTdFile(data)
        val ds = TdDataSource(fake)
        ds.open(DataSpec(uri)); readAll(ds, 100_000); ds.close()
        val seekTo = 2_000_000L
        assertEquals(data.size - seekTo, ds.open(at(seekTo)))
        assertEquals(seekTo, fake.requests.last())
        assertArrayEquals(data.copyOfRange(seekTo.toInt(), seekTo.toInt() + 300_000), readAll(ds, 300_000))
        ds.close(); fake.stop()
    }

    @Test(timeout = 30_000) fun boundedRangeReadsExactlyThatManyBytes() {
        val fake = FakeTdFile(data)
        val ds = TdDataSource(fake)
        assertEquals(5000L, ds.open(at(1000, 5000)))
        assertArrayEquals(data.copyOfRange(1000, 6000), readAll(ds))
        ds.close(); fake.stop()
    }

    @Test(timeout = 30_000) fun endOfFileAndAlreadyDownloadedFile() {
        val fake = FakeTdFile(data)
        for (i in data.indices) fake.have[i] = true
        val ds = TdDataSource(fake)
        ds.open(at(data.size - 10L))
        assertTrue("complete file: no download request", fake.requests.isEmpty())
        assertEquals(10, readAll(ds).size)
        assertEquals(C.RESULT_END_OF_INPUT, ds.read(ByteArray(10), 0, 10))
        ds.close()
    }

    @Test(timeout = 30_000) fun droppedDownloadIsRequestedAgainAtThePlayhead() {
        val fake = FakeTdFile(data, bytesPerTick = 16 * 1024, tickMs = 5)
        val ds = TdDataSource(fake, stallRetryMs = 50, giveUpMs = 5_000)
        ds.open(DataSpec(uri))
        readAll(ds, 200_000)
        fake.network = false
        fake.offset = -1 // TDLib dropped the download
        val t = Thread { Thread.sleep(300); fake.network = true }.apply { start() }
        val more = readAll(ds, 1_000_000)
        t.join()
        assertTrue(fake.requests.size >= 2)
        assertTrue(fake.requests.last() >= 200_000)
        assertEquals(1_000_000, more.size)
        ds.close(); fake.stop()
    }

    @Test(timeout = 30_000) fun noNetworkAtAllGivesAnErrorInsteadOfHangingForever() {
        val fake = FakeTdFile(data)
        fake.network = false
        val ds = TdDataSource(fake, stallRetryMs = 50, giveUpMs = 400)
        ds.open(DataSpec(uri))
        try { ds.read(ByteArray(10), 0, 10); fail("expected IOException") } catch (e: IOException) { /* ok */ }
        ds.close(); fake.stop()
    }

    @Test fun uriCarriesMessageAndFile() {
        val u = TdDataSource.buildUri(123L, 45)
        assertEquals(listOf("123", "45"), u.pathSegments)
    }

    @Test fun mathHelpers() {
        assertEquals(900L, StreamMath.openLength(100, C.LENGTH_UNSET.toLong(), 1000))
        assertEquals(50L, StreamMath.openLength(100, 50, 1000))
        assertEquals(C.LENGTH_UNSET.toLong(), StreamMath.openLength(0, C.LENGTH_UNSET.toLong(), 0))
        assertEquals(1 shl 20, StreamMath.chunkToRead(10_000_000, C.LENGTH_UNSET.toLong(), 1 shl 20))
        assertEquals(10, StreamMath.chunkToRead(10_000_000, 10, 1 shl 20))
    }

    // ---- v2.7: bounded download window (~10 s ahead of the read position, not the whole file) ----

    @Test fun windowSizeFollowsBitrateAndIsClamped() {
        val mb = 1024L * 1024
        // 600 MB / 600 s = 1 MB/s -> 120 s = 120 MB (v2.9.48: 45 s -> 120 s window)
        assertEquals(120 * mb, StreamWindow.windowBytes(600 * mb, 600))
        // low bitrate: 50 MB / 1000 s -> 6 MB for 120 s -> above the 2 MB minimum
        assertEquals(50 * mb / 1000 * 120, StreamWindow.windowBytes(50 * mb, 1000))
        // 8 GB / 600 s -> ~1.6 GB for 120 s -> max 512 MB
        assertEquals(StreamWindow.MAX_WINDOW, StreamWindow.windowBytes(8192 * mb, 600))
        // duration unknown -> 1 MB/s assumed -> 120 s = 120 MB (v2.9.48)
        assertEquals(120 * mb, StreamWindow.windowBytes(600 * mb, 0))
        assertEquals(120 * mb, StreamWindow.windowBytes(0, 0))
        // window end never goes past the file
        assertEquals(1000L, StreamWindow.windowEnd(900, 10 * mb, 1000))
        assertEquals(100 + 10 * mb, StreamWindow.windowEnd(100, 10 * mb, 0))
    }

    @Test fun needsExtendDecision() {
        val w = 10_000L
        val size = 1_000_000L
        assertTrue(StreamWindow.needsExtend(0, -1, -1, w, size))              // no window yet
        assertFalse(StreamWindow.needsExtend(1_000, 0, 10_000, w, size))      // well inside
        assertFalse(StreamWindow.needsExtend(5_000, 0, 10_000, w, size))      // exactly half left
        assertTrue(StreamWindow.needsExtend(5_001, 0, 10_000, w, size))       // less than half left
        assertTrue(StreamWindow.needsExtend(9_999, 0, 10_000, w, size))       // near the end
        assertTrue(StreamWindow.needsExtend(500_000, 0, 10_000, w, size))     // seek forward, outside
        assertTrue(StreamWindow.needsExtend(100, 50_000, 60_000, w, size))    // seek back, outside
        assertFalse(StreamWindow.needsExtend(999_000, 990_000, size, w, size)) // window already reaches the end
    }

    @Test fun loadControlKeepsOnlyAShortBufferAhead() {
        assertEquals(15_000, TdDataSource.MIN_BUFFER_MS)   // v2.9.33: 40-45 s ahead (Kanha)
        assertEquals(120_000, TdDataSource.MAX_BUFFER_MS)  // v2.9.48: 2-minute target (was 45 s)
        assertEquals(0, TdDataSource.START_BUFFER_MS); assertEquals(1_000, TdDataSource.REBUFFER_MS) // v2.9.32: start was 3 s
        assertTrue(StreamWindow.WINDOW_SECONDS * 1000 >= TdDataSource.MAX_BUFFER_MS)
        assertTrue(TdDataSource.BACK_BUFFER_MS in 40_000..45_000)   // v2.9.33: 40-45 s behind too
        TdDataSource.createLoadControl() // builds without throwing
    }

    @Test(timeout = 30_000) fun downloadIsAskedForOneWindowFromThePlayhead() {
        // v2.9.34: every request is one window (StreamWindow.windowBytes), never to the end of the file; the reader still
        // gets the whole file because the window moves on as the reader nears its end.
        val fake = FakeTdFile(data, bytesPerTick = 32 * 1024, tickMs = 3)
        val ds = TdDataSource(fake)
        ds.open(DataSpec(TdDataSource.buildUri(55L, 7, durationSec = 400)))
        assertEquals(data.size, readAll(ds).size)
        ds.close(); fake.stop()
        val win = StreamWindow.windowBytes(data.size.toLong(), 400L)
        // The bitrate window is raised to the cache fallback floor (VideoCacheSetting.FALLBACK_WINDOW_BYTES) when the
        // app context exists, so assert the rule rather than one arithmetic result: one fixed window per request,
        // never a whole-file (limit 0) request, and never smaller than the 120 s bitrate window.
        assertTrue("one window size for every request: ${fake.limits}", fake.limits.distinct().size == 1)
        assertTrue("never a whole-file request: ${fake.limits}", fake.limits.all { it > 0L })
        assertTrue("at least the bitrate window $win: ${fake.limits}", fake.limits.first() >= win)
        assertEquals(0L, fake.requests.first())
    }

    @Test(timeout = 30_000) fun seekRequestsAWindowAtTheNewOffset() {
        val fake = FakeTdFile(data)
        val ds = TdDataSource(fake)
        val u = TdDataSource.buildUri(55L, 7, durationSec = 20)
        ds.open(DataSpec(u)); readAll(ds, 10_000); ds.close()
        val seekTo = 2_500_000L
        ds.open(DataSpec.Builder().setUri(u).setPosition(seekTo).build()); readAll(ds, 10_000); ds.close()
        fake.stop()
        assertEquals(seekTo, fake.requests.last())
        // v2.9.34: one window from the new playhead, not to the end of the file. The window is raised to the cache
        // fallback floor when the app context exists, so compare the two requests with each other.
        val win = StreamWindow.windowBytes(data.size.toLong(), 20L)
        assertTrue("one window from the new playhead: ${fake.limits}", fake.limits.last() > 0L && fake.limits.last() == fake.limits.first())
        assertTrue("at least the bitrate window $win: ${fake.limits}", fake.limits.last() >= win)
    }

    @Test fun uriWithDurationKeepsMessageAndFile() {
        val u = TdDataSource.buildUri(123L, 45, durationSec = 90)
        assertEquals(listOf("123", "45"), u.pathSegments)
        assertEquals("90", u.getQueryParameter("d"))
    }

    /** v2.9.33 (Kanha: seek ke baad wait): TDLib crawling from the start is moved to the tapped point at once, not after the stall retry. */
    @Test(timeout = 20_000) fun seekWhileCrawlingIsForcedAtOnce() {
        val fake = FakeTdFile(data, bytesPerTick = 4 * 1024, tickMs = 5, stubborn = true)
        val ds = TdDataSource(fake, stallRetryMs = 60_000)     // a 60 s retry would time the test out
        ds.open(at(0, 1024)); readAll(ds); ds.close()          // TDLib now crawls from 0
        val tail = data.size - 50_000L
        ds.open(at(tail))
        assertTrue("forced at open", fake.forced >= 1)
        val got = readAll(ds)
        ds.close(); fake.stop()
        assertArrayEquals(data.copyOfRange(tail.toInt(), data.size), got)
    }
    /** Resume can be less than 2 MiB from the preceding header/index request. It must not crawl there. */
    @Test(timeout = 20_000) fun resumeUncachedPositionNearPreviousRangeMovesDownloadImmediately() {
        val fake = FakeTdFile(data, bytesPerTick = 1024, tickMs = 10, stubborn = true)
        val ds = TdDataSource(fake, stallRetryMs = 60_000)
        try {
            ds.open(at(0, 1024)); readAll(ds); ds.close()
            val resumeByte = 1_500_000L // inside the old 2 MiB busy-nearby tolerance, not cached
            ds.open(at(resumeByte, 4096))
            assertTrue("resume must move active header download now, not wait for it to crawl", fake.forced >= 1)
            assertEquals(resumeByte, fake.offset)
            assertArrayEquals(data.copyOfRange(resumeByte.toInt(), resumeByte.toInt() + 4096), readAll(ds))
        } finally { ds.close(); fake.stop() }
    }

    private val bigData = Random(7).nextBytes(20 * 1024 * 1024 + 999)

    /**
     * v2.9.46 (Shakti: video khulte hi poori file download ho; skip pe download bhi saath chale): during a
     * player-owned whole-file download, a seek whose playhead is more than FULL_FOLLOW_GAP_BYTES from the
     * download's frontier MOVES the full download to the playhead instead of starving until the frontier crawls
     * there. TDLib keeps every part it already has.
     */
    @Test(timeout = 30_000) fun fullDownloadFollowsABigSeekJump() {
        val fake = FakeTdFile(bigData, bytesPerTick = 256 * 1024, tickMs = 2)
        fake.full = true
        fake.requestDownload(7, 0L, false, 0L)              // the auto whole-file download, running from 0
        val ds = TdDataSource(fake, stallRetryMs = 200)
        try {
            ds.open(at(0, 64 * 1024))
            assertArrayEquals(bigData.copyOfRange(0, 64 * 1024), readAll(ds)); ds.close()
            val jump = 18L * 1024 * 1024                     // > 16 MB ahead of the frontier: a real jump
            ds.open(at(jump, 300_000))
            val got = readAll(ds)
            assertTrue("full download must be moved to the jumped playhead", fake.fullMoves.isNotEmpty())
            assertEquals(jump, fake.fullMoves.first())
            assertArrayEquals(bigData.copyOfRange(jump.toInt(), jump.toInt() + 300_000), got)
        } finally { ds.close(); fake.stop() }
    }

    /** A playhead within the follow gap must NOT touch the whole-file download: it keeps crawling forward. */
    @Test(timeout = 30_000) fun fullDownloadIsNotMovedWhenThePlayheadStaysNearTheFrontier() {
        val fake = FakeTdFile(bigData, bytesPerTick = 256 * 1024, tickMs = 2)
        fake.full = true
        fake.requestDownload(7, 0L, false, 0L)
        val ds = TdDataSource(fake, stallRetryMs = 200)
        try {
            ds.open(at(0, 300_000))
            val got = readAll(ds)
            assertTrue("no jump, no move", fake.fullMoves.isEmpty())
            assertArrayEquals(bigData.copyOfRange(0, 300_000), got)
        } finally { ds.close(); fake.stop() }
    }

    /** A jump smaller than the follow gap also leaves the whole-file download alone (the frontier arrives soon). */
    @Test(timeout = 30_000) fun fullDownloadIgnoresASeekInsideTheFollowGap() {
        val fake = FakeTdFile(bigData, bytesPerTick = 512 * 1024, tickMs = 2)
        fake.full = true
        fake.requestDownload(7, 0L, false, 0L)
        val ds = TdDataSource(fake, stallRetryMs = 100)
        try {
            ds.open(at(0, 64 * 1024))
            readAll(ds); ds.close()
            val near = 6L * 1024 * 1024                      // < 16 MB from the frontier: not a "jump"
            ds.open(at(near, 200_000))
            val got = readAll(ds)
            assertTrue("a small seek must not move the full download", fake.fullMoves.isEmpty())
            assertArrayEquals(bigData.copyOfRange(near.toInt(), near.toInt() + 200_000), got)
        } finally { ds.close(); fake.stop() }
    }

}
