package com.ghostsensei.drive.ai

import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.Log
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.MediaInfoEntity
import com.ghostsensei.drive.td.TdClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v2.5: reads the real duration and resolution of videos/photos uploaded as documents (Telegram only stores a
 * thumbnail size for those). On upload it reads the local file; for files already in the drive it reads just the
 * file's header/index over TDLib (random access — a few KB to a few MB, never the whole file) in the background.
 */
object MediaProbe {
    private const val TAG = "GhostDrive"
    private val running = AtomicBoolean(false)
    /** messageId → facts, kept in memory for the AI engine */
    val facts = MutableStateFlow<Map<Long, MediaFacts>>(emptyMap())
    @Volatile private var loaded = false

    suspend fun load(): Map<Long, MediaFacts> {
        if (!loaded) {
            val rows = runCatching { Graph.repo.dao.allMediaInfo() }.getOrDefault(emptyList())
            facts.value = rows.filter { it.ok }.associate { it.messageId to MediaFacts(it.width, it.height, it.durationSec) }
            failed.clear(); rows.filter { !it.ok }.forEach { failed[it.messageId] = it.probedAt }
            loaded = true
        }
        return facts.value
    }

    private val failed = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    private suspend fun save(id: Long, f: MediaFacts?) {
        val ok = f != null && (f.width > 0 || f.durationSec > 0)
        Graph.repo.dao.upsertMediaInfo(MediaInfoEntity(id, f?.width ?: 0, f?.height ?: 0, f?.durationSec ?: 0, ok, System.currentTimeMillis()))
        if (ok) facts.value = facts.value + (id to f!!) else failed[id] = System.currentTimeMillis()
    }

    /** Upload path: the file is on the phone, read it directly. */
    suspend fun recordLocal(messageId: Long, file: File, mime: String) {
        val f = runCatching { probeLocal(file, mime) }.getOrNull() ?: return
        runCatching { load(); save(messageId, f) }
    }

    fun probeLocal(file: File, mime: String): MediaFacts? {
        if (mime.startsWith("image/")) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, o)
            return if (o.outWidth > 0) MediaFacts(o.outWidth, o.outHeight, 0) else null
        }
        val r = MediaMetadataRetriever()
        return try { r.setDataSource(file.absolutePath); read(r) } finally { runCatching { r.release() } }
    }

    private fun read(r: MediaMetadataRetriever): MediaFacts? {
        val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
        if (dur <= 0 && w <= 0) return null
        return MediaFacts(w, h, ((dur + 500) / 1000).toInt())
    }

    private fun wanted(i: ItemEntity, have: Map<Long, MediaFacts>): Boolean {
        if (i.messageId in have || i.caption.contains("#gd-rendition")) return false
        failed[i.messageId]?.let { if (System.currentTimeMillis() - it < 24 * 3600_000L) return false }
        return when (i.kind) {
            "VIDEO" -> i.duration <= 0
            "AUDIO" -> i.duration <= 0
            "IMAGE" -> i.width <= 0 || maxOf(i.width, i.height) <= 320 && i.size >= 60_000
            else -> false
        }
    }

    /** How many drive files still miss facts. */
    suspend fun missingCount(items: List<ItemEntity>): Int { val have = load(); return items.count { wanted(it, have) } }

    /** Background scan of files that miss facts ([only] first when given). Safe to call often. */
    private fun batteryLow(): Boolean = runCatching {
        val bm = Graph.app.getSystemService(android.os.BatteryManager::class.java) ?: return false
        !bm.isCharging && bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..20
    }.getOrDefault(false)

    fun scan(only: List<Long> = emptyList(), withImages: Boolean = only.isNotEmpty()) {
        // v2.6 battery: the automatic after-sync scan waits while the battery is low and not charging
        // (a scan the user's question needs still runs right away)
        if (only.isEmpty() && batteryLow()) return
        if (!running.compareAndSet(false, true)) return
        Graph.scope.launch {
            try {
                val have = load()
                val c = Graph.td.value ?: return@launch
                val all = Graph.repo.dao.allItemsNow().filter { wanted(it, have) && (withImages || it.kind != "IMAGE" || it.messageId in only) }
                val first = all.filter { it.messageId in only }
                val queue = first + (all - first.toSet()).sortedByDescending { it.size }
                for (i in queue) {
                    if (PlayerBus.openItemId != 0L) break // never compete with live playback
                    val f = runCatching { probeRemote(c, i) }.onFailure { Log.w(TAG, "probe ${i.messageId}", it) }.getOrNull()
                    save(i.messageId, f)
                }
            } finally { running.set(false) }
        }
    }

    private suspend fun probeRemote(c: TdClient, i: ItemEntity): MediaFacts? {
        // v2.9.30: no background download while a video is open (the active file gets the bandwidth)
        if (!PlaybackGate.backgroundMayDownload(PlayerBus.openItemId)) return null
        val fresh = Graph.repo.refreshItem(i.messageId) ?: i
        val fileId = fresh.fileId
        val before = runCatching { c.send(TdApi.GetFile(fileId)) }.getOrNull() ?: return null
        val size = if (before.size > 0) before.size else before.expectedSize
        if (size <= 0) return null
        val wasComplete = before.local?.isDownloadingCompleted == true
        if (wasComplete && before.local.path.isNotBlank()) return probeLocal(File(before.local.path), fresh.mime)
        if (c.fullDownloads.active(fileId) || Graph.prefs.isPermanentDownload(i.messageId, fileId)) return null
        val src = TdRangeSource(c, fileId, size, deadlineMs = System.currentTimeMillis() + 40_000,
            abortWhen = { !PlaybackGate.backgroundMayDownload(PlayerBus.openItemId) || c.fullDownloads.active(fileId) })
        return try {
            if (i.kind == "IMAGE") {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(src.stream(), null, o)
                if (o.outWidth > 0) MediaFacts(o.outWidth, o.outHeight, 0) else null
            } else {
                val r = MediaMetadataRetriever()
                try { r.setDataSource(src); read(r) } finally { runCatching { r.release() } }
            }
        } finally {
            // v2.9.30: never cancel or delete the download of the file being played (same TDLib file)
            c.fullDownloads.guard(fileId) {
                if (PlaybackGate.probeMayCancelOwnFile(PlayerBus.openItemId, i.messageId) &&
                    !c.fullDownloads.active(fileId) && !Graph.prefs.isPermanentDownload(i.messageId, fileId)) {
                    runCatching { c.send(TdApi.CancelDownloadFile(fileId, false)) }
                    if (!wasComplete) runCatching { c.send(TdApi.DeleteFile(fileId)) }
                }
            }
        }
    }

    /** Frames at the given fractions of a video, read by random access (only the parts around those frames). */
    suspend fun frames(i: ItemEntity, at: List<Double>): List<Pair<Double, android.graphics.Bitmap>> {
        val c = Graph.td.value ?: return emptyList()
        val fresh = Graph.repo.refreshItem(i.messageId) ?: i
        val fileId = fresh.fileId
        val before = runCatching { c.send(TdApi.GetFile(fileId)) }.getOrNull() ?: return emptyList()
        val size = if (before.size > 0) before.size else before.expectedSize
        val wasComplete = before.local?.isDownloadingCompleted == true
        val r = MediaMetadataRetriever()
        val out = ArrayList<Pair<Double, android.graphics.Bitmap>>()
        try {
            if (wasComplete && before.local.path.isNotBlank()) r.setDataSource(before.local.path)
            else r.setDataSource(TdRangeSource(c, fileId, size, deadlineMs = System.currentTimeMillis() + 30_000))
            val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (durMs <= 0) return out
            for (f in at) {
                val bmp = runCatching {
                    if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime((durMs * f * 1000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 512, 512)
                    else r.getFrameAtTime((durMs * f * 1000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: continue
                out.add(f to bmp)
            }
        } catch (e: Exception) {
            Log.w(TAG, "frames", e)
        } finally {
            runCatching { r.release() }
            c.fullDownloads.guard(fileId) {
                if (!wasComplete && !c.fullDownloads.active(fileId) && !Graph.prefs.isPermanentDownload(i.messageId, fileId)) {
                    runCatching { c.send(TdApi.CancelDownloadFile(fileId, false)) }
                    runCatching { c.send(TdApi.DeleteFile(fileId)) }
                }
            }
        }
        return out
    }

    /** Random-access reads of a Telegram file: asks TDLib for the part at an offset, waits for it, reads it. */
    private class TdRangeSource(private val c: TdClient, private val fileId: Int, private val total: Long, private val deadlineMs: Long,
                                private val abortWhen: () -> Boolean = { false }) : MediaDataSource() {
        private var requested = -1L

        override fun getSize(): Long = total

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= total) return -1
            if (size == 0) return 0
            // v2.9.30: a video opened while this probe runs gets the bandwidth; the probe stops at its next read
            if (abortWhen()) throw IOException("probe paused: a video is open")
            var avail = prefix(position)
            if (avail <= 0) {
                if (requested < 0 || position < requested || position - requested > 4L * 1024 * 1024) {
                    requested = position
                    runBlocking { c.fullDownloads.guard(fileId) {
                        if (!c.fullDownloads.active(fileId)) runCatching { c.send(TdApi.DownloadFile(fileId, 2, position, 0, false)) }
                    } }
                }
                while (avail <= 0) {
                    if (System.currentTimeMillis() > deadlineMs) throw IOException("probe timeout")
                    if (abortWhen()) throw IOException("probe paused: a video is open")
                    Thread.sleep(120)
                    avail = prefix(position)
                }
            }
            val n = minOf(avail, size.toLong(), total - position, 1L shl 20).toInt()
            val data = runBlocking { c.send(TdApi.ReadFilePart(fileId, position, n.toLong())) }.data ?: return -1
            System.arraycopy(data, 0, buffer, offset, data.size)
            return data.size
        }

        private fun prefix(pos: Long): Long = runCatching { runBlocking { c.send(TdApi.GetFileDownloadedPrefixSize(fileId, pos)) }.size }.getOrDefault(0L)

        fun stream(): InputStream = object : InputStream() {
            var pos = 0L
            override fun read(): Int { val b = ByteArray(1); val n = read(b, 0, 1); return if (n <= 0) -1 else b[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= 512L * 1024) return -1 // image headers sit in the first few KB; never read more
                val n = readAt(pos, b, off, len); if (n > 0) pos += n; return n
            }
        }

        override fun close() {}
    }
}
