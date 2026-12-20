package com.ghostsensei.drive.player

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * v2.9.46 (Shakti: lagatar skip karte waqt aage ke actual frames dikhe): while a double-tap skip burst
 * runs, fetches the LATEST skip target's frame offscreen - throttled ([SkipPreview.FETCH_MIN_INTERVAL_MS]),
 * one fetch at a time, stale targets dropped by generation - so the picture follows his taps BEFORE the
 * single final seek lands. Best-effort: if no frame arrives in [SkipPreview.FETCH_BUDGET_MS], the
 * seekbar's time text (already shown) remains the only preview and nothing breaks.
 *
 * TDLib serves ONE download window per file: a fetch moves that window to the target. The playing video
 * keeps running from the player's own already-buffered seconds during the burst; the commit path
 * (PlayerScreen) resumes the whole-file download right after the final seek.
 */
class SkipPreviewFetcher(
    private val scope: CoroutineScope,
    private val gateway: TdFileGateway,
) {
    private data class Req(val gen: Long, val fileId: Int, val targetMs: Long, val durationMs: Long, val fileSize: Long)

    private val gen = AtomicLong(0)
    @Volatile private var latest: Req? = null
    @Volatile private var lastFetchStartAt = -1L
    private var worker: Job? = null

    /** A decoded preview frame, tagged with the file it came from so a stale frame can never be shown over another video. */
    data class Frame(val fileId: Int, val targetMs: Long, val bitmap: Bitmap)

    private val _frames = MutableStateFlow<Frame?>(null)

    /** The newest preview frame that is still current; null after [clear]. */
    val frames: StateFlow<Frame?> = _frames

    /** The skip target moved: remember it as the newest; a running fetch for an older target is dropped. */
    fun onTarget(fileId: Int, targetMs: Long, durationMs: Long, fileSize: Long) {
        if (fileId <= 0 || targetMs < 0) return
        latest = Req(gen.incrementAndGet(), fileId, targetMs, durationMs, fileSize)
        if (worker?.isActive != true) {
            worker = scope.launch(Dispatchers.IO) { run() }
        }
    }

    /** Burst committed or cancelled: forget the target, invalidate any fetch in flight, drop the frame. */
    fun clear() {
        latest = null
        gen.incrementAndGet()
        _frames.value = null
    }

    fun close() {
        clear()
        worker?.cancel()
        worker = null
    }

    private suspend fun run() {
        var lastGen = -1L
        while (true) {
            val req = latest ?: return
            if (req.gen == lastGen) return
            val now = System.currentTimeMillis()
            if (!SkipPreview.mayStartFetch(inFlight = false, lastFetchStartAt = lastFetchStartAt, now = now)) {
                delay(SkipPreview.FETCH_MIN_INTERVAL_MS)
                continue
            }
            lastGen = req.gen
            fetch(req)
        }
    }

    private suspend fun fetch(req: Req) {
        lastFetchStartAt = System.currentTimeMillis()
        val byteTarget = SkipPreview.byteTarget(req.targetMs, req.durationMs, req.fileSize)
        // Move TDLib's single window to the target (playback continues from its own buffer meanwhile).
        runCatching { gateway.requestDownload(req.fileId, byteTarget, true, SkipPreview.PREVIEW_WINDOW_BYTES) }
        val deadline = System.currentTimeMillis() + SkipPreview.FETCH_BUDGET_MS
        while (System.currentTimeMillis() < deadline) {
            if (!SkipPreview.isCurrent(req.gen, gen.get())) return
            if (gateway.availableFrom(req.fileId, byteTarget) >= SkipPreview.MIN_FRAME_BYTES) break
            delay(250L)
        }
        if (!SkipPreview.isCurrent(req.gen, gen.get())) return
        if (gateway.availableFrom(req.fileId, byteTarget) <= 0L) return
        val bmp = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(GatewayMediaDataSource(gateway, req.fileId))
                retriever.getFrameAtTime(req.targetMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()
        if (bmp != null && SkipPreview.isCurrent(req.gen, gen.get())) {
            _frames.value = Frame(req.fileId, req.targetMs, bmp)
        }
    }
}

/**
 * Presents a Telegram file to [MediaMetadataRetriever] through [TdFileGateway]: only parts already on the
 * phone are served (the fetcher arranged the target window; the head is prefetched at open). An unavailable
 * range reports end-of-data instead of throwing, so a half-arrived window fails soft (no preview, no crash).
 */
class GatewayMediaDataSource(
    private val gateway: TdFileGateway,
    private val fileId: Int,
) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size <= 0) return 0
        val available = gateway.availableFrom(fileId, position)
        if (available <= 0L) return -1
        val n = minOf(size.toLong(), available).toInt()
        val data = runCatching { gateway.read(fileId, position, n) }.getOrNull() ?: return -1
        if (data.isEmpty()) return -1
        System.arraycopy(data, 0, buffer, offset, data.size)
        return data.size
    }

    override fun getSize(): Long = gateway.size(fileId)

    override fun close() {}
}
