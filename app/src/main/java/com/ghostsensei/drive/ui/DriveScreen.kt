package com.ghostsensei.drive.ui

import com.ghostsensei.drive.ui.v3.drawGhost
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import com.ghostsensei.drive.ui.v3.themeCard
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Button
import com.ghostsensei.drive.ui.theme.Brand
import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import android.net.Uri
import com.ghostsensei.drive.ai.tr
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.WorkInfo
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.AiAssistantSheet
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.player.PlayerScreen
import com.ghostsensei.drive.viewer.PdfDocumentViewer
import com.ghostsensei.drive.viewer.TextFileViewer
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DriveScreen(vm: DriveViewModel, onEvent: (UiEvent) -> Unit, onSettings: () -> Unit) {
    val tab by vm.tab.collectAsState()
    val selection by vm.selection.collectAsState()
    val orderEditing by vm.orderEditing.collectAsState()
    val searchActive by vm.searchActive.collectAsState()
    val query by vm.query.collectAsState()
    val transfers by vm.transfers.collectAsState()
    // v2.7 Activity: uploads/downloads + AI tools + video exports + model download, one list (⇅ sheet + top-bar ring)
    val actCtx = androidx.compose.ui.platform.LocalContext.current
    val activity by remember(actCtx) { com.ghostsensei.drive.jobs.ActivityJobs.rows(actCtx) }.collectAsState(initial = emptyList())
    val actScope = androidx.compose.runtime.rememberCoroutineScope()
    val openJob by vm.openJob.collectAsState()
    val activeViewer by vm.activeViewer.collectAsState()
    val showAiSheet by vm.showAiSheet.collectAsState()
    val me by vm.me.collectAsState()
    val stack by vm.folderStack.collectAsState()
    val snack = remember { SnackbarHostState() }

    var menuFor by remember { mutableStateOf<DriveItem?>(null) }
    var privateLinkFor by remember { mutableStateOf<com.ghostsensei.drive.data.ItemEntity?>(null) }
    var shareFolderTgFor by remember { mutableStateOf<com.ghostsensei.drive.data.FolderEntity?>(null) }
    var shareTgFor by remember { mutableStateOf<com.ghostsensei.drive.data.ItemEntity?>(null) }
    var showNew by remember { mutableStateOf(false) }
    val undoScope = androidx.compose.runtime.rememberCoroutineScope()
    val showUndo: (String, () -> Unit) -> Unit = { msg, undo ->
        undoScope.launch {
            snack.currentSnackbarData?.dismiss()
            val r = snack.showSnackbar(msg, actionLabel = com.ghostsensei.drive.ai.tr("Undo", "Undo", "वापस"), duration = androidx.compose.material3.SnackbarDuration.Short)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) undo()
        }
    }
    // v2.9.9: FAB collapses on scroll down, extends on scroll up
    var fabExpanded by remember { mutableStateOf(true) }
    val fabScroll = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y < -6f) fabExpanded = false else if (available.y > 6f) fabExpanded = true
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    var showNewFolder by remember { mutableStateOf(false) }
    var renameItem by remember { mutableStateOf<DriveItem?>(null) }
    var metadataItem by remember { mutableStateOf<DriveItem.File?>(null) }
    var moveItems by remember { mutableStateOf<List<DriveItem>?>(null) }
    var removeFolderItems by remember { mutableStateOf<List<DriveItem>?>(null) }
    var removeFolderAccount by remember { mutableStateOf<String?>(null) }
    var removeFolderRepo by remember { mutableStateOf<com.ghostsensei.drive.data.DriveRepository?>(null) }
    fun reviewRemoveFolder(items: List<DriveItem>) {
        removeFolderAccount = com.ghostsensei.drive.data.Accounts.activeId(actCtx)
        removeFolderRepo = com.ghostsensei.drive.Graph.repo
        removeFolderItems = items.filterIsInstance<DriveItem.File>().filter { it.f.folderId != null }.toList()
    }
    var deleteItems by remember { mutableStateOf<List<DriveItem>?>(null) }
    var deleteFromOffline by remember { mutableStateOf(false) }
    val offlineIdSet by vm.offlineIds.collectAsState()
    var details by remember { mutableStateOf<ItemEntity?>(null) }
    var showTransfers by remember { mutableStateOf(false) }
    // v2.7 side drawer (Recent, Uploads, Offline, Starred, Bin, Camera backup, Settings, Help, About, Storage)
    var drawerPageName by rememberSaveable { mutableStateOf<String?>(null) }
    var webBackHandler by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showWeb by rememberSaveable { mutableStateOf(false) } // Ghost Web (secondary browser)
    val pendingWeb by com.ghostsensei.drive.ui.web.WebLaunch.pending.collectAsState()
    androidx.compose.runtime.LaunchedEffect(pendingWeb) { if (pendingWeb != null) showWeb = true }
    var showBots by rememberSaveable { mutableStateOf(false) } // v2.9.9 Bots section
    val askPage by vm.openDrawerPage.collectAsState()
    LaunchedEffect(askPage) { askPage?.let { drawerPageName = it; vm.openDrawerPage.value = null } }
    val drawerPage = drawerPageName?.let { n -> runCatching { com.ghostsensei.drive.ui.drawer.DrawerPage.valueOf(n) }.getOrNull() }
    var showAbout by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.autoEmptyBinIfDue() }

    LaunchedEffect(Unit) {
        // v2.9.22 (Kanha 8:12 AM Nov 5: restored 40 videos, "Restored" kept coming one by one for ~2 min): a new message
        // replaces the one on screen instead of queueing behind it (40 queued snackbars × ~4 s each was the 2-minute lag)
        var shown: kotlinx.coroutines.Job? = null
        vm.events.collect { e ->
            if (e is UiEvent.Toast) {
                snack.currentSnackbarData?.dismiss()
                shown?.cancel()
                shown = launch { snack.showSnackbar(e.text) }
            } else onEvent(e)
        }
    }

    // v2.9.4: picked files first ask "Kahan save karein?" (folder picker with + New folder); camera auto-backup is unchanged
    var pendingUploads by rememberSaveable { mutableStateOf<List<String>?>(null) }
    // Capture before the external picker can pause/recreate the screen or the route changes.
    val uploadOrigin = rememberUploadDestination()
    // v2.9.33: while "Where to save?" is open its own Back handler (FolderPickerDialog) owns the press, so the list behind it
    // does not change folder or tab under the upload choice.
    BackHandler(enabled = !orderEditing && pendingUploads == null && (activeViewer != null || showAiSheet || selection.isNotEmpty() || searchActive || tab != Tab.HOME || stack.isNotEmpty())) {
        vm.back()
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) pendingUploads = it.map(Uri::toString) }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) pendingUploads = it.map(Uri::toString) }

    val folderItems by vm.folderItems.collectAsState()
    val recent by vm.recent.collectAsState()
    val starred by vm.starred.collectAsState()
    val results by vm.searchResults.collectAsState()
    val photos by vm.photos.collectAsState()
    // v2.9.17 (data-loss fix): Home / Starred / Photos filter by their own chips inside the tab, so each tab reports the
    // exact list it shows. Until it has reported, nothing counts as visible (Select all selects nothing, never "all").
    val shownByTab = remember { androidx.compose.runtime.mutableStateMapOf<Tab, List<DriveItem>>() }
    val visible: List<DriveItem> = when {
        searchActive && query.isNotBlank() -> results
        tab == Tab.FILES -> folderItems
        else -> shownByTab[tab] ?: emptyList()
    }
    LaunchedEffect(visible) { vm.pruneSelection(visible) }

    val listStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val shellStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    val onClick: (DriveItem) -> Unit = { item ->
        if (orderEditing) Unit
        else if (selection.isNotEmpty()) vm.toggleSelect(item)
        else when (item) {
            is DriveItem.Folder -> vm.openFolder(item.f)
            is DriveItem.File -> {
                // v2.6 gallery: a photo tapped in search results swipes through the photos of the results
                val searchImages = if (searchActive && item.f.kind == com.ghostsensei.drive.core.FileKind.IMAGE.name)
                    results.filterIsInstance<DriveItem.File>().map { it.f }.filter { it.kind == com.ghostsensei.drive.core.FileKind.IMAGE.name } else emptyList()
                if (searchImages.any { it.messageId == item.f.messageId }) vm.showViewer(ActiveViewer.ImagePager(searchImages, item.f.messageId))
                else vm.open(item.f)
            }
        }
    }
    val onLong: (DriveItem) -> Unit = { if (!orderEditing) vm.toggleSelect(it) }

    // v2.4: AI → sort the Files tab
    val aiSort by com.ghostsensei.drive.ai.SortBus.sort.collectAsState()
    LaunchedEffect(aiSort) {
        aiSort?.let { s -> runCatching { vm.selectSortBy(SortBy.valueOf(s)) }; vm.selectTab(Tab.FILES); com.ghostsensei.drive.ai.SortBus.sort.value = null }
    }
    // v2.4: photo / video editor (from the ⋮ menu or Ghost AI)
    val editId by com.ghostsensei.drive.ai.EditorBus.open.collectAsState()
    val editItem by androidx.compose.runtime.produceState<ItemEntity?>(null, editId) { value = editId?.let { com.ghostsensei.drive.Graph.repo.dao.item(it) } }
    editItem?.let { ei ->
        val close = { com.ghostsensei.drive.ai.EditorBus.open.value = null; com.ghostsensei.drive.ai.EditorBus.tool.value = null }
        // v2.7: Ghost AI can open the editor on a tab ("AI_ERASE" → AI → Erase)
        val startTool = androidx.compose.runtime.remember(ei.messageId) { com.ghostsensei.drive.ai.EditorBus.tool.value }
        ZoomEnter {
            // v2.9.33: the video editor is no longer opened from Ghost Drive (point 10); only the photo editor is reachable
            // v2.9.53 (Shakti, Nov 21 09:10 "editing mein bhi jhatke se na khule"): soft zoom-in on open.
            if (ei.kind == com.ghostsensei.drive.core.FileKind.IMAGE.name) ZoomEnter { com.ghostsensei.drive.edit.ImageEditorScreen(ei, onClose = close, toast = { vm.toast(it) }, initialTool = startTool) }
            else LaunchedEffect(ei.messageId) { close() }
        }
        return
    }

    // Built-in Viewers & Live Streaming Player take full screen when active (A2, A3, A6)
    when (val viewer = activeViewer) {
        is ActiveViewer.Player -> {
            // v2.9.52 (Shakti, Nov 20): ONE stable PlayerScreen overlay renders at the very bottom of
            // this screen for BOTH the full watch page and the floating mini card. Minimize/expand used
            // to hop between two different call sites, so the player was released + reloaded on every
            // transition and the floating window could vanish on its own. Now the SAME instance keeps
            // playing through the transition; only its X (closeViewer) dismisses it.
            if (showAiSheet) {
                AiAssistantSheet(
                    vm = vm,
                    currentPlayingItem = viewer.item,
                    onDismiss = { vm.showAiSheet.value = false },
                    onOpenItem = { item ->
                        vm.showAiSheet.value = false
                        when (item) {
                            is DriveItem.Folder -> {
                                vm.activeViewer.value = null
                                vm.openFolder(item.f)
                            }
                            is DriveItem.File -> vm.open(item.f)
                        }
                    }
                )
            }
            // player falls through — the Drive UI stays composed underneath; the overlay below covers it
        }
        is ActiveViewer.ImagePager -> {
            // v2.6: gallery-style viewer (Send / Edit / Delete / More, Ask Ghost AI with the photo attached)
            var askAiFor by remember { mutableStateOf<ItemEntity?>(null) }
            ZoomEnter { com.ghostsensei.drive.viewer.gallery.GalleryViewer(
                images = viewer.images,
                initialMessageId = viewer.initialMessageId,
                vm = vm,
                onClose = { vm.closeViewer() },
                onAskAi = { askAiFor = it },
            ) }
            askAiFor?.let { photo ->
                AiAssistantSheet(
                    vm = vm,
                    currentPlayingItem = null,
                    onDismiss = { askAiFor = null },
                    onOpenItem = { item ->
                        askAiFor = null
                        when (item) {
                            is DriveItem.Folder -> { vm.activeViewer.value = null; vm.openFolder(item.f) }
                            is DriveItem.File -> vm.open(item.f)
                        }
                    },
                    initialAttachments = listOf(com.ghostsensei.drive.ai.ChatAttachment.drive(photo.messageId, photo.name, photo.kind, photo.size)),
                )
            }
            return
        }
        is ActiveViewer.Pdf -> {
            ZoomEnter { PdfDocumentViewer(
                item = viewer.item,
                vm = vm,
                onClose = { vm.closeViewer() },
                onShare = { vm.shareFile(it) },
            ) }
            return
        }
        is ActiveViewer.Text -> {
            ZoomEnter { TextFileViewer(
                item = viewer.item,
                vm = vm,
                onClose = { vm.closeViewer() },
                onShare = { vm.shareFile(it) },
            ) }
            return
        }
        null -> Unit
    }

    // Ghost AI takes over the route, just like the viewers. Do not lay out or draw
    // the Home/files screen underneath it when the keyboard resizes the window.
    if (showAiSheet) {
        AiAssistantSheet(
            vm = vm,
            currentPlayingItem = null,
            onDismiss = { vm.showAiSheet.value = false },
            onOpenItem = { item ->
                vm.showAiSheet.value = false
                onClick(item)
            }
        )
        return
    }

    val drawerState = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val drawerScope = androidx.compose.runtime.rememberCoroutineScope()
    val closeDrawer: () -> Unit = { drawerScope.launch { runCatching { drawerState.close() } } }
    BackHandler(enabled = drawerState.isOpen) { closeDrawer() }
    val userName by vm.prefs.userName.collectAsState()
    val binEntries by vm.binEntries.collectAsState()
    val binResolved by vm.binItems.collectAsState()
    val offlineFiles by vm.offline.collectAsState()
    val usedNow by vm.used.collectAsState()
    val storageNow by vm.storage.collectAsState()
    var cameraBackupOn by remember { mutableStateOf(runCatching { vm.prefs.autoBackup }.getOrDefault(false)) }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val ok = res.values.any { it }
        cameraBackupOn = ok
        runCatching { vm.setAutoBackup(ok) }
    }
    val darkUi = MaterialTheme.colorScheme.background.luminance() < 0.3f
    listStateHolder.SaveableStateProvider("drive-list") {
    androidx.compose.material3.ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !orderEditing && (drawerState.isOpen || (drawerPage == null && selection.isEmpty() && !searchActive)),
        drawerContent = {
            com.ghostsensei.drive.ui.drawer.GhostDrawerContent(
                name = userName.ifBlank { listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").trim() },
                phone = me?.phoneNumber?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("+")) it else "+$it" },
                usedBytes = usedNow,
                breakdown = storageNow,
                binCount = binResolved.size,   // v2.9.17: same list the Bin screen shows (was raw keys → "4" over an empty Bin)
                offlineCount = offlineFiles.size,
                transfersRunning = transfers.count { !it.state.isFinished },
                cameraBackupOn = cameraBackupOn,
                current = drawerPage,
                onPage = { p ->
                    closeDrawer()
                    if (p == com.ghostsensei.drive.ui.drawer.DrawerPage.ABOUT) showAbout = true
                    else { vm.selection.value = emptySet(); vm.searchActive.value = false; drawerPageName = p.name }
                },
                onUploads = { closeDrawer(); showTransfers = true },
                onStarred = { closeDrawer(); drawerPageName = null; vm.searchActive.value = false; vm.selectTab(Tab.STARRED) },
                onBots = { closeDrawer(); showBots = true },
                onWeb = { closeDrawer(); showWeb = true },
                onSettings = { closeDrawer(); onSettings() },
                onCameraBackup = { on ->
                    if (on) {
                        val perms = if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO)
                        else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                        runCatching { camPerm.launch(perms) }.onFailure { cameraBackupOn = true; runCatching { vm.setAutoBackup(true) } }
                    } else { cameraBackupOn = false; runCatching { vm.setAutoBackup(false) } }
                },
            )
        },
    ) {
    com.ghostsensei.drive.ui.RememberRoute(shellStates, drawerPage?.let { "drawer:${it.name}" } ?: "tabs") {
    if (drawerPage != null) com.ghostsensei.drive.ui.drawer.DrawerPageHost(
        page = drawerPage, vm = vm,
        onBack = { drawerPageName = null },
        onMore = { if (!orderEditing) menuFor = it },
    ) else Scaffold(
        // v2.9.13: with a theme, the theme's scene shows through (Kanha: "theme ke naam par bas color change hota hai")
        modifier = if (com.ghostsensei.drive.ui.v3.LocalThemeV3.current != null) Modifier else Modifier.background(MaterialTheme.colorScheme.background).background(Brand.topGlow(darkUi)),
        containerColor = Color.Transparent,
        topBar = {
            // v2.9.9: the top bar morphs into the selection bar (crossfade/slide, follows Settings → Animation)
            androidx.compose.animation.AnimatedContent(selection.isNotEmpty(), transitionSpec = { Motion.barSwap() }, label = "topbar") { selMode ->
            if (orderEditing) {
                TopAppBar(title = { Text("Edit order") }, actions = { TextButton(onClick = { vm.finishOrderEdit.value?.invoke() }) { Text("Done") } })
            } else if (selMode) {
                val sel = vm.selectedItems(visible)
                Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { vm.selection.value = emptySet() }) { Icon(Icons.Filled.Close, "Close") } },
                    // v2.9.9 fix: "1 selecte" was cut off — the count gets the space it needs, icons are tighter
                    title = {
                        androidx.compose.animation.AnimatedContent(selection.size, transitionSpec = { Motion.fadeThrough() }, label = "selCount") { n ->
                            Text(com.ghostsensei.drive.ai.tr("$n selected", "$n selected", "$n चुने"), maxLines = 1, softWrap = false,
                                style = MaterialTheme.typography.titleMedium)
                        }
                    },
                    actions = {
                        val small = Modifier.size(40.dp)
                        IconButton(onClick = { vm.star(sel, !sel.all { it.starred }) }, small) { Icon(Icons.Filled.StarBorder, "Star") }
                        IconButton(onClick = { vm.download(sel) }, small) { Icon(Icons.Filled.Download, "Download") }
                        // v2.9.18 (Kanha 2:15 PM "share link kaha gaya"): one file selected → Share link right here too
                        val linkFile = (sel.singleOrNull() as? DriveItem.File)?.f
                        if (linkFile != null && com.ghostsensei.drive.td.PrivateLinks.enabled)
                            IconButton(onClick = { vm.selection.value = emptySet(); privateLinkFor = linkFile }, small.testTag("sel_share_link")) { Icon(Icons.Filled.Link, stringResource(R.string.action_private_link)) }
                        IconButton(onClick = { deleteItems = sel }, small) { Icon(Icons.Filled.Delete, "Delete") }
                        IconButton(onClick = { vm.selectAll(visible) }, small) { Icon(Icons.Filled.SelectAll, "Select all") }
                    },
                )
                SelectionFolderActions(
                    canRemove = sel.isNotEmpty() && sel.all { it is DriveItem.File && it.f.folderId != null },
                    onMove = { moveItems = sel.toList() }, onRemove = { reviewRemoveFolder(sel) },
                )
                }
            } else {
                SearchBarTop(
                    active = searchActive, query = query,
                    onActivate = { vm.searchActive.value = true },
                    onQuery = { vm.query.value = it },
                    onBack = { vm.searchActive.value = false; vm.query.value = "" },
                    avatarLetter = me?.firstName?.ifBlank { null } ?: "G",
                    transfersRunning = transfers.count { !it.state.isFinished },
                    onTransfers = { showTransfers = true },
                    onAi = { vm.showAiSheet.value = true },
                    activityRows = activity,
                    onAvatar = onSettings,
                    onMenu = { drawerScope.launch { runCatching { drawerState.open() } } },
                )
            }
            }
        },
        bottomBar = {
            Column {
                val running = transfers.filter { !it.state.isFinished }
                if (running.isNotEmpty()) TransferPill(running) { showTransfers = true }
                val v3nav = com.ghostsensei.drive.ui.v3.LocalThemeV3.current
                NavigationBar(containerColor = if (v3nav != null) Color(v3nav.surface).copy(alpha = 0.88f) else MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                    NavigationBarItem(tab == Tab.HOME, { vm.selectTab(Tab.HOME); vm.searchActive.value = false }, { Icon(com.ghostsensei.drive.data.IconPack.icon("nav_home", Icons.Filled.Home), null) }, label = { Text(stringResource(R.string.tab_home)) }, enabled = !orderEditing)
                    NavigationBarItem(tab == Tab.STARRED, { vm.selectTab(Tab.STARRED); vm.searchActive.value = false }, { Icon(com.ghostsensei.drive.data.IconPack.icon("nav_starred", Icons.Filled.Star), null) }, label = { Text(stringResource(R.string.tab_starred)) }, enabled = !orderEditing)
                    // v2.9.52 (Shakti, Nov 20): the Photos/Videos tab is the Ghost Player home - label it Player with a play icon
                    NavigationBarItem(tab == Tab.PHOTOS, { vm.selectTab(Tab.PHOTOS); vm.searchActive.value = false }, { Icon(com.ghostsensei.drive.data.IconPack.icon("nav_player", Icons.Filled.PlayArrow), null) }, label = { Text(tr("Player", "Player", "प्लेयर")) }, enabled = !orderEditing)
                    NavigationBarItem(tab == Tab.FILES, { vm.selectTab(Tab.FILES); vm.searchActive.value = false }, { Icon(com.ghostsensei.drive.data.IconPack.icon("nav_files", Icons.Filled.Folder), null) }, label = { Text(stringResource(R.string.tab_files)) }, enabled = !orderEditing)
                }
            }
        },
        floatingActionButton = {
            // v2.9.50: while the miniplayer strip is up, lift the FAB above it so it never covers the strip's pause/close
            val miniStripUp = (activeViewer as? ActiveViewer.Player)?.minimized == true
            if (!orderEditing && selection.isEmpty() && !searchActive && tab != Tab.STARRED) {
                GradientFab(stringResource(R.string.fab_new), com.ghostsensei.drive.data.IconPack.icon("fab_add", Icons.Filled.Add), onClick = { showNew = true }, expanded = fabExpanded, modifier = Modifier.padding(bottom = if (miniStripUp) 132.dp else 0.dp))
            }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        val stackNow by vm.folderStack.collectAsState()
        val reduced = reducedMotion()
        // Screen key: search / tab, and for Files the folder path → fade-through between tabs, shared-axis into folders.
        val screenKey = ScreenKey(if (searchActive) -1 else tab.ordinal, if (tab == Tab.FILES && !searchActive) stackNow else emptyList())
        val pulledRefreshing by vm.refreshing.collectAsState()
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = pulledRefreshing,
            onRefresh = { vm.refresh() },
            modifier = Modifier.padding(pad).fillMaxSize().nestedScroll(fabScroll),
        ) {
        androidx.compose.runtime.key(screenKey.tab) {
        IncomingRouteMotion(screenKey.tab) {
        AnimatedContent(
            targetState = screenKey,
            transitionSpec = {
                when {
                    reduced -> EnterTransition.None togetherWith ExitTransition.None
                    initialState.tab == targetState.tab && initialState.path != targetState.path ->
                        Motion.sharedAxisX(forward = targetState.path.size >= initialState.path.size)
                    else -> tabSwitchTransition().using(null)
                }
            },
            label = "screen",
            modifier = Modifier.fillMaxSize(),
        ) { shown ->
        com.ghostsensei.drive.ui.RememberRoute(tabStates, "tab:${shown.tab}:path:${shown.path.joinToString("/")}") {
        Box(Modifier.fillMaxSize()) {
            val selecting = selection.isNotEmpty()
            when {
                shown.tab == -1 -> ItemList(
                    items = results, selection = selection, selecting = selecting, grid = false,
                    onClick = onClick, onLong = onLong, onMore = { if (!orderEditing) menuFor = it },
                    onCancelDownload = { vm.cancelDownload(it) },
                    routeKey = "search:${query.trim()}", 
                    header = {
                        if (query.isBlank()) EmptyState(stringResource(R.string.empty_search_title), stringResource(R.string.empty_search_sub))
                        else if (results.isEmpty()) EmptyState(stringResource(R.string.empty_no_results), "No results for \"$query\"")
                    },
                )
                shown.tab == Tab.HOME.ordinal -> HomeTab(vm, recent, selection, onClick, onLong, onShown = { shownByTab[Tab.HOME] = it }) { menuFor = it }
                shown.tab == Tab.STARRED.ordinal -> StarredTab(
                    vm = vm, starred = starred, selection = selection, selecting = selecting, grid = vm.grid.collectAsState().value,
                    onClick = onClick, onLong = onLong, onMore = { if (!orderEditing) menuFor = it },
                    onToggleGrid = { vm.setGrid(!vm.grid.value) },
                    onOpenBots = { showBots = true },
                    onShown = { shownByTab[Tab.STARRED] = it },
                )
                shown.tab == Tab.PHOTOS.ordinal -> PhotosTab(vm, photos, selection, onClick, onLong, onShown = { shownByTab[Tab.PHOTOS] = it }, onUndo = showUndo, onClearSelection = { vm.selection.value = emptySet() }, onMore = { if (!orderEditing) menuFor = it })
                else -> FilesTab(vm, shown.path, selection, onClick, onLong, onMore = { if (!orderEditing) menuFor = it }, onAddFiles = { showNew = true }, onUndo = showUndo)
            }

        }
        } // tab route state
        }
        } // incoming route only, previous tab not retained
        } // sibling-tab composition boundary
        }
    }
    } // drawer or tab shell state
    } // ModalNavigationDrawer
    } // saved list state survives fullscreen viewers
    if (showAbout) AboutScreen { showAbout = false }

    // ---------------------------------------------------------------- sheets & dialogs

    val offlineSnapsNow by com.ghostsensei.drive.jobs.OfflineProgress.snaps.collectAsState()
    menuFor?.let { item ->
        val fromOffline = drawerPage == com.ghostsensei.drive.ui.drawer.DrawerPage.OFFLINE
        val isDl = remember(offlineSnapsNow, transfers, item.key) {
            (item as? DriveItem.File)?.let { f ->
                com.ghostsensei.drive.jobs.OfflineProgress.activeForMessage(f.f.messageId) != null ||
                    transfers.any { !it.upload && !it.state.isFinished && it.name == f.f.name }
            } ?: false
        }
        ItemMenuSheet(
            item = item,
            showMoveUpDown = false,
            isOffline = (item as? DriveItem.File)?.let { it.f.messageId in offlineIdSet } ?: false,
            isDownloading = isDl,
            offlineFirst = fromOffline,
            onCancelDownload = { menuFor = null; vm.cancelDownload(item) },
            onRemoveOffline = { menuFor = null; vm.removeFromOffline(listOf(item)) },
            onDismiss = { menuFor = null },
            onOpen = { menuFor = null; onClick(item) },
            onShare = { menuFor = null; (item as? DriveItem.File)?.let { vm.shareFile(it.f) } },
            onDownload = { menuFor = null; vm.saveOffline(listOf(item)) },
            onGallery = { menuFor = null; vm.download(listOf(item)) },
            onStar = { menuFor = null; vm.star(listOf(item), !item.starred) },
            onRename = { menuFor = null; renameItem = item },
            onMetadataEdit = { menuFor = null; metadataItem = item as? DriveItem.File },
            onMove = { menuFor = null; moveItems = listOf(item) },
            onMoveUp = { menuFor = null; vm.moveItemInCustomOrder(item, -1) },
            onMoveDown = { menuFor = null; vm.moveItemInCustomOrder(item, +1) },
            onDetails = { menuFor = null; details = (item as? DriveItem.File)?.f },
            onDelete = { menuFor = null; deleteFromOffline = fromOffline; deleteItems = listOf(item) },
            onEdit = { menuFor = null; (item as? DriveItem.File)?.let { com.ghostsensei.drive.ai.EditorBus.open.value = it.f.messageId } },
            onPlaylist = null,
            onShowInTelegram = { menuFor = null; (item as? DriveItem.File)?.let { OpenInTelegram.open(actCtx, it.f) } },
            onShareInTelegram = { menuFor = null; when(item) { is DriveItem.File -> shareTgFor = item.f; is DriveItem.Folder -> shareFolderTgFor = item.f } },
            onPrivateLink = { menuFor = null; privateLinkFor = (item as? DriveItem.File)?.f },
            onRemoveFromFolder = (item as? DriveItem.File)?.takeIf { it.f.folderId != null }?.let { { menuFor = null; reviewRemoveFolder(listOf(item)) } },
            onDismantle = (item as? DriveItem.Folder)?.let { { menuFor = null; vm.dismantleFolder(it.f) } },
        )
    }
    // v2.9.22: Ghost AI "X ka share link banao" → the same share-link sheet
    val aiLinkId by com.ghostsensei.drive.ai.AiPlan.shareLink.collectAsState()
    LaunchedEffect(aiLinkId) {
        val id = aiLinkId ?: return@LaunchedEffect
        com.ghostsensei.drive.ai.AiPlan.shareLink.value = null
        privateLinkFor = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.ghostsensei.drive.Graph.repo.dao.item(id) }.getOrNull() }
    }
    privateLinkFor?.let { f ->
        com.ghostsensei.drive.ui.privatelink.PrivateLinkSheet(item = f, onDismiss = { privateLinkFor = null })
    }
    shareFolderTgFor?.let { folder -> FolderBatchDialog(folder) { shareFolderTgFor = null } }
    shareTgFor?.let { f ->
        ShareInTelegramDialog(item = f, onDismiss = { shareTgFor = null })
    }
    NewSheet(
        visible = showNew,
        onDismiss = { showNew = false },
        onFolder = { showNew = false; showNewFolder = true },
        onFiles = { uploadOrigin.capture(vm.uploadStartFolder()); showNew = false; pickFiles.launch(arrayOf("*/*")) },
        onMedia = { uploadOrigin.capture(vm.uploadStartFolder()); showNew = false; pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
    )
    if (showNewFolder) TextInputDialog(com.ghostsensei.drive.ai.tr("New folder", "Naya folder", "नया फ़ोल्डर"), FolderPickerLogic.DEFAULT_NEW_FOLDER, com.ghostsensei.drive.ai.tr("Create", "Banao", "बनाओ"), onDismiss = { showNewFolder = false }) {
        showNewFolder = false; vm.newFolder(it)
    }
    pendingUploads?.let { list ->
            FolderPickerDialog(
            title = tr("Where to save?", "Kahan save karein?", "कहाँ सेव करें?"),
            confirmLabel = tr("Save here", "Yahan save karo", "यहाँ सेव करो"),
            startAt = uploadOrigin.folderId,
            onDismiss = { pendingUploads = null; vm.toast(tr("Upload cancelled", "Upload cancel", "अपलोड रद्द")) },
            onPick = { target -> pendingUploads = null; vm.uploadTo(list.map(Uri::parse), target) },
            subtitle = if (list.size == 1) tr("1 file", "1 file", "1 फ़ाइल") else tr("${list.size} files", "${list.size} files", "${list.size} फ़ाइलें"),
        )
    }
    metadataItem?.let { item ->
        val metadataRepo = remember(item.f.messageId) { com.ghostsensei.drive.Graph.repo }
        ItemMetadataDialog(item, onRename = { metadataRepo.rename(item, it) }, onDismiss = { metadataItem = null })
    }
    renameItem?.let { item ->
        TextInputDialog(com.ghostsensei.drive.ai.tr("Rename", "Naam badlo", "नाम बदलें"), item.name, "OK", onDismiss = { renameItem = null }) { renameItem = null; vm.rename(item, it) }
    }
    removeFolderItems?.let { items ->
        RemoveFromFolderReview(items.map { it.name },
            destinationValid = { removeFolderAccount == com.ghostsensei.drive.data.Accounts.activeId(actCtx) && removeFolderRepo === com.ghostsensei.drive.Graph.repo },
            onDismiss = { removeFolderItems = null },
            onConfirm = {
                removeFolderItems = null
                val expectedAccount = removeFolderAccount
                val expectedRepo = removeFolderRepo
                vm.removeFromFolder(items, destinationValid = { expectedAccount == com.ghostsensei.drive.data.Accounts.activeId(actCtx) && expectedRepo === com.ghostsensei.drive.Graph.repo }) { undo -> showUndo(tr("Moved to My Drive · files kept", "My Drive mein aa gayi · files safe", "My Drive में आ गईं · फ़ाइलें सुरक्षित"), undo) }
            },
        )
    }
    moveItems?.let { items ->
        MoveDialog(vm, items, onDismiss = { moveItems = null }) { target -> moveItems = null; vm.move(items, target) }
    }
    deleteItems?.let { items ->
        if (deleteFromOffline) {
            // v2.9.6: Delete on the Offline page explains itself and offers "Remove from offline" instead
            OfflineDeleteDialog(
                items = items,
                onDismiss = { deleteItems = null; deleteFromOffline = false },
                onRemoveOffline = { deleteItems = null; deleteFromOffline = false; vm.removeFromOffline(items) },
                onMoveToBin = { deleteItems = null; deleteFromOffline = false; vm.delete(items) },
            )
        } else {
            // v2.9.17: exact counts — "Delete 3 videos?"; a folder shows what is inside and offers Dismantle
            val hasFolder = items.any { it is DriveItem.Folder }
            val scope by androidx.compose.runtime.produceState<FolderOps.Scope?>(null, items) { value = runCatching { vm.deleteScope(items) }.getOrNull() }
            val sc = scope
            val detail = if (hasFolder && sc != null) FolderOps.label(sc).let { (en, hg, hi) ->
                val n = sc.total - items.count { it is DriveItem.Folder }
                com.ghostsensei.drive.ai.tr("Inside: $n item(s) — $en", "Andar: $n item — $hg", "अंदर: $n आइटम — $hi")
            } else null
            val single = items.singleOrNull() as? DriveItem.Folder
            DeleteChoiceDialog(
                label = SelectionLogic.deleteLabel(items).let { (en, hg, hi) -> com.ghostsensei.drive.ai.tr(en, hg, hi) },
                onDismiss = { deleteItems = null },
                onBin = { deleteItems = null; vm.delete(items) },
                onPermanent = { deleteItems = null; vm.deletePermanently(items) },
                count = sc?.fileCount ?: items.size,
                detail = detail,
                onDismantle = single?.let { f -> { deleteItems = null; vm.dismantleFolder(f.f) } },
                what = if (hasFolder && sc != null) FolderOps.label(sc) else null,
            )
        }
    }
    val deletion by vm.deleteProgress.collectAsState()
    deletion?.let { BulkDeleteProgressDialog(it, vm::dismissDeleteProgress) }
    details?.let { DetailsDialog(it) { details = null } }
    if (showTransfers) com.ghostsensei.drive.jobs.ActivitySheet(
        rows = activity,
        onDismiss = { showTransfers = false },
        onCancel = { r -> com.ghostsensei.drive.jobs.ActivityJobs.cancel(actCtx, r) },
        onClear = { com.ghostsensei.drive.jobs.ActivityJobs.clearFinished(actCtx) },
        onOpen = { r ->
            actScope.launch {
                val item = com.ghostsensei.drive.jobs.ActivityJobs.findResult(r)
                when {
                    item != null -> { showTransfers = false; vm.open(item) }
                    com.ghostsensei.drive.jobs.ActivityJobs.openLocal(actCtx, r) -> showTransfers = false
                    else -> snack.showSnackbar(com.ghostsensei.drive.ai.tr("Still uploading — try again in a moment", "Abhi upload ho rahi hai — thodi der mein kholo", "अभी अपलोड हो रही है — थोड़ी देर में खोलें"))
                }
            }
        },
    )
    openJob?.let { job ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Opening…", maxLines = 1) },
            text = {
                Column {
                    Text(job.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    if (job.total > 0) LinearProgressIndicator(progress = { (job.done.toFloat() / job.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("${formatBytes(job.done)} / ${formatBytes(job.total)}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { vm.cancelOpen() }) { Text("Cancel") } },
        )
    }
    // v2.9.9 Bots section (drawer → Bots, or Starred → Bots → "All bots"), full screen over the drive
    if (showWeb) androidx.compose.ui.window.Dialog(
        onDismissRequest = { val h = webBackHandler; if (h != null) h() else showWeb = false },
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        com.ghostsensei.drive.ui.web.WebBrowserScreen(onBack = { webBackHandler = null; showWeb = false }, setBackHandler = { webBackHandler = it })
    }
    if (showBots) androidx.compose.ui.window.Dialog(
        onDismissRequest = { showBots = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        com.ghostsensei.drive.ui.bots.BotsScreen(onBack = { showBots = false })
    }

    DrivePlayerOverlay(vm, activeViewer)
}

/** Shared overlay: a viewer must not replace its originating library or its scroll state. */
@Composable
internal fun DrivePlayerOverlay(vm: DriveViewModel, activeViewer: ActiveViewer?) {
    // v2.9.52 (Shakti, Nov 20): the single stable player overlay — full watch page when expanded,
    // floating mini card when minimized, SAME instance either way (no release/reload on transition).
    (activeViewer as? ActiveViewer.Player)?.let { p ->
        // v2.9.53 (Shakti, Nov 21 09:08 "video animation ke sath khule"): the player zooms in softly like
        // the photo viewer already did - no more hard snap onto the screen. One-shot enter only; the
        // single stable instance rule (minimize/expand keep playing) is unchanged.
        androidx.compose.runtime.key(p.openSessionId) {
        ZoomEnter {
        PlayerScreen(
            initialItem = p.item,
            queue = p.queue,
            vm = vm,
            onClose = { vm.closeViewer() },
            onShare = { vm.shareFile(it) },
            onOpenAi = { vm.showAiSheet.value = true },
            autoPlay = p.autoPlay,
            minimized = p.minimized,
            onExpand = { vm.expandViewer() },
            onMinimize = { vm.minimizeViewer() },
        )
        }
        }
    }
}

@Composable
private fun SearchBarTop(
    active: Boolean, query: String, onActivate: () -> Unit, onQuery: (String) -> Unit, onBack: () -> Unit,
    avatarLetter: String, transfersRunning: Int, onTransfers: () -> Unit, onAi: () -> Unit, onAvatar: () -> Unit,
    onMenu: () -> Unit = {},
    activityRows: List<com.ghostsensei.drive.jobs.JobRow> = emptyList(),
) {
    val v3 = com.ghostsensei.drive.ui.v3.LocalThemeV3.current
    val barShape = if (v3 != null) MaterialTheme.shapes.extraLarge else CircleShape
    Surface(
        shape = barShape, color = if (v3 != null) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(54.dp)
            .then(if (v3 != null) Modifier.themeCard(v3, barShape, MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier),
    ) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (active) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            else IconButton(onClick = onMenu) { Icon(Icons.Filled.Menu, "Menu") }
            Box(Modifier.weight(1f).clickable(enabled = !active, onClick = onActivate)) {
                if (active) {
                    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                    BasicTextField(
                        value = query, onValueChange = onQuery, singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        decorationBox = { inner ->
                            if (query.isEmpty()) Text(stringResource(R.string.search_in_drive), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            inner()
                        },
                    )
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                } else Text(stringResource(R.string.search_in_drive), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)   // 2.9.11 QA: wrapped + cut at 360 dp / big font
            }
            if (active && query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, "Clear") }
            IconButton(onClick = onAi) {
                Icon(Icons.Filled.AutoAwesome, "Ghost AI", tint = MaterialTheme.colorScheme.primary)
            }
            if (!active) {
                // v2.7: badge = running + waiting jobs (uploads, AI, exports, model), ring = their progress
                if (activityRows.isNotEmpty() || transfersRunning == 0) com.ghostsensei.drive.jobs.ActivityTopIcon(activityRows, onTransfers)
                else IconButton(onClick = onTransfers) {
                    BadgedBox(badge = { Badge { Text("$transfersRunning") } }) { Icon(Icons.Filled.SwapVert, "Transfers") }
                }
                IconButton(onClick = onAvatar) { Avatar(avatarLetter) }
            }
        }
    }
}

@Composable
private fun TransferPill(running: List<Transfer>, onClick: () -> Unit) {
    val done = running.sumOf { it.done }
    val total = running.sumOf { it.total }.coerceAtLeast(1)
    val up = running.count { it.upload }
    val down = running.size - up
    val label = listOfNotNull(
        if (up > 0) "$up uploading" else null,
        if (down > 0) "$down downloading" else null,
    ).joinToString(" · ")
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudUpload, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                Text("${(done * 100 / total).coerceIn(0, 100)}%")
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** v2.9.8 Starred sections (pure, tested in V298HelpersTest). */
object StarredSections {
    enum class Sec { ALL, FOLDERS, VIDEOS, PHOTOS, PDFS, FILES }
    fun of(item: DriveItem): Sec = when (item) {
        is DriveItem.Folder -> Sec.FOLDERS
        is DriveItem.File -> when (item.f.kind) {
            com.ghostsensei.drive.core.FileKind.VIDEO.name -> Sec.VIDEOS
            com.ghostsensei.drive.core.FileKind.IMAGE.name -> Sec.PHOTOS
            com.ghostsensei.drive.core.FileKind.PDF.name -> Sec.PDFS
            else -> Sec.FILES
        }
    }
    fun filter(items: List<DriveItem>, s: Sec): List<DriveItem> = if (s == Sec.ALL) items else items.filter { of(it) == s }
    fun counts(items: List<DriveItem>): Map<Sec, Int> = Sec.entries.associateWith { s -> filter(items, s).size }
    /** "All": grouped in this order, keeping each group's own order. */
    fun grouped(items: List<DriveItem>): List<Pair<Sec, List<DriveItem>>> =
        Sec.entries.drop(1).map { s -> s to items.filter { of(it) == s } }.filter { it.second.isNotEmpty() }
}

@Composable
private fun starredLabel(s: StarredSections.Sec): String = when (s) {
    StarredSections.Sec.ALL -> tr("All", "Sab", "सभी")
    StarredSections.Sec.FOLDERS -> tr("Folders", "Folders", "फ़ोल्डर")
    StarredSections.Sec.VIDEOS -> tr("Videos", "Videos", "वीडियो")
    StarredSections.Sec.PHOTOS -> tr("Photos", "Photos", "फ़ोटो")
    StarredSections.Sec.PDFS -> tr("PDFs", "PDFs", "PDF")
    StarredSections.Sec.FILES -> tr("Files", "Files", "फ़ाइलें")
}

@Composable
private fun StarredTab(
    vm: DriveViewModel,
    starred: List<DriveItem>, selection: Set<String>, selecting: Boolean, grid: Boolean,
    onClick: (DriveItem) -> Unit, onLong: (DriveItem) -> Unit, onMore: (DriveItem) -> Unit,
    onToggleGrid: () -> Unit = {},
    onOpenBots: () -> Unit = {},
    onShown: (List<DriveItem>) -> Unit = {},
) {
    val secOrd by vm.starredSectionOrdinal.collectAsState()
    val sec = StarredSections.Sec.entries.getOrElse(secOrd) { StarredSections.Sec.ALL }
    val botsSel by vm.starredBotsSelected.collectAsState()
    val botCount = com.ghostsensei.drive.ui.bots.starredBotsCount()
    val counts = remember(starred) { StarredSections.counts(starred) }
    val starSort=rememberSectionSort(vm,"starred",sec to botsSel)
    val starVersion=starSort.orderVersion
    val starFolderBytes by vm.visibleFolderBytes.collectAsState()
    val starredSorted=remember(starred,starSort.sort,starVersion,starFolderBytes){if(starSort.sort==SortBy.SIZE && starFolderBytes==null) starred else sectionSorted(starred,starSort.sort,vm.prefs.acctString("section_order_starred").split('\n'),starFolderBytes.orEmpty())}
    val shownNow = remember(starredSorted, sec, botsSel) {
        when {
            botsSel -> emptyList()
            sec == StarredSections.Sec.ALL -> starredSorted
            else -> StarredSections.filter(starredSorted, sec)
        }
    }
    LaunchedEffect(shownNow) { onShown(shownNow) }
    val chips: @Composable () -> Unit = {
        SectionToolbar(
            chips = StarredSections.Sec.entries.map { s -> SectionChip(starredLabel(s), counts[s] ?: 0) } +
                SectionChip(tr("Bots", "Bots", "बॉट्स"), botCount),
            selected = if (botsSel) StarredSections.Sec.entries.size else sec.ordinal,
            onSelect = { i ->
                if (starSort.editing) Unit
                else if (i == StarredSections.Sec.entries.size) vm.setStarredSubSection(sec.ordinal, true)
                else vm.setStarredSubSection(i, false)
            },
            sortSlot = if(botsSel) null else { { SectionSortControls(starSort.sort,starSort.editing,starSort::choose,starSort::toggleEdit) } },
            grid = grid, onToggleGrid = { if (!starSort.editing) onToggleGrid() },
        )
    }
    if (botsSel) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberRestorableScrollState("starred:bots"))) {
            chips()
            com.ghostsensei.drive.ui.bots.BotsStarredSection(onOpenBots = onOpenBots)
        }
        return
    }
    if(sec==StarredSections.Sec.ALL && starSort.sort==SortBy.DATE) {
    val groups = remember(starredSorted) { StarredSections.grouped(starredSorted) }
    val gridScroll1 = rememberRestorableLazyGridState("starred:ALL:grid=$grid:newest=true")
    com.ghostsensei.drive.ui.v3.BackdropGate.Scrolling(gridScroll1)   // v2.9.13: theme scene holds still while you scroll
    LazyVerticalGrid(state = gridScroll1, 
        columns = if (grid) GridCells.Fixed(2) else GridCells.Fixed(1),
        contentPadding = PaddingValues(start = if (grid) 8.dp else 0.dp, end = if (grid) 8.dp else 0.dp, bottom = 96.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                chips()
                if (starred.isEmpty()) EmptyState(stringResource(R.string.empty_starred_title), stringResource(R.string.empty_starred_sub))
            }
        }
        groups.forEach { (s, list) ->
            item(span = { GridItemSpan(maxLineSpan) }, key = "h_" + s.name) {
                Text("${starredLabel(s)} (${list.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
            }
            items(list, key = { "s_" + it.key }) { item ->
                if (grid) ItemCard(item = item, selected = item.key in selection, selecting = selecting, onClick = { if (!starSort.editing) onClick(item) }, onLongClick = { if (!starSort.editing) onLong(item) }, onMore = { if (!starSort.editing) onMore(item) })
                else ItemRow(item = item, selected = item.key in selection, selecting = selecting, onClick = { if (!starSort.editing) onClick(item) }, onLongClick = { if (!starSort.editing) onLong(item) }, onMore = { if (!starSort.editing) onMore(item) })
            }
        }
    }
        return
    }
    val starReorder = remember(starSort.editing) { ReorderState() }
    starReorder.onDrop = { pair -> pair?.let { starSort.move(shownNow.map { it.key }, it.first, it.second) } }
    ItemList(items=shownNow,selection=selection,selecting=selecting,grid=grid,onClick=onClick,onLong=onLong,onMore=onMore,
        showReorder=starSort.editing, reorder=if(starSort.editing) starReorder else null,
        onMoveItem={item,delta->val keys=shownNow.map{it.key};val i=keys.indexOf(item.key);starSort.move(keys,i,i+delta)},
        onCancelDownload={vm.cancelDownload(it)},routeKey="starred:${sec.name}:${starSort.sort}",header={Column{chips();if(starSort.sort==SortBy.SIZE && starFolderBytes==null) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth());if(shownNow.isEmpty()) EmptyState(stringResource(R.string.empty_starred_title),stringResource(R.string.empty_starred_sub))}})

}

@Composable
private fun ItemList(
    items: List<DriveItem>, selection: Set<String>, selecting: Boolean, grid: Boolean,
    onClick: (DriveItem) -> Unit, onLong: (DriveItem) -> Unit, onMore: (DriveItem) -> Unit,
    showReorder: Boolean = false,
    onMoveItem: ((DriveItem, Int) -> Unit)? = null,
    header: @Composable () -> Unit = {},
    reorder: ReorderState? = null,
    locationOf: ((DriveItem) -> Pair<String, () -> Unit>?)? = null,
    onCancelDownload: ((DriveItem) -> Unit)? = null,
    routeKey: String = "list",
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    reorder?.let { it.count = items.size; it.cols = if (grid) 2 else 1 }
    Box(Modifier.fillMaxSize()) {
    val gridScroll3 = rememberRestorableLazyGridState("$routeKey:grid=$grid")
    com.ghostsensei.drive.ui.v3.BackdropGate.Scrolling(gridScroll3)   // v2.9.13: theme scene holds still while you scroll
    LazyVerticalGrid(state = gridScroll3, 
        columns = if (grid) GridCells.Fixed(2) else GridCells.Fixed(1),
        contentPadding = PaddingValues(start = if (grid) 8.dp else 0.dp, end = if (grid) 8.dp else 0.dp, bottom = 96.dp),
        modifier = Modifier.fillMaxSize().testTag("drive_route:$routeKey").then(gridReorderInput(reorder, gridScroll3, items.map { it.key })),
        userScrollEnabled = reorder?.active != true,
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { header() }
        itemsIndexed(items, key = { _, it -> it.key }) { index, item ->
            val mc = motionCfg()
            Box(Modifier.animateItem(
                fadeInSpec = if (mc.off) null else androidx.compose.animation.core.tween(mc.ms(220)),
                placementSpec = if (mc.off) null else Motion.spec(300),
                fadeOutSpec = if (mc.off) null else androidx.compose.animation.core.tween(mc.ms(160)),
            ).fadeUpIn(index).let { m -> if (reorder == null) m else m.reorderVisual(reorder, item.key, index).graphicsLayer { if (reorder.draggingKey == item.key) alpha = 0f } }) {
            if (grid) {
                ItemCard(
                    item = item,
                    selected = item.key in selection,
                    selecting = selecting,
                    onClick = { if (!showReorder) onClick(item) },
                    onLongClick = { if (!showReorder) onLong(item) },
                    onMore = { if (!showReorder) onMore(item) },
                    showReorder = showReorder,
                    onMoveUp = { onMoveItem?.invoke(item, -1) },
                    onMoveDown = { onMoveItem?.invoke(item, +1) },
                )
            } else {
                ItemRow(
                    item = item,
                    selected = item.key in selection,
                    selecting = selecting,
                    onClick = { if (!showReorder) onClick(item) },
                    onLongClick = { if (!showReorder) onLong(item) },
                    onMore = { if (!showReorder) onMore(item) },
                    showReorder = showReorder,
                    onMoveUp = { onMoveItem?.invoke(item, -1) },
                    onMoveDown = { onMoveItem?.invoke(item, +1) },
                    location = locationOf?.invoke(item)?.first,
                    onLocation = if (showReorder) null else locationOf?.invoke(item)?.second,
                    onCancelDownload = if (showReorder) null else onCancelDownload?.let { cb -> { cb(item) } },
                )
            }
            }
        }
    }
    reorder?.takeIf { it.active }?.let { drag ->
        items.firstOrNull { it.key == drag.draggingKey }?.let { item ->
            val density = androidx.compose.ui.platform.LocalDensity.current
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((drag.startWindow.x + drag.dx).toInt(), (drag.startWindow.y + drag.dy - drag.scrollDelta).toInt()) }
                .width(with(density) { drag.w.toDp() }).graphicsLayer { scaleX = 1.03f; scaleY = 1.03f; shadowElevation = 16f }
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                if (grid) ItemCard(item, false, true, {}, {}, {}, showReorder = true)
                else ItemRow(item, false, true, {}, {}, {}, showReorder = true)
            }
        }
        BackHandler { drag.reset() }
    }
    }
}

@Composable
private fun SyncBanner(vm: DriveViewModel) {
    val sync by vm.sync.collectAsState()
    if (sync.running) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(stringResource(R.string.sync_running, sync.scanned), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    } else if (sync.error != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.sync_error, sync.error ?: ""), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { if (!vm.orderEditing.value) vm.refresh() }) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
private fun StorageCard(vm: DriveViewModel) {
    val used by vm.used.collectAsState()
    val count by vm.count.collectAsState()
    var storageNote by remember { mutableStateOf(false) }
    val v3 = com.ghostsensei.drive.ui.v3.LocalThemeV3.current
    val cardShape = if (v3 != null) MaterialTheme.shapes.large else RoundedCornerShape(16.dp)
    val buddyStored by com.ghostsensei.drive.ui.v3.ThemeV3Prefs.buddy.collectAsState()
    val buddyOn = buddyStored // v2.9.16: free for everyone
    Surface(
        color = if (v3 != null) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer, shape = cardShape,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
            .then(if (v3 != null) Modifier.themeCard(v3, cardShape, MaterialTheme.colorScheme.surfaceContainer) else Modifier),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            // v2.9.13: with a theme, the theme's own Ghost (crown / shades / neon / pixel…) sits here, like in its preview
            if (v3 != null && buddyOn && v3.mascot != com.ghostsensei.drive.ui.v3.MascotLook.NONE) {
                val clock = com.ghostsensei.drive.ui.v3.LocalThemeClock.current
                val body = com.ghostsensei.drive.ui.v3.mascotBody(v3); val ink = com.ghostsensei.drive.ui.v3.mascotInk(v3)
                Box(Modifier.size(34.dp).drawBehind {
                    drawGhost(Offset(size.width / 2, size.height / 2), size.height * 0.95f, clock.value, body, ink, Color(v3.primary), v3.mascot, seed = 3)
                })
            } else Icon(Icons.Filled.Cloud, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.storage_used_unlimited, formatBytes(used)), fontWeight = FontWeight.SemiBold)
                val inBin by vm.binCount.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.storage_files_sub, count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (inBin > 0) Text(" · " + tr("$inBin in Bin ›", "$inBin Bin mein ›", "$inBin बिन में ›"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).pressClick(onClick = { vm.openDrawerPage.value = com.ghostsensei.drive.ui.drawer.DrawerPage.BIN.name }).padding(vertical = 2.dp))
                }
                if (storageNote) Text("* " + stringResource(R.string.storage_limit_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
            // v2.7: (i) — "Almost unlimited*" explained (Telegram's rules, 2 GB / 4 GB per file)
            IconButton(enabled = !vm.orderEditing.value, onClick = { storageNote = !storageNote }) { Icon(Icons.Filled.Info, "Storage info") }
            IconButton(onClick = { if (!vm.orderEditing.value) vm.refresh() }) { Icon(Icons.Filled.Refresh, "Refresh") }
        }
    }
}

@Composable
private fun HomeTab(
    vm: DriveViewModel, recent: List<DriveItem>, selection: Set<String>,
    onClick: (DriveItem) -> Unit, onLong: (DriveItem) -> Unit,
    onShown: (List<DriveItem>) -> Unit = {},
    onMore: (DriveItem) -> Unit,
) {
    val grid by vm.grid.collectAsState()
    val kind by vm.homeKindFilter.collectAsState()
    val homeSort = rememberSectionSort(vm,"home",kind)
    val homeOrder = vm.prefs.acctString("section_order_home").split('\n')
    val homeVersion=homeSort.orderVersion
    val recentAllKinds by vm.recentFiles.collectAsState()
    val shown = remember(recent, recentAllKinds, kind, homeSort.sort, homeVersion) {
        val source = if (kind == KindFilter.ALL) recent else recentAllKinds
        val f = source.filter { it is DriveItem.File && vm.matches(kind, it.f) || (it is DriveItem.Folder && kind == KindFilter.ALL) }
        sectionSorted(f,homeSort.sort,homeOrder)
    }
    LaunchedEffect(shown) { onShown(shown) }
    val folders by vm.allFolders.collectAsState()
    val locationOf: (DriveItem) -> Pair<String, () -> Unit>? = { item ->
        (item as? DriveItem.File)?.f?.folderId?.let { fid ->
            val f = folders[fid]
            val path = com.ghostsensei.drive.core.FolderPathText.of(fid, folders.mapValues { (_, v) -> v.name to v.parentId })
            if (f == null || path == null) null else path to { vm.openFolder(f) }
        }
    }
    val homeReorder = remember(homeSort.editing) { ReorderState() }
    homeReorder.onDrop = { pair -> pair?.let { homeSort.move(shown.map { it.key }, it.first, it.second) } }
    ItemList(
        shown, selection, selection.isNotEmpty(), grid, onClick, onLong, onMore,
        locationOf = locationOf,
        onCancelDownload = { vm.cancelDownload(it) },
        showReorder=homeSort.editing, reorder=if(homeSort.editing) homeReorder else null,
        onMoveItem={item,delta->val keys=shown.map{it.key}; val i=keys.indexOf(item.key);homeSort.move(keys,i,i+delta)},
        routeKey = "home:${kind.name}:sort=${homeSort.sort}",
        header = {
        Column {
            SyncBanner(vm)
            StorageCard(vm)
            Text(stringResource(R.string.recent_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
            Text(tr("Latest files from all folders", "Sab folders ki latest files", "सभी फ़ोल्डर की नई फ़ाइलें"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, bottom = 2.dp))
            SectionToolbar(
                chips = kindChipLabels().map { SectionChip(it) }, selected = kind.ordinal, onSelect = { if (!homeSort.editing) vm.setHomeSubKind(KindFilter.entries[it]) },
                sortSlot = { SectionSortControls(homeSort.sort,homeSort.editing,homeSort::choose,homeSort::toggleEdit) },
                grid = grid, onToggleGrid = { if (!vm.orderEditing.value) vm.setGrid(!grid) },
            )
            if (shown.isEmpty() && !vm.sync.collectAsState().value.running) {
                if (recent.isEmpty()) EmptyState(stringResource(R.string.empty_home_title), stringResource(R.string.empty_home_sub))
                else EmptyState(tr("Nothing here", "Yahan kuch nahi", "यहाँ कुछ नहीं"), tr("No recent files of this type.", "Is type ki koi recent file nahi.", "इस तरह की कोई हाल की फ़ाइल नहीं।"))
            }
        }
    })
}

@Composable
private fun FilesTab(
    vm: DriveViewModel, path: List<String>, selection: Set<String>,
    onClick: (DriveItem) -> Unit, onLong: (DriveItem) -> Unit, onMore: (DriveItem) -> Unit,
    onAddFiles: () -> Unit = {},
    onUndo: (String, () -> Unit) -> Unit = { _, _ -> },
) {
    // AnimatedContent keeps outgoing and incoming destinations alive together. Each must read
    // its OWN folder flow, never the latest global folderItems from the other destination.
    val stack = path
    val kind by vm.kindFilter.collectAsState()
    val selectedSort by vm.sortBy.collectAsState()
    val filesFolderBytes by vm.visibleFolderBytes.collectAsState()
    val sort = if (stack == vm.folderStack.value) selectedSort else vm.sortForRoute(stack.lastOrNull())
    val routeItems = remember(vm, stack, kind, sort) { vm.itemsForRoute(stack.lastOrNull(), kind, sort) }
    val items by routeItems.collectAsState()
    // v2.9.9: hold after long-press → drag to a new place (saved as "My order" for this folder), Undo in a snackbar
    var editingOrder by remember(stack, kind, sort) { mutableStateOf(false) }
    val visibleTab by vm.tab.collectAsState()
    val searchActive by vm.searchActive.collectAsState()
    LaunchedEffect(visibleTab,searchActive) { editingOrder=false }
    DisposableEffect(editingOrder) {
        vm.orderEditing.value = editingOrder
        vm.finishOrderEdit.value = if (editingOrder) ({ editingOrder = false }) else null
        if (editingOrder) vm.selection.value = emptySet()
        onDispose { vm.orderEditing.value = false; vm.finishOrderEdit.value = null }
    }
    BackHandler(editingOrder) { editingOrder = false }
    val reorder = remember(stack, kind, sort, editingOrder) { ReorderState() }
    reorder.onDrop = { r ->
        if (r != null && editingOrder && sort == SortBy.MY_ORDER && stack==vm.folderStack.value) {
            val (from, to) = r
            vm.selection.value = emptySet()
            vm.reorderItemInFolder(from, to)
            onUndo(com.ghostsensei.drive.ai.tr("Moved", "Jagah badli", "जगह बदली")) { vm.reorderItemInFolder(to, from) }
        }
    }
    val folders by vm.allFolders.collectAsState()
    val grid by vm.grid.collectAsState()
    var sortMenu by remember { mutableStateOf(false) }

    ItemList(
        items = items,
        selection = selection,
        selecting = selection.isNotEmpty(),
        grid = grid,
        onClick = onClick,
        onLong = onLong,
        onMore = onMore,
        showReorder = sort == SortBy.MY_ORDER && editingOrder,
        onMoveItem = { item, delta -> if(editingOrder && stack==vm.folderStack.value) vm.moveItemInCustomOrder(item, delta) },
        reorder = if(editingOrder && sort == SortBy.MY_ORDER) reorder else null,
        onCancelDownload = { vm.cancelDownload(it) },
        routeKey = "files:${stack.joinToString("/")}:kind=${kind.name}:sort=${sort.name}",
        header = {
            Column {
                // Breadcrumbs + Folder AI button (B3)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(enabled = !editingOrder, onClick = { vm.goToDepth(0) }) {
                        Text(stringResource(R.string.my_drive), fontWeight = if (stack.isEmpty()) FontWeight.Bold else FontWeight.Normal)
                    }
                    stack.forEachIndexed { i, id ->
                        Icon(Icons.Filled.ChevronRight, null, Modifier.size(18.dp))
                        TextButton(enabled = !editingOrder, onClick = { vm.goToDepth(i + 1) }) {
                            Text(folders[id]?.name ?: "…", fontWeight = if (i == stack.lastIndex) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    AssistChip(
                        onClick = { if (!editingOrder) vm.showAiSheet.value = true },
                        leadingIcon = { Icon(Icons.Filled.AutoAwesome, null, Modifier.size(16.dp)) },
                        label = { Text("Ask AI", fontSize = 12.sp) },
                    )
                }
                if (stack.isEmpty()) StorageCard(vm)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KindFilter.entries.forEach { k ->
                        FilterChip(selected = kind == k, onClick = { if (!editingOrder) vm.selectKindFilter(k) }, label = { Text(k.label) })
                    }
                }
                Row(Modifier.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionSortControls(sort, editingOrder, { editingOrder=false; vm.selectSortBy(it) }, { editingOrder=!editingOrder })
                    Spacer(Modifier.weight(1f))
                    IconButton(enabled = !vm.orderEditing.value, onClick = { vm.setGrid(!grid) }) { Icon(if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView, "View") }
                }
                if(sort==SortBy.SIZE && filesFolderBytes==null) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                SyncBanner(vm)
                if (items.isEmpty()) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(stringResource(R.string.empty_folder_title), stringResource(R.string.empty_folder_sub))
                    // v2.9.8: empty folder → one clear action
                    Button(enabled = !editingOrder, onClick = onAddFiles) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(tr("Add files", "Files daalo", "फ़ाइलें जोड़ें")) }
                }
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotosTab(vm: DriveViewModel, allMedia: List<ItemEntity>, selection: Set<String>, onClick: (DriveItem) -> Unit, onLong: (DriveItem) -> Unit,
                      onShown: (List<DriveItem>) -> Unit = {},
                      onUndo: (String, () -> Unit) -> Unit = { _, _ -> }, onClearSelection: () -> Unit = {}, onMore: (DriveItem) -> Unit = {}) {
    val showVideos by vm.photosShowVideos.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val section = if (showVideos) "videos" else "photos"
    var orderVer by remember { mutableIntStateOf(0) }
    val mediaSort=rememberSectionSort(vm,"player_$section",section,SectionOrder.keys(ctx,section).isNotEmpty(),SectionOrder.keys(ctx,section).map{"m:$it"})

    // v2.9.49 (Shakti, Nov 20): section-only search — matches name / custom name / caption (MediaSearch)
    var searchOn by rememberSaveable { mutableStateOf(false) }
    var searchQ by rememberSaveable { mutableStateOf("") }
    val orderedPhotos = remember(allMedia, showVideos, orderVer, mediaSort.sort,mediaSort.orderVersion) {
        val media=com.ghostsensei.drive.core.MediaFilter.of(allMedia,showVideos).map { DriveItem.File(it) }
        val saved=vm.prefs.acctString("section_order_player_$section").takeIf{it.isNotBlank()}?.split('\n') ?: SectionOrder.keys(ctx,section).map{"m:$it"}
        sectionSorted(media,mediaSort.sort,saved).filterIsInstance<DriveItem.File>().map{it.f}
    }
    val photos = remember(orderedPhotos, searchOn, searchQ) {
        if (!searchOn || searchQ.isBlank()) orderedPhotos else com.ghostsensei.drive.core.MediaSearch.filter(orderedPhotos, searchQ)
    }
    LaunchedEffect(showVideos, photos) {
        if (showVideos) vm.prefetchVisibleVideos(photos)
    }
    val shownItems = remember(photos) { photos.map { DriveItem.File(it) } }
    LaunchedEffect(shownItems) { onShown(shownItems) }
    LaunchedEffect(searchOn,searchQ) { mediaSort.lock() }
    val reorder = remember(section,mediaSort.sort,mediaSort.editing,searchOn,searchQ) { ReorderState() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    reorder.count = photos.size
    reorder.onDrop = { r ->
        if (r != null && mediaSort.editing) {
            val before = photos.map { "m:${it.messageId}" }
            mediaSort.move(before,r.first,r.second)
            val legacyBefore=photos.map{it.messageId.toString()}
            SectionOrder.save(ctx, section, ReorderMath.move(legacyBefore, r.first, r.second)); orderVer++
            onClearSelection()
            onUndo(tr("Moved", "Jagah badli", "जगह बदली")) { SectionOrder.save(ctx, section, legacyBefore); vm.prefs.setAcctString("section_order_player_$section",before.joinToString("\n")); orderVer++ }
        }
    }
    val photosLayout by vm.photosLayout.collectAsState()
    val counts = remember(allMedia) { com.ghostsensei.drive.core.MediaFilter.of(allMedia, false).size to com.ghostsensei.drive.core.MediaFilter.of(allMedia, true).size }
    Column(Modifier.fillMaxSize()) {
    SectionToolbar(
        chips = listOf(SectionChip(tr("Photos", "Photos", "फ़ोटो"), counts.first), SectionChip(tr("Videos", "Videos", "वीडियो"), counts.second)),
        selected = if (showVideos) 1 else 0, onSelect = { if (!mediaSort.editing) vm.setPhotosSubTab(it == 1) },
        sortSlot = { SectionSortControls(mediaSort.sort,mediaSort.editing,mediaSort::choose,mediaSort::toggleEdit) },
        photosLayout = photosLayout.ordinal, onToggleGrid = { if (!mediaSort.editing) vm.cyclePhotosLayout() },
        onSearch = { if (!mediaSort.editing) searchOn = !searchOn; if (!searchOn) searchQ = "" }, searchActive = searchOn,
    )
    androidx.compose.animation.AnimatedVisibility(searchOn,
        enter=androidx.compose.animation.expandVertically(Motion.spec(220))+androidx.compose.animation.fadeIn(Motion.spec(180)),
        exit=androidx.compose.animation.shrinkVertically(Motion.spec(180))+androidx.compose.animation.fadeOut(Motion.spec(120))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchQ, onValueChange = { searchQ = it }, singleLine = true, modifier = Modifier.weight(1f),
                placeholder = { Text(if (showVideos) tr("Search videos by name or keyword", "Naam ya keyword se video dhundo", "नाम या कीवर्ड से वीडियो खोजें") else tr("Search photos by name or keyword", "Naam ya keyword se photo dhundo", "नाम या कीवर्ड से फ़ोटो खोजें")) },
                trailingIcon = { if (searchQ.isNotEmpty()) IconButton(onClick = { searchQ = "" }) { Icon(Icons.Filled.Close, tr("Clear", "Saaf karo", "साफ़ करें")) } },
            )
        }
    }
    if (photos.isEmpty()) {
        EmptyState(stringResource(R.string.empty_photos_title), stringResource(R.string.empty_photos_sub))
        return@Column
    }
    if (photosLayout == PhotosLayout.LIST) {
        ItemList(
            items = photos.map { DriveItem.File(it) }, selection = selection, selecting = selection.isNotEmpty(), grid = false,
            onClick = onClick, onLong = onLong, onMore = onMore, reorder = if(mediaSort.editing) reorder else null,
            showReorder=mediaSort.editing,onMoveItem={item,delta->val keys=shownItems.map{it.key};val i=keys.indexOf(item.key);mediaSort.move(keys,i,i+delta)},
            onCancelDownload = { vm.cancelDownload(it) },
            routeKey = "photos:list:$section:newest=${mediaSort.sort}",
        )
        return@Column
    }
    Box(Modifier.fillMaxSize()) {
    val gridScroll5 = rememberRestorableLazyGridState("photos:grid:$section:newest=${mediaSort.sort}")
    com.ghostsensei.drive.ui.v3.BackdropGate.Scrolling(gridScroll5)   // v2.9.13: theme scene holds still while you scroll
    LazyVerticalGrid(state = gridScroll5, columns = GridCells.Adaptive(110.dp), contentPadding = PaddingValues(2.dp, 2.dp, 2.dp, 96.dp),
        modifier = Modifier.fillMaxSize().then(gridReorderInput(if(mediaSort.editing) reorder else null, gridScroll5, shownItems.map { it.key })).onSizeChanged { sz -> if (reorder.w > 0f) reorder.cols = (sz.width / reorder.w).toInt().coerceAtLeast(1) },
        userScrollEnabled = !reorder.active) {
        itemsIndexed(photos, key = { _, it -> "m:${it.messageId}" }) { index, p ->
            val item = DriveItem.File(p)
            val sel = item.key in selection
            val selTint by androidx.compose.animation.core.animateFloatAsState(if (sel) 0.35f else 0f, Motion.spec(200), label = "photoSel")
            Box(
                Modifier.animateItem().fadeUpIn(index)
                    .reorderVisual(reorder, item.key, index).graphicsLayer { if (reorder.draggingKey == item.key) alpha = 0f }
                    .padding(2.dp).aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .pressClick(enabled = !mediaSort.editing, onLongClick = { if (!mediaSort.editing) onLong(item) }, onClick = { if (!mediaSort.editing) onClick(item) }),
            ) {
                ItemThumb(p, Modifier.fillMaxSize(), 36.dp)
                if (p.kind == "VIDEO" && p.duration > 0) {
                    Text(
                        "%d:%02d".format(p.duration / 60, p.duration % 60), color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                    )
                }
                if (selTint > 0.01f) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = selTint)))
                // v2.9.49 (Shakti, Nov 20): three-dot on every grid tile → the same action sheet the list view has
                if (!mediaSort.editing && selection.isEmpty()) {
                    Icon(Icons.Filled.MoreVert, tr("Options", "Options", "विकल्प"), tint = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp)
                            .clip(RoundedCornerShape(13.dp)).background(Color(0x66000000))
                            .clickable { onMore(item) }.padding(4.dp))
                }
                androidx.compose.animation.AnimatedVisibility(sel, modifier = Modifier.align(Alignment.TopStart), enter = Motion.enter(), exit = Motion.exit()) {
                    Icon(Icons.Filled.CheckCircle, null, tint = Color.White, modifier = Modifier.padding(5.dp).size(22.dp))
                }
            }
        }
    }
    if (reorder.active) {
        val p = photos.getOrNull(reorder.from)
        if (p != null) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((reorder.startWindow.x + reorder.dx).toInt(), (reorder.startWindow.y + reorder.dy - reorder.scrollDelta).toInt()) }
                .size(with(density) { reorder.w.toDp() }, with(density) { reorder.h.toDp() })
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)) { ItemThumb(p, Modifier.fillMaxSize(), 36.dp) }
        }
        BackHandler { reorder.reset() }
    }
    }
    }
}

@Composable
private fun ItemMenuSheet(
    item: DriveItem,
    showMoveUpDown: Boolean,
    isOffline: Boolean = false,
    isDownloading: Boolean = false,
    offlineFirst: Boolean = false,
    onCancelDownload: () -> Unit = {},
    onRemoveOffline: () -> Unit = {},
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onStar: () -> Unit,
    onRename: () -> Unit,
    onMetadataEdit: () -> Unit = {},
    onMove: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit = {},
    onShowInTelegram: () -> Unit = {},
    onShareInTelegram: () -> Unit = {},
    onPrivateLink: () -> Unit = {},
    onRemoveFromFolder: (() -> Unit)? = null,
    onDismantle: (() -> Unit)? = null,
    onPlaylist: (() -> Unit)? = null,
    onGallery: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState()
    val closeScope = rememberCoroutineScope()
    val actionGate = remember(item) { SheetActionGate() }
    fun afterHide(action: () -> Unit): () -> Unit = {
        closeScope.launch { actionGate.run(hide = { sheetState.hide() }, action = action) }
    }
    ModalBottomSheet(sheetState = sheetState, onDismissRequest = afterHide(onDismiss)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                when (item) {
                    is DriveItem.Folder -> FolderBadge(item.f.id, 40.dp)
                    is DriveItem.File -> ItemThumb(item.f, Modifier.fillMaxSize(), 24.dp)
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        val isFile = item is DriveItem.File
        if (isFile) SheetRow(Icons.Filled.Edit, stringResource(R.string.action_edit), afterHide(onMetadataEdit))
        if (isFile && isDownloading) {
            SheetRow(Icons.Filled.Close, tr("Cancel Download", "Download roko", "डाउनलोड रोकें"), afterHide(onCancelDownload), danger = true)
        }
        // v2.9.6: "Remove from offline" — on the Offline page always first; elsewhere whenever the file is offline
        val removeOfflineLabel = tr("Remove from offline", "Offline se hatao", "ऑफ़लाइन से हटाएँ")
        if (isFile && (offlineFirst || isOffline)) {
            SheetRow(Icons.Filled.CloudOff, removeOfflineLabel, afterHide(onRemoveOffline))
            Text(
                tr("Deletes only the phone copy. The file stays in your Drive and Telegram.",
                    "Sirf phone ki copy hategi. File Drive aur Telegram me rahegi.",
                    "सिर्फ़ फ़ोन की कॉपी हटेगी। फ़ाइल Drive और Telegram में रहेगी।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 68.dp, end = 24.dp, bottom = 6.dp).offset(y = (-8).dp),
            )
        }
        SheetRow(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.action_open), afterHide(onOpen))
        if (isFile) SheetRow(Icons.AutoMirrored.Filled.Chat, stringResource(R.string.action_show_in_telegram), afterHide(onShowInTelegram))
        // v2.9.49 (Shakti, Nov 20): forward the actual file to a picked Telegram chat (ShareInTelegramDialog)
        SheetRow(Icons.AutoMirrored.Filled.Send, if(isFile) tr("Share in Telegram", "Telegram mein bhejo", "टेलीग्राम में भेजें") else tr("Forward folder media","Folder ke photo/video bhejo","फ़ोल्डर के फ़ोटो/वीडियो भेजें"), afterHide(onShareInTelegram))
        if (isFile) SheetRow(Icons.Filled.Share, stringResource(R.string.action_share), afterHide(onShare))
        // v2.8: per-file private link through the share bot (hidden until the bot is configured in the build)
        if (isFile && com.ghostsensei.drive.td.PrivateLinks.enabled) SheetRow(Icons.Filled.Link, stringResource(R.string.action_private_link), afterHide(onPrivateLink))
        // v2.9.33: "Save offline" keeps the file inside Ghost Drive (Telegram-style); the Gallery copy is its own row
        if (isFile) SheetRow(Icons.Filled.Download, tr("Save offline", "Offline save karo", "ऑफ़लाइन सेव करें"), afterHide(onDownload))
        if (isFile) onGallery?.let { SheetRow(Icons.Filled.Download, tr("Save to Gallery", "Gallery mein save karo", "गैलरी में सेव करें"), afterHide(it)) }
        SheetRow(if (item.starred) Icons.Filled.Star else Icons.Filled.StarBorder, if (item.starred) stringResource(R.string.action_star_remove) else stringResource(R.string.action_star_add), afterHide(onStar))
        SheetRow(Icons.Filled.DriveFileRenameOutline, stringResource(R.string.action_rename), afterHide(onRename))
        // v2.9.8: folder colour + emoji icon
        var lookOpen by remember { mutableStateOf(false) }
        if (item is DriveItem.Folder) SheetRow(Icons.Filled.Palette, tr("Colour & icon", "Colour aur icon", "रंग और आइकन"), onClick = { lookOpen = true })
        if (lookOpen && item is DriveItem.Folder) FolderLookDialog(item.f.id, item.name) { lookOpen = false; afterHide(onDismiss).invoke() }
        SheetRow(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.action_move), afterHide(onMove))
        if (showMoveUpDown) {
            SheetRow(Icons.Filled.ArrowUpward, stringResource(R.string.action_move_up), afterHide(onMoveUp))
            SheetRow(Icons.Filled.ArrowDownward, stringResource(R.string.action_move_down), afterHide(onMoveDown))
        }
        // v2.9.33 (Kanha): the video editor entry is gone from Ghost Drive; the photo editor stays
        if (item is DriveItem.File && item.f.kind == com.ghostsensei.drive.core.FileKind.IMAGE.name) {
            SheetRow(Icons.Filled.Edit, "Edit image content", afterHide(onEdit))
        }
        if (isFile) SheetRow(Icons.Filled.Info, stringResource(R.string.action_details), afterHide(onDetails))
        // v2.9.33: videos go into playlists (Drawer → Playlists)
        onPlaylist?.let { SheetRow(Icons.AutoMirrored.Filled.PlaylistAdd, tr("Add to playlist", "Playlist mein daalo", "प्लेलिस्ट में जोड़ें"), afterHide(it)) }
        // v2.9.17 (Kanha): file in a folder → back to My Drive; folder → dismantle (contents move out). Nothing deleted.
        onRemoveFromFolder?.let { SheetRow(Icons.Filled.ArrowUpward, tr("Take out of folder to My Drive", "Folder se bahar, My Drive mein", "फ़ोल्डर से बाहर, My Drive में"), afterHide(it)) }
        onDismantle?.let { SheetRow(Icons.AutoMirrored.Filled.DriveFileMove, com.ghostsensei.drive.ai.tr("Dismantle folder (keep files)", "Sirf folder hatao (files rahengi)", "सिर्फ़ फ़ोल्डर हटाओ (फ़ाइलें रहेंगी)"), afterHide(it)) }
        SheetRow(Icons.Filled.Delete, stringResource(R.string.action_delete), afterHide(onDelete), danger = true)
        Spacer(Modifier.height(24.dp))
        }
    }
}

/** v2.9.6: Delete on the Offline page. Delete = move to the in-app Bin; it never deletes anything in Telegram. */
@Composable
private fun OfflineDeleteDialog(items: List<DriveItem>, onDismiss: () -> Unit, onRemoveOffline: () -> Unit, onMoveToBin: () -> Unit) {
    val name = if (items.size == 1) "\"${items[0].name}\"" else "${items.size} files"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Move $name to the Bin?", "$name Bin me daalein?", "$name बिन में डालें?"), maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text(tr(
                    "Delete moves the file to the Bin: it disappears from your Drive (you can restore it from drawer › Bin). Nothing is deleted in your Telegram.\n\nOnly want it off this Offline list? Use \"Remove from offline\": it deletes just the phone copy and the file stays in your Drive.",
                    "Delete file ko Bin me daalta hai: wo Drive se gayab ho jayegi (drawer › Bin se wapas la sakte ho). Telegram me kuch delete nahi hota.\n\nSirf Offline list se hatana hai? \"Offline se hatao\" dabao: sirf phone ki copy hategi, file Drive me rahegi.",
                    "Delete फ़ाइल को बिन में डालता है: वो Drive से हट जाएगी (ड्रॉअर › बिन से वापस ला सकते हो)। Telegram में कुछ डिलीट नहीं होता।\n\nसिर्फ़ Offline लिस्ट से हटाना है? \"ऑफ़लाइन से हटाएँ\" दबाओ: सिर्फ़ फ़ोन की कॉपी हटेगी, फ़ाइल Drive में रहेगी।"))
                Spacer(Modifier.height(14.dp))
                Button(onClick = onRemoveOffline, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.CloudOff, null)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Remove from offline", "Offline se hatao", "ऑफ़लाइन से हटाएँ"))
                }
            }
        },
        confirmButton = { TextButton(onClick = onMoveToBin) { Text(tr("Move to Bin", "Bin mein daalo", "बिन में डालो"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit, danger: Boolean = false) {
    val c = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c)
        Spacer(Modifier.width(20.dp))
        Text(text, color = c, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NewSheet(visible: Boolean, onDismiss: () -> Unit, onFolder: () -> Unit, onFiles: () -> Unit, onMedia: () -> Unit) {
    // v2.9.9: FAB → sheet morph (MorphSheet)
    MorphSheet(visible, onDismiss, com.ghostsensei.drive.ai.tr("Create new", "Naya banao", "नया बनाओ")) { stagger ->
        MorphOptionsRow {
            MorphOption(Icons.Filled.CreateNewFolder, com.ghostsensei.drive.ai.tr("Folder", "Folder", "फ़ोल्डर"), stagger(0), onFolder)
            MorphOption(Icons.Filled.UploadFile, com.ghostsensei.drive.ai.tr("Upload files", "Files upload", "फ़ाइलें अपलोड"), stagger(1), onFiles)
            MorphOption(Icons.Filled.PhotoLibrary, com.ghostsensei.drive.ai.tr("Photos & videos", "Photos & videos", "फ़ोटो और वीडियो"), stagger(2), onMedia)
        }
    }
}

@Composable
private fun NewButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(100.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(64.dp).clip(CircleShape).clickable(onClick = onClick)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(28.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun TextInputDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    // v2.9.4: the name comes pre-selected, so typing replaces "New folder" / the old name in one go
    var v by rememberSaveable(stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver) {
        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(0, initial.length)))
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus)) },
        confirmButton = { TextButton(onClick = { onOk(v.text.trim()) }, enabled = v.text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(com.ghostsensei.drive.ai.tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

/** v2.9.4: Move uses the shared [FolderPickerDialog] (+ New folder, Rename, breadcrumbs). Starts where the items are. */
@Composable
private fun MoveDialog(vm: DriveViewModel, items: List<DriveItem>, onDismiss: () -> Unit, onMove: (String?) -> Unit) {
    val (same, parent) = remember(items) { FolderPickerLogic.commonParent(items) }
    val moving = remember(items) { FolderPickerLogic.movingFolderIds(items) }
    FolderPickerDialog(
        title = tr("Move to", "Kahan move karein?", "कहाँ मूव करें?"),
        confirmLabel = tr("Move here", "Yahan move karo", "यहाँ मूव करो"),
        startAt = if (same) parent else null,
        onDismiss = onDismiss,
        onPick = onMove,
        exclude = moving,
        alreadyIn = parent,
        hasAlreadyIn = same,
        subtitle = if (items.size == 1) items[0].name else tr("${items.size} items", "${items.size} items", "${items.size} आइटम"),
    )
}

@Composable
private fun DetailsDialog(i: ItemEntity, onDismiss: () -> Unit) {
    val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Name: ${i.name}")
                if (i.customName != null) Text("Telegram name: ${i.tgName}")
                Text("Size: ${formatBytes(i.size)}")
                Text("Type: ${i.mime}")
                Text("Date: ${df.format(Date(i.date))}")
                if (i.width > 0) Text("Resolution: ${i.width}×${i.height}")
                if (i.duration > 0) Text("Duration: %d:%02d".format(i.duration / 60, i.duration % 60))
                if (i.isForward) Text("Forwarded message")
                if (i.caption.isNotBlank()) Text("Caption: ${i.caption}", maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}


