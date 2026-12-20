package com.ghostsensei.drive

import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.common.DataReader
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.EOFException
import kotlin.math.min

/**
 * v2.9.45 (Shakti: kuch videos mein "seek unsupported"): which containers CAN the player's exact extractor
 * setup seek? This runs Ghost Drive's real DefaultExtractorsFactory configuration over neutral, generated
 * fixtures (2s of testsrc + sine) and records the SeekMap each container actually yields - parser-backed,
 * not source-reading. Fixtures live in app/src/test/resources/containers/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContainerSeekSupportTest {

    /** Minimal in-memory ExtractorInput: read/peek/skip over a byte array, with correct peek semantics. */
    private class ByteArrayInput(private val bytes: ByteArray) : ExtractorInput {
        var pos = 0
        private var peek = 0

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= bytes.size) return -1
            val n = min(length, bytes.size - pos)
            System.arraycopy(bytes, pos, buffer, offset, n)
            pos += n
            peek = pos
            return n
        }
        override fun readFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            val remaining = bytes.size - pos
            if (remaining < length) {
                if (!allowEndOfInput) throw EOFException()
                return false
            }
            System.arraycopy(bytes, pos, target, offset, length)
            pos += length
            peek = pos
            return true
        }
        override fun readFully(target: ByteArray, offset: Int, length: Int) {
            if (!readFully(target, offset, length, true)) throw EOFException()
        }
        override fun skip(length: Int): Int {
            val n = min(length, bytes.size - pos)
            pos += n
            peek = pos
            return n
        }
        override fun skipFully(length: Int, allowEndOfInput: Boolean): Boolean {
            val remaining = bytes.size - pos
            if (remaining < length) {
                if (!allowEndOfInput) throw EOFException()
                pos = bytes.size; peek = pos
                return false
            }
            pos += length; peek = pos
            return true
        }
        override fun skipFully(length: Int) {
            if (!skipFully(length, true)) throw EOFException()
        }
        override fun peek(target: ByteArray, offset: Int, length: Int): Int {
            if (peek >= bytes.size) return -1
            val n = min(length, bytes.size - peek)
            System.arraycopy(bytes, peek, target, offset, n)
            peek += n
            return n
        }
        override fun peekFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            val remaining = bytes.size - peek
            if (remaining < length) {
                if (!allowEndOfInput) throw EOFException()
                return false
            }
            System.arraycopy(bytes, peek, target, offset, length)
            peek += length
            return true
        }
        override fun peekFully(target: ByteArray, offset: Int, length: Int) {
            if (!peekFully(target, offset, length, true)) throw EOFException()
        }
        override fun advancePeekPosition(length: Int, allowEndOfInput: Boolean): Boolean {
            val remaining = bytes.size - peek
            if (remaining < length) {
                if (!allowEndOfInput) throw EOFException()
                peek = bytes.size
                return false
            }
            peek += length
            return true
        }
        override fun advancePeekPosition(length: Int) {
            if (!advancePeekPosition(length, true)) throw EOFException()
        }
        override fun resetPeekPosition() { peek = pos }
        override fun getPeekPosition(): Long = peek.toLong()
        override fun getPosition(): Long = pos.toLong()
        override fun getLength(): Long = bytes.size.toLong()
        override fun <E : Throwable> setRetryPosition(position: Long, e: E) {
            // Hint only: reposition so a retried read resumes from here.
            pos = position.toInt().coerceIn(0, bytes.size)
            peek = pos
        }
    }

    private class SeekMapSink : ExtractorOutput {
        @Volatile var map: SeekMap? = null
        override fun track(id: Int, type: Int): TrackOutput = NoopTrack
        override fun endTracks() {}
        override fun seekMap(seekMap: SeekMap) { map = seekMap }
    }

    private object NoopTrack : TrackOutput {
        override fun format(format: Format) {}
        private val scratch = ByteArray(4096)
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPartType: Int): Int {
            // DataReader has no skip(); drain into scratch instead.
            var remaining = length
            var total = 0
            while (remaining > 0) {
                val n = input.read(scratch, 0, min(scratch.size, remaining))
                if (n == -1) break
                total += n
                remaining -= n
            }
            return total
        }
        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPartType: Int) { data.skipBytes(length) }
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {}
    }

    /** Mirrors PlayerScreen's DefaultExtractorsFactory config (constant-bitrate flags affect audio only). */
    private fun seekMapFor(fixture: String): SeekMap {
        val bytes = javaClass.classLoader!!.getResourceAsStream("containers/$fixture")!!.readBytes()
        val factory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
        @Suppress("DEPRECATION")
        val extractors = factory.createExtractors()
        val input = ByteArrayInput(bytes)
        val extractor = extractors.firstOrNull { e ->
            input.pos = 0; input.resetPeekPosition()
            runCatching { e.sniff(input) }.getOrDefault(false)
        } ?: error("no extractor sniffed $fixture")
        input.pos = 0; input.resetPeekPosition()
        val sink = SeekMapSink()
        extractor.init(sink)
        val holder = PositionHolder()
        var reads = 0
        while (sink.map == null && reads++ < 400) {
            val result = runCatching { extractor.read(input, holder) }.getOrElse { return SeekMap.Unseekable(0L) }
            when (result) {
                Extractor.RESULT_SEEK -> { input.pos = holder.position.toInt(); input.resetPeekPosition() }
                Extractor.RESULT_END_OF_INPUT -> break
            }
        }
        return sink.map ?: SeekMap.Unseekable(0L)
    }

    @Test fun containerSeekMatrix() {
        val lines = StringBuilder()
        fun record(line: String) { println(line); lines.appendLine(line) }
        val matrix = linkedMapOf(
            "mp4_faststart.mp4" to true,   // moov at head
            "mp4_moov_tail.mp4" to true,   // moov at tail: extractor seeks back for it (upstream must seek)
            "fmp4_sidx.mp4" to true,       // fragmented MP4 with sidx index
            "fmp4_no_sidx.mp4" to false,   // fragmented MP4 without sidx: no index anywhere
            "mkv_cued.mkv" to true,        // Cues present (at tail, as ffmpeg writes them)
            "mkv_no_cues.mkv" to false,    // Cues element stripped: playback yes, seek no
        )
        for ((fixture, expectedSeekable) in matrix) {
            val map = seekMapFor(fixture)
            record("SEEKMATRIX $fixture -> ${if (map.isSeekable) "seekable" else "UNSEEKABLE"} (${map.javaClass.simpleName})")
            assertEquals("$fixture seekability", expectedSeekable, map.isSeekable)
        }
        // TS duration comes from a PCR scan; report the outcome without asserting it.
        val ts = seekMapFor("ts.ts")
        record("SEEKMATRIX ts.ts -> ${if (ts.isSeekable) "seekable" else "UNSEEKABLE"} (${ts.javaClass.simpleName})")
        // Gradle hides test stdout; mirror the matrix into the GD_SHOTS artifact dir when set (CI only).
        System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { dir ->
            java.io.File(dir).mkdirs()
            java.io.File(dir, "seek_matrix.txt").writeText(lines.toString())
        }
    }
}
