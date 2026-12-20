package com.ghostsensei.drive.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.ItemMeta
import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.MetaFolder
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.core.MetaPlaylist
import com.ghostsensei.drive.core.Rendition
import com.ghostsensei.drive.core.RenditionFilter
import com.ghostsensei.drive.core.VideoBookmark
import com.ghostsensei.drive.core.extensionOf
import com.ghostsensei.drive.core.SplitTag
import com.ghostsensei.drive.core.sanitizeFileName
import com.ghostsensei.drive.core.uniqueName
import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.td.MappedItem
import com.ghostsensei.drive.td.TdClient
import com.ghostsensei.drive.td.TdException
import com.ghostsensei.drive.td.TdMapper
import com.ghostsensei.drive.work.DownloadWorker
import com.ghostsensei.drive.work.UploadWorker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed interface DriveItem {
    val key: String
    val name: String
    val starred: Boolean

    data class Folder(val f: FolderEntity) : DriveItem {
        override val key get() = "f:" + f.id
        override val name get() = f.name
        override val starred get() = f.starred
    }

    data class File(val f: ItemEntity) : DriveItem {
        override val key get() = "m:" + f.messageId
        override val name get() = f.name
        override val starred get() = f.starred
    }
}

data class SyncState(val running: Boolean = false, val scanned: Int = 0, val error: String? = null)

enum class DownloadMode { DOWNLOADS, OPEN, SHARE }

class DriveRepository(
    private val context: Context,
    val dao: DriveDao,
    val prefs: Prefs,
) {
    private val scope get() = com.ghostsensei.drive.Graph.scope
    private val wm get() = WorkManager.getInstance(context)

    private val _sync = MutableStateFlow(SyncState())
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    private val _me = MutableStateFlow<TdApi.User?>(null)
    val me: StateFlow<TdApi.User?> = _me.asStateFlow()

    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    /** Local Telegram files that must survive the stream-cache cleanup (edit sources). */
    val pinnedPaths: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

    @Volatile var savedChatId: Long = 0L
        private set

    private var attachJob: Job? = null
    private val syncMutex = Mutex()
    private val pendingDeletionHeads: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val pendingDeletionMessages: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val metaMutex = Mutex()
    private var metaJob: Job? = null
    private val orderMutex = Mutex()

    private var client: TdClient? = null

    fun td(): TdClient = client ?: throw TdException(0, "Telegram not connected")

    // ------------------------------------------------------------ lifecycle

    fun attach(c: TdClient) {
        client = c
        attachJob?.cancel()
        attachJob = scope.launch {
            launch { c.auth.collect { if (it == AuthUi.Ready) onReady(c) } }
            launch { c.updates.collect { u -> runCatching { onUpdate(u) }.onFailure { Log.w(TAG, "update", it) } } }
        }
    }

    private suspend fun onReady(c: TdClient) {
        try {
            val me = c.send(TdApi.GetMe())
            _me.value = me
            val chat = c.send(TdApi.CreatePrivateChat(me.id, false))
            savedChatId = chat.id
            resumePendingWork()
            optimizeStreamStorage()
            refreshCacheSize()
            fullSync()
        } catch (e: Exception) {
            Log.w(TAG, "ready", e)
            _sync.value = SyncState(false, 0, e.message)
        }
    }

    private suspend fun onUpdate(u: TdApi.Object) {
        val chat = savedChatId
        if (chat == 0L) return
        when (u) {
            is TdApi.UpdateNewMessage -> if (u.message.chatId == chat && u.message.sendingState == null) upsertMessage(u.message)
            is TdApi.UpdateMessageSendSucceeded -> if (u.message.chatId == chat) {
                dao.deleteItems(listOf(u.oldMessageId))
                upsertMessage(u.message)
            }
            is TdApi.UpdateDeleteMessages -> if (u.chatId == chat && u.isPermanent) {
                dao.deleteItemsBatched(u.messageIds.filter { it !in pendingDeletionHeads })
                dao.deleteRenditions(u.messageIds.toList())
                dao.deleteParts(u.messageIds.filter { it !in pendingDeletionMessages })
            }
            is TdApi.UpdateMessageContent -> if (u.chatId == chat) {
                runCatching { td().send(TdApi.GetMessage(chat, u.messageId)) }.getOrNull()?.let { upsertMessage(it) }
            }
            else -> Unit
        }
    }

    private suspend fun upsertMessage(m: TdApi.Message) {
        val mapped = TdMapper.map(m) ?: return
        if (mapped.isMetaIndex || mapped.isSending) return
        if (mapped.isRendition) {
            dao.deleteItems(listOf(mapped.messageId))
            dao.upsertRendition(toRendition(mapped, dao.rendition(mapped.messageId)))
            return
        }
        // v2.9: split files — every part is remembered; only part 1 is a drive item.
        toPart(mapped)?.let { dao.upsertParts(listOf(it)) }
        if (mapped.isSplitPart) { dao.deleteItems(listOf(mapped.messageId)); return }
        val old = dao.item(mapped.messageId)
        dao.mergeTransportBatch(listOf(toEntity(mapped, old)),if(old==null)emptyList() else listOf(mapped.messageId))
    }

    private fun toEntity(m: MappedItem, old: ItemEntity?, meta: ItemMeta? = null): ItemEntity = ItemEntity(
        messageId = m.messageId, date = m.date, kind = m.kind.name, tgName = m.name, mime = m.mime,
        size = m.size, caption = m.caption, fileId = m.fileId, thumbFileId = m.thumbFileId, mini = m.mini,
        width = m.width, height = m.height, duration = m.duration, isForward = m.isForward,
        folderId = meta?.folder ?: old?.folderId,
        starred = meta?.star ?: old?.starred ?: false,
        customName = meta?.name ?: old?.customName,
        lastOpenedAt = old?.lastOpenedAt ?: 0,
        resumeMs = if (meta != null && meta.resumeMs > 0) meta.resumeMs else (old?.resumeMs ?: 0L),
        bookmarksJson = if (meta != null && meta.bookmarks.isNotEmpty()) MetaCodec.encodeBookmarks(meta.bookmarks) else (old?.bookmarksJson ?: ""),
    )

    private fun toPart(m: MappedItem): PartEntity? = m.split?.let {
        PartEntity(m.messageId, it.group, it.index, it.count, it.total, m.fileId, m.partBytes)
    }

    private fun toRendition(m: MappedItem, old: RenditionEntity?): RenditionEntity = RenditionEntity(
        messageId = m.messageId,
        originalId = m.renditionOf,
        height = m.renditionHeight,
        width = old?.width ?: 0,
        fileId = m.fileId,
        size = m.size,
        bitrate = old?.bitrate ?: 0L,
        duration = old?.duration ?: 0,
    )

    // ------------------------------------------------------------ sync

    /** Reads every message of Saved Messages and refreshes the local index. */
    suspend fun fullSync() = syncMutex.withLock {
        val c = client ?: return@withLock
        val chat = savedChatId.takeIf { it != 0L } ?: return@withLock
        _sync.value = SyncState(true, 0)
        try {
            val seen = HashSet<Long>()
            var metaCandidate: MappedItem? = null
            var from = 0L
            var emptyRounds = 0
            val existing = dao.allItemsNow().associateBy { it.messageId }
            val existingRend = dao.allRenditions().associateBy { it.messageId }
            val seenRend = HashSet<Long>()
            val existingParts = dao.allParts().map { it.messageId }.toSet()
            val seenParts = HashSet<Long>()
            while (true) {
                val page = c.send(TdApi.GetChatHistory(chat, from, 0, 100, false))
                val msgs = page.messages ?: emptyArray()
                if (msgs.isEmpty()) {
                    if (from == 0L && emptyRounds++ < 2) { delay(800); continue }
                    break
                }
                val batch = ArrayList<ItemEntity>(msgs.size)
                val rendBatch = ArrayList<RenditionEntity>()
                val partBatch = ArrayList<PartEntity>()
                val hideParts = ArrayList<Long>()
                for (m in msgs) {
                    val mapped = TdMapper.map(m) ?: continue
                    if (mapped.isSending) continue
                    if (mapped.isMetaIndex) {
                        if (metaCandidate == null || mapped.messageId > metaCandidate.messageId) metaCandidate = mapped
                        continue
                    }
                    if (mapped.isRendition) {
                        // Hidden low-quality copy: never shown in the drive, only linked to its original.
                        seenRend += mapped.messageId
                        rendBatch += toRendition(mapped, existingRend[mapped.messageId])
                        continue
                    }
                    toPart(mapped)?.let { seenParts += it.messageId; partBatch += it }
                    if (mapped.isSplitPart) { hideParts += mapped.messageId; continue }
                    seen += mapped.messageId
                    batch += toEntity(mapped, existing[mapped.messageId])
                }
                if (partBatch.isNotEmpty()) dao.upsertParts(partBatch)
                if (hideParts.isNotEmpty()) dao.deleteItemsBatched(hideParts)
                if (batch.isNotEmpty()) dao.mergeTransportBatch(batch,batch.map{it.messageId}.filter{it in existing})
                if (rendBatch.isNotEmpty()) {
                    dao.upsertRenditions(rendBatch)
                    dao.deleteItemsBatched(rendBatch.map { it.messageId })
                }
                val last = msgs.last().id
                if (last == from) break
                from = last
                _sync.value = SyncState(true, seen.size)
            }
            val gone = (existing.keys - seen) - pendingDeletionHeads
            val suspicious = existing.size > 50 && seen.size < existing.size / 2
            if (gone.isNotEmpty() && !suspicious) dao.deleteItemsBatched(gone.toList())
            val goneRend = existingRend.keys - seenRend
            if (goneRend.isNotEmpty() && !suspicious) dao.deleteRenditions(goneRend.toList())
            val goneParts = (existingParts - seenParts) - pendingDeletionMessages
            if (goneParts.isNotEmpty() && !suspicious) dao.deleteParts(goneParts.toList())
            metaCandidate?.let { applyRemoteMeta(it) }
            prefs.lastFullSync = System.currentTimeMillis()
            if (!suspicious) runCatching { purgeRenditionsOnce(c, chat) }.onFailure { Log.w(TAG, "purge copies", it) }
            if (!suspicious) runCatching { fixOfflineMarksOnce() }.onFailure { Log.w(TAG, "offline fix", it) }
            _sync.value = SyncState(false, seen.size)
            refreshCacheSize()
            // v2.5: read real duration/resolution of videos uploaded as documents, for Ghost AI (background, header only)
            runCatching { com.ghostsensei.drive.ai.MediaProbe.scan() }
        } catch (e: Exception) {
            Log.w(TAG, "sync", e)
            _sync.value = SyncState(false, _sync.value.scanned, e.message ?: "sync failed")
        }
    }

    /**
     * v2.4 removed the low-quality copies feature. Once, after a full sync, delete the copies v2.3 made from Saved
     * Messages. Safety: a message is deleted only if it is NOT a drive item and it is a document whose caption carries
     * the #gd-rendition tag ([RenditionPurge]). Originals are never touched.
     */
    /**
     * v2.4 deleted old low-quality copies (720p/480p/360p) from Saved Messages once. v2.9.6: Ghost Drive never deletes
     * anything in Telegram, so this no longer sends DeleteMessages; the copies simply stay hidden as before.
     */
    @Suppress("UNUSED_PARAMETER")
    private suspend fun purgeRenditionsOnce(c: TdClient, chat: Long) {
        if (prefs.plainBool("renditions_purged_v24")) return
        prefs.setPlainBool("renditions_purged_v24", true)
    }

    /**
     * v2.9.6 upgrade fix (once, after the first full sync): files that v2.9.5 put in Offline only through a TDLib
     * file-id match are unmarked (only this phone's flag; nothing in Telegram changes). See [com.ghostsensei.drive.core.OfflineFix].
     */
    private suspend fun fixOfflineMarksOnce() {
        if (prefs.plainBool("offline_fix_v296")) return
        val all = dao.allItemsNow()
        if (all.isEmpty()) return
        val (msgs, files) = prefs.legacyPermanentSets()
        val plan = com.ghostsensei.drive.core.OfflineFix.plan(msgs, files, all.map { it.messageId to it.fileId })
        prefs.setPermanentMessages(plan.keepMessages)
        prefs.rebuildPermanentFiles(plan.keepFiles)
        prefs.setPlainBool("offline_fix_v296", true)
        Log.i(TAG, "offline fix: kept ${plan.keepMessages.size}, unmarked ${plan.unmarked.size}")
    }

    /**
     * v2.9.6 "Remove from offline": clears this phone's offline flag and deletes the phone's own copy (TDLib's local
     * file, every part of a split file, and the joined copy in the app cache). TdApi.DeleteFile only removes the local
     * file; the message and the file stay in Telegram and in the drive. A copy saved to the Gallery with Download
     * (Pictures/Movies/Music/Download › GhostDrive) is the user's own file and is left alone.
     */
    private val offlineLocks = java.util.concurrent.ConcurrentHashMap<Long, Mutex>()

    /** A pending intent protects the download, but only a verified durable copy is advertised as Ready. */
    suspend fun saveOffline(item: ItemEntity, onStage: (String) -> Unit = {}, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val lock = offlineLocks.getOrPut(item.messageId) { Mutex() }
        lock.lock()
        try {
            val generation = prefs.offlineGeneration()
            val offlineCopies = OfflineCopies(File(context.filesDir, prefs.offlineSessionDirName(generation)))
            prefs.localOfflineFile(item.messageId)?.let { onProgress(it.length(), it.length()); return }
            prefs.markPermanentDownload(item.messageId, item.fileId)
            onStage("Downloading")
            useLocalDownload(item, priority = 32, onProgress = onProgress) { downloaded ->
                val bytes = downloaded.length()
                if (item.size > 0L && bytes != item.size) throw java.io.IOException("Offline download is incomplete")
                val ctx = kotlinx.coroutines.currentCoroutineContext()
                onStage("Verifying offline copy")
                val saved = offlineCopies.persist(item.messageId, downloaded, bytes) {
                    ctx.ensureActive()
                    if (prefs.offlineGeneration() != generation) throw kotlinx.coroutines.CancellationException("Offline session changed")
                }
                ctx.ensureActive()
                prefs.markOfflineReady(item.messageId, saved.length(), generation)
                onProgress(saved.length(), saved.length())
            }
        } finally { lock.unlock() }
    }

    /** Cancel cleanup never deletes a ready offline copy or another reader's Telegram bytes. */
    suspend fun clearPendingOffline(item: ItemEntity) {
        val lock = offlineLocks.getOrPut(item.messageId) { Mutex() }
        lock.lock()
        try {
            if (prefs.localOfflineFile(item.messageId) != null) return
            val fileIds = (listOf(item.fileId) + dao.partsOfHead(item.messageId).map { it.fileId }).filter { it != 0 }.distinct()
            prefs.unmarkPermanentDownload(item.messageId, fileIds)
        } finally { lock.unlock() }
    }

    suspend fun removeOfflineCopy(item: ItemEntity, refresh: Boolean = true, sharedItems: List<ItemEntity>? = null, capturedFileIds: List<Int>? = null, stillValid: () -> Boolean = { true }) {
        val lock = offlineLocks.getOrPut(item.messageId) { Mutex() }
        lock.lock()
        try {
            check(stillValid()) { "Account changed before local cleanup" }
            val generation = prefs.offlineGeneration()
            OfflineCopies(File(context.filesDir, prefs.offlineSessionDirName(generation))).remove(item.messageId)
            val c = client
            val fileIds = capturedFileIds ?: (listOf(item.fileId) + dao.partsOfHead(item.messageId).map { it.fileId }).filter { it != 0 }.distinct()
            prefs.unmarkPermanentDownload(item.messageId, fileIds)
            if (c != null) for (fid in fileIds) {
                check(stillValid()) { "Account changed during local cleanup" }
                // another offline message carrying the same Telegram file keeps the shared local copy
                val sharedOffline = (sharedItems ?: dao.allItemsNow()).any { it.messageId != item.messageId && it.fileId == fid && prefs.isOffline(it.messageId) }
                if (sharedOffline) continue
                runCatching { c.send(TdApi.CancelDownloadFile(fid, false)) }
                runCatching { c.send(TdApi.DeleteFile(fid)) }
            }
            runCatching { File(context.cacheDir, "joined/${item.messageId}").deleteRecursively() }
            if (refresh) refreshCacheSize()
        } finally { lock.unlock() }
    }

    /** Applies the index found in Saved Messages if it is newer than what this phone has. */
    private suspend fun applyRemoteMeta(candidate: MappedItem) {
        if (candidate.messageId == prefs.metaMessageId && dao.allFolders().isNotEmpty()) return
        val c = client ?: return
        // Capture before network IO, not after a concurrent upload/move has already landed.
        val itemSnapshot=dao.allItemsNow()
        val folderSnapshot=dao.allFolders()
        val localMetaSnapshot=metaUpdatedAt()
        val f = c.send(TdApi.DownloadFile(candidate.fileId, 8, 0, 0, true))
        val path = f.local?.path ?: return
        val meta = runCatching { MetaCodec.decode(File(path).readBytes()) }.getOrElse {
            Log.w(TAG, "bad index", it); return
        }
        if (meta.updatedAt <= metaUpdatedAt() && candidate.messageId == prefs.metaMessageId) return
        if(metaUpdatedAt()!=localMetaSnapshot)return
        if(!dao.replaceRemoteFoldersIfUnchanged(folderSnapshot,meta.folders.map { FolderEntity(it.id,it.name,it.parentId,it.createdAt,it.starred) }))return
        applyRemoteRenditions(meta)
        // v2.9: split-file parts 2..N listed in the index never show as items (even if a caption tag was lost)
        com.ghostsensei.drive.core.SplitGroups.indexHidden(meta.items).takeIf { it.isNotEmpty() }?.let { hide ->
            val ids = dao.allIds().filter { it in hide }
            if (ids.isNotEmpty()) dao.deleteItemsBatched(ids)
        }
        val all = itemSnapshot
        val updated = all.mapNotNull { item ->
            val m = meta.items[item.messageId.toString()] ?: ItemMeta()
            val bJson = MetaCodec.encodeBookmarks(m.bookmarks)
            val next = item.copy(
                folderId = m.folder,
                starred = m.star,
                customName = m.name,
                resumeMs = if (m.resumeMs > 0) m.resumeMs else item.resumeMs,
                bookmarksJson = bJson.ifBlank { item.bookmarksJson },
            )
            if (next == item) null else next
        }
        // Conditional metadata-only writes: a local edit/delete after the snapshot wins.
        // This deliberately never inserts a missing row or rewrites transport fields.
        val before = all.associateBy { it.messageId }
        for (next in updated) {
            val old = before[next.messageId] ?: continue
            dao.compareRemoteMetadata(next.messageId,old.folderId,old.starred,old.customName,
                old.resumeMs,old.bookmarksJson,next.folderId,next.starred,next.customName,
                next.resumeMs,next.bookmarksJson)
        }
        if (meta.order.isNotEmpty()) prefs.saveFolderOrders(meta.order)
        if (meta.playlists.isNotEmpty()) prefs.savePlaylists(meta.playlists)
        // v2.9.24: the Bin and the auto-delete toggle come back with the index (reinstall / another phone)
        runCatching { com.ghostsensei.drive.ui.drawer.BinStore.get(context).applyRemote(meta.bin, meta.removed, meta.binAutoEmpty) }
        prefs.metaMessageId = candidate.messageId
        setMetaUpdatedAt(meta.updatedAt)
    }

    /**
     * Renditions listed in the index: hide those messages from the drive (even if their caption tag was lost)
     * and remember the links. Rows whose message we haven't seen get fileId 0 and are resolved when played.
     */
    private suspend fun applyRemoteRenditions(meta: MetaIndex) {
        val linked = RenditionFilter.linkedIds(meta.items)
        if (linked.isEmpty()) return
        val items = dao.allItemsNow().associateBy { it.messageId }
        val have = dao.allRenditions().associateBy { it.messageId }
        val rows = ArrayList<RenditionEntity>()
        for ((key, im) in meta.items) {
            val orig = key.toLongOrNull() ?: continue
            for (rn in im.renditions) {
                val old = have[rn.messageId]
                val asItem = items[rn.messageId]
                rows += RenditionEntity(
                    messageId = rn.messageId, originalId = orig, height = rn.height,
                    width = if (rn.width > 0) rn.width else old?.width ?: 0,
                    fileId = old?.fileId ?: asItem?.fileId ?: 0,
                    size = if (rn.size > 0) rn.size else old?.size ?: asItem?.size ?: 0,
                    bitrate = if (rn.bitrate > 0) rn.bitrate else old?.bitrate ?: 0,
                    duration = old?.duration ?: asItem?.duration ?: 0,
                )
            }
        }
        dao.upsertRenditions(rows)
        val toHide = items.keys.filter { it in linked }
        if (toHide.isNotEmpty()) dao.deleteItemsBatched(toHide)
    }

    private fun metaUpdatedAt(): Long = context.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).getLong("meta_updated", 0)
    private fun setMetaUpdatedAt(v: Long) = context.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putLong("meta_updated", v).apply()

    // ------------------------------------------------------------ index (folders / stars / names / order / playlists / bookmarks)

    suspend fun buildMeta(): MetaIndex {
        val folders = dao.allFolders().map { MetaFolder(it.id, it.name, it.parentId, it.createdAt, it.starred) }
        val rends = dao.allRenditions().groupBy { it.originalId }
        val partsByGroup = dao.allParts().groupBy { it.groupId }
        val headParts = partsByGroup.values.mapNotNull { g -> g.firstOrNull { it.idx == 1 }?.let { h -> h.messageId to g.sortedBy { it.idx }.map { it.messageId } } }.toMap()
        val items = dao.allItemsNow()
            .mapNotNull {
                val bms = MetaCodec.decodeBookmarks(it.bookmarksJson)
                val rl = rends[it.messageId].orEmpty().sortedByDescending { r -> r.height }
                    .map { r -> Rendition(r.height, r.messageId, r.size, r.bitrate, r.width) }
                val meta = ItemMeta(it.folderId, it.starred, it.customName, bms, it.resumeMs, rl, headParts[it.messageId].orEmpty())
                if (meta.isEmpty) null else it.messageId.toString() to meta
            }
            .toMap()
        val bs = com.ghostsensei.drive.ui.drawer.BinStore.get(context)
        return MetaIndex(
            updatedAt = System.currentTimeMillis(),
            folders = folders,
            items = items,
            order = prefs.folderOrders.value,
            playlists = prefs.playlists.value,
            bin = bs.entries.value,
            removed = bs.removed.value,
            binAutoEmpty = bs.autoEmpty.value,
        )
    }

    /** Debounced: saves the index file into Saved Messages a few seconds after the last change. */
    fun metaChanged() {
        setMetaUpdatedAt(System.currentTimeMillis())
        metaJob?.cancel()
        metaJob = scope.launch {
            delay(3_000)
            withContext(NonCancellable) { runCatching { uploadMeta() }.onFailure { Log.w(TAG, "meta upload", it) } }
        }
    }

    private suspend fun uploadMeta() = metaMutex.withLock {
        val c = client ?: return@withLock
        val chat = savedChatId.takeIf { it != 0L } ?: return@withLock
        val meta = buildMeta()
        val dir = File(context.cacheDir, "meta").apply { mkdirs() }
        val file = File(dir, MetaIndex.FILE_NAME)
        file.writeBytes(MetaCodec.encode(meta))
        val content = TdApi.InputMessageDocument(
            TdApi.InputFileLocal(file.absolutePath), null, true,
            TdApi.FormattedText(MetaIndex.CAPTION, emptyArray()),
        )
        val sent = sendAndWait(c, chat, content) { _, _ -> }
        val old = prefs.metaMessageId
        prefs.metaMessageId = sent.id
        setMetaUpdatedAt(meta.updatedAt)
        if (old != 0L && old != sent.id) runCatching { c.send(TdApi.DeleteMessages(chat, longArrayOf(old), true)) }
    }

    /**
     * Sends a message and suspends until Telegram confirms it (the upload is finished).
     * [onProgress] gets (uploadedBytes, totalBytes).
     */
    suspend fun sendAndWait(
        c: TdClient,
        chat: Long,
        content: TdApi.InputMessageContent,
        onProgress: (Long, Long) -> Unit,
    ): TdApi.Message = coroutineScope {
        val events = Channel<TdApi.Object>(Channel.UNLIMITED)
        var tempId = 0L
        var uploadFileId = -1
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            c.updates.filter {
                when (it) {
                    is TdApi.UpdateFile -> it.file.id == uploadFileId
                    is TdApi.UpdateMessageSendSucceeded -> it.message.chatId == chat && (tempId == 0L || it.oldMessageId == tempId)
                    is TdApi.UpdateMessageSendFailed -> it.message.chatId == chat && (tempId == 0L || it.oldMessageId == tempId)
                    else -> false
                }
            }.collect { events.send(it) }
        }
        try {
            val temp = c.send(TdApi.SendMessage(chat, null, null, null, null, content))
            tempId = temp.id
            val fileId = (temp.content as? TdApi.MessageDocument)?.document?.document?.id ?: -1
            uploadFileId = fileId
            while (true) {
                when (val e = events.receive()) {
                    is TdApi.UpdateFile -> if (e.file.id == fileId) {
                        val total = if (e.file.size > 0) e.file.size else e.file.expectedSize
                        onProgress(e.file.remote?.uploadedSize ?: 0, total)
                    }
                    is TdApi.UpdateMessageSendSucceeded -> if (com.ghostsensei.drive.work.TransferSendCorrelation.matches(chat, temp.id, e.message.chatId, e.oldMessageId)) return@coroutineScope e.message
                    is TdApi.UpdateMessageSendFailed -> if (com.ghostsensei.drive.work.TransferSendCorrelation.matches(chat, temp.id, e.message.chatId, e.oldMessageId)) {
                        throw TdException(e.error?.code ?: 0, e.error?.message ?: "send failed")
                    }
                    else -> Unit
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException()
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (tempId != 0L) withContext(NonCancellable) { runCatching { c.send(TdApi.DeleteMessages(chat, longArrayOf(tempId), true)) } }
            throw e
        } finally {
            collector.cancel()
        }
    }

    // ------------------------------------------------------------ folder / item / custom order operations

    suspend fun createFolder(name: String, parentId: String?): FolderEntity {
        val taken = dao.namesIn(parentId).toSet()
        val f = FolderEntity(UUID.randomUUID().toString(), uniqueName(sanitizeFileName(name), taken), parentId, System.currentTimeMillis())
        dao.upsertFolder(f)
        appendKeyToFolderOrder(parentId, "f:${f.id}")
        metaChanged()
        return f
    }

    suspend fun ensureFolder(name: String): FolderEntity =
        dao.allFolders().firstOrNull { it.parentId == null && it.name == name } ?: createFolder(name, null)

    suspend fun rename(item: DriveItem, newName: String) {
        val clean = sanitizeFileName(newName)
        if (clean == item.name) return
        when (item) {
            is DriveItem.Folder -> {
                val taken = dao.namesIn(item.f.parentId).toSet() - item.name
                dao.setFolderName(item.f.id,uniqueName(clean, taken))
            }
            is DriveItem.File -> {
                val taken = dao.namesIn(item.f.folderId).toSet() - item.name
                val n = uniqueName(clean, taken)
                dao.setItemName(item.f.messageId,if(n==item.f.tgName)null else n)
            }
        }
        metaChanged()
    }

    suspend fun setStarred(items: List<DriveItem>, starred: Boolean) {
        for (i in items) when (i) {
            is DriveItem.Folder -> dao.setFolderStar(i.f.id,starred)
            is DriveItem.File -> dao.setItemStar(i.f.messageId,starred)
        }
        metaChanged()
    }

    /** Returns false if a folder would be moved inside itself. */
    suspend fun move(items: List<DriveItem>, target: String?): Boolean {
        val folders = dao.allFolders().map { MetaFolder(it.id, it.name, it.parentId) }
        for (i in items) if (i is DriveItem.Folder && target != null && target in MetaCodec.descendants(i.f.id, folders)) return false
        for (i in items) {
            when (i) {
                is DriveItem.Folder -> dao.setFolderParent(i.f.id,target)
                is DriveItem.File -> dao.setItemFolder(i.f.messageId,target)
            }
            appendKeyToFolderOrder(target, i.key)
        }
        metaChanged()
        return true
    }

    /** Saves a user-arranged order for [folderId] (or root when null). */
    suspend fun saveCustomOrder(folderId: String?, orderedKeys: List<String>) = orderMutex.withLock {
        prefs.setOrderForFolder(folderId, orderedKeys)
        metaChanged()
    }

    /** Appends a newly created/uploaded item key to the end of its folder's custom order if one exists (or records upload sequence). */
    suspend fun appendKeyToFolderOrder(folderId: String?, itemKey: String) = orderMutex.withLock {
        val k = folderId ?: MetaIndex.ROOT_ORDER_KEY
        val cur = prefs.folderOrders.value[k]
        if (cur != null && itemKey !in cur) {
            prefs.setOrderForFolder(folderId, cur + itemKey)
        }
    }

    /**
     * v2.9.6 HARD RULE: Ghost Drive never deletes anything in the user's Telegram.
     * Up to v2.9.5 this sent DeleteMessages (revoke = true) for the file, its low-quality copies and every part of a
     * split file ("Delete forever", "Empty bin", the 30-day Bin auto-empty and the photo viewer's delete-for-good).
     * Now "Delete forever" only takes the item out of Ghost Drive on this phone (see BinStore.forget) and frees the
     * phone's local copy. The messages stay in Saved Messages.
     */
    suspend fun removeLocalCopies(items: List<DriveItem>) {
        val folders = dao.allFolders().map { MetaFolder(it.id, it.name, it.parentId) }
        val msgIds = LinkedHashSet<Long>()
        for (i in items) when (i) {
            is DriveItem.Folder -> dao.itemsInFolders(MetaCodec.descendants(i.f.id, folders).toList()).forEach { msgIds += it.messageId }
            is DriveItem.File -> msgIds += i.f.messageId
        }
        for (id in msgIds) dao.item(id)?.let { runCatching { removeOfflineCopy(it) } }
    }

    /** Explicit permanent-delete route. Counts files only after all their message requests are acknowledged.
     * No automatic retry. Acknowledgement is not an independent absence verification.
     */
    suspend fun deletePermanently(items: List<DriveItem>, progress: (com.ghostsensei.drive.core.DeleteProgress) -> Unit = {}): com.ghostsensei.drive.core.DeleteProgress {
        val c = client ?: throw IllegalStateException("not connected")
        val chat = savedChatId.takeIf { it != 0L } ?: throw IllegalStateException("not ready")
        val account = Accounts.activeId(context)
        fun sameAccount() = client === c && savedChatId == chat && Accounts.activeId(context) == account
        val folders = dao.allFolders().map { MetaFolder(it.id, it.name, it.parentId) }
        val heads = LinkedHashSet<Long>()
        for (i in items) when (i) {
            is DriveItem.Folder -> dao.itemsInFolders(MetaCodec.descendants(i.f.id, folders).toList()).forEach { heads += it.messageId }
            is DriveItem.File -> heads += i.f.messageId
        }
        val snapshot = dao.allItemsNow()
        val selected = snapshot.filter { it.messageId in heads }.associateBy { it.messageId }
        val plan = linkedMapOf<Long, Set<Long>>()
        val cacheIds = linkedMapOf<Long, List<Int>>()
        for (head in heads) {
            val parts = dao.partsOfHead(head)
            plan[head] = (listOf(head) + parts.map { it.messageId }).toSet()
            cacheIds[head] = (listOfNotNull(selected[head]?.fileId) + parts.map { it.fileId }).filter { it != 0 }.distinct()
        }
        check(heads.none { it in pendingDeletionHeads }) { "Previous deletion unresolved. Check Telegram before trying again." }
        pendingDeletionHeads += heads
        pendingDeletionMessages += plan.values.flatten()
        val result = com.ghostsensei.drive.core.BulkDelete.run(plan, ::sameAccount,
            send = { ids -> c.send(TdApi.DeleteMessages(chat, ids.toLongArray(), true)) },
            acknowledged = { ids ->
                if (sameAccount() && ids.isNotEmpty()) {
                    dao.deleteItemsBatched(ids.toList())
                    pendingDeletionHeads.removeAll(ids)
                    pendingDeletionMessages.removeAll(ids.flatMap { plan[it].orEmpty() }.toSet())
                }
            },
            progress = { progress(if (!it.running && it.completedIds.isNotEmpty()) it.copy(running = true, phase = "Cleaning local copies") else it) })
        // Remote batches go first. Avoid one full-index scan and cache-size scan per file.
        var warnings = 0
        if (result.completedIds.isNotEmpty()) progress(result.copy(running = true, phase = "Cleaning local copies"))
        for ((index, head) in result.completedIds.withIndex()) {
            if (!sameAccount()) { warnings += result.completedIds.size - index; break }
            try { selected[head]?.let { removeOfflineCopy(it, refresh = false, sharedItems = snapshot, capturedFileIds = cacheIds[head], stillValid = ::sameAccount) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { warnings++ }
        }
        if (sameAccount() && result.completedIds.isNotEmpty()) {
            try { refreshCacheSize() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { warnings = maxOf(warnings, 1) }
        }
        return result.copy(cleanupWarnings = warnings).also(progress)
    }

    fun markOpened(item: ItemEntity) {
        scope.launch { dao.setItemOpened(item.messageId,System.currentTimeMillis()) }
    }

    // ------------------------------------------------------------ Bookmarks, Resume, Playlists (A6)

    fun saveResumePosition(messageId: Long, posMs: Long) {
        scope.launch {
            val cur = dao.item(messageId) ?: return@launch
            if ( kotlin.math.abs(cur.resumeMs - posMs) < 2_000L ) return@launch
            dao.setItemResume(messageId,posMs.coerceAtLeast(0L))
            metaChanged()
        }
    }

    suspend fun addBookmark(messageId: Long, timeMs: Long, label: String): List<VideoBookmark> {
        val cur = dao.item(messageId) ?: return emptyList()
        val existing = MetaCodec.decodeBookmarks(cur.bookmarksJson).toMutableList()
        existing.removeAll { kotlin.math.abs(it.timeMs - timeMs) < 1_000L }
        existing.add(VideoBookmark(timeMs, label.ifBlank { "Bookmark" }))
        existing.sortBy { it.timeMs }
        dao.setItemBookmarks(messageId,MetaCodec.encodeBookmarks(existing))
        metaChanged()
        return existing
    }

    suspend fun removeBookmark(messageId: Long, timeMs: Long): List<VideoBookmark> {
        val cur = dao.item(messageId) ?: return emptyList()
        val existing = MetaCodec.decodeBookmarks(cur.bookmarksJson).filterNot { it.timeMs == timeMs }
        dao.setItemBookmarks(messageId,MetaCodec.encodeBookmarks(existing))
        metaChanged()
        return existing
    }

    fun createPlaylist(name: String, initialMessageId: Long? = null) {
        val clean = sanitizeFileName(name).ifBlank { "Playlist" }
        val list = prefs.playlists.value.toMutableList()
        val pl = MetaPlaylist(
            id = UUID.randomUUID().toString(),
            name = clean,
            itemIds = if (initialMessageId != null) listOf(initialMessageId) else emptyList(),
            createdAt = System.currentTimeMillis(),
        )
        list.add(pl)
        prefs.savePlaylists(list)
        metaChanged()
    }

    fun toggleInPlaylist(playlistId: String, messageId: Long) {
        val list = prefs.playlists.value.map { pl ->
            if (pl.id != playlistId) pl
            else {
                val ids = if (messageId in pl.itemIds) pl.itemIds - messageId else pl.itemIds + messageId
                pl.copy(itemIds = ids)
            }
        }
        prefs.savePlaylists(list)
        metaChanged()
    }

    fun deletePlaylist(playlistId: String) {
        prefs.savePlaylists(prefs.playlists.value.filterNot { it.id == playlistId })
        metaChanged()
    }

    // ------------------------------------------------------------ files & streaming cache (A2)

    /** Fresh file info for a message (TDLib file ids can change after a re-login). */
    suspend fun refreshItem(messageId: Long): ItemEntity? {
        val chat = savedChatId.takeIf { it != 0L } ?: return dao.item(messageId)
        val m = runCatching { td().send(TdApi.GetMessage(chat, messageId)) }.getOrNull() ?: return dao.item(messageId)
        upsertMessage(m)
        return dao.item(messageId)
    }

    /**
     * Downloads (or reuses the already downloaded) file and returns its local path.
     * [onProgress] gets (downloaded, total).
     */
    suspend fun downloadLocal(item: ItemEntity, priority: Int = 16, onProgress: (Long, Long) -> Unit): File =
        useLocalDownload(item, priority, onProgress) { it }

    /** Explicit copy consumers retain ownership until their destination has been written. */
    suspend fun <T> useLocalDownload(item: ItemEntity, priority: Int = 16, onProgress: (Long, Long) -> Unit, use: suspend (File) -> T): T {
        prefs.localOfflineFile(item.messageId)?.let { onProgress(it.length(), it.length()); return use(it) }
        prefs.refreshOfflineReady()
        // v2.9: a split file is joined (all parts, in order) into one local file first.
        val parts = dao.partsOfHead(item.messageId)
        if (parts.size > 1 || parts.firstOrNull()?.count ?: 0 > 1) return use(joinSplitToCache(item, parts, priority, onProgress))
        val c = td()
        var fileId = item.fileId
        var f = runCatching { c.send(TdApi.GetFile(fileId)) }.getOrNull()
        if (f == null) {
            val fresh = refreshItem(item.messageId) ?: throw TdException(404, "File not found in Saved Messages")
            fileId = fresh.fileId
        }
        return useDownloadedFile(fileId, priority, onProgress, use)
    }

    /** Downloads one Telegram file completely (or reuses the local copy) and returns its path. */
    suspend fun downloadFileId(fileId: Int, priority: Int = 16, onProgress: (Long, Long) -> Unit): File =
        useDownloadedFile(fileId, priority, onProgress) { it }

    /** Holds the full-file lease while the caller verifies/copies its bytes. */
    private suspend fun <T> useDownloadedFile(fileId: Int, priority: Int, onProgress: (Long, Long) -> Unit, use: suspend (File) -> T): T {
        val c = td()
        val lease = c.fullDownloads.guard(fileId) { c.fullDownloads.acquire(fileId) }
        try {
            val f = c.send(TdApi.GetFile(fileId))
            if (f.local?.isDownloadingCompleted == true && File(f.local.path).isFile && File(f.local.path).canRead() && (f.size <= 0 || File(f.local.path).length() == f.size)) {
                onProgress(File(f.local.path).length(), f.size)
                return use(File(f.local.path))
            }
            val downloaded = coroutineScope {
                val done = CompletableDeferred<TdApi.File>()
                val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                    c.updates.collect { u ->
                        if (u is TdApi.UpdateFile && u.file.id == fileId) {
                            val total = if (u.file.size > 0) u.file.size else u.file.expectedSize
                            onProgress(u.file.local?.downloadedSize ?: 0, total)
                            if (u.file.local?.isDownloadingCompleted == true) done.complete(u.file)
                        }
                    }
                }
                // v2.9.45: a full download with no byte movement used to await forever (the download
                // looked dead on those videos). Fail a stuck transfer so the worker retries it instead.
                var lastBytes = f.local?.downloadedSize ?: 0L
                var lastMoveAt = System.currentTimeMillis()
                val watchdog = launch {
                    while (true) {
                        kotlinx.coroutines.delay(10_000L)
                        val cur = runCatching { c.send(TdApi.GetFile(fileId)) }.getOrNull()
                        if (cur?.local?.isDownloadingCompleted == true) return@launch
                        val nowBytes = cur?.local?.downloadedSize ?: lastBytes
                        if (nowBytes > lastBytes) {
                            lastBytes = nowBytes
                            lastMoveAt = System.currentTimeMillis()
                        } else if (System.currentTimeMillis() - lastMoveAt >= 120_000L) {
                            done.completeExceptionally(java.io.IOException("Download ruk gayi (2 min se koi byte nahi) - phir koshish hogi"))
                            return@launch
                        } else if (cur?.local?.isDownloadingActive != true) {
                            // TDLib paused the transfer (window/limit reached): nudge it once per check.
                            runCatching { c.send(TdApi.DownloadFile(fileId, priority, 0, 0, false)) }
                        }
                    }
                }
                try {
                    val started = c.fullDownloads.guard(fileId) {
                        // A bounded stream request, even at offset0, may ignore a limit change.
                        // The first full-file owner replaces it once. Other full readers join it.
                        if (lease.first && f.local?.isDownloadingActive == true)
                            runCatching { c.send(TdApi.CancelDownloadFile(fileId, false)) }
                        c.send(TdApi.DownloadFile(fileId, priority, 0, 0, false))
                    }
                    if (started.local?.isDownloadingCompleted == true) done.complete(started)
                    val complete = done.await()
                    val local = File(complete.local.path)
                    if (!local.isFile || !local.canRead() || (complete.size > 0 && local.length() != complete.size))
                        throw java.io.IOException("Downloaded file is incomplete or unavailable")
                    local
                } finally { collector.cancel(); watchdog.cancel() }
            }
            return use(downloaded)
        } catch (e: Exception) {
            withContext(NonCancellable) {
                c.fullDownloads.guard(fileId) {
                    lease.close()
                    if (!c.fullDownloads.active(fileId)) runCatching { c.send(TdApi.CancelDownloadFile(fileId, false)) }
                }
            }
            throw e
        } finally {
            withContext(NonCancellable) { c.fullDownloads.guard(fileId) { lease.close() } }
        }
    }

    // ------------------------------------------------------------ v2.9 split files (> Telegram's per-file limit)

    /** Parts of the split file whose part 1 is [headId], in order; empty for a normal file. */
    suspend fun splitParts(headId: Long): List<PartEntity> = dao.partsOfHead(headId)

    fun isSplitComplete(parts: List<PartEntity>): Boolean =
        parts.isNotEmpty() && parts.size == parts.first().count && parts.map { it.idx } == (1..parts.first().count).toList()

    /** A part's current TDLib file id (ids can change after a re-login); re-reads the message when needed. */
    suspend fun partFileId(p: PartEntity): Int {
        val c = td()
        if (p.fileId != 0 && runCatching { c.send(TdApi.GetFile(p.fileId)) }.isSuccess) return p.fileId
        val chat = savedChatId.takeIf { it != 0L } ?: throw TdException(0, "Telegram not connected")
        val m = runCatching { c.send(TdApi.GetMessage(chat, p.messageId)) }.getOrNull()
            ?: throw TdException(404, "Part ${p.idx}/${p.count} nahi mila (Telegram se delete ho gaya?)")
        val mapped = TdMapper.map(m) ?: throw TdException(404, "Part ${p.idx}/${p.count} nahi mila")
        toPart(mapped)?.let { dao.upsertParts(listOf(it)) }
        return mapped.fileId
    }

    /** Each part's byte size (from the list, else asked from Telegram). */
    suspend fun partSizes(parts: List<PartEntity>): List<Long> = parts.map { p ->
        if (p.size > 0) p.size else {
            val f = td().send(TdApi.GetFile(partFileId(p)))
            if (f.size > 0) f.size else f.expectedSize
        }
    }

    private fun checkSplit(parts: List<PartEntity>) {
        if (!isSplitComplete(parts)) {
            val have = parts.map { it.idx }.toSet()
            val count = parts.firstOrNull()?.count ?: 0
            val missing = (1..count).filter { it !in have }
            throw TdException(404, "Is file ke kuch parts nahi mile (" + missing.joinToString(", ") { "part $it" } + "). Telegram mein delete ho gaye?")
        }
    }

    /**
     * Appends parts [startPart] … end to [out] (positioned where the done parts end). Each part is downloaded by TDLib,
     * copied over, then its TDLib copy is deleted (so a 6 GB file never needs 12 GB). [onPartDone] gets the parts done so far.
     */
    suspend fun appendParts(
        parts: List<PartEntity>, sizes: List<Long>, startPart: Int, out: java.nio.channels.FileChannel, priority: Int,
        onProgress: (Long, Long) -> Unit, onPartDone: (Int) -> Unit,
    ) {
        val map = com.ghostsensei.drive.core.PartMap(sizes)
        for (i in startPart until parts.size) {
            val fid = partFileId(parts[i])
            val base = map.doneBefore(i)
            useDownloadedFile(fid, priority, { d, _ -> onProgress(base + d, map.total) }) { f ->
                if (f.length() != sizes[i]) throw java.io.IOException("Part ${i + 1} adhoora mila (${f.length()} / ${sizes[i]})")
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    java.io.FileInputStream(f).channel.use { src ->
                        var pos = 0L
                        while (pos < sizes[i]) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            onProgress(base + pos, map.total)
                            if (context.cacheDir.usableSpace < 128L * 1024 * 1024) throw java.io.IOException("Not enough storage")
                            val n = src.transferTo(pos, minOf(sizes[i] - pos, 1L shl 20), out)
                            if (n <= 0) throw java.io.IOException("write failed")
                            pos += n
                        }
                    }
                    out.force(false)
                }
            }
            val c = td()
            c.fullDownloads.guard(fid) {
                if (!c.fullDownloads.active(fid) && !prefs.isPermanentDownload(parts[i].messageId, fid))
                    runCatching { c.send(TdApi.DeleteFile(fid)) }
            }
            onPartDone(i + 1)
            onProgress(map.doneBefore(i + 1), map.total)
        }
    }

    /** Joins a split file into the app cache (resumable: finished parts are kept across retries). */
    private suspend fun joinSplitToCache(item: ItemEntity, parts: List<PartEntity>, priority: Int, onProgress: (Long, Long) -> Unit): File {
        checkSplit(parts)
        val sizes = partSizes(parts)
        val dir = File(context.cacheDir, "joined/${item.messageId}").apply { mkdirs() }
        val out = File(dir, sanitizeFileName(item.name))
        val state = File(dir, ".parts_done")
        val map = com.ghostsensei.drive.core.PartMap(sizes)
        var done = runCatching { state.readText().trim().toInt() }.getOrDefault(0).coerceIn(0, parts.size)
        if (done == parts.size && out.length() == map.total) return out
        if (out.length() < map.doneBefore(done)) done = 0
        val need = map.total - map.doneBefore(done) + (sizes.maxOrNull() ?: 0L)
        if (dir.usableSpace < need) throw java.io.IOException(
            "Phone mein jagah kam hai: is file ke liye ${com.ghostsensei.drive.core.formatBytes(need)} khaali chahiye")
        java.io.RandomAccessFile(out, "rw").use { raf ->
            val ch = raf.channel
            ch.truncate(map.doneBefore(done))
            ch.position(map.doneBefore(done))
            onProgress(map.doneBefore(done), map.total)
            appendParts(parts, sizes, done, ch, priority, onProgress) { n -> state.writeText(n.toString()) }
        }
        return out
    }

    /**
     * Called when the streaming player closes or goes to background (A2).
     * Cancels active streaming download and deletes temporary local parts unless the user explicitly downloaded the file,
     * then enforces the rolling stream cache cap.
     */
    /**
     * v2.9.43: file ids whose after-close grace delete is scheduled; reopening cancels it.
     * v2.9.46: the window comes from Settings > Cache Clear (default 60 s), read at close time.
     */
    private val graceReleaseJobs = java.util.concurrent.ConcurrentHashMap<Int, Job>()

    /**
     * v2.9.43 (Kanha: back ke baad hi temporary delete; grace ke andar wapas aaya toh kuchh na jaye):
     * the TDLib phone copy of a released stream is deleted only after the configured cache-clear delay.
     * [retainStreamedFile] (the same video opened again) cancels the pending delete. Permanent downloads are
     * never deleted, as before. v2.9.46: the ongoing temporary download itself is cancelled AT close.
     */
    fun releaseStreamedFile(messageId: Long, fileId: Int) {
        val graceMs = prefs.cacheClearAfterSec.value * 1000L
        com.ghostsensei.drive.core.ReleaseGrace.markReleased(fileId, graceMs)
        graceReleaseJobs[fileId]?.cancel()
        // Download keeps running for the grace time (accidental Back); the grace job below cancels it and deletes the temporary copy.
        // Capture THIS account's client: a grace job that fires after an account switch must never send
        // cancels/deletes into another account's session.
        val atRelease = client
        com.ghostsensei.drive.player.SessionCachePins.graceMs = graceMs
        graceReleaseJobs[fileId] = scope.launch {
            delay(graceMs)
            graceReleaseJobs.remove(fileId)
            val c = atRelease ?: return@launch
            if (com.ghostsensei.drive.core.ReleasePlan.mayDeleteAfterGrace(
                    isPermanent = prefs.isPermanentDownload(messageId, fileId),
                    fullDownloadActive = c.fullDownloads.active(fileId),
                    sameAccount = client === c,
                )
            ) {
                c.fullDownloads.guard(fileId) {
                    if (!c.fullDownloads.active(fileId)) {
                        runCatching { c.send(TdApi.CancelDownloadFile(fileId, false)) }
                        runCatching { c.send(TdApi.DeleteFile(fileId)) }
                    }
                }
            }
            optimizeStreamStorage()
            refreshCacheSize()
        }
    }

    /** v2.9.43: the same video is open again inside the grace window - keep everything already downloaded. */
    fun retainStreamedFile(messageId: Long, fileId: Int) {
        com.ghostsensei.drive.core.ReleaseGrace.retain(fileId)
        graceReleaseJobs.remove(fileId)?.cancel()
    }

    /**
     * v2.9.5: players open right now (Ghost Player). While one is open the stream-cache cleanup leaves TDLib's files
     * alone: v2.9.4 deleted the file being streamed (see [com.ghostsensei.drive.player.StreamCachePolicy]).
     */
    val playersOpen = java.util.concurrent.atomic.AtomicInteger(0)

    /** Kept for callers: v2.9.8 the stream cache is trimmed by [trimCache]. */
    suspend fun optimizeStreamStorage() { trimCache() }

    private val trimLock = kotlinx.coroutines.sync.Mutex()

    /** Is an upload / download (Gallery save) running or about to run? Their files are left alone. */
    private fun transfersBusy(): Boolean = com.ghostsensei.drive.jobs.OfflineProgress.snaps.value.any { it.state == "RUNNING" } || runCatching {
        wm.getWorkInfosByTag(TAG_TRANSFER).get().any { it.state == androidx.work.WorkInfo.State.RUNNING }
    }.getOrDefault(true)

    /**
     * v2.9.8 storage fix (Kanha: the app must keep nothing; videos only stream and are thrown away). Runs on app
     * start, when the app goes to the background, when the player closes and from Settings › "Cache saaf karo".
     *  1. every drive file's phone copy (complete or partial) is deleted through TDLib DeleteFile — the file stays in
     *     Telegram — except a file being downloaded/streamed, an editor's pinned file, and the newest pictures inside
     *     100 MB (grid previews; all of them go with [force]);
     *  2. TDLib OptimizeStorage, immunity 0, 1-day ttl, size ≤ the cap (0 with [force]) for anything else it holds;
     *  3. a disk sweep of TDLib's files folder (partial "temp" leftovers, files TDLib no longer knows) and the app's
     *     own scratch folders.
     * Nothing touches TDLib's files while a player is open or a transfer runs (v2.9.4 deleted a file mid-play).
     * Returns bytes freed on disk.
     */
    suspend fun trimCache(force: Boolean = false): Long {
        if (!trimLock.tryLock()) return 0L
        try {
            val before = diskUsage()
            val c = client
            val playerOpen = playersOpen.get() > 0
            val transfers = transfersBusy()
            val busy = playerOpen || transfers
            val keptPaths = HashSet<String>()
            if (c != null && c.auth.value == AuthUi.Ready && !busy) {
                runCatching { moveOfflineToGalleryOnce(c) }
                runCatching { deleteLocalCopies(c, force, keptPaths) }.onFailure { Log.w(TAG, "trim copies", it) }
                // v2.9.8: inside the 300 MB whole-app budget (APK + data + cache)
                val capBytes = com.ghostsensei.drive.core.CacheTrim.effectiveCapBytes(prefs.streamCacheCapMb.value, apkBytes(), fixedDataBytes())
                runCatching {
                    c.send(
                        TdApi.OptimizeStorage(
                            if (force) 0L else capBytes,
                            if (force) 0 else 24 * 3600,
                            -1,
                            0,
                            arrayOf(
                                TdApi.FileTypeVideo(), TdApi.FileTypeAudio(), TdApi.FileTypeDocument(), TdApi.FileTypeAnimation(),
                                TdApi.FileTypeVoiceNote(), TdApi.FileTypeVideoNote(),
                            ),
                            longArrayOf(), longArrayOf(), false, 0,
                        )
                    )
                }
            }
            runCatching { sweepTelegramDir(busy || c == null, force, keptPaths) }
            runCatching { sweepScratch(transfers, force) }
            val after = diskUsage()
            refreshCacheSize()
            return (before - after).coerceAtLeast(0L)
        } finally {
            trimLock.unlock()
        }
    }

    private suspend fun deleteLocalCopies(c: TdClient, force: Boolean, keptPaths: MutableSet<String>) {
        val items = dao.allItemsNow()
        val parts = runCatching { dao.allParts() }.getOrDefault(emptyList())
        data class Cand(val fileId: Int, val isImage: Boolean, val messageId: Long)
        val cands = LinkedHashMap<Int, Cand>()
        for (it in items) if (it.fileId != 0) cands.putIfAbsent(it.fileId, Cand(it.fileId, it.kind == FileKind.IMAGE.name && it.size in 1..6_000_000, it.messageId))
        for (p in parts) if (p.fileId != 0) cands.putIfAbsent(p.fileId, Cand(p.fileId, false, p.messageId))
        val copies = ArrayList<com.ghostsensei.drive.core.CacheTrim.LocalCopy>()
        val pathOf = HashMap<Int, String>()
        for (cand in cands.values) {
            if (com.ghostsensei.drive.core.ReleaseGrace.inGrace(cand.fileId)) continue   // v2.9.43: after-back 30 s grace
            val f = runCatching { c.send(TdApi.GetFile(cand.fileId)) }.getOrNull() ?: continue
            val local = f.local ?: continue
            val path = local.path.orEmpty()
            val bytes = if (local.isDownloadingCompleted) maxOf(local.downloadedSize, f.size) else local.downloadedSize
            if (path.isEmpty() && bytes <= 0L) continue
            pathOf[cand.fileId] = path
            val keep = prefs.isPermanentDownload(cand.messageId, cand.fileId)
            copies += com.ghostsensei.drive.core.CacheTrim.LocalCopy(
                fileId = cand.fileId,
                isImage = cand.isImage,
                bytes = maxOf(bytes, if (path.isNotEmpty()) File(path).length().coerceAtMost(1L) else 0L),
                lastUsedMs = if (path.isNotEmpty()) File(path).lastModified() else 0L,
                downloading = local.isDownloadingActive,
                pinned = path.isNotEmpty() && path in pinnedPaths,
                keep = keep,
            )
        }
        val del = com.ghostsensei.drive.core.CacheTrim.toDelete(copies, force).toSet()
        for (cp in copies) if (cp.fileId !in del) pathOf[cp.fileId]?.takeIf { it.isNotEmpty() }?.let { keptPaths += it }
        for (fid in del) runCatching { c.send(TdApi.DeleteFile(fid)) }
        if (del.isNotEmpty()) Log.i(TAG, "trim: deleted ${del.size} local copies")
    }

    /**
     * v2.9.8, once: up to v2.9.7 a Download also kept TDLib's copy as "offline" — every downloaded file was on the
     * phone twice (Gallery + app). The Gallery copy stays; the app's copy is deleted and the offline flag cleared.
     */
    private suspend fun moveOfflineToGalleryOnce(c: TdClient) {
        if (prefs.plainBool("offline_to_gallery_v298")) return
        val ids = prefs.legacyPermanentSets().first.mapNotNull { it.toLongOrNull() }.toSet() - prefs.offlineIds.value
        for (msgId in ids) {
            val item = dao.item(msgId)
            val fileIds = ((listOfNotNull(item?.fileId)) + dao.partsOfHead(msgId).map { it.fileId }).filter { it != 0 }.distinct()
            prefs.unmarkPermanentDownload(msgId, fileIds)
            for (fid in fileIds) runCatching { c.send(TdApi.DeleteFile(fid)) }
        }
        prefs.rebuildPermanentFiles(emptyList())
        prefs.setPlainBool("offline_to_gallery_v298", true)
    }

    private fun tdFilesRoot(): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "telegram")

    private fun sweepTelegramDir(busy: Boolean, force: Boolean, keptPaths: Set<String>) {
        if (busy) return
        val now = System.currentTimeMillis()
        tdFilesRoot().listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            dir.walkTopDown().filter { it.isFile }.forEach { f ->
                val ok = com.ghostsensei.drive.core.CacheTrim.sweepTelegramFile(
                    dirName = dir.name, ageMs = now - f.lastModified(), kept = f.absolutePath in keptPaths,
                    pinned = f.absolutePath in pinnedPaths, busy = playersOpen.get() > 0, force = force,
                )
                if (ok) runCatching { f.delete() }
            }
        }
    }

    private fun sweepScratch(transfers: Boolean, force: Boolean) {
        val now = System.currentTimeMillis()
        val root = context.cacheDir
        root.listFiles()?.forEach { top ->
            if (top.isFile) {
                if (com.ghostsensei.drive.core.CacheTrim.sweepScratch("", top.name, now - top.lastModified(), transfers, force)) runCatching { top.delete() }
            } else top.walkBottomUp().forEach { f ->
                if (f.isFile && com.ghostsensei.drive.core.CacheTrim.sweepScratch(top.name, f.name, now - f.lastModified(), transfers, force)) runCatching { f.delete() }
                else if (f.isDirectory && f != top && (f.list()?.isEmpty() == true)) runCatching { f.delete() }
            }
        }
    }

    private fun realBytes(f: File): Long {
        val blocks = runCatching { android.system.Os.stat(f.absolutePath).st_blocks }.getOrNull()
        return com.ghostsensei.drive.player.StreamCachePolicy.diskBytes(f.length(), blocks)
    }

    /** Real disk use of TDLib's files (minus small previews) + the app's cache folder. */
    private fun diskUsage(): Long {
        var bytes = 0L
        tdFilesRoot().listFiles()?.filter { it.isDirectory && it.name != "thumbnails" && it.name != "profile_photos" }?.forEach { dir ->
            dir.walkTopDown().forEach { f -> if (f.isFile) bytes += realBytes(f) }
        }
        context.cacheDir.walkTopDown().forEach { f -> if (f.isFile) bytes += realBytes(f) }
        return bytes
    }

    fun refreshCacheSize(): Long {
        val bytes = runCatching { diskUsage() }.getOrDefault(0L)
        _cacheBytes.value = bytes
        runCatching { _appBytes.value = com.ghostsensei.drive.core.CacheTrim.appTotal(apkBytes(), fixedDataBytes(), bytes) }
        return bytes
    }

    // v2.9.8: whole-app size on the phone (APK + data + cache), shown as "App size: X MB / 300 MB"
    private val _appBytes = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val appBytes: kotlinx.coroutines.flow.StateFlow<Long> = _appBytes

    private fun apkBytes(): Long = runCatching {
        val ai = context.applicationInfo
        File(ai.sourceDir).length() + (ai.splitSourceDirs?.sumOf { File(it).length() } ?: 0L)
    }.getOrDefault(0L)

    /** Databases + the app's own small files (themes, bots cache, prefs) + TDLib's database — everything that is not cache. */
    private fun fixedDataBytes(): Long {
        val root = context.dataDir
        val td = tdFilesRoot().absolutePath
        val cache = context.cacheDir.absolutePath
        var b = 0L
        root.walkTopDown().onEnter { d -> !d.absolutePath.startsWith(cache) && !d.absolutePath.startsWith(td) }
            .forEach { f -> if (f.isFile) b += realBytes(f) }
        // TDLib's thumbnails / profile photos live under its files root and are not part of diskUsage()
        tdFilesRoot().listFiles()?.filter { it.isDirectory && (it.name == "thumbnails" || it.name == "profile_photos") }
            ?.forEach { d -> d.walkTopDown().forEach { f -> if (f.isFile) b += realBytes(f) } }
        return b
    }

    /** Small preview image path (downloads the thumbnail, a few KB). */
    suspend fun thumbnailPath(item: ItemEntity): String? {
        val c = client ?: return null
        val id = item.thumbFileId
        if (id != null) {
            val f = runCatching { c.send(TdApi.DownloadFile(id, 1, 0, 0, true)) }.getOrNull()
            if (f?.local?.isDownloadingCompleted == true) return f.local.path
            val fresh = refreshItem(item.messageId)
            val id2 = fresh?.thumbFileId
            if (id2 != null && id2 != id) {
                val f2 = runCatching { c.send(TdApi.DownloadFile(id2, 1, 0, 0, true)) }.getOrNull()
                if (f2?.local?.isDownloadingCompleted == true) return f2.local.path
            }
        }
        // v2.9.32: a full-size image fallback is a download; none while a video is open (PlaybackGate)
        if (item.kind == FileKind.IMAGE.name && item.size in 1..6_000_000 &&
            com.ghostsensei.drive.ai.PlaybackGate.backgroundMayDownload(com.ghostsensei.drive.ai.PlayerBus.openItemId)) {
            val f = runCatching { c.send(TdApi.DownloadFile(item.fileId, 1, 0, 0, true)) }.getOrNull()
            if (f?.local?.isDownloadingCompleted == true) return f.local.path
        }
        return null
    }

    /**
     * v2.9.53: the item's own bytes only when they are ALREADY fully on the phone (downloaded / fully watched).
     * Never starts a download - used for middle-frame video thumbnails.
     */
    suspend fun readyLocalPath(item: ItemEntity): String? {
        val c = client ?: return null
        val f = runCatching { c.send(TdApi.GetFile(item.fileId)) }.getOrNull() ?: return null
        val p = f.local?.path ?: return null
        return if (f.local?.isDownloadingCompleted == true && File(p).isFile && File(p).canRead()) p else null
    }

    // ------------------------------------------------------------ uploads / downloads as background work

    data class SourceInfo(val name: String, val size: Long, val mime: String)

    fun describe(uri: Uri): SourceInfo {
        var name: String? = null
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) {
                    val ni = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = cur.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0 && !cur.isNull(ni)) name = cur.getString(ni)
                    if (si >= 0 && !cur.isNull(si)) size = cur.getLong(si)
                }
            }
        }
        if (name == null && uri.scheme == "file") name = uri.lastPathSegment   // v2.9.24: staged share files keep their name
        val mime = context.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extensionOf(name ?: ""))
            ?: "application/octet-stream"
        val finalName = name ?: ("file_" + System.currentTimeMillis() +
            (MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { ".$it" } ?: ""))
        return SourceInfo(sanitizeFileName(finalName), size, mime)
    }

    fun enqueueUploads(uris: List<Uri>, folderId: String?, persist: Boolean = true, wifiOnly: Boolean = false, expectedExternalAccount: String? = null): Int {
        uris.forEachIndexed { index, uri ->
            if (persist) runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val info = describe(uri)
            val req = OneTimeWorkRequestBuilder<UploadWorker>()
                .setInputData(workDataOf(
                    UploadWorker.KEY_URI to uri.toString(),
                    UploadWorker.KEY_FOLDER to folderId,
                    UploadWorker.KEY_NAME to info.name,
                    UploadWorker.KEY_SEQ to index,
                    "transfer_account" to Accounts.activeId(context),
                ).let { data ->
                    if (expectedExternalAccount == null) data else androidx.work.Data.Builder().putAll(data)
                        .putString(com.ghostsensei.drive.player.external.ExternalSavePolicy.KEY_ACCOUNT, expectedExternalAccount).build()
                })
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG_TRANSFER).addTag("up").addTag("name:${info.name}")
                .build()
            val workName = "up-" + uri.toString().hashCode() + "-" + (folderId ?: "root") + "-$index"
            wm.enqueueUniqueWork(if (expectedExternalAccount == null) workName else "$workName-external-$expectedExternalAccount", ExistingWorkPolicy.KEEP, req)
        }
        return uris.size
    }

    // ------------------------------------------------------------ low-quality copies (v2.3)

    fun renditionsFlow(messageId: Long): Flow<List<RenditionEntity>> = dao.renditionsFlow(messageId)

    suspend fun renditionFileId(r: RenditionEntity): Int {
        val c = client ?: return r.fileId
        if (r.fileId != 0 && runCatching { c.send(TdApi.GetFile(r.fileId)) }.isSuccess) return r.fileId
        val chat = savedChatId.takeIf { it != 0L } ?: return r.fileId
        val m = runCatching { c.send(TdApi.GetMessage(chat, r.messageId)) }.getOrNull() ?: return 0
        val mapped = TdMapper.map(m) ?: return 0
        dao.upsertRendition(r.copy(fileId = mapped.fileId, size = if (mapped.size > 0) mapped.size else r.size))
        return mapped.fileId
    }

    suspend fun saveRendition(r: RenditionEntity) {
        dao.deleteItems(listOf(r.messageId))
        dao.upsertRendition(r)
        metaChanged()
    }

    fun enqueueDownload(item: ItemEntity) {
        // v2.9.8: a Download is the user's own copy in Gallery / Downloads; the app keeps nothing (no "offline" copy).
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_MSG to item.messageId, "transfer_account" to Accounts.activeId(context)))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_TRANSFER).addTag("down").addTag("name:${item.name}")
            .build()
        wm.enqueueUniqueWork(downWorkName(item.messageId), ExistingWorkPolicy.KEEP, req)
    }

    /** v2.9.45: offline saves are durable work (survive Back / background / process restart), same as downloads. */
    fun enqueueOfflineSave(item: ItemEntity) {
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_MSG to item.messageId, DownloadWorker.KEY_MODE to DownloadWorker.MODE_OFFLINE, "transfer_account" to Accounts.activeId(context)))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_TRANSFER).addTag("off").addTag("name:${item.name}")
            .build()
        wm.enqueueUniqueWork(offWorkName(item.messageId), ExistingWorkPolicy.KEEP, req)
    }

    private fun resumePendingWork() { /* WorkManager keeps queued work across restarts on its own. */ }

    fun cancelWork(id: UUID) { wm.cancelWorkById(id) }

    fun clearFinishedTransfers() { wm.pruneWork() }

    /** Settings › "Cache saaf karo": deletes every phone copy (files stay safe in Telegram), without logging out. Returns bytes freed. */
    suspend fun clearDownloadedCache(): Long = trimCache(force = true)

    // ------------------------------------------------------------ logout

    suspend fun logout() {
        wm.cancelAllWork()
        runCatching { client?.send(TdApi.LogOut()) }
        wipeLocal()
    }

    suspend fun wipeLocal() {
        dao.clearItems(); dao.clearFolders(); runCatching { dao.clearParts() }
        File(context.cacheDir, "joined").deleteRecursively()
        prefs.clearSession()
        savedChatId = 0
        _me.value = null
        runCatching { com.ghostsensei.drive.td.PrivateLinks.clearLocal() }
        File(context.cacheDir, "share").deleteRecursively()
        File(context.cacheDir, "up").deleteRecursively()
        refreshCacheSize()
    }

    fun itemsIn(folderId: String?, kind: String): Flow<List<ItemEntity>> = dao.itemsIn(folderId, kind)

    companion object {
        const val TAG = "GhostDrive"
        const val TAG_TRANSFER = "transfer"
        /** Unique-work names for durable transfers; both are cancelled together from the UI. JVM-tested. */
        fun downWorkName(messageId: Long) = "down-$messageId"
        fun offWorkName(messageId: Long) = "off-$messageId"
    }
}

