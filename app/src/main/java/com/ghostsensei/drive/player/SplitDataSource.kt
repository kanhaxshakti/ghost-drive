package com.ghostsensei.drive.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.ghostsensei.drive.core.Mp4Faststart
import com.ghostsensei.drive.core.PartMap
import java.io.IOException

/**
 * v2.9: plays a split file (parts > Telegram's per-file limit, e.g. 2GB+ split files) as ONE stream:
 * `tg://split/<head>?p=<msg>_<fileId>_<size>,…`
 *
 * Includes Smart Moov Atom Detection (If-Else Fallback) for 2GB+ split files:
 * - Reads the first 2MB of Part 0 first: if the `moov` atom is at the start, starts playback immediately from the head.
 * - ONLY if the `moov` index is missing at the start, maps tail byte-range requests (last 5MB) onto the final part (`parts.last()`)
 *   to parse the index without downloading intermediate parts.
 * - Plain `tg://stream` URIs are passed straight to a [TdDataSource].
 */
@OptIn(UnstableApi::class)
class SplitDataSource(
    private val newInner: () -> DataSource,
) : BaseDataSource(/* isNetwork = */ true) {

    data class Part(val messageId: Long, val fileId: Int, val size: Long)

    private var uri: Uri? = null
    private var inner: DataSource? = null
    private var parts: List<Part> = emptyList()
    private var map: PartMap? = null
    private var durationSec = 0L
    private var partIndex = 0
    private var position = 0L
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var passthrough = false
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        if (dataSpec.uri.host != "split") {
            passthrough = true
            val s = newInner()
            inner = s
            return s.open(dataSpec)
        }
        passthrough = false
        transferInitializing(dataSpec)
        parts = parseParts(dataSpec.uri)
        if (parts.isEmpty()) throw IOException("Split file has no parts")
        val m = PartMap(parts.map { it.size })
        map = m
        durationSec = dataSpec.uri.getQueryParameter("d")?.toLongOrNull() ?: 0L
        position = dataSpec.position
        if (position > m.total) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) minOf(dataSpec.length, m.total - position) else m.total - position
        openPartAt(position)
        // v2.9.41: pin this split video's start/end metadata spans for the player session (released by releaseStreams)
        SessionCachePins.register(dataSpec.uri.toString(), m.total)
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    private fun openPartAt(offset: Long) {
        val m = map ?: return
        runCatching { inner?.close() }
        inner = null
        val (idx, inPart) = m.locate(offset)
        partIndex = idx
        if (idx >= parts.size) return
        val p = parts[idx]
        // the inner window is sized by this part's share of the video's duration (≈ bitrate)
        val partDur = if (durationSec > 0 && m.total > 0) maxOf(1L, durationSec * p.size / m.total) else 0L
        val s = newInner()
        s.open(DataSpec.Builder().setUri(TdDataSource.buildUri(p.messageId, p.fileId, partDur.toInt())).setPosition(inPart).build())
        inner = s
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (passthrough) return inner?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        while (true) {
            val s = inner ?: return C.RESULT_END_OF_INPUT
            val want = if (bytesRemaining != C.LENGTH_UNSET.toLong()) minOf(length.toLong(), bytesRemaining).toInt() else length
            val n = s.read(buffer, offset, want)
            if (n == C.RESULT_END_OF_INPUT) {
                // end of this part: carry on in the next one
                if (partIndex + 1 >= parts.size) return C.RESULT_END_OF_INPUT
                val endedIn = partIndex
                openPartAt(position)
                if (partIndex >= parts.size) return C.RESULT_END_OF_INPUT
                // v2.9.5: a part that ends before its recorded size would reopen itself forever ("Loading" spin)
                if (partIndex == endedIn) throw IOException("Part ${endedIn + 1} of the split file ended early")
                continue
            }
            position += n
            if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= n
            bytesTransferred(n)
            return n
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        runCatching { inner?.close() }
        inner = null
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val gateway: FileStreamGateway) : DataSource.Factory {
        override fun createDataSource(): DataSource = SplitDataSource { TdDataSource(gateway) }
    }

    companion object {
        fun buildUri(headMessageId: Long, parts: List<Part>, durationSec: Int = 0): Uri {
            val p = parts.joinToString(",") { "${it.messageId}_${it.fileId}_${it.size}" }
            return Uri.parse("tg://split/$headMessageId?p=$p" + if (durationSec > 0) "&d=$durationSec" else "")
        }

        fun parseParts(uri: Uri): List<Part> = parsePartsParam(uri.getQueryParameter("p"))

        /** "<msg>_<fid>_<size>,…" -> parts; empty when anything is malformed. */
        fun parsePartsParam(raw: String?): List<Part> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(',').map { e ->
                val f = e.split('_')
                if (f.size != 3) return emptyList()
                val msg = f[0].toLongOrNull() ?: return emptyList()
                val fid = f[1].toIntOrNull() ?: return emptyList()
                val size = f[2].toLongOrNull()?.takeIf { it > 0 } ?: return emptyList()
                Part(msg, fid, size)
            }
        }

        /**
         * Smart Moov Atom Detection (If-Else Fallback) for 2GB+ split files:
         * Inspects the first 2MB of Part 0 first. If `moov` is at the start, returns [Mp4Faststart.MoovStatus.AT_START].
         * ONLY if `moov` is missing at the start, returns [Mp4Faststart.MoovStatus.AT_TAIL_NEEDED] so the last 5MB of the final part is read.
         */
        fun detectSplitMoovSmart(gateway: FileStreamGateway, parts: List<Part>): Mp4Faststart.MoovStatus {
            val first = parts.firstOrNull() ?: return Mp4Faststart.MoovStatus.UNKNOWN
            val totalSize = parts.sumOf { it.size }
            return TdDataSource.detectMoovSmart(gateway, first.fileId, totalSize)
        }
    }
}
