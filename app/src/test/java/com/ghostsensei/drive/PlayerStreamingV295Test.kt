package com.ghostsensei.drive

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import com.ghostsensei.drive.core.Mp4Faststart
import com.ghostsensei.drive.player.FileStreamGateway
import com.ghostsensei.drive.player.LoadHelp
import com.ghostsensei.drive.player.PlayerGestures
import com.ghostsensei.drive.player.PlayerMime
import com.ghostsensei.drive.player.SeekRules
import com.ghostsensei.drive.player.SplitDataSource
import com.ghostsensei.drive.player.StreamCachePolicy
import com.ghostsensei.drive.player.TdDataSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import kotlin.random.Random

/**
 * Deterministic fake TDLib for several files: requestDownload(offset, limit) points the "network" at a window;
 * every awaitChange() downloads one [step] of bytes there (no threads). Tracks what was asked and what was fetched,
 * so a test can prove the player read the moov at the END by offset instead of downloading the file from 0.
 */
private class StepTd(private val files: Map<Int, ByteArray>, private val step: Int = 64 * 1024) : FileStreamGateway {
    val have = files.mapValues { BooleanArray(it.value.size) }
    val requests = ArrayList<Pair<Int, Long>>()
    val offset = HashMap<Int, Long>()
    val end = HashMap<Int, Long>()
    val full = HashSet<Int>()
    var forced = 0

    override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {
        requests += fileId to offset
        if (force) forced++
        this.offset[fileId] = offset
        end[fileId] = if (limit > 0) offset + limit else Long.MAX_VALUE
        tick(fileId) // TDLib starts at once
    }

    private fun tick(fileId: Int) {
        val h = have[fileId] ?: return
        var p = (offset[fileId] ?: return).toInt()
        while (p < h.size && h[p]) p++
        val stop = minOf(h.size.toLong(), end[fileId] ?: Long.MAX_VALUE).toInt()
        for (i in p until minOf(stop, p + step)) h[i] = true
    }

    override fun availableFrom(fileId: Int, offset: Long): Long {
        val h = have.getValue(fileId)
        var i = offset.toInt(); var n = 0L
        while (i < h.size && h[i]) { i++; n++ }
        return n
    }

    override fun read(fileId: Int, offset: Long, count: Int): ByteArray {
        val h = have.getValue(fileId)
        for (i in offset until offset + count) check(h[i.toInt()]) { "read of a byte not downloaded yet at $i" }
        return files.getValue(fileId).copyOfRange(offset.toInt(), (offset + count).toInt())
    }

    override fun size(fileId: Int): Long = files[fileId]?.size?.toLong() ?: 0L
    override fun isComplete(fileId: Int): Boolean = have[fileId]?.all { it } == true
    override fun isDownloading(fileId: Int): Boolean {
        val h = have[fileId] ?: return false
        var p = (offset[fileId] ?: return false).toInt()
        while (p < h.size && h[p]) p++
        return p < minOf(h.size.toLong(), end[fileId] ?: Long.MAX_VALUE)
    }
    override fun downloadOffset(fileId: Int): Long = offset[fileId] ?: -1L
    override fun downloadedSize(fileId: Int): Long = have[fileId]?.count { it }?.toLong() ?: 0L
    override fun awaitChange(fileId: Int, timeoutMs: Long) { tick(fileId) }
    override fun isFullDownload(fileId: Int): Boolean = fileId in full
    fun fetched(fileId: Int, from: Int, to: Int): Int = (from until to).count { have.getValue(fileId)[it] }
}

/** Minimal ExtractorOutput: remembers the seek map, the formats and the sample times. */
private class Out : ExtractorOutput {
    var seekMap: SeekMap? = null
    val tracks = HashMap<Int, T>()
    var ended = false

    class T : TrackOutput {
        var format: Format? = null
        val times = ArrayList<Long>()
        private val scratch = ByteArray(64 * 1024)
        override fun format(format: Format) { this.format = format }
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val n = input.read(scratch, 0, minOf(length, scratch.size))
            if (n == C.RESULT_END_OF_INPUT) { if (allowEndOfInput) return n; throw java.io.EOFException() }
            return n
        }
        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) { data.skipBytes(length) }
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) { times += timeUs }
    }

    override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(id) { T() }
    override fun endTracks() { ended = true }
    override fun seekMap(seekMap: SeekMap) { this.seekMap = seekMap }
    fun samples() = tracks.values.sumOf { it.times.size }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerStreamingV295Test {
    private val fileId = 7
    private val uri = TdDataSource.buildUri(55L, fileId) // no extension, no duration: like Kanha's "file"

    private fun fixture(): ByteArray {
        val url = javaClass.classLoader!!.getResource("moov_at_end.mp4") ?: error("fixture missing")
        return url.readBytes()
    }

    /** Opens the data source at [pos] like Media3's ProgressiveMediaPeriod does after a RESULT_SEEK. */
    private fun inputAt(ds: TdDataSource, pos: Long): DefaultExtractorInput {
        val len = ds.open(DataSpec.Builder().setUri(uri).setPosition(pos).build())
        return DefaultExtractorInput(ds, pos, if (len == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else pos + len)
    }

    /** Picks the extractor by sniffing bytes (the app's DefaultExtractorsFactory; the URI has no extension). */
    private fun sniff(ds: TdDataSource): Extractor {
        val all = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
            .createExtractors(Uri.parse(uri.toString()), emptyMap())
        for (e in all) {
            val input = inputAt(ds, 0)
            val ok = runCatching { e.sniff(input) }.getOrDefault(false)
            ds.close()
            if (ok) return e
        }
        fail("no extractor recognised the moov-at-end MP4")
        throw IllegalStateException()
    }

    /** Runs the extractor until [until] is true, following RESULT_SEEK by reopening at the new byte (true offsets). */
    private fun run(ext: Extractor, ds: TdDataSource, out: Out, start: Long, until: () -> Boolean): Long {
        var pos = start
        var input = inputAt(ds, pos)
        val holder = PositionHolder()
        var guard = 0
        while (!until()) {
            check(guard++ < 200_000) { "extractor did not finish" }
            when (ext.read(input, holder)) {
                Extractor.RESULT_SEEK -> {
                    ds.close(); pos = holder.position; input = inputAt(ds, pos)
                }
                Extractor.RESULT_END_OF_INPUT -> break
            }
        }
        val at = input.position
        ds.close()
        return at
    }

    @Test(timeout = 60_000) fun fixtureIsReallyMoovAtEnd() {
        val f = File.createTempFile("gd295", ".mp4"); f.writeBytes(fixture())
        assertFalse("phone-camera style: moov after mdat", Mp4Faststart.isFaststart(f))
        f.delete()
    }

    /** Kanha's "Loading…": a camera MP4 (moov at the END) loads by reading the tail at its offset, not the whole file. */
    @Test(timeout = 60_000) fun moovAtEndLoadsFromTheTailWithoutDownloadingTheFile() {
        val bytes = fixture()
        val td = StepTd(mapOf(fileId to bytes), step = 32 * 1024)
        val ds = TdDataSource(td, stallRetryMs = 0, giveUpMs = 10_000)
        val ext = sniff(ds)
        val out = Out()
        ext.init(out)
        val resumeAt = run(ext, ds, out, 0) { out.seekMap != null }
        val map = out.seekMap!!
        assertTrue("moov read → seekable", map.isSeekable)
        assertTrue("duration ≈ 4 s, got ${map.durationUs}", map.durationUs in 3_500_000L..4_500_000L)
        assertTrue("video + audio formats", out.tracks.values.count { it.format != null } >= 2)
        val moovAt = bytes.size - 3935
        assertTrue("a request went straight to the tail (true offset)", td.requests.any { it.second > bytes.size / 2 })
        // the middle of mdat was not needed to read the index
        val mid = td.fetched(fileId, bytes.size / 4, moovAt - 64 * 1024)
        assertTrue("index read without fetching the middle (fetched $mid bytes there)", mid < (moovAt - 64 * 1024 - bytes.size / 4) / 2)
        // and then playback starts from the first samples
        run(ext, ds, out, resumeAt) { out.samples() > 20 }
        assertTrue(out.samples() > 20)
    }

    /** "skip karne se start se shuru": a seek opens at the seek point's byte and plays from that time, not from 0. */
    @Test(timeout = 60_000) fun seekReadsAtTheSeekPointNotFromZero() {
        val bytes = fixture()
        val td = StepTd(mapOf(fileId to bytes), step = 16 * 1024)
        val ds = TdDataSource(td, stallRetryMs = 0, giveUpMs = 10_000)
        val ext = sniff(ds)
        val out = Out()
        ext.init(out)
        run(ext, ds, out, 0) { out.seekMap != null }
        val sp = out.seekMap!!.getSeekPoints(3_000_000L).first
        assertTrue("seek point is deep in the file: ${sp.position}", sp.position > bytes.size / 2)
        out.tracks.values.forEach { it.times.clear() }
        ext.seek(sp.position, sp.timeUs)
        val before = td.requests.size
        run(ext, ds, out, sp.position) { out.samples() > 5 }
        assertEquals("the reopen asked TDLib for exactly the seek byte", sp.position, td.requests[before].second)
        val first = out.tracks.values.flatMap { it.times }.minOrNull()!!
        assertTrue("samples start near 3 s, not at 0 (first = $first)", first >= 2_500_000L)
        assertTrue("bytes just before the seek point were never fetched",
            td.fetched(fileId, (sp.position - 200_000).toInt(), (sp.position - 100_000).toInt()) < 100_000)
    }

    @Test(timeout = 30_000) fun openAtOffsetReadsTrueBytes() {
        val data = Random(5).nextBytes(2 * 1024 * 1024)
        val td = StepTd(mapOf(fileId to data))
        val ds = TdDataSource(td, stallRetryMs = 0)
        val off = 1_500_000L
        assertEquals(data.size - off, ds.open(DataSpec.Builder().setUri(uri).setPosition(off).build()))
        val buf = ByteArray(10_000); var got = 0
        while (got < buf.size) { val n = ds.read(buf, got, buf.size - got); if (n < 0) break; got += n }
        assertArrayEquals(data.copyOfRange(off.toInt(), off.toInt() + 10_000), buf)
        assertEquals(off, td.requests.first().second)
        assertEquals("nothing from 0 was downloaded", 0, td.fetched(fileId, 0, 100_000))
        ds.close()
    }

    /** "Download karke chalao": while a full download runs the source never pulls TDLib to a window at the playhead. */
    @Test(timeout = 30_000) fun fullDownloadModeKeepsDownloadingFromTheStart() {
        val data = Random(6).nextBytes(1024 * 1024)
        val td = StepTd(mapOf(fileId to data), step = 128 * 1024)
        td.full += fileId
        td.requestDownload(fileId, 0, true, 0)
        val ds = TdDataSource(td, stallRetryMs = 0)
        ds.open(DataSpec.Builder().setUri(uri).setPosition(700_000).build())
        val buf = ByteArray(1000)
        assertTrue(ds.read(buf, 0, 1000) > 0)
        assertTrue("no window request at the playhead", td.requests.none { it.second == 700_000L })
        assertEquals(0, td.forced - 1) // only the initial forced start
        assertArrayEquals(data.copyOfRange(700_000, 701_000), buf.copyOf(1000).let { b -> b })
        ds.close()
    }

    /** Split file (#gd-split): a seek in part 2 maps to the right part/offset and reading crosses into part 3. */
    @Test(timeout = 30_000) fun splitSeekMapsOffsetsAcrossParts() {
        val whole = Random(8).nextBytes(900_000)
        val sizes = listOf(300_000, 350_000, 250_000)
        var acc = 0
        val partsBytes = sizes.mapIndexed { i, n -> (100 + i) to whole.copyOfRange(acc, acc + n).also { acc += n } }.toMap()
        val td = StepTd(partsBytes, step = 64 * 1024)
        val parts = sizes.mapIndexed { i, n -> SplitDataSource.Part(1000L + i, 100 + i, n.toLong()) }
        val splitUri = SplitDataSource.buildUri(1000L, parts, 60)
        val ds = SplitDataSource { TdDataSource(td, stallRetryMs = 0) }
        val start = 600_000L // inside part 2 (starts at 300 000)
        assertEquals(whole.size - start, ds.open(DataSpec.Builder().setUri(splitUri).setPosition(start).build()))
        assertEquals("part 2 asked at its own offset", 100 + 1 to 300_000L, td.requests.first())
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(40_000)
        while (true) { val n = ds.read(buf, 0, buf.size); if (n < 0) break; out.write(buf, 0, n) }
        assertArrayEquals(whole.copyOfRange(start.toInt(), whole.size), out.toByteArray())
        assertTrue("part 3 opened at 0", td.requests.contains(102 to 0L))
        assertEquals("part 1 never touched", 0, td.fetched(100, 0, 300_000))
        ds.close()
    }

    /** A part shorter than recorded must fail (Retry / error text), not reopen itself forever. */
    @Test(timeout = 30_000) fun splitPartEndingEarlyFailsInsteadOfSpinning() {
        val p1 = Random(9).nextBytes(100_000); val p2 = Random(10).nextBytes(100_000)
        val td = StepTd(mapOf(1 to p1, 2 to p2))
        val parts = listOf(SplitDataSource.Part(1, 1, 150_000), SplitDataSource.Part(2, 2, 100_000)) // part 1 recorded too big
        val ds = SplitDataSource { TdDataSource(td, stallRetryMs = 0) }
        ds.open(DataSpec.Builder().setUri(SplitDataSource.buildUri(1, parts)).setPosition(90_000).build())
        val buf = ByteArray(50_000)
        try {
            while (true) { if (ds.read(buf, 0, buf.size) < 0) break }
            fail("should fail")
        } catch (e: IOException) { assertTrue(e.message!!.contains("ended early")) }
        ds.close()
    }

    @Test fun skipWithUnknownLengthNoLongerGoesToZero() {
        // v2.9.4: (pos + 10 s).coerceAtMost(0) == 0 → restarted from the start
        assertEquals(70_000L, SeekRules.skipTarget(60_000L, 10_000L, 0L))
        assertEquals(50_000L, SeekRules.skipTarget(60_000L, -10_000L, 0L))
        assertEquals(0L, SeekRules.skipTarget(5_000L, -10_000L, 0L))
        assertEquals(90_000L, SeekRules.skipTarget(85_000L, 10_000L, 90_000L))
        assertNull(SeekRules.barTarget(0.5f, 0L))
        assertEquals(45_000L, SeekRules.barTarget(0.5f, 90_000L))
        assertEquals(1000L, SeekRules.bestDuration(1000L, 5000L))
        assertEquals(5000L, SeekRules.bestDuration(C.TIME_UNSET, 5000L))
        assertEquals(SeekRules.Action.SEEK, SeekRules.action(prepared = false, seekable = false))
        assertEquals(SeekRules.Action.UNSEEKABLE, SeekRules.action(prepared = true, seekable = false))
        assertEquals(SeekRules.Action.SEEK, SeekRules.action(prepared = true, seekable = true))
        // the swipe seek already allowed an unknown length
        assertEquals(30_000L + 60_000L / 2, PlayerGestures.seekTarget(30_000L, 500f, 1000f, 0L))
    }

    @Test fun mimeForPlayerOnlyWhenItSaysSomething() {
        assertNull(PlayerMime.forPlayer("application/octet-stream"))
        assertNull(PlayerMime.forPlayer(""))
        assertNull(PlayerMime.forPlayer(null))
        assertEquals("video/mp4", PlayerMime.forPlayer("video/mp4"))
        assertEquals("video/x-matroska", PlayerMime.forPlayer(" Video/X-Matroska "))
        assertEquals("audio/mpeg", PlayerMime.forPlayer("audio/mpeg"))
    }

    @Test fun loadHelpAfterTwentySecondsWithMbAndSpeed() {
        assertFalse(LoadHelp.showHelp(1_000L, 20_999L, buffering = true, hasError = false))
        assertTrue(LoadHelp.showHelp(1_000L, 21_000L, buffering = true, hasError = false))
        assertFalse(LoadHelp.showHelp(1_000L, 60_000L, buffering = false, hasError = false))
        assertFalse(LoadHelp.showHelp(1_000L, 60_000L, buffering = true, hasError = true))
        assertEquals(102_400L, LoadHelp.speed(0L, 204_800L, 2_000L))
        assertEquals(0L, LoadHelp.speed(500L, 100L, 1_000L))
        assertEquals("100 KB/s", LoadHelp.speedText(102_400L))
        assertEquals("1.5 MB/s", LoadHelp.speedText(1_572_864L))
        assertEquals("12.0 MB", LoadHelp.mb(12L * 1024 * 1024))
        assertEquals(50, LoadHelp.percent(50, 100))
        assertEquals(0, LoadHelp.percent(50, 0))
        // 180 MB, 85 s phone video needs ~2.1 MB/s; 100 KB/s is too slow
        assertTrue(LoadHelp.tooSlow(102_400L, 180L * 1024 * 1024, 85))
        assertFalse(LoadHelp.tooSlow(5L * 1024 * 1024, 180L * 1024 * 1024, 85))
        assertEquals(10L, LoadHelp.etaSec(0, 1000, 100))
        assertTrue(LoadHelp.downloadingLine(1, 50, 100, 10).startsWith("Download ho raha hai… 50%"))
        assertEquals("Download karke chalao", LoadHelp.downloadPlayText(1))
        assertEquals("External player mein kholo", LoadHelp.externalText(1))
    }

    @Test fun liveSpeedChipsReflectRealBytesOnly() {
        // v2.9.40: the front chips show the measured byte rate, never a guessed connection speed.
        assertEquals("", LoadHelp.liveSpeedChip(1_572_864L, activeNow = false))
        assertEquals("", LoadHelp.liveSpeedChip(0L, activeNow = true))
        assertEquals("\u2193 1.5 MB/s", LoadHelp.liveSpeedChip(1_572_864L, activeNow = true))
        assertEquals("\u2193 100 KB/s", LoadHelp.liveSpeedChip(102_400L, activeNow = true))
        assertEquals("", LoadHelp.bufferingChip(0, 0L))
        assertEquals("Buffering \u00b7 1.5 MB/s", LoadHelp.bufferingChip(0, 1_572_864L))
        assertEquals("Buffering \u00b7 1.5 MB/s", LoadHelp.bufferingChip(1, 1_572_864L))
        assertEquals(LoadHelp.bufferingChip(0, 1_572_864L).substringAfter(' '), LoadHelp.bufferingChip(2, 1_572_864L).substringAfter(' '))
    }

    @Test fun cacheCleanupNeverDeletesAStreamingFile() {
        val now = 10_000_000_000L
        val old = now - 2 * StreamCachePolicy.RECENT_MS
        val cap = 300L * 1024 * 1024
        val over = cap + 1
        // v2.9.4 deleted these: a player open, TDLib's temp (partial) file, a file written just now
        assertFalse(StreamCachePolicy.mayDelete(false, old, now, false, playersOpen = 1, runningTotalBytes = over, capBytes = cap))
        assertFalse(StreamCachePolicy.mayDelete(true, old, now, false, 0, over, cap))
        assertFalse(StreamCachePolicy.mayDelete(false, now - 1000, now, false, 0, over, cap))
        assertFalse(StreamCachePolicy.mayDelete(false, old, now, true, 0, over, cap))
        assertFalse(StreamCachePolicy.mayDelete(false, old, now, false, 0, cap, cap))
        assertTrue(StreamCachePolicy.mayDelete(false, old, now, false, 0, over, cap))
        // a sparse 1.5 GB stream file with 20 MB really on disk counts as 20 MB
        assertEquals(20L * 1024 * 1024, StreamCachePolicy.diskBytes(1_500L * 1024 * 1024, 20L * 1024 * 1024 / 512))
        assertEquals(1000L, StreamCachePolicy.diskBytes(1000L, null))
        assertFalse(StreamCachePolicy.mayOptimizeTdlib(1))
        assertTrue(StreamCachePolicy.mayOptimizeTdlib(0))
        assertTrue(StreamCachePolicy.TD_IMMUNITY_SEC > 0)
    }
}
