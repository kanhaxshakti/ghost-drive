package com.ghostsensei.drive.player

import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.PlaybackGate
import com.ghostsensei.drive.td.TdClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * TDLib side of live play: follows `updateFile` for the files being streamed, answers byte-range queries,
 * and supports background folder head pre-fetching (first 2–3 MB of visible videos) for instant tap-to-play.
 */
class TdFileGateway(
    private val tdOrNull: TdClient?,
    scope: CoroutineScope,
    private val onReadError: (String, Int) -> Unit = { _, _ -> },
    private val diagnostics: StreamDiagnostics? = null,
) : FileStreamGateway {

    companion object {
        /** Pre-fetch head size (2.5 MB, within the 2–3 MB target) when a folder or video list opens. */
        const val FOLDER_PREFETCH_BYTES: Long = 2_560_000L // ~2.5 MB
        const val MIN_PREFETCH_BYTES: Long = 2L * 1024 * 1024
        const val MAX_PREFETCH_BYTES: Long = 3L * 1024 * 1024

        /** Delay before a stopped whole-file stream is resumed from 0, so seek moves/closes win the race. */
        private const val BACKFILL_RECHECK_MS: Long = 750L

        private val prefetchedFiles: MutableSet<Int> = Collections.synchronizedSet(LinkedHashSet())

        /**
         * Pre-fetches the first 2–3 MB of a visible video in the background when a folder/video list opens,
         * yielding immediately if a video player is actively streaming ([PlaybackGate]).
         */
        suspend fun prefetchVideoHead(fileId: Int, fileSize: Long = 0L, bytes: Long = FOLDER_PREFETCH_BYTES) = withContext(Dispatchers.IO) {
            if (fileId <= 0 || !PlaybackGate.backgroundMayDownload(com.ghostsensei.drive.ai.PlayerBus.openItemId)) return@withContext
            val client = Graph.td.value ?: return@withContext
            runCatching {
                val targetBytes = bytes.coerceIn(MIN_PREFETCH_BYTES, MAX_PREFETCH_BYTES)
                    .let { if (fileSize in 1 until it) fileSize else it }
                val f = client.send<TdApi.File>(TdApi.GetFile(fileId))
                if (f.local?.isDownloadingCompleted == true) {
                    prefetchedFiles.add(fileId)
                    return@withContext
                }
                val prefix = client.send<TdApi.FileDownloadedPrefixSize>(TdApi.GetFileDownloadedPrefixSize(fileId, 0L)).size
                if (prefix >= targetBytes) {
                    prefetchedFiles.add(fileId)
                    return@withContext
                }
                if (!PlaybackGate.backgroundMayDownload(com.ghostsensei.drive.ai.PlayerBus.openItemId)) return@withContext
                // Lower priority (8) than active playback (32) so active playback always has first priority
                client.fullDownloads.guard(fileId) {
                    val now = client.send<TdApi.File>(TdApi.GetFile(fileId))
                    if (!client.fullDownloads.active(fileId) && now.local?.isDownloadingActive != true &&
                        now.local?.isDownloadingCompleted != true &&
                        PlaybackGate.backgroundMayDownload(com.ghostsensei.drive.ai.PlayerBus.openItemId)) {
                        client.send<TdApi.File>(TdApi.DownloadFile(fileId, 8, 0L, targetBytes, false))
                    }
                }
                prefetchedFiles.add(fileId)
            }
        }
    }

    /** v2.9.17: null for a phone file opened from another app (no Telegram needed); every TDLib call then fails softly. */
    private val td: TdClient get() = tdOrNull ?: throw com.ghostsensei.drive.td.TdException(0, "Telegram not connected")
    private val files = ConcurrentHashMap<Int, TdApi.File>()
    private val lock = Object()
    private val gatewayScope: CoroutineScope = scope
    /** v2.9.47: downloaded size at the last backfill resume, per file - the retry budget (see FullDownloadResume). */
    private val backfillProgress = ConcurrentHashMap<Int, Long>()

    private val job: Job = scope.launch {
        tdOrNull?.updates?.collect { u ->
            if (u is TdApi.UpdateFile) {
                val prev = files[u.file.id]
                files[u.file.id] = u.file
                diagnostics?.progress(u.file.id, u.file.local?.downloadedSize ?: 0)
                resumeFullDownloadBackfill(prev, u.file)
                synchronized(lock) { lock.notifyAll() }
            }
        }
    }

    override fun resolve(messageId: Long, fileId: Int): Int {
        if (fileId != 0 && file(fileId) != null) {
            diagnostics?.track(fileId, files[fileId]?.local?.downloadedSize ?: 0)
            return fileId
        }
        if (messageId == 0L) return fileId
        return runCatching {
            runBlocking {
                Graph.repo.refreshItem(messageId)?.fileId
            }
        }.getOrNull()?.also { diagnostics?.track(it, file(it)?.local?.downloadedSize ?: 0) } ?: fileId
    }

    private fun file(fileId: Int): TdApi.File? = (files[fileId] ?: runCatching {
        runBlocking { td.send(TdApi.GetFile(fileId)) }
    }.getOrNull()?.also { files[fileId] = it })?.let { healed(it) }

    /**
     * v2.7: a file uploaded from this phone points at the upload's temp copy, which is deleted after the upload —
     * TDLib may still call it "downloaded", and playing it right away gave a black screen. A "complete" file whose
     * local path is gone is asked for again (TDLib re-checks; only a small first window, the player asks for the rest).
     */
    private fun healed(f: TdApi.File): TdApi.File {
        val l = f.local ?: return f
        if (!com.ghostsensei.drive.core.UploadVisibility.localCopyGone(l.isDownloadingCompleted, l.path) { java.io.File(it).exists() }) return f
        val fresh = runCatching { runBlocking { td.send(TdApi.DownloadFile(f.id, 32, 0, StreamWindow.MIN_WINDOW, false)) } }.getOrNull() ?: return f
        files[f.id] = fresh
        return fresh
    }

    private fun completeNow(fileId: Int): Boolean = file(fileId)?.local?.isDownloadingCompleted == true

    override fun requestDownload(fileId: Int, offset: Long, force: Boolean, limit: Long) {
        val began = System.nanoTime()
        diagnostics?.request(offset, limit, force, tdOrNull?.fullDownloads?.active(fileId) == true || fileId in full)
        try { runBlocking {
            if (tdOrNull == null) return@runBlocking
            td.fullDownloads.guard(fileId) {
                // Offline save / another full-file reader owns this same TDLib request.
                // Do not cancel it or turn it back into a small playback window.
                if (td.fullDownloads.active(fileId)) {
                    if (!isDownloading(fileId) && !completeNow(fileId))
                        runCatching { td.send(TdApi.DownloadFile(fileId, 32, 0, 0, false)) }.onFailure { reportReadError("download", it) }.getOrNull()?.let { files[fileId] = it }
                } else {
                    if (force) runCatching { td.send(TdApi.CancelDownloadFile(fileId, false)) }
                    runCatching { td.send(TdApi.DownloadFile(fileId, 32, offset, limit.coerceAtLeast(0L), false)) }.onFailure { reportReadError("download", it) }.getOrNull()?.let { files[fileId] = it }
                }
            }
        } } finally { diagnostics?.requestReturned((System.nanoTime() - began) / 1_000_000) }
    }

    override fun availableFrom(fileId: Int, offset: Long): Long {
        val began = System.nanoTime()
        val available = availableFromInternal(fileId, offset)
        diagnostics?.available(offset, available, (System.nanoTime() - began) / 1_000_000)
        return available
    }

    private fun availableFromInternal(fileId: Int, offset: Long): Long {
        val f = files[fileId]?.let { healed(it) }
        if (f?.local?.isDownloadingCompleted == true) {
            val size = if (f.size > 0) f.size else f.expectedSize
            return (size - offset).coerceAtLeast(0)
        }
        return runCatching { runBlocking { td.send(TdApi.GetFileDownloadedPrefixSize(fileId, offset)) }.size }.onFailure { reportReadError("prefix", it) }.getOrDefault(0L)
    }

    /**
     * v2.9.17: TDLib's error comes back as an IOException (it used to escape as a plain TdException, which Media3
     * treats as "unexpected" and never retries — one TDLib hiccup ended playback with ERROR_CODE_*).
     */
    override fun read(fileId: Int, offset: Long, count: Int): ByteArray {
        val began = System.nanoTime()
        val data = readInternal(fileId, offset, count)
        diagnostics?.read(data.size, (System.nanoTime() - began) / 1_000_000)
        return data
    }

    private fun reportReadError(operation: String, error: Throwable) {
        val code = (error as? com.ghostsensei.drive.td.TdException)?.code ?: 0
        onReadError(operation, code)
        diagnostics?.error(code)
    }

    private fun readInternal(fileId: Int, offset: Long, count: Int): ByteArray {
        // The data source has already checked GetFileDownloadedPrefixSize for this exact range.
        // Prefer direct cache reads, as TDLib recommends; retain ReadFilePart for inaccessible cache paths.
        LocalRangeRead.readConfirmed(files[fileId]?.local?.path, offset, count)?.let { return it }
        return try {
            runBlocking { td.send(TdApi.ReadFilePart(fileId, offset, count.toLong())) }.data ?: ByteArray(0)
        } catch (e: com.ghostsensei.drive.td.TdException) {
            throw java.io.IOException("Telegram read failed (${e.code}): ${e.message}", e)
        }
    }

    override fun size(fileId: Int): Long = file(fileId)?.let { if (it.size > 0) it.size else it.expectedSize } ?: 0L

    override fun isComplete(fileId: Int): Boolean = completeNow(fileId)

    override fun isDownloading(fileId: Int): Boolean = files[fileId]?.local?.isDownloadingActive == true

    override fun downloadOffset(fileId: Int): Long = files[fileId]?.local?.downloadOffset ?: -1L

    override fun downloadedSize(fileId: Int): Long = files[fileId]?.local?.downloadedSize ?: 0L

    override fun awaitChange(fileId: Int, timeoutMs: Long) {
        synchronized(lock) { lock.wait(timeoutMs) }
    }

    /**
     * v2.9.43 (Kanha: "shuru ke 10 MB pehle"): starts pulling the first 10 MB at play open and returns at once -
     * it never delays prepare. The extractor sniffs the head from offset 0 anyway, so this one TDLib window serves
     * both the metadata probe and the start of playback (TDLib serves a single user download window per file -
     * FileManager cancels a pending request whose offset/limit differ - so a parallel head fetch is impossible, and
     * a blocking one added up to 30 s of startup). Already-downloaded ranges survive in TDLib's bitmask.
     * No-op when the file is already fully local or a whole-file download owns it.
     */
    fun prefetchHead10(fileId: Int) {
        if (fileId <= 0 || tdOrNull == null) return
        if (isComplete(fileId) || tdOrNull.fullDownloads.active(fileId)) return
        val size = size(fileId)
        if (size <= 0L) return
        requestDownload(fileId, 0L, false, minOf(10L * 1024 * 1024, size))
    }

    // v2.9.5 "Download karke chalao": files being downloaded whole (offset 0, no limit)
    private val full: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    override fun isFullDownload(fileId: Int): Boolean = fileId in full || tdOrNull?.fullDownloads?.active(fileId) == true

    /** Downloads the whole file from the start into TDLib's cache (as a normal download; nothing is deleted in Telegram). */
    fun startFullDownload(fileId: Int) {
        if (fileId == 0) return
        full += fileId
        backfillProgress -= fileId // user action: fresh retry budget
        if (completeNow(fileId)) return
        // v2.9.46: an identical (0, whole-file) download already running must not be cancelled and restarted.
        if (isDownloading(fileId) && downloadOffset(fileId) == 0L) return
        requestDownload(fileId, 0L, force = true, limit = 0L)
    }

    /**
     * v2.9.46: restarts a PLAYER-owned whole-file download at [offset] (the playhead jumped: a seek or a tail
     * probe). Downloads owned by offline save / other full-file readers are never moved (the request guard).
     */
    override fun moveFullDownload(fileId: Int, offset: Long) {
        if (fileId !in full) return
        backfillProgress -= fileId // a seek is a user action: fresh retry budget
        requestDownload(fileId, offset.coerceAtLeast(0L), force = true, limit = 0L)
    }

    fun stopFullDownload(fileId: Int) { full -= fileId; backfillProgress -= fileId }

    fun stopAllFullDownloads() { full.clear(); backfillProgress.clear() }

    /** Bytes of [fileId] on the phone so far (for MB / speed in the player), from TDLib's updateFile. */
    fun downloadedNow(fileId: Int): Long {
        val f = files[fileId] ?: return 0L
        val l = f.local ?: return 0L
        return if (l.isDownloadingCompleted) (if (f.size > 0) f.size else f.expectedSize) else l.downloadedSize
    }

    /**
     * v2.9.47 (Shakti: "full download ho jaega"): whole-file backfill after a seek moved the download window
     * forward (rule in [com.ghostsensei.drive.core.FullDownloadResume]). A stop edge only SCHEDULES a resume;
     * the delayed re-check skips it when the stop came from a seek move or a player close (the new request is
     * active or the file left the full set by then), so playback and close-cancel behave exactly as before.
     */
    private fun resumeFullDownloadBackfill(prev: TdApi.File?, f: TdApi.File) {
        val l = f.local ?: return
        if (!com.ghostsensei.drive.core.FullDownloadResume.shouldResumeFromStart(
                f.id in full, prev?.local?.isDownloadingActive == true, l.isDownloadingActive, l.isDownloadingCompleted)) return
        gatewayScope.launch(Dispatchers.IO) {
            delay(BACKFILL_RECHECK_MS)
            val cur = files[f.id]?.local ?: return@launch
            runCatching {
                if (com.ghostsensei.drive.core.FullDownloadResume.shouldConfirmResume(
                        f.id in full, cur.isDownloadingActive, cur.isDownloadingCompleted) &&
                    com.ghostsensei.drive.core.FullDownloadResume.madeProgress(backfillProgress[f.id], cur.downloadedSize)) {
                    backfillProgress[f.id] = cur.downloadedSize
                    requestDownload(f.id, 0L, force = false, limit = 0L)
                }
            }
        }
    }

    fun close() { job.cancel() }
}
