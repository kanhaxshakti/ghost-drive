package com.ghostsensei.drive.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.Mp4Faststart
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap

/** Pure helpers for the streaming range logic (unit tested). */
object StreamMath {
    /** Bytes the data source should report for an open at [position] with requested [length]. */
    fun openLength(position: Long, length: Long, size: Long): Long = when {
        length != C.LENGTH_UNSET.toLong() -> if (size > 0) minOf(length, size - position) else length
        size > 0 -> size - position
        else -> C.LENGTH_UNSET.toLong()
    }

    /** How many bytes to pull from Telegram in one go: as much as is ready, bounded by the chunk and what is left. */
    fun chunkToRead(available: Long, bytesRemaining: Long, maxChunk: Int): Int {
        var n = minOf(available, maxChunk.toLong())
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) n = minOf(n, bytesRemaining)
        return n.coerceAtLeast(0).toInt()
    }
}

/**
 * Streaming window and chunked range request math:
 * - **Smart Moov Atom Detection (If-Else Fallback):** Read the first 2MB (`MOOV_HEAD_CHECK_BYTES`) first; if `moov` is at the start,
 *   start playback immediately from the head. ONLY if the index is missing at the start, read the last 5MB (`MOOV_TAIL_READ_BYTES`)
 *   to parse the index.
 * - **Chunked Range Requests (3MB–5MB per request):** [seekChunkBytes] computes a compact 3MB–5MB byte-range chunk on seek
 *   for zero-lag random access across 500MB and 2GB+ videos.
 * - **Rolling Playhead Window (120s ahead):** [windowBytes] sizes the rolling look-ahead window to match `MAX_BUFFER_MS` (120,000ms).
 */
object StreamWindow {
    const val WINDOW_SECONDS = 120L // v2.9.48 (Shakti, Nov 20): 45s -> 2 minute forward buffer target
    const val MIN_WINDOW = 2L * 1024 * 1024
    const val MAX_WINDOW = 512L * 1024 * 1024
    const val FALLBACK_BYTES_PER_SEC = 1L * 1024 * 1024
    const val EXTEND_WHEN_LEFT = 0.5

    /** 3MB–5MB chunked range constants for zero-lag seeks. */
    const val SEEK_CHUNK_MIN_BYTES = 3L * 1024 * 1024
    const val SEEK_CHUNK_DEFAULT_BYTES = 4L * 1024 * 1024
    const val SEEK_CHUNK_MAX_BYTES = 5L * 1024 * 1024

    /** Smart Moov Atom detection constants: 2MB head check first; 5MB tail read only if `moov` is missing at start. */
    const val MOOV_HEAD_CHECK_BYTES = Mp4Faststart.HEAD_CHECK_BYTES // 2 MB
    const val MOOV_TAIL_READ_BYTES = Mp4Faststart.TAIL_READ_BYTES   // 5 MB

    /** Computes a 3MB–5MB byte-range chunk size for zero-lag seeking in 500MB / 2GB+ videos. */
    fun seekChunkBytes(fileSize: Long, requestedLength: Long = C.LENGTH_UNSET.toLong()): Long {
        if (requestedLength != C.LENGTH_UNSET.toLong() && requestedLength > 0L) {
            return requestedLength.coerceIn(SEEK_CHUNK_MIN_BYTES, SEEK_CHUNK_MAX_BYTES)
                .let { if (fileSize in 1 until it) fileSize else it }
        }
        val base = if (fileSize > 0L) {
            (fileSize / 128L).coerceIn(SEEK_CHUNK_MIN_BYTES, SEEK_CHUNK_MAX_BYTES)
        } else {
            SEEK_CHUNK_DEFAULT_BYTES
        }
        return if (fileSize in 1 until base) fileSize else base
    }

    /**
     * Bytes to ask TDLib for in one go for a file of [fileSize] bytes lasting [durationSec] seconds: WINDOW_SECONDS of
     * video at the file's average bitrate. Unknown size or duration: WINDOW_SECONDS at [FALLBACK_BYTES_PER_SEC].
     */
    fun windowBytes(fileSize: Long, durationSec: Long): Long {
        if (fileSize <= 0 || durationSec <= 0) return (FALLBACK_BYTES_PER_SEC * WINDOW_SECONDS).coerceIn(MIN_WINDOW, MAX_WINDOW)
        val bps = fileSize / durationSec
        return (bps * WINDOW_SECONDS).coerceIn(MIN_WINDOW, MAX_WINDOW)
    }

    /** End (exclusive) of a window of [window] bytes that starts at [start]; never past the file's end. */
    fun windowEnd(start: Long, window: Long, fileSize: Long): Long =
        if (fileSize > 0) minOf(start + window, fileSize) else start + window

    /** Whole-file download (TDLib limit 0) from the playhead on, unless the phone is short on space. */
    @Volatile var lastFallbackNotice = 0L
    fun fullBufferFor(fileSize: Long): Boolean {
        return runCatching {
            val dir = com.ghostsensei.drive.Graph.app.filesDir
            val free = android.os.StatFs(dir.absolutePath).availableBytes
            val ok = com.ghostsensei.drive.core.VideoCacheSetting.fits(fileSize, free)
            if (!ok) {
                val now = System.currentTimeMillis()
                if (now - lastFallbackNotice > 60_000L) {
                    lastFallbackNotice = now
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        android.widget.Toast.makeText(com.ghostsensei.drive.Graph.app, "Phone mein jagah kam hai: poora video download nahi hoga, bada rolling buffer use ho raha hai.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
            ok
        }.getOrDefault(false)
    }

    /**
     * True when TDLib should be pointed at [readPos] again: the read position left the current window
     * (a seek, or the window was never set) or is getting close to its end. False once the window
     * already reaches the end of the file.
     */
    fun needsExtend(readPos: Long, windowStart: Long, windowEnd: Long, window: Long, fileSize: Long): Boolean {
        if (windowStart < 0 || windowEnd <= windowStart) return true
        if (readPos < windowStart || readPos > windowEnd) return true
        if (fileSize > 0 && windowEnd >= fileSize) return false
        return (windowEnd - readPos) < (window * EXTEND_WHEN_LEFT).toLong()
    }
}

/**
 * Singleton Media3 [SimpleCache] manager wrapping player streams in [CacheDataSource] so any already-played
 * segment stays cached locally on disk and rewinding takes 0 network calls and 0 loading time.
 */
@OptIn(UnstableApi::class)
object GhostStreamCache {
    @Volatile
    private var simpleCache: SimpleCache? = null
    private var cacheGeneration = Long.MIN_VALUE
    private var cacheCapBytes = -1L

    @Synchronized
    fun get(context: Context): SimpleCache {
        val generation = Graph.prefs.offlineGeneration()
        val mb = runCatching { Graph.prefs.videoCacheMb.value }.getOrDefault(com.ghostsensei.drive.core.VideoCacheSetting.DEFAULT_MB)
        SessionCachePins.pinAllWhileOpen = mb == com.ghostsensei.drive.core.VideoCacheSetting.FULL
        val wantCap = com.ghostsensei.drive.core.VideoCacheSetting.capBytes(mb)
        simpleCache?.let { if (cacheGeneration == generation && cacheCapBytes == wantCap) return it else it.release() }
        simpleCache = null
        cacheGeneration = generation
        val appCtx = context.applicationContext ?: context
        val cacheDir = File(appCtx.cacheDir, "exo_stream_cache/session-${com.ghostsensei.drive.data.AccountsStore.currentActiveId()}-${Graph.prefs.offlineGeneration()}").apply { mkdirs() }
        cacheCapBytes = wantCap
        val evictor = SessionPinningEvictor(wantCap)
        val dbProvider = StandaloneDatabaseProvider(appCtx)
        return SimpleCache(cacheDir, evictor, dbProvider).also { simpleCache = it }
    }

    /** Wraps an upstream [DataSource.Factory] in Media3 [CacheDataSource.Factory] (`SimpleCache`) for local rewind caching. */
    fun wrapFactory(context: Context, upstream: DataSource.Factory): CacheDataSource.Factory {
        val cache = get(context)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** Configures an HTTP byte-range [DefaultHttpDataSource.Factory] for 3MB–5MB chunked range requests. */
    fun createHttpDataSourceFactory(): DefaultHttpDataSource.Factory {
        return DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setDefaultRequestProperties(mapOf("Accept-Ranges" to "bytes"))
    }
}

/**
 * Media3 DataSource that plays a Telegram file WHILE it downloads (`tg://stream/<messageId>/<fileId>`),
 * with Smart Moov Atom Detection (If-Else Fallback: read first 2MB first; read last 5MB ONLY if `moov` is missing at start),
 * chunked range requests, playhead priority buffering, and local disk cache (`CacheDataSource` / `SimpleCache`) for zero-network rewind.
 */
@OptIn(UnstableApi::class)
class TdDataSource(
    private val gateway: FileStreamGateway,
    private val stallRetryMs: Long = 2_500,
    private val giveUpMs: Long = 90_000,
    private val maxChunk: Int = 1 shl 20,
    private val transferClock: () -> Long = { System.nanoTime() / 1_000_000 },
) : BaseDataSource(/* isNetwork = */ true) {

    private var uri: Uri? = null
    private var fileId = 0
    private var position = 0L
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var opened = false

    private var cache = ByteArray(0)
    private var cacheStart = 0L
    private var cacheLen = 0

    /** Offsets this source asked TDLib to download from (for tests / debugging). */
    val requestedOffsets = ArrayList<Long>()

    private var fileSize = 0L
    private var window = StreamWindow.MIN_WINDOW
    private var windowStart = -1L
    private var windowEnd = -1L
    private var allLocal = false
    private var fullBuffer = false
    private val transferProgress = ActiveTransferProgress()

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val segs = dataSpec.uri.pathSegments
        val messageId = segs.getOrNull(0)?.toLongOrNull() ?: 0L
        fileId = gateway.resolve(messageId, segs.getOrNull(1)?.toIntOrNull() ?: 0)
        if (fileId == 0) throw IOException("Telegram file not found")
        position = dataSpec.position
        val size = gateway.size(fileId)
        if (size > 0 && position > size) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        bytesRemaining = StreamMath.openLength(position, dataSpec.length, size)
        fileSize = size
        transferProgress.reset(gateway.downloadedSize(fileId), transferClock())
        val durationSec = runCatching { dataSpec.uri.getQueryParameter("d")?.toLongOrNull() }.getOrNull() ?: 0L
        window = StreamWindow.windowBytes(size, durationSec)
        fullBuffer = StreamWindow.fullBufferFor(size)
        if (!fullBuffer && size > 0 && com.ghostsensei.drive.Graph.let { runCatching { it.app }.isSuccess }) window = maxOf(window, com.ghostsensei.drive.core.VideoCacheSetting.FALLBACK_WINDOW_BYTES).coerceAtMost(StreamWindow.MAX_WINDOW)
        windowStart = -1L
        windowEnd = -1L
        allLocal = false
        cacheLen = 0

        val complete = gateway.isComplete(fileId)
        val cachedAhead = if (complete) 0L else gateway.availableFrom(fileId, position)

        // Media3's extractor requests its own index ranges. Do not synchronously read
        // and discard a second head probe here: its result never selected a fetch path.

        if (CachedRangePolicy.requestAtOpen(complete, cachedAhead)) {
            val moveAtOpen = !gateway.isFullDownload(fileId) && gateway.isDownloading(fileId) &&
                gateway.downloadOffset(fileId) != position
            request(position, force = moveAtOpen)
        } else if (cachedAhead > 0) {
            // Rewind / already-cached range: 0 network calls, 0 loading time!
            windowStart = position
            windowEnd = CachedRangePolicy.cachedEnd(position, cachedAhead, fileSize)
        }
        // v2.9.41: pin this video's start/end metadata spans for the player session (released by releaseStreams)
        SessionCachePins.register(dataSpec.uri.toString(), size)
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    /**
     * v2.9.33: true when TDLib is downloading right now from a place that does not serve [at] (further along, or back
     * behind it by more than [BUSY_HERE_BYTES]). A full download is never moved by this.
     */
    private fun movesDownload(at: Long): Boolean {
        if (gateway.isFullDownload(fileId) || !gateway.isDownloading(fileId)) return false
        val off = gateway.downloadOffset(fileId)
        return !(off in 0..at && at - off < BUSY_HERE_BYTES)
    }

    /** Retries that had to force TDLib away from another position (for tests / debugging). */
    var forcedMoves = 0
        private set

    private fun request(offset: Long, force: Boolean = false) {
        if (gateway.isFullDownload(fileId)) {
            if (fileSize <= 0) fileSize = gateway.size(fileId)
            windowStart = 0L
            windowEnd = if (fileSize > 0) fileSize else Long.MAX_VALUE
            if (!gateway.isDownloading(fileId) && !gateway.isComplete(fileId)) {
                requestedOffsets += 0L
                gateway.requestDownload(fileId, 0L, false, 0L)
            }
            return
        }
        requestedOffsets += offset
        if (force) forcedMoves++
        if (fileSize <= 0) fileSize = gateway.size(fileId)
        windowStart = offset
        if (fullBuffer && fileSize > 0) {
            // Download from here to the end of the file and keep going; no 120 s window, no pause.
            windowEnd = fileSize
            gateway.requestDownload(fileId, offset, force, 0L)
        } else {
            windowEnd = StreamWindow.windowEnd(offset, window, fileSize)
            gateway.requestDownload(fileId, offset, force, window)
        }
    }

    /** Moves TDLib's window on when the read position nears its end (cheap math; TDLib only when needed). */
    private fun extendIfNeeded() {
        if (bytesRemaining == 0L) return
        if (!StreamWindow.needsExtend(position, windowStart, windowEnd, window, fileSize)) return
        if (fileSize > 0 && position >= fileSize) return
        if (allLocal) return
        if (gateway.isFullDownload(fileId)) return
        if (gateway.isComplete(fileId)) { allLocal = true; return }
        val cachedAhead = gateway.availableFrom(fileId, position)
        if (cachedAhead >= (window * StreamWindow.EXTEND_WHEN_LEFT).toLong()) {
            windowStart = position
            windowEnd = CachedRangePolicy.cachedEnd(position, cachedAhead, fileSize)
            return
        }
        val activeOffset = gateway.downloadOffset(fileId)
        val active = gateway.isDownloading(fileId)
        val usefulActiveRange = active && cachedAhead > 0 && activeOffset in 0..position
        if (usefulActiveRange && transferProgress.progressing(gateway.downloadedSize(fileId), transferClock())) {
            // The old 2.9.7 player extends a live window using a plain request, without
            // canceling useful transfer work. Keep that behavior and ask early, while
            // bytes remain cached. If TDLib ignores it and stalls, the normal forced
            // takeover below/fill() still applies. Offline owners were checked above.
            request(position, force = false)
            return
        }
        val moveActiveWindow = active && activeOffset >= 0L && activeOffset != position
        request(position, force = moveActiveWindow)
        transferProgress.reset(gateway.downloadedSize(fileId), transferClock())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        if (position < cacheStart || position >= cacheStart + cacheLen) {
            if (!fill()) return C.RESULT_END_OF_INPUT
        }
        val inCache = (cacheStart + cacheLen - position).toInt()
        var n = minOf(length, inCache)
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) n = minOf(n.toLong(), bytesRemaining).toInt()
        System.arraycopy(cache, (position - cacheStart).toInt(), buffer, offset, n)
        position += n
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= n
        bytesTransferred(n)
        extendIfNeeded()
        return n
    }

    private fun fill(): Boolean {
        var counted = false
        try { return fillLoop { if (!counted) { counted = true; StreamWait.enter() } } }
        finally { if (counted) StreamWait.leave() }
    }

    private fun fillLoop(onNetworkWait: () -> Unit): Boolean {
        var lastAliveAt = System.currentTimeMillis()
        var waitingSince = lastAliveAt
        var lastRetryAt = lastAliveAt
        var lastDownloaded = gateway.downloadedSize(fileId)
        var readFailures = 0
        var lastReadError: Throwable? = null
        var lastMoveAt = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val available = gateway.availableFrom(fileId, position)
            if (available > 0) {
                val n = StreamMath.chunkToRead(available, bytesRemaining, maxChunk)
                val data = try {
                    gateway.read(fileId, position, n)
                } catch (e: InterruptedIOException) {
                    throw e
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                } catch (e: Exception) {
                    lastReadError = e
                    null
                }
                if (data != null && data.isNotEmpty()) {
                    cache = if (data.size > n) data.copyOf(n) else data
                    cacheStart = position
                    cacheLen = cache.size
                    readFailures = 0
                    return true
                }
                readFailures++
                readFailuresTotal++
                val now = System.currentTimeMillis()
                if (now - lastRetryAt >= READ_RETRY_MS) {
                    request(position, force = !gateway.isFullDownload(fileId))
                    lastRetryAt = now
                }
                if (now - waitingSince >= giveUpMs && now - lastAliveAt >= giveUpMs) {
                    throw IOException(StreamText.READ_FAILED + " at $position", lastReadError)
                }
                awaitQuietly(READ_RETRY_MS)
                continue
            }
            val size = gateway.size(fileId)
            if (size > 0 && position >= size) return false
            onNetworkWait()
            if (gateway.isComplete(fileId)) {
                if (size <= 0) return false
                allLocal = false
            }
            val now = System.currentTimeMillis()
            val downloaded = gateway.downloadedSize(fileId)
            if (downloaded > lastDownloaded) { lastDownloaded = downloaded; lastAliveAt = now }
            if (now - lastAliveAt >= giveUpMs && now - waitingSince >= giveUpMs) {
                throw IOException("No data from Telegram for ${giveUpMs / 1000}s (internet?)")
            }
            if (now - lastMoveAt >= MOVE_GUARD_MS && movesDownload(position)) {
                request(position, force = true)
                lastMoveAt = now
                lastRetryAt = now
            }
            if (now - lastMoveAt >= MOVE_GUARD_MS && !gateway.isFullDownload(fileId) && !gateway.isDownloading(fileId) &&
                !gateway.isComplete(fileId) && (position < windowStart || position >= windowEnd)) {
                request(position)
                lastMoveAt = now
                lastRetryAt = now
            } else if (gateway.isFullDownload(fileId)) {
                // v2.9.46: the playhead jumped far from the full download's frontier (a seek, or a
                // non-faststart tail probe): move the whole-file download to the playhead instead of
                // starving until the frontier arrives - TDLib keeps every part it already has.
                val frontier = gateway.downloadOffset(fileId)
                if (now - lastMoveAt >= MOVE_GUARD_MS && gateway.isDownloading(fileId) && frontier >= 0L &&
                    kotlin.math.abs(position - frontier) > FULL_FOLLOW_GAP_BYTES) {
                    gateway.moveFullDownload(fileId, position)
                    lastMoveAt = now
                    lastRetryAt = now
                } else if (now - lastRetryAt >= stallRetryMs) {
                    request(position)
                    lastRetryAt = now
                }
            } else if (now - lastRetryAt >= stallRetryMs) {
                val off = gateway.downloadOffset(fileId)
                val downloading = gateway.isDownloading(fileId)
                val busyHere = downloading && off in 0..position && position - off < BUSY_HERE_BYTES
                if (!busyHere) request(position, force = downloading)
                lastRetryAt = now
            }
            awaitQuietly(100)
        }
    }

    /** Failed / empty TDLib reads that were waited out instead of failing the load (for tests / debugging). */
    var readFailuresTotal = 0
        private set

    private fun awaitQuietly(ms: Long) {
        try {
            gateway.awaitChange(fileId, ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        cacheLen = 0
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val gateway: FileStreamGateway) : DataSource.Factory {
        override fun createDataSource(): DataSource = TdDataSource(gateway)
    }

    companion object {
        /** TDLib working within this many bytes before the playhead counts as "on it" (no re-request). */
        const val BUSY_HERE_BYTES = 2L * 1024 * 1024
        /** v2.9.33: shortest gap between two forced moves of TDLib to the playhead. */
        const val MOVE_GUARD_MS = 400L
        /** v2.9.17: pause between attempts after a failed / empty TDLib read. */
        const val READ_RETRY_MS = 400L
        /** v2.9.46: playhead this far from a whole-file download's frontier = a jump: move the download, don't wait. */
        const val FULL_FOLLOW_GAP_BYTES = 16L * 1024 * 1024

        private val moovStatusByFile = ConcurrentHashMap<Int, Mp4Faststart.MoovStatus>()

        /** [durationSec] (optional) sizes the download window by the video's bitrate. */
        fun buildUri(messageId: Long, fileId: Int, durationSec: Int = 0): Uri =
            Uri.parse(if (durationSec > 0) "tg://stream/$messageId/$fileId?d=$durationSec" else "tg://stream/$messageId/$fileId")

        /**
         * Smart Moov Atom Detection (If-Else Fallback):
         * Reads the first 2MB first—if the `moov` atom is at the start (web-optimized 2GB files), returns [Mp4Faststart.MoovStatus.AT_START]
         * so playback starts immediately from the head without tail-reading.
         * ONLY if the index is missing at the start (unoptimized 500MB files or split files), returns [Mp4Faststart.MoovStatus.AT_TAIL_NEEDED]
         * so an HTTP / Telegram byte-range request for the last 5MB is used to parse the index.
         */
        fun detectMoovSmart(gateway: FileStreamGateway, fileId: Int, fileSize: Long): Mp4Faststart.MoovStatus {
            moovStatusByFile[fileId]?.let { cached ->
                if (cached != Mp4Faststart.MoovStatus.UNKNOWN) return cached
            }
            val headAvail = if (gateway.isComplete(fileId)) minOf(fileSize, StreamWindow.MOOV_HEAD_CHECK_BYTES) else gateway.availableFrom(fileId, 0L)
            if (headAvail < 64L) return Mp4Faststart.MoovStatus.UNKNOWN
            val toInspect = minOf(headAvail, StreamWindow.MOOV_HEAD_CHECK_BYTES, 256L * 1024L).toInt()
            val headBytes = runCatching { gateway.read(fileId, 0L, toInspect) }.getOrNull() ?: return Mp4Faststart.MoovStatus.UNKNOWN
            val status = Mp4Faststart.detectMoovInHead(headBytes, fileSize)
            if (status != Mp4Faststart.MoovStatus.UNKNOWN) {
                moovStatusByFile[fileId] = status
            }
            return status
        }

        // Buffer & Playhead Priority Configuration:
        // minBuffer = 15,000ms, maxBuffer = 120,000ms (v2.9.48: 2-minute target, was 45s), START_BUFFER_MS = 0 (immediate playhead priority),
        // REBUFFER_MS = 1,000, BACK_BUFFER_MS = 45,000 (plus SimpleCache on disk for zero-network rewind).
        const val MIN_BUFFER_MS = 15_000
        const val MAX_BUFFER_MS = 120_000
        const val START_BUFFER_MS = 0
        const val REBUFFER_MS = 1_000
        const val BACK_BUFFER_MS = 45_000

        /**
         * Configures [DefaultLoadControl] with `minBuffer = 15,000ms`, `maxBuffer = 120,000ms`,
         * immediate playhead priority (`START_BUFFER_MS = 0`, `prioritizeTimeOverSizeThresholds = true`),
         * and 45s back-buffer alongside [CacheDataSource] (`SimpleCache`).
         */
        fun createLoadControl(): LoadControl =
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, START_BUFFER_MS, REBUFFER_MS)
                .setTargetBufferBytes(C.LENGTH_UNSET)
                .setPrioritizeTimeOverSizeThresholds(true)
                .setBackBuffer(BACK_BUFFER_MS, false)
                .build()

        /** Wraps a player [DataSource.Factory] in Media3 [CacheDataSource] ([SimpleCache]) for local disk rewind caching. */
        fun createCachingDataSourceFactory(context: Context, upstream: DataSource.Factory): DataSource.Factory =
            GhostStreamCache.wrapFactory(context, upstream)

        /** A slow or flaky net shouldn't end playback: retry a stalled load up to 10 times. */
        fun loadErrorPolicy(): DefaultLoadErrorHandlingPolicy = StreamLoadErrorPolicy(10)
    }
}

/** v2.9.17: user-facing / log words of the stream layer. */
object StreamText {
    const val READ_FAILED = "Telegram could not hand over the downloaded bytes"
}

/**
 * v2.9.17: Media3's default policy gives up AT ONCE on an "unexpected" (non-IO) loader exception and never retries it.
 * For a Telegram stream every load error is worth the same patient retries (1 s, 2 s … 5 s), so an unexpected one is
 * retried like an IO error. Parser errors (a truly broken file) still fail fast.
 */
@OptIn(UnstableApi::class)
class StreamLoadErrorPolicy(minRetries: Int) : DefaultLoadErrorHandlingPolicy(minRetries) {
    override fun getRetryDelayMsFor(loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = loadErrorInfo.exception
        if (e is androidx.media3.exoplayer.upstream.Loader.UnexpectedLoaderException) {
            return minOf((loadErrorInfo.errorCount - 1L) * 1000L, 5000L).coerceAtLeast(500L)
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}
