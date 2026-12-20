package com.ghostsensei.drive.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.PlaybackGate
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.jobs.OfflineProgress
import com.ghostsensei.drive.player.TdFileGateway
import com.ghostsensei.drive.work.AutoBackupWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.io.File

enum class Tab { HOME, STARRED, PHOTOS, FILES }
/** v2.9.50 (Shakti, Nov 20): Photos tab layouts — grid tiles, long list, or the YouTube-style full-width feed. */
enum class PhotosLayout { GRID, LIST }
enum class SortBy { DATE, NAME, SIZE, MY_ORDER }
enum class KindFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    DOCS("Documents"),
    AUDIO("Audio"),
    APPS("APKs"),
    OTHER("Other"),
}

data class Transfer(
    val id: java.util.UUID,
    val name: String,
    val upload: Boolean,
    val phase: String,
    val done: Long,
    val total: Long,
    val state: WorkInfo.State,
    val error: String?,
    /** An on-device edit job (progress is a percent while processing). */
    val edit: Boolean = false,
)

data class OpenJob(val name: String, val done: Long, val total: Long)

sealed interface ActiveViewer {
    /** v2.9.31: [autoPlay] false when the player comes back to the screen (Back), so it never starts again by itself. */
    data class Player(val item: ItemEntity, val queue: List<ItemEntity>, val autoPlay: Boolean = true, val minimized: Boolean = false, val openSessionId: Long = 0L) : ActiveViewer
    data class ImagePager(val images: List<ItemEntity>, val initialMessageId: Long) : ActiveViewer
    data class Pdf(val item: ItemEntity) : ActiveViewer
    data class Text(val item: ItemEntity) : ActiveViewer
}

sealed interface UiEvent {
    data class Toast(val text: String) : UiEvent
    data class OpenExternal(val file: File, val mime: String, val name: String) : UiEvent
    data class Share(val file: File, val mime: String, val name: String) : UiEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class DriveViewModel @JvmOverloads constructor(
    app: Application,
    val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : AndroidViewModel(app) {
    private val repo = Graph.repo
    private val dao = repo.dao
    val prefs = Graph.prefs

    val orderEditing = MutableStateFlow(false)
    val finishOrderEdit = MutableStateFlow<(() -> Unit)?>(null)

    private val folderSortMemory = FolderSortMemory<SortBy>()

    private fun loadSavedFolderSort(folderId: String?): SortBy? {
        val key = "sort_folder_${folderId ?: "root"}"
        val raw = savedStateHandle.get<String>(key) ?: runCatching { prefs.acctString(key, "") }.getOrDefault("")
        return raw.takeIf { it.isNotBlank() }?.let { runCatching { SortBy.valueOf(it) }.getOrNull() }
    }

    private fun persistFolderSort(folderId: String?, s: SortBy) {
        val key = "sort_folder_${folderId ?: "root"}"
        savedStateHandle[key] = s.name
        savedStateHandle["nav_sort_by"] = s.name
        runCatching { prefs.setAcctString(key, s.name); prefs.setAcctString("nav_sort_by", s.name) }
    }

    val tab = MutableStateFlow(
        (savedStateHandle.get<String>("nav_tab") ?: runCatching { prefs.acctString("nav_tab", "") }.getOrDefault(""))
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { Tab.valueOf(it) }.getOrNull() }
            ?: Tab.HOME
    )

    val folderStack = MutableStateFlow<List<String>>(
        (savedStateHandle.get<String>("nav_folder_stack") ?: runCatching { prefs.acctString("nav_folder_stack", "") }.getOrDefault(""))
            .split('/')
            .filter { it.isNotBlank() }
    )

    val query = MutableStateFlow(savedStateHandle.get<String>("nav_query") ?: "")
    val searchActive = MutableStateFlow(savedStateHandle.get<Boolean>("nav_search_active") ?: false)

    val kindFilter = MutableStateFlow(
        (savedStateHandle.get<String>("nav_kind_filter") ?: runCatching { prefs.acctString("nav_kind_filter", "") }.getOrDefault(""))
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { KindFilter.valueOf(it) }.getOrNull() }
            ?: KindFilter.ALL
    )

    val sortBy = MutableStateFlow(
        loadSavedFolderSort(folderStack.value.lastOrNull())
            ?: (savedStateHandle.get<String>("nav_sort_by") ?: runCatching { prefs.acctString("nav_sort_by", "") }.getOrDefault(""))
                .takeIf { it.isNotBlank() }
                ?.let { runCatching { SortBy.valueOf(it) }.getOrNull() }
            ?: if (prefs.hasCustomOrder(folderStack.value.lastOrNull())) SortBy.MY_ORDER else SortBy.DATE
    )

    // Sub-tab & sort state preserved in ViewModel + SavedStateHandle so returning from a video/folder never resets tabs or filters
    val photosShowVideos = MutableStateFlow(
        savedStateHandle.get<Boolean>("nav_photos_videos")
            ?: runCatching { prefs.acctBool("nav_photos_videos") }.getOrDefault(false)
    )
    val photosNewestFirst = MutableStateFlow(
        savedStateHandle.get<Boolean>("nav_photos_newest")
            ?: runCatching { prefs.acctString("nav_photos_newest", "true") != "false" }.getOrDefault(true)
    )
    /** v2.9.52 (Shakti, Nov 20): Photos tab layouts are grid/list only - the YouTube-style third view is gone.
     * Legacy pref values "true"/"false" still read; a stored "tube" falls back to the grid. */
    val photosLayout = MutableStateFlow(
        when ((savedStateHandle.get<Any>("nav_photos_grid") ?: runCatching { prefs.acctString("nav_photos_grid", "true") }.getOrDefault("true")).toString()) {
            "false", "list" -> PhotosLayout.LIST
            else -> PhotosLayout.GRID
        }
    )
    val homeKindFilter = MutableStateFlow(
        (savedStateHandle.get<String>("nav_home_kind") ?: runCatching { prefs.acctString("nav_home_kind", "") }.getOrDefault(""))
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { KindFilter.valueOf(it) }.getOrNull() }
            ?: KindFilter.ALL
    )
    val homeNewestFirst = MutableStateFlow(
        savedStateHandle.get<Boolean>("nav_home_newest")
            ?: runCatching { prefs.acctString("nav_home_newest", "true") != "false" }.getOrDefault(true)
    )
    val starredSectionOrdinal = MutableStateFlow(
        savedStateHandle.get<Int>("nav_starred_sec")
            ?: runCatching { prefs.acctString("nav_starred_sec", "0").toIntOrNull() ?: 0 }.getOrDefault(0)
    )
    val starredBotsSelected = MutableStateFlow(
        savedStateHandle.get<Boolean>("nav_starred_bots")
            ?: runCatching { prefs.acctBool("nav_starred_bots") }.getOrDefault(false)
    )
    val starredNewestFirst = MutableStateFlow(
        savedStateHandle.get<Boolean>("nav_starred_newest")
            ?: runCatching { prefs.acctString("nav_starred_newest", "true") != "false" }.getOrDefault(true)
    )

    fun selectTab(next: Tab) {
        tab.value = next
        savedStateHandle["nav_tab"] = next.name
        runCatching { prefs.setAcctString("nav_tab", next.name) }
    }

    fun selectSortBy(next: SortBy) {
        sortBy.value = next
        val curFolder = folderStack.value.lastOrNull()
        folderSortMemory.leave(curFolder, next)
        persistFolderSort(curFolder, next)
    }

    fun selectKindFilter(next: KindFilter) {
        kindFilter.value = next
        savedStateHandle["nav_kind_filter"] = next.name
        runCatching { prefs.setAcctString("nav_kind_filter", next.name) }
    }

    fun setPhotosSubTab(videos: Boolean) {
        photosShowVideos.value = videos
        savedStateHandle["nav_photos_videos"] = videos
        runCatching { prefs.setPlainBool("nav_photos_videos", videos) }
    }

    fun setPhotosSortNewest(newest: Boolean) {
        photosNewestFirst.value = newest
        savedStateHandle["nav_photos_newest"] = newest
        runCatching { prefs.setAcctString("nav_photos_newest", newest.toString()) }
    }

    fun cyclePhotosLayout() {
        // v2.9.52 (Shakti, Nov 20): grid <-> list toggle only (the third view was removed on his request)
        val next = if (photosLayout.value == PhotosLayout.GRID) PhotosLayout.LIST else PhotosLayout.GRID
        photosLayout.value = next
        savedStateHandle["nav_photos_grid"] = next.name.lowercase()
        runCatching { prefs.setAcctString("nav_photos_grid", next.name.lowercase()) }
    }

    fun setHomeSubKind(k: KindFilter) {
        homeKindFilter.value = k
        savedStateHandle["nav_home_kind"] = k.name
        runCatching { prefs.setAcctString("nav_home_kind", k.name) }
    }

    fun setHomeSortNewest(newest: Boolean) {
        homeNewestFirst.value = newest
        savedStateHandle["nav_home_newest"] = newest
        runCatching { prefs.setAcctString("nav_home_newest", newest.toString()) }
    }

    fun setStarredSubSection(ordinal: Int, bots: Boolean) {
        starredSectionOrdinal.value = ordinal
        starredBotsSelected.value = bots
        savedStateHandle["nav_starred_sec"] = ordinal
        savedStateHandle["nav_starred_bots"] = bots
        runCatching {
            prefs.setAcctString("nav_starred_sec", ordinal.toString())
            prefs.setPlainBool("nav_starred_bots", bots)
        }
    }

    fun setStarredSortNewest(newest: Boolean) {
        starredNewestFirst.value = newest
        savedStateHandle["nav_starred_newest"] = newest
        runCatching { prefs.setAcctString("nav_starred_newest", newest.toString()) }
    }

    val selection = MutableStateFlow<Set<String>>(emptySet())
    val openJob = MutableStateFlow<OpenJob?>(null)
    val activeViewer = MutableStateFlow<ActiveViewer?>(null)
    private val viewerBack = com.ghostsensei.drive.ui.ViewerStack<ActiveViewer>()
    private var nextPlayerSessionId = 0L

    /** Shows [v]; what was on top before stays under it (Back returns there). Opened from the list, nothing is stacked. */
    fun showViewer(v: ActiveViewer) {
        val current = activeViewer.value
        // An explicit library open is a fresh player, even if its requested item equals the old one.
        val target = if (v is ActiveViewer.Player) v.copy(openSessionId = ++nextPlayerSessionId, minimized = false) else v
        // A floating player is background playback, not the visible viewer underneath this library tap.
        val retainCurrent = current !is ActiveViewer.Player || !current.minimized
        activeViewer.value = viewerBack.push(current, target, rememberCurrent = retainCurrent)
    }

    /** Closes the viewer on top and returns to the one under it (or the list). A player that comes back never auto-plays. */
    fun closeViewer() {
        val prev = viewerBack.pop()
        activeViewer.value = (prev as? ActiveViewer.Player)?.copy(autoPlay = false) ?: prev
    }

    /** v2.9.50 (Shakti, Nov 20): miniplayer — shrink the running player into a bottom strip; playback keeps going. */
    fun minimizeViewer() {
        activeViewer.value = (activeViewer.value as? ActiveViewer.Player)?.copy(minimized = true)
    }
    fun expandViewer() {
        activeViewer.value = (activeViewer.value as? ActiveViewer.Player)?.copy(minimized = false)
    }
    val showAiSheet = MutableStateFlow(false)
    private var openJobHandle: Job? = null

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    val sync = repo.sync
    val me = repo.me
    val cacheBytes = repo.cacheBytes
    val grid = prefs.grid
    val theme = prefs.theme
    val lang = prefs.lang
    val streamCacheCapMb = prefs.streamCacheCapMb
    val cacheClearAfterSec = prefs.cacheClearAfterSec
    val videoCacheMb = prefs.videoCacheMb
    fun setVideoCacheMb(mb: Int) = prefs.setVideoCacheMb(mb)
    val aiModelUrl = prefs.aiModelUrl

    private fun <T> StateFlowOf(f: kotlinx.coroutines.flow.Flow<T>, init: T): StateFlow<T> =
        f.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), init)

    val allFolders: StateFlow<Map<String, FolderEntity>> =
        StateFlowOf(dao.allFoldersFlow().map { l -> l.associateBy { it.id } }, emptyMap())

    // ------------------------------------------------------------ v2.7 drawer: Bin (prefs-backed, schema unchanged)
    val bin = com.ghostsensei.drive.ui.drawer.BinStore.get(app)
    val binEntries: StateFlow<Map<String, Long>> = bin.entries
    val binAutoEmpty: StateFlow<Boolean> = bin.autoEmpty

    private val binFilter: kotlinx.coroutines.flow.Flow<Pair<Set<String>, Set<String>>> =
        combine(bin.entries, bin.removed, dao.allFoldersFlow()) { e, removed, folders ->
            val keys = e.keys + removed.keys
            keys to com.ghostsensei.drive.ui.drawer.BinMath.hiddenFolders(keys, folders.associate { it.id to it.parentId })
        }

    private fun notBinned(list: List<DriveItem>, f: Pair<Set<String>, Set<String>>): List<DriveItem> {
        if (f.first.isEmpty()) return list
        return list.filter { i ->
            when (i) {
                is DriveItem.Folder -> i.key !in f.first && i.f.id !in f.second
                is DriveItem.File -> !com.ghostsensei.drive.ui.drawer.BinMath.isFileHidden(i.f.messageId, i.f.folderId, f.first, f.second)
            }
        }
    }

    private fun notBinnedItems(list: List<ItemEntity>, f: Pair<Set<String>, Set<String>>): List<ItemEntity> =
        if (f.first.isEmpty()) list
        else list.filter { !com.ghostsensei.drive.ui.drawer.BinMath.isFileHidden(it.messageId, it.folderId, f.first, f.second) }

    val binItems: StateFlow<List<Pair<DriveItem, Long>>> = StateFlowOf(
        combine(bin.entries, dao.allItems(""), dao.allFoldersFlow()) { e, items, folders ->
            com.ghostsensei.drive.ui.drawer.BinView.resolve(e, items, folders)
        }.flowOn(Dispatchers.Default),
        emptyList(),
    )

    val offline: StateFlow<List<ItemEntity>> = StateFlowOf(
        combine(dao.allItems(""), binFilter, prefs.offlineIds) { items, f, ids ->
            notBinnedItems(items.filter { com.ghostsensei.drive.core.OfflineFix.isOffline(it.messageId, ids) }, f)
        }.flowOn(Dispatchers.Default),
        emptyList(),
    )

    val recentAll: StateFlow<List<ItemEntity>> = StateFlowOf(
        combine(dao.allItems(""), binFilter) { items, f ->
            val ok = notBinnedItems(items, f)
            val byId = ok.associateBy { it.messageId }
            com.ghostsensei.drive.ui.drawer.RecentMath.order(ok.map { Triple(it.messageId, it.lastOpenedAt, it.date) }, 150).mapNotNull { byId[it] }
        }.flowOn(Dispatchers.Default),
        emptyList(),
    )

    val storage: StateFlow<com.ghostsensei.drive.ui.drawer.StorageBreakdown> = StateFlowOf(
        dao.allItems("").map { l -> com.ghostsensei.drive.ui.drawer.StorageMath.breakdown(l.map { it.kind to it.size }) }.flowOn(Dispatchers.Default),
        com.ghostsensei.drive.ui.drawer.StorageMath.breakdown(emptyList()),
    )

    fun restoreFromBin(items: List<DriveItem>) {
        if (items.isEmpty()) return
        bin.remove(items.map { it.key })
        val restoredAt = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            items.forEach { d -> if (d is DriveItem.File) runCatching { dao.item(d.f.messageId)?.let { dao.upsertItem(it.copy(lastOpenedAt = restoredAt)) } } }
        }
        restoredSinceToast += items.size
        restoreToastJob?.cancel()
        restoreToastJob = viewModelScope.launch {
            kotlinx.coroutines.delay(com.ghostsensei.drive.ui.drawer.BinBatch.TOAST_MERGE_MS)
            val n = restoredSinceToast
            restoredSinceToast = 0
            toast(com.ghostsensei.drive.ui.drawer.BinBatch.restoredText(n))
        }
    }

    fun restoreAllFromBin() = restoreFromBin(binItems.value.map { it.first })

    private var restoreToastJob: Job? = null
    private var restoredSinceToast = 0

    fun deleteForever(items: List<DriveItem>) = io {
        if (items.isEmpty()) return@io
        bin.forget(items.map { it.key })
        runCatching { repo.removeLocalCopies(items) }
        toast(tr("Removed from Ghost Drive · the file is still in your Telegram", "Ghost Drive se hata diya · file Telegram me safe hai", "Ghost Drive से हटा दिया · फ़ाइल Telegram में सुरक्षित है"))
    }

    private val offlineSaving = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    fun saveOffline(items: List<DriveItem>) {
        val files = items.filterIsInstance<DriveItem.File>().map { it.f }.distinctBy { it.messageId }.filter { offlineSaving.add(it.messageId) }
        selection.value = emptySet()
        if (files.isEmpty()) return
        toast(tr("Saving offline… it stays in Ghost Drive", "Offline save ho raha hai… Ghost Drive mein rahega", "ऑफ़लाइन सेव हो रहा है… Ghost Drive में रहेगा"))
        io {
            // v2.9.45: durable WorkManager-backed saves - Back/background/process restart no longer kill them.
            for (f in files) {
                repo.enqueueOfflineSave(f)
                offlineSaving.remove(f.messageId)
            }
        }
    }

    /**
     * Cancels an active offline or gallery download from the 3-dot menu or Offline list,
     * killing the active download job and cleaning up partial `.part` / temp files.
     */
    fun cancelDownload(item: DriveItem) = io {
        val f = (item as? DriveItem.File)?.f ?: return@io
        OfflineProgress.cancelForMessage(f.messageId)
        runCatching { WorkManager.getInstance(getApplication()).cancelUniqueWork(DriveRepository.downWorkName(f.messageId)) }
        runCatching { WorkManager.getInstance(getApplication()).cancelUniqueWork(DriveRepository.offWorkName(f.messageId)) }
        toast(tr("Download cancelled", "Download cancel ho gaya", "डाउनलोड रद्द किया गया"))
    }

    /** v2.9.6 "Remove from offline": only this phone's flag + the phone's own copy. The file stays in the drive and in Telegram. */
    fun removeFromOffline(items: List<DriveItem>) = io {
        val files = items.filterIsInstance<DriveItem.File>()
        if (files.isEmpty()) return@io
        for (f in files) {
            offlineSaving.remove(f.f.messageId)
            OfflineProgress.cancelForMessage(f.f.messageId)
            repo.removeOfflineCopy(f.f)
        }
        selection.value = emptySet()
        toast(tr("Removed from offline · the file is safe in your Drive", "Offline se hata diya, file Drive me safe hai", "ऑफ़लाइन से हटा दिया, फ़ाइल Drive में सुरक्षित है"))
    }

    val offlineIds: StateFlow<Set<Long>> = prefs.offlineIds

    fun isOffline(item: DriveItem): Boolean = (item as? DriveItem.File)?.let { prefs.isOffline(it.f.messageId) } ?: false

    fun emptyBin() = deletePermanently(binItems.value.map { it.first })

    private val permanentBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    val deleteProgress = MutableStateFlow<com.ghostsensei.drive.core.DeleteProgress?>(null)
    fun dismissDeleteProgress() { if (deleteProgress.value?.running == false) deleteProgress.value = null }

    fun deletePermanently(items: List<DriveItem>) {
        if (items.isEmpty() || !permanentBusy.compareAndSet(false, true)) return
        val deletionAccount = com.ghostsensei.drive.data.Accounts.activeId(getApplication())
        deleteProgress.value = com.ghostsensei.drive.core.DeleteProgress()
        io {
            try {
                val result = repo.deletePermanently(items) { deleteProgress.value = it }
                // Do not update another account after a switch.
                if (com.ghostsensei.drive.data.Accounts.activeId(getApplication()) != deletionAccount) return@io
                // Never hide unresolved selections or a folder that still contains unresolved files.
                if (result.completed == result.total && result.uncertain == 0 && result.pending == 0) {
                    bin.forget(items.map { it.key })
                    selection.value = emptySet()
                } else {
                    bin.forget(result.completedIds.map { "m:$it" })
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                deleteProgress.value = deleteProgress.value?.copy(running = false, phase = "Interrupted: check Telegram before trying again")
                throw e
            } catch (_: Exception) {
                deleteProgress.value = (deleteProgress.value ?: com.ghostsensei.drive.core.DeleteProgress()).copy(running = false, phase = "Stopped: check Telegram and the counts before trying again.")
            } finally { permanentBusy.set(false) }
        }
    }

    fun setBinAutoEmpty(on: Boolean) = bin.setAutoEmpty(on)

    internal suspend fun migrateTrashFolderToBinOnce() {
        if (prefs.plainBool(com.ghostsensei.drive.ui.drawer.TrashMigration.PREF_DONE)) return
        val folders = dao.allFolders()
        val ids = dao.allIds()
        if (ids.isEmpty() && folders.isEmpty()) return
        val plan = com.ghostsensei.drive.ui.drawer.TrashMigration.plan(folders, dao.itemsInFolders(folders.filter { it.parentId == null && it.name == com.ghostsensei.drive.ui.drawer.TrashMigration.NAME }.map { it.id }))
        if (!plan.isEmpty) {
            val moving: List<DriveItem> = plan.files.map { DriveItem.File(it) } + plan.folders.map { DriveItem.Folder(it) }
            if (moving.isNotEmpty()) {
                bin.add(plan.binKeys)
                repo.move(moving, null)
            }
            dao.deleteFolders(plan.trashFolderIds)
            bin.remove(plan.trashFolderIds.map { "f:$it" })
            repo.metaChanged()
            if (moving.isNotEmpty()) toast(tr(
                "${moving.size} item(s) from the old \"Trash\" folder are now in drawer › Bin (restore any time)",
                "Purane \"Trash\" folder ki ${moving.size} file(s) ab drawer › Bin mein hain (wapas la sakte ho)",
                "पुराने \"Trash\" फ़ोल्डर की ${moving.size} फ़ाइलें अब ड्रॉअर › बिन में हैं (वापस ला सकते हो)"))
        }
        prefs.setPlainBool(com.ghostsensei.drive.ui.drawer.TrashMigration.PREF_DONE, true)
    }

    private var autoEmptyDone = false

    fun autoEmptyBinIfDue() {
        if (autoEmptyDone) return
        autoEmptyDone = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                migrateTrashFolderToBinOnce()
                val ids = dao.allIds().toHashSet()
                val folderIds = dao.allFolders().map { it.id }.toHashSet()
                val gone = bin.entries.value.keys.filter { k ->
                    (k.startsWith("m:") && k.removePrefix("m:").toLongOrNull()?.let { it !in ids } != false) ||
                        (k.startsWith("f:") && k.removePrefix("f:") !in folderIds)
                }
                if (ids.isNotEmpty()) bin.remove(gone)
                if (!bin.autoEmpty.value) return@launch
                val expired = com.ghostsensei.drive.ui.drawer.BinMath.expired(bin.entries.value, System.currentTimeMillis()).toSet()
                if (expired.isEmpty()) return@launch
                val items = expired.mapNotNull { k ->
                    when {
                        k.startsWith("m:") -> k.removePrefix("m:").toLongOrNull()?.let { dao.item(it) }?.let { DriveItem.File(it) }
                        else -> dao.allFolders().firstOrNull { it.id == k.removePrefix("f:") }?.let { DriveItem.Folder(it) }
                    }
                }
                bin.forget(expired)
                if (items.isNotEmpty()) runCatching { repo.removeLocalCopies(items) }
                if (items.isNotEmpty()) toast(tr(
                    "Bin: ${items.size} old item(s) removed from Ghost Drive (still in Telegram)", "Bin: ${items.size} purani file(s) 30 din baad Ghost Drive se hati (Telegram me safe)", "बिन: ${items.size} पुरानी फ़ाइलें 30 दिन बाद Ghost Drive से हटीं (Telegram में सुरक्षित)"))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                autoEmptyDone = false
            }
        }
    }

    val currentFolder: StateFlow<String?> = StateFlowOf(folderStack.map { it.lastOrNull() }, folderStack.value.lastOrNull())

    val used: StateFlow<Long> = StateFlowOf(dao.usedBytes(), 0L)
    val count: StateFlow<Int> = StateFlowOf(combine(dao.allItems(""), binFilter) { l, f -> notBinnedItems(l, f).size }.flowOn(Dispatchers.Default), 0)
    val openDrawerPage = MutableStateFlow<String?>(null)
    val binCount: StateFlow<Int> = StateFlowOf(binItems.map { l -> l.count { it.first is DriveItem.File } }, 0)

    fun matches(k: KindFilter, item: ItemEntity): Boolean {
        val kind = runCatching { FileKind.valueOf(item.kind) }.getOrDefault(FileKind.OTHER)
        return when (k) {
            KindFilter.ALL -> true
            KindFilter.PHOTOS -> kind == FileKind.IMAGE
            KindFilter.VIDEOS -> kind == FileKind.VIDEO
            KindFilter.DOCS -> kind in setOf(FileKind.PDF, FileKind.DOC, FileKind.SHEET, FileKind.SLIDES, FileKind.TEXT, FileKind.CODE)
            KindFilter.AUDIO -> kind == FileKind.AUDIO
            KindFilter.APPS -> kind == FileKind.APK
            KindFilter.OTHER -> kind in setOf(FileKind.ARCHIVE, FileKind.OTHER)
        }
    }

    private fun sortItems(
        list: List<DriveItem>,
        s: SortBy,
        folderId: String?,
        ordersMap: Map<String, List<String>>,
    ): List<DriveItem> {
        val orderKey = folderId ?: MetaIndex.ROOT_ORDER_KEY
        val savedOrder = ordersMap[orderKey]
        if (s == SortBy.MY_ORDER && !savedOrder.isNullOrEmpty()) {
            val rank = savedOrder.withIndex().associate { (idx, key) -> key to idx }
            val (arranged, newest) = list.partition { it.key in rank }
            return arranged.sortedBy { rank[it.key] ?: Int.MAX_VALUE } +
                newest.sortedBy {
                    when (it) {
                        is DriveItem.Folder -> it.f.createdAt
                        is DriveItem.File -> it.f.date
                    }
                }
        }
        val folders = list.filterIsInstance<DriveItem.Folder>().sortedBy { it.name.lowercase() }
        val files = list.filterIsInstance<DriveItem.File>().let { fl ->
            when (s) {
                SortBy.DATE, SortBy.MY_ORDER -> fl.sortedByDescending { it.f.date }
                SortBy.NAME -> fl.sortedBy { it.name.lowercase() }
                SortBy.SIZE -> fl.sortedByDescending { it.f.size }
            }
        }
        return folders + files
    }

    /** Contents of the folder being browsed on the Files tab, smoothly diff-merged for 60fps updates. */
    private data class FolderRoute(val folder: String?, val kind: KindFilter, val sort: SortBy)
    private val routeItems = mutableMapOf<FolderRoute, StateFlow<List<DriveItem>>>()

    /** Route-bound streams stay cached in this ViewModel, so Back never lays out a parent
     * with a child's short/empty list and clamps the parent's saved scroll to zero. */
    // One account-bound local snapshot, shared by all routes. Same direct-file byte semantics as folder cards.
    val visibleFolderBytes:StateFlow<Map<String,Long>?> = StateFlowOf(combine(dao.allItems(""),binFilter) { all,bf ->
        notBinnedItems(all,bf).filter{it.folderId!=null}.groupBy{it.folderId!!}.mapValues{(_,items)->items.sumOf{it.size}}
    }.map<Map<String,Long>,Map<String,Long>?> { it }.flowOn(Dispatchers.Default),null)

    fun itemsForRoute(folder: String?, kind: KindFilter, sort: SortBy): StateFlow<List<DriveItem>> =
        routeItems.getOrPut(FolderRoute(folder, kind, sort)) {
            var previous: List<DriveItem> = emptyList()
            StateFlowOf(combine(dao.foldersIn(folder), dao.itemsIn(folder, ""), binFilter, prefs.folderOrders,visibleFolderBytes) { folders, items, bf, orders,bytes ->
                val fs = if (kind == KindFilter.ALL) folders.map { DriveItem.Folder(it) } else emptyList()
                val source=notBinned(fs + items.filter { matches(kind, it) }.map { DriveItem.File(it) },bf)
                val sorted = if(sort==SortBy.SIZE && bytes!=null) sectionSorted(source,sort,emptyList(),bytes) else sortItems(source,sort,folder,orders)
                DriveDiffUtil.diffMerge(previous, sorted).also { previous = it }
            }.flowOn(Dispatchers.Default), emptyList())
        }

    fun sortForRoute(folder: String?): SortBy =
        if (folder == folderStack.value.lastOrNull()) sortBy.value
        else folderSortMemory.peek(folder) ?: loadSavedFolderSort(folder) ?: SortBy.DATE

    val folderItems: StateFlow<List<DriveItem>> = StateFlowOf(
        combine(currentFolder, kindFilter, sortBy) { f, k, s -> FolderRoute(f, k, s) }
            .flatMapLatest { itemsForRoute(it.folder, it.kind, it.sort) },
        emptyList(),
    )

    val searchResults: StateFlow<List<DriveItem>> = StateFlowOf(
        query.flatMapLatest { q ->
            if (q.isBlank()) flowOf(emptyList())
            else combine(dao.searchFolders(q.trim()), dao.searchItems(q.trim()), binFilter) { fo, it, bf ->
                notBinned(fo.map { DriveItem.Folder(it) } + it.map { DriveItem.File(it) }, bf)
            }.flowOn(Dispatchers.Default)
        },
        emptyList(),
    )

    val recent: StateFlow<List<DriveItem>> = StateFlowOf(combine(dao.recentItems(), binFilter) { l, f -> notBinned(l.map { DriveItem.File(it) }, f) }.flowOn(Dispatchers.Default), emptyList())

    val recentFiles: StateFlow<List<DriveItem>> = StateFlowOf(combine(dao.recentItemsAll(), binFilter) { l, f -> notBinned(l.map { DriveItem.File(it) }, f) }.flowOn(Dispatchers.Default), emptyList())

    val starred: StateFlow<List<DriveItem>> = StateFlowOf(
        combine(dao.starredFolders(), dao.starredItems(), binFilter) { fo, it, f -> notBinned(fo.map { DriveItem.Folder(it) } + it.map { DriveItem.File(it) }, f) }.flowOn(Dispatchers.Default),
        emptyList(),
    )

    val photos: StateFlow<List<ItemEntity>> = StateFlowOf(combine(dao.media(), binFilter) { l, f -> notBinnedItems(l, f) }.flowOn(Dispatchers.Default), emptyList())

    val transfers: StateFlow<List<Transfer>> = StateFlowOf(
        WorkManager.getInstance(app).getWorkInfosByTagFlow(com.ghostsensei.drive.data.DriveRepository.TAG_TRANSFER).map { infos ->
            infos.map { wi ->
                val p = wi.progress
                val name = p.getString("name") ?: wi.outputData.getString("name")
                    ?: wi.tags.firstOrNull { it.startsWith("name:") }?.removePrefix("name:") ?: "file"
                Transfer(
                    id = wi.id, name = name, upload = "up" in wi.tags,
                    phase = p.getString("phase") ?: "", done = p.getLong("done", 0), total = p.getLong("total", 0),
                    state = wi.state, error = wi.outputData.getString("error"),
                    edit = "edit" in wi.tags,
                )
            }.sortedBy { if (it.state.isFinished) 1 else 0 }
        },
        emptyList(),
    )

    // ------------------------------------------------------------ Folder video head pre-fetching (2-3 MB)
    private var prefetchJob: Job? = null

    /**
     * When a folder or video list opens, pre-fetches the first 2–3 MB (`TdFileGateway.FOLDER_PREFETCH_BYTES`)
     * of visible videos in the background for instant tap-to-play.
     */
    fun prefetchVisibleVideos(items: List<ItemEntity>) {
        val videos = items.filter { it.kind == FileKind.VIDEO.name && it.fileId > 0 }.take(6)
        if (videos.isEmpty() || !PlaybackGate.backgroundMayDownload(com.ghostsensei.drive.ai.PlayerBus.openItemId)) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            for (v in videos) {
                if (!PlaybackGate.backgroundMayDownload(com.ghostsensei.drive.ai.PlayerBus.openItemId)) break
                if (prefs.localOfflineFile(v.messageId) != null) continue
                TdFileGateway.prefetchVideoHead(v.fileId, v.size)
            }
        }
    }

    // ------------------------------------------------------------ navigation & custom order (A5)

    private fun saveStackState(stack: List<String>) {
        val joined = stack.joinToString("/")
        savedStateHandle["nav_folder_stack"] = joined
        runCatching { prefs.setAcctString("nav_folder_stack", joined) }
    }

    private fun applyDefaultSortForFolder(folderId: String?) {
        selectKindFilter(KindFilter.ALL)
        val remembered = folderSortMemory.enter(folderId) {
            loadSavedFolderSort(folderId)
                ?: if (prefs.hasCustomOrder(folderId)) SortBy.MY_ORDER
                else sortBy.value.takeUnless { it == SortBy.MY_ORDER } ?: SortBy.DATE
        }
        sortBy.value = remembered
        persistFolderSort(folderId, remembered)
    }

    fun openFolder(f: FolderEntity) {
        folderSortMemory.leave(folderStack.value.lastOrNull(), sortBy.value)
        persistFolderSort(folderStack.value.lastOrNull(), sortBy.value)
        if (tab.value != Tab.FILES) selectTab(Tab.FILES)
        val known = allFolders.value.mapValues { (_, v) -> com.ghostsensei.drive.core.MetaFolder(v.id, v.name, v.parentId) } +
            (f.id to com.ghostsensei.drive.core.MetaFolder(f.id, f.name, f.parentId))
        val path = com.ghostsensei.drive.core.MetaCodec.pathOf(f.id, known).map { it.id }
        val nextStack = path.ifEmpty { listOf(f.id) }
        folderStack.value = nextStack
        saveStackState(nextStack)
        applyDefaultSortForFolder(f.id)
        searchActive.value = false
        query.value = ""
    }

    fun goToDepth(depth: Int) {
        folderSortMemory.leave(folderStack.value.lastOrNull(), sortBy.value)
        persistFolderSort(folderStack.value.lastOrNull(), sortBy.value)
        val nextStack = folderStack.value.take(depth)
        folderStack.value = nextStack
        saveStackState(nextStack)
        applyDefaultSortForFolder(nextStack.lastOrNull())
    }

    /** Moves [item] up (`delta = -1`) or down (`delta = +1`) in the current folder's custom order and persists it (A5). */
    fun moveItemInCustomOrder(item: DriveItem, delta: Int) {
        val currentList = folderItems.value.map { it.key }.toMutableList()
        val idx = currentList.indexOf(item.key)
        if (idx < 0) return
        val targetIdx = (idx + delta).coerceIn(0, currentList.lastIndex)
        if (targetIdx == idx) return
        currentList.removeAt(idx)
        currentList.add(targetIdx, item.key)
        val folderId = currentFolder.value
        selectSortBy(SortBy.MY_ORDER)
        io {
            repo.saveCustomOrder(folderId, mergeSectionOrder(prefs.folderOrders.value[folderId ?: MetaIndex.ROOT_ORDER_KEY].orEmpty(),currentList))
        }
    }

    /** Reorders items from [fromIdx] to [toIdx] during drag-and-drop and persists to MetaIndex (A5). */
    fun reorderItemInFolder(fromIdx: Int, toIdx: Int) {
        val currentList = folderItems.value.map { it.key }.toMutableList()
        if (fromIdx !in currentList.indices || toIdx !in currentList.indices || fromIdx == toIdx) return
        val moved = currentList.removeAt(fromIdx)
        currentList.add(toIdx, moved)
        val folderId = currentFolder.value
        selectSortBy(SortBy.MY_ORDER)
        io {
            repo.saveCustomOrder(folderId, mergeSectionOrder(prefs.folderOrders.value[folderId ?: MetaIndex.ROOT_ORDER_KEY].orEmpty(),currentList))
        }
    }

    /** Returns true if it handled the back press. */
    fun back(): Boolean = when {
        activeViewer.value != null -> { closeViewer(); true }
        showAiSheet.value -> { showAiSheet.value = false; true }
        selection.value.isNotEmpty() -> { selection.value = emptySet(); true }
        searchActive.value -> { searchActive.value = false; query.value = ""; true }
        tab.value == Tab.FILES && folderStack.value.isNotEmpty() -> {
            folderSortMemory.leave(folderStack.value.lastOrNull(), sortBy.value)
            persistFolderSort(folderStack.value.lastOrNull(), sortBy.value)
            val next = folderStack.value.dropLast(1)
            folderStack.value = next
            saveStackState(next)
            applyDefaultSortForFolder(next.lastOrNull())
            true
        }
        tab.value != Tab.HOME -> { selectTab(Tab.HOME); true }
        else -> false
    }

    fun toggleSelect(item: DriveItem) {
        val s = selection.value
        selection.value = if (item.key in s) s - item.key else s + item.key
    }

    fun selectAll(items: List<DriveItem>) { selection.value = SelectionLogic.selectAll(items) }

    fun selectedItems(visible: List<DriveItem>): List<DriveItem> = SelectionLogic.actionable(selection.value, visible)

    fun pruneSelection(visible: List<DriveItem>) {
        val cur = selection.value
        val next = SelectionLogic.prune(cur, visible)
        if (next !== cur) selection.value = next
    }

    // ------------------------------------------------------------ actions & built-in viewers (A2, A3)

    fun toast(t: String) { _events.trySend(UiEvent.Toast(t)) }

    private fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            toast("Error: ${e.message}")
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val folders = dao.allFolders()
                val ids = folders.map { it.id }.toSet()
                val items = dao.allItemsNow()
                val fixItems = com.ghostsensei.drive.core.OrphanRepair.orphanItems(items.map { it.messageId to it.folderId }, ids).toSet()
                if (fixItems.isNotEmpty()) dao.upsertItems(items.filter { it.messageId in fixItems }.map { it.copy(folderId = null) })
                val fixFolders = com.ghostsensei.drive.core.OrphanRepair.orphanFolders(folders.map { it.id to it.parentId }, ids).toSet()
                if (fixFolders.isNotEmpty()) dao.upsertFolders(folders.filter { it.id in fixFolders }.map { it.copy(parentId = null) })
            }
        }
        // Automatically pre-fetch the first 2-3 MB of visible videos when folderItems or photos list updates
        viewModelScope.launch {
            folderItems.collect { list ->
                prefetchVisibleVideos(list.filterIsInstance<DriveItem.File>().map { it.f })
            }
        }
    }

    fun upload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val folder = if (tab.value == Tab.FILES) currentFolder.value else null
        io {
            repo.enqueueUploads(uris, folder)
            toast(tr("Uploading ${uris.size} file(s)…", "${uris.size} file upload ho rahi hai… (uploading)", "${uris.size} फ़ाइल अपलोड हो रही है…"))
        }
    }

    /** Where the "Where to save?" picker opens — the folder open in Files, else My Drive. */
    fun uploadStartFolder(): String? = if (tab.value == Tab.FILES) currentFolder.value else null

    /** Upload into the folder picked in the picker (null = My Drive). */
    fun uploadTo(uris: List<Uri>, folderId: String?) {
        if (uris.isEmpty()) return
        io {
            repo.enqueueUploads(uris, folderId)
            toast(tr("Uploading ${uris.size} file(s)…", "${uris.size} file upload ho rahi hai… (uploading)", "${uris.size} फ़ाइल अपलोड हो रही है…"))
        }
    }

    /**
     * Smooth New Folder Creation:
     * Updates the list smoothly via [DriveDiffUtil] / Room Flow without hard-refreshing or closing the screen,
     * and automatically navigates inside the newly created folder so the user can upload into it immediately.
     */
    fun newFolder(name: String, autoNavigate: Boolean = true) = io {
        if (name.isBlank()) return@io
        val parent = if (tab.value == Tab.FILES) currentFolder.value else null
        val created = repo.createFolder(name, parent)
        if (autoNavigate) {
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                openFolder(created)
            }
        }
        toast(tr("Folder created: ${created.name}", "Folder ban gaya: ${created.name}", "फ़ोल्डर बन गया: ${created.name}"))
    }

    fun rename(item: DriveItem, name: String) = io { repo.rename(item, name) }

    fun star(items: List<DriveItem>, on: Boolean) = io {
        repo.setStarred(items, on)
        selection.value = emptySet()
        toast(if (on) tr("Added to Starred ⭐", "Starred ⭐", "स्टार किया गया ⭐") else tr("Removed from Starred", "Star hataya", "स्टार हटाया"))
    }

    fun move(items: List<DriveItem>, target: String?) = io {
        if (repo.move(items, target)) toast(tr("Moved successfully", "Move ho gaya", "मूव हो गया"))
        else toast(tr("Can't move a folder into itself", "Folder ko apne hi andar move nahi kar sakte", "फ़ोल्डर को अपने ही अंदर मूव नहीं कर सकते"))
        selection.value = emptySet()
    }

    fun removeFromFolder(items: List<DriveItem>, destinationValid: () -> Boolean = { true }, onUndo: ((() -> Unit) -> Unit)? = null) = io {
        if (!destinationValid()) return@io
        val files = items.filterIsInstance<DriveItem.File>().mapNotNull { selected ->
            dao.item(selected.f.messageId)?.takeIf { it.folderId == selected.f.folderId && it.folderId != null }?.let { DriveItem.File(it) }
        }
        if (files.isEmpty() || !destinationValid()) return@io
        val before = files.map { it.f.messageId to it.f.folderId }
        repo.move(files, null)
        selection.value = emptySet()
        if (onUndo == null) toast(tr("Removed from folder · now in My Drive", "Folder se hata diya · ab My Drive mein hai", "फ़ोल्डर से हटाया · अब My Drive में है"))
        onUndo?.invoke {
            io { for ((id, fid) in before) dao.item(id)?.let { repo.move(listOf(DriveItem.File(it)), fid) } }
        }
    }

    fun dismantleFolder(folder: FolderEntity) = io {
        val plan = FolderOps.dismantle(folder, dao.allFolders(), dao.itemsInFolders(listOf(folder.id)))
        if (plan.files.isNotEmpty()) repo.move(plan.files.map { DriveItem.File(it) }, plan.target)
        if (plan.folders.isNotEmpty()) repo.move(plan.folders.map { DriveItem.Folder(it) }, plan.target)
        dao.deleteFolders(listOf(folder.id))
        bin.remove(listOf("f:" + folder.id))
        repo.metaChanged()
        selection.value = emptySet()
        toast(tr("Folder removed · ${plan.files.size + plan.folders.size} item(s) moved out", "Folder hata diya · ${plan.files.size + plan.folders.size} item bahar aa gaye", "फ़ोल्डर हटाया · ${plan.files.size + plan.folders.size} आइटम बाहर आ गए"))
    }

    suspend fun deleteScope(items: List<DriveItem>): FolderOps.Scope = withContextIO {
        val folders = dao.allFolders()
        val ids = items.filterIsInstance<DriveItem.Folder>().flatMap { com.ghostsensei.drive.core.MetaCodec.descendants(it.f.id, folders.map { f -> com.ghostsensei.drive.core.MetaFolder(f.id, f.name, f.parentId) }) }.distinct()
        FolderOps.scope(items, folders, if (ids.isEmpty()) emptyList() else dao.itemsInFolders(ids))
    }

    private suspend fun <T> withContextIO(block: suspend () -> T): T = kotlinx.coroutines.withContext(Dispatchers.IO) { block() }

    fun delete(items: List<DriveItem>) = io {
        if (items.isEmpty()) return@io
        bin.add(items.map { it.key })
        selection.value = emptySet()
        toast(tr("Moved to Bin", "Bin mein gaya · Bin se wapas la sakte ho", "बिन में गया · बिन से वापस ला सकते हो"))
    }

    fun download(items: List<DriveItem>) {
        val files = items.filterIsInstance<DriveItem.File>()
        files.forEach { repo.enqueueDownload(it.f) }
        selection.value = emptySet()
        if (files.isNotEmpty()) toast(tr("Downloading ${files.size} file(s) to Gallery / GhostDrive…", "${files.size} download shuru… Gallery / GhostDrive", "${files.size} फ़ाइल गैलरी में डाउनलोड शुरू…"))
    }

    fun open(item: ItemEntity, share: Boolean = false) {
        if (share) {
            shareFile(item)
            return
        }
        val kind = runCatching { FileKind.valueOf(item.kind) }.getOrDefault(FileKind.OTHER)
        when (kind) {
            FileKind.VIDEO, FileKind.AUDIO -> {
                val contextItems = when (tab.value) {
                    Tab.FILES -> folderItems.value.filterIsInstance<DriveItem.File>().map { it.f }
                    Tab.PHOTOS -> photos.value
                    Tab.STARRED -> starred.value.filterIsInstance<DriveItem.File>().map { it.f }
                    Tab.HOME -> recent.value.filterIsInstance<DriveItem.File>().map { it.f }
                }.filter { it.kind == FileKind.VIDEO.name || it.kind == FileKind.AUDIO.name }
                val q = if (contextItems.any { it.messageId == item.messageId }) contextItems else listOf(item)
                showViewer(ActiveViewer.Player(item, q))
            }
            FileKind.IMAGE -> {
                val contextImages = when (tab.value) {
                    Tab.PHOTOS -> photos.value.filter { it.kind == FileKind.IMAGE.name }
                    Tab.FILES -> folderItems.value.filterIsInstance<DriveItem.File>().map { it.f }.filter { it.kind == FileKind.IMAGE.name }
                    Tab.STARRED -> starred.value.filterIsInstance<DriveItem.File>().map { it.f }.filter { it.kind == FileKind.IMAGE.name }
                    Tab.HOME -> recent.value.filterIsInstance<DriveItem.File>().map { it.f }.filter { it.kind == FileKind.IMAGE.name }
                }
                val imgs = if (contextImages.any { it.messageId == item.messageId }) contextImages else listOf(item)
                showViewer(ActiveViewer.ImagePager(imgs, item.messageId))
            }
            FileKind.PDF -> {
                showViewer(ActiveViewer.Pdf(item))
            }
            FileKind.TEXT, FileKind.CODE -> {
                showViewer(ActiveViewer.Text(item))
            }
            else -> {
                downloadAndOpenExternal(item, share = false)
            }
        }
    }

    fun shareFile(item: ItemEntity) {
        if (item.size > com.ghostsensei.drive.work.UploadLimits.FREE_MAX) {
            toast(tr(
                "Big file (${formatBytes(item.size)}): it is downloaded and joined first, needs that much free space. Many apps can't send files this big.",
                "Badi file (${formatBytes(item.size)}): pehle poori download hogi, utni jagah chahiye. Kai apps itni badi file nahi bhej paate.",
                "बड़ी फ़ाइल (${formatBytes(item.size)}): पहले पूरी डाउनलोड होगी, उतनी जगह चाहिए। कई ऐप इतनी बड़ी फ़ाइल नहीं भेज पाते।"))
        }
        downloadAndOpenExternal(item, share = true)
    }

    private fun downloadAndOpenExternal(item: ItemEntity, share: Boolean) {
        openJobHandle?.cancel()
        repo.markOpened(item)
        openJobHandle = viewModelScope.launch(Dispatchers.IO) {
            openJob.value = OpenJob(item.name, 0, item.size)
            try {
                val local = repo.downloadLocal(item, priority = 32) { d, t -> openJob.value = OpenJob(item.name, d, t) }
                openJob.value = null
                if (share) _events.send(UiEvent.Share(local, item.mime, item.name))
                else _events.send(UiEvent.OpenExternal(local, item.mime, item.name))
            } catch (e: kotlinx.coroutines.CancellationException) {
                openJob.value = null
                throw e
            } catch (e: Exception) {
                openJob.value = null
                toast(tr("Couldn't open file: ${e.message}", "Open nahi hua: ${e.message}", "फ़ाइल नहीं खुली: ${e.message}"))
            }
        }
    }

    fun cancelOpen() { openJobHandle?.cancel(); openJob.value = null }

    fun openInOtherApp(item: ItemEntity) = downloadAndOpenExternal(item, share = false)

    fun cancelTransfer(t: Transfer) = repo.cancelWork(t.id)
    fun clearTransfers() = repo.clearFinishedTransfers()

    private val pullRefresh = PullRefresh()
    val refreshing: StateFlow<Boolean> = pullRefresh.active

    fun refresh() = viewModelScope.launch(Dispatchers.IO) {
        pullRefresh.run { repo.fullSync() }
    }

    fun clearCache() = io {
        val freed = repo.clearDownloadedCache()
        toast(tr("Cache cleared: ${formatBytes(freed)} freed", "Cache saaf: ${formatBytes(freed)} free hua", "कैश साफ़: ${formatBytes(freed)} खाली हुआ"))
    }

    fun setGrid(g: Boolean) = prefs.setGrid(g)
    fun setTheme(t: ThemeMode) = prefs.setTheme(t)
    fun setLang(l: AppLang) = prefs.setLang(l)
    fun setStreamCacheCapMb(mb: Int) {
        prefs.setStreamCacheCapMb(mb)
        io { repo.optimizeStreamStorage() }
    }

    fun setCacheClearAfterSec(sec: Int) = prefs.setCacheClearAfterSec(sec)
    fun setAiModelUrl(url: String) = prefs.setAiModelUrl(url)

    fun setAutoBackup(on: Boolean) {
        val ctx = getApplication<Application>()
        prefs.autoBackup = on
        if (on) {
            if (prefs.autoBackupSince == 0L) prefs.autoBackupSince = System.currentTimeMillis() / 1000
            AutoBackupWorker.schedule(ctx, prefs.autoBackupWifiOnly)
        } else AutoBackupWorker.cancel(ctx)
    }

    fun setAutoBackupWifi(on: Boolean) {
        prefs.autoBackupWifiOnly = on
        if (prefs.autoBackup) AutoBackupWorker.schedule(getApplication(), on)
    }

    fun logout(done: () -> Unit) = io {
        AutoBackupWorker.cancel(getApplication())
        // v2.9.46 multi-login: logs out only the active account, then the app reopens on the next one (or login).
        Graph.logoutActiveAccount()
        kotlinx.coroutines.withContext(Dispatchers.Main) { done() }
    }

    // ---------- v2.9.46 multi-login: accounts (one active at a time) ----------
    fun accounts(): List<Pair<com.ghostsensei.drive.data.AccountInfo, Boolean>> {
        val active = com.ghostsensei.drive.data.Accounts.activeId(getApplication())
        return com.ghostsensei.drive.data.Accounts.accounts(getApplication()).map { it to (it.id == active) }
    }
    fun accountLabel(a: com.ghostsensei.drive.data.AccountInfo, index: Int): String =
        com.ghostsensei.drive.data.AccountsStore.displayLabel(a, index)
    /** Switch to another stored account; the app reopens on it (its own login, files and cache). */
    fun switchAccount(id: String) = Graph.switchAccount(id)
    /** Add a fresh account: the app reopens on a login screen for it; all existing accounts stay logged in. */
    fun addAccount() {
        // v2.9.49: remember where the person came from AND which fresh entry this add created, so the login
        // screen can offer a way BACK (cancel the add) and only that fresh entry can ever be torn down.
        val from = com.ghostsensei.drive.data.Accounts.activeId(getApplication())
        val acc = com.ghostsensei.drive.data.Accounts.add(getApplication())
        com.ghostsensei.drive.data.Accounts.setPendingAdd(getApplication(), from, acc.id)
        Graph.switchAccount(acc.id)
    }
}
