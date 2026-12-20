package com.ghostsensei.drive

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.Loader
import com.ghostsensei.drive.player.FileStreamGateway
import com.ghostsensei.drive.player.PlayerRecovery
import com.ghostsensei.drive.player.TdDataSource
import com.ghostsensei.drive.td.TdException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import kotlin.random.Random

/**
 * v2.9.17 — Kanha's phone (2.9.16): a Telegram-streamed video stopped at 0:42 of 2:39 with
 * "Playback stopped (ERROR_CODE_UNSPECIFIED). Retry.". These tests stream a long fake file through [TdDataSource]
 * with a "TDLib" that is slow, stalls, drops its download, and whose ReadFilePart fails / comes back empty —
 * all bytes must arrive in order with no exception, including after a seek in the middle.
 */
private class FlakyTd(
    val content: ByteArray,
    private val bytesPerTick: Int = 24 * 1024,
    private val tickMs: Long = 2,
) : FileStreamGateway {
    val have = BooleanArray(content.size)
    val requests = ArrayList<Long>()
    @Volatile var offset = -1L
    @Volatile var end = Long.MAX_VALUE
    @Volatile var network = true
    /** The first ReadFilePart at or past each of these offsets fails like TDLib's error ("file part not available", 400). */
    val failReadAt = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    /** The first ReadFilePart at or past each of these offsets comes back empty. */
    val emptyReadAt = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    private fun hit(set: MutableSet<Long>, offset: Long): Boolean {
        val k = set.firstOrNull { offset >= it } ?: return false
        return set.remove(k)
    }
    /** Report "complete" while still downloading (TDLib re-checking a file) for the next N calls. */
    @Volatile var lieCompleteCalls = 0
    @Volatile var readErrors = 0
    private val lock = Object()
    private var thread: Thread? = null

    override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {
        synchronized(lock) {
            requests += offset
            this.offset = offset
            end = if (limit > 0) offset + limit else Long.MAX_VALUE
        }
        if (thread == null) thread = Thread {
            while (!Thread.currentThread().isInterrupted) {
                try { Thread.sleep(tickMs) } catch (e: InterruptedException) { return@Thread }
                if (!network) continue
                synchronized(lock) {
                    var p = this.offset.toInt()
                    if (p < 0) return@synchronized
                    while (p < content.size && have[p]) p++
                    val stop = minOf(content.size.toLong(), end).toInt()
                    for (i in p until minOf(stop, p + bytesPerTick)) have[i] = true
                    lock.notifyAll()
                }
            }
        }.apply { isDaemon = true; start() }
    }

    override fun availableFrom(fileId: Int, offset: Long): Long = synchronized(lock) {
        var i = offset.toInt(); var n = 0L
        while (i < content.size && have[i]) { i++; n++ }
        n
    }

    override fun read(fileId: Int, offset: Long, count: Int): ByteArray {
        if (hit(failReadAt, offset)) { readErrors++; throw TdException(400, "File part is not available") }
        if (hit(emptyReadAt, offset)) { readErrors++; return ByteArray(0) }
        synchronized(lock) {
            for (i in offset until offset + count) check(have[i.toInt()]) { "read of a byte not downloaded yet at $i" }
            return content.copyOfRange(offset.toInt(), (offset + count).toInt())
        }
    }

    override fun size(fileId: Int): Long = content.size.toLong()
    override fun isComplete(fileId: Int): Boolean {
        if (lieCompleteCalls > 0) { lieCompleteCalls--; return true }
        return synchronized(lock) { have.all { it } }
    }
    override fun isDownloading(fileId: Int): Boolean = synchronized(lock) { network && offset >= 0 && !have.all { it } }
    override fun downloadOffset(fileId: Int): Long = offset
    override fun downloadedSize(fileId: Int): Long = synchronized(lock) { have.count { it }.toLong() }
    override fun awaitChange(fileId: Int, timeoutMs: Long) { synchronized(lock) { lock.wait(timeoutMs) } }
    fun stop() { thread?.interrupt() }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V2917PlayerStreamTest {
    private val uri = TdDataSource.buildUri(77L, 9, durationSec = 159)
    private val data = Random(2917).nextBytes(6 * 1024 * 1024 + 4321) // "2:39 video"

    private fun readAll(ds: TdDataSource, max: Int = Int.MAX_VALUE, onChunk: (Int) -> Unit = {}): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        while (out.size() < max) {
            val n = ds.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, n)
            onChunk(out.size())
        }
        return out.toByteArray()
    }

    private fun at(pos: Long) = DataSpec.Builder().setUri(uri).setPosition(pos).build()

    /** The 0:42 case: a ReadFilePart error mid-file used to escape the data source and end playback. */
    @Test(timeout = 60_000) fun readErrorsAndEmptyReadsMidFileAreWaitedOutNotThrown() {
        val td = FlakyTd(data)
        val ds = TdDataSource(td, stallRetryMs = 60, giveUpMs = 20_000)
        ds.open(DataSpec(uri))
        // failures ahead of the reader, like TDLib dropping the bytes it reported a moment ago
        td.failReadAt += 1_600_000L; td.emptyReadAt += 2_700_000L; td.failReadAt += 3_500_000L; td.failReadAt += 5_000_000L
        val got = readAll(ds)
        ds.close(); td.stop()
        assertArrayEquals("every byte, in order", data, got)
        assertEquals("the fake really failed reads", 4, td.readErrors)
        assertTrue("the source waited them out (${ds.readFailuresTotal})", ds.readFailuresTotal >= 3)
    }

    /** Slow net + a long stall + TDLib dropping its download + a seek to the middle, then reading to the end. */
    @Test(timeout = 60_000) fun slowStallingStreamWithSeekDeliversEveryByteInOrder() {
        val td = FlakyTd(data, bytesPerTick = 8 * 1024, tickMs = 1)
        val ds = TdDataSource(td, stallRetryMs = 60, giveUpMs = 20_000)
        ds.open(DataSpec(uri))
        val first = readAll(ds, 1_200_000)
        assertArrayEquals(data.copyOfRange(0, 1_200_000), first)
        // stall: network gone for 1.5 s and TDLib forgot the download
        td.network = false
        td.offset = -1
        val back = Thread { Thread.sleep(1_500); td.network = true }.apply { start() }
        val more = readAll(ds, 800_000)
        back.join()
        assertArrayEquals(data.copyOfRange(1_200_000, 2_000_000), more)
        ds.close()
        // seek mid-way (user drags to ~1:30) and play to the end, with a read failure right at the seek point
        val seek = 3_900_000L
        td.failReadAt += seek
        td.lieCompleteCalls = 3 // "complete" while nothing is there yet must NOT read as end of video
        assertEquals(data.size - seek, ds.open(at(seek)))
        val tail = readAll(ds)
        ds.close(); td.stop()
        assertArrayEquals("bytes after the seek, in order, to the very end", data.copyOfRange(seek.toInt(), data.size), tail)
        assertTrue("download was pointed at the seek position", td.requests.any { it == seek })
    }

    /** A fake that keeps failing for longer than giveUp still ends in an IOException (retryable), never anything else. */
    @Test(timeout = 30_000) fun aPermanentlyBrokenReadEndsAsRetryableIOException() {
        val td = object : FileStreamGateway {
            override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {}
            override fun availableFrom(fileId: Int, offset: Long) = 1_000L
            override fun read(fileId: Int, offset: Long, count: Int): ByteArray = throw TdException(400, "broken")
            override fun size(fileId: Int) = 10_000L
            override fun isComplete(fileId: Int) = false
            override fun isDownloading(fileId: Int) = true
            override fun awaitChange(fileId: Int, timeoutMs: Long) { Thread.sleep(minOf(timeoutMs, 20)) }
        }
        val ds = TdDataSource(td, stallRetryMs = 20, giveUpMs = 600)
        ds.open(DataSpec(uri))
        val e = runCatching { ds.read(ByteArray(10), 0, 10) }.exceptionOrNull()
        assertTrue("IOException, got $e", e is IOException)
    }

    /**
     * Media3's own default never retries an "unexpected" loader error (TIME_UNSET = fatal at once); the stream policy
     * retries it like any network error.
     */
    @Test fun unexpectedLoaderErrorsAreRetriedByTheStreamPolicy() {
        val err = Loader.UnexpectedLoaderException(TdException(400, "File part is not available"))
        val info = LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(1L, DataSpec(uri), 0L), MediaLoadData(C.DATA_TYPE_MEDIA), err, 1,
        )
        assertEquals(C.TIME_UNSET, DefaultLoadErrorHandlingPolicy(10).getRetryDelayMsFor(info))
        assertTrue(TdDataSource.loadErrorPolicy().getRetryDelayMsFor(info) > 0)
        val info3 = LoadErrorHandlingPolicy.LoadErrorInfo(LoadEventInfo(1L, DataSpec(uri), 0L), MediaLoadData(C.DATA_TYPE_MEDIA), err, 3)
        assertEquals(2_000L, TdDataSource.loadErrorPolicy().getRetryDelayMsFor(info3))
        // a broken file (parser error) still fails fast
        val parse = LoadErrorHandlingPolicy.LoadErrorInfo(LoadEventInfo(1L, DataSpec(uri), 0L), MediaLoadData(C.DATA_TYPE_MEDIA),
            androidx.media3.common.ParserException.createForMalformedContainer("bad", null), 1)
        assertEquals(C.TIME_UNSET, TdDataSource.loadErrorPolicy().getRetryDelayMsFor(parse))
    }

    /** The player retries silently at the same spot a few times before any message, and never shows a raw code. */
    @Test fun silentAutoRetryThenHumanText() {
        val r = PlayerRecovery()
        assertTrue(r.shouldRetry(1000, nowMs = 0)); r.onRetry(0)
        assertTrue(r.shouldRetry(2000, nowMs = 1_000)); r.onRetry(1_000)
        assertTrue(r.shouldRetry(1000, nowMs = 3_000)); r.onRetry(3_000)
        assertFalse("after 3 silent tries the user sees the message", r.shouldRetry(1000, nowMs = 4_000))
        // playing on for a while gives the budget back
        r.onPlaying(nowMs = 40_000); r.onPlaying(nowMs = 61_000)
        assertTrue(r.shouldRetry(1000, nowMs = 61_000))
        assertEquals(listOf(1_000L, 2_000L, 4_000L), (1..3).map { PlayerRecovery.delayMs(it) })
        for (lang in 0..2) for (code in listOf(1000, 2000, 2001, 3001, 4003)) {
            val t = PlayerRecovery.errorText(code, lang)
            assertFalse("no raw code in '$t'", t.contains("ERROR_CODE") || t.contains(code.toString()))
        }
        assertEquals("Video ruk gaya — network slow hai. Dobara try karo.", PlayerRecovery.errorText(1000, 1))
    }
}
