package com.ghostsensei.drive.ui.v3

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.Tab
import com.ghostsensei.drive.ui.UiEvent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Fallback look for Premium UI when the user keeps the original (non-v3) theme. */
private val DEFAULT_BUDDY_THEME get() = ThemeCatalogV3.BY_ID.getValue("ghost-violet")

/** Background that is never see-through (for screens shown in their own window, e.g. dialogs). */
@Composable
fun solidBackground(): Color = LocalThemeV3.current?.let { Color(it.bg) } ?: MaterialTheme.colorScheme.background.copy(alpha = 1f)

// ═════════════════════════════════════════════════════════════════ Premium home / files

/**
 * Premium UI home: one calm column — greeting, search, three tabs (Home · Files · Starred), big rows, one + button.
 * Opening a file uses the same viewers as Classic (the classic screen draws only the viewer while one is open).
 */
@Composable
fun PremiumDriveScreen(vm: DriveViewModel, onEvent: (UiEvent) -> Unit, onSettings: () -> Unit) {
    val mainState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val viewer by vm.activeViewer.collectAsState()
    PremiumLibraryHost(
        viewerPresent = viewer != null,
        playerPresent = viewer is com.ghostsensei.drive.ui.ActiveViewer.Player,
        otherViewer = { BackdropGate.Cover(); com.ghostsensei.drive.ui.DriveScreen(vm, onEvent, onSettings) },
        playerOverlay = { PremiumPlayerOverlay(vm, viewer) },
    ) {
    com.ghostsensei.drive.ui.RememberRoute(mainState, "premium-main") {
    val tab by vm.tab.collectAsState()
    val stack by vm.folderStack.collectAsState()
    val query by vm.query.collectAsState()
    val searchActive by vm.searchActive.collectAsState()
    val recent by vm.recent.collectAsState()
    val folderKind by vm.kindFilter.collectAsState()
    val folderSort by vm.sortBy.collectAsState()
    val folderFlow = remember(vm, stack, folderKind, folderSort) { vm.itemsForRoute(stack.lastOrNull(), folderKind, folderSort) }
    // collectAsState retains its remembered value when only the Flow argument changes.
    // Re-key it so a returning parent never receives the outgoing child's empty list.
    val folderItems by androidx.compose.runtime.key(folderFlow) { folderFlow.collectAsState() }
    val starred by vm.starred.collectAsState()
    val results by vm.searchResults.collectAsState()
    val folders by vm.allFolders.collectAsState()
    val openJob by vm.openJob.collectAsState()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.events.collect { e -> if (e is UiEvent.Toast) snack.showSnackbar(e.text) else onEvent(e) } }
    BackHandler(enabled = searchActive || tab != Tab.HOME || stack.isNotEmpty()) { vm.back() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> -> if (uris.isNotEmpty()) vm.upload(uris) }

    var sheetFor by remember { mutableStateOf<DriveItem?>(null) }
    var renameFor by remember { mutableStateOf<DriveItem?>(null) }
    var newFolder by remember { mutableStateOf(false) }

    val searching = searchActive && query.isNotBlank()
    // v2.9.33 (Kanha: "video band karke Photos mein wapas aata hu, Home khul jata hai"): the Photos tab keeps its own list
    // (it was shown as Recent, so Back from a video landed on Home). Photos is listed as image/video files, newest first.
    val photos by vm.photos.collectAsState()
    val items = when {
        searching -> results
        tab == Tab.FILES -> folderItems
        tab == Tab.STARRED -> starred
        tab == Tab.PHOTOS -> photos.map { DriveItem.File(it) }
        else -> recent
    }
    val path = stack.mapNotNull { id -> folders[id]?.name }
    Box(Modifier.fillMaxSize()) {
        PremiumHomeContent(
            tab = if (tab == Tab.PHOTOS) Tab.HOME else tab,
            items = items,
            path = path,
            folderKey = stack.lastOrNull(),
            query = query,
            searching = searchActive,
            onTab = { t -> vm.searchActive.value = false; vm.query.value = ""; vm.tab.value = t },
            onQuery = { q -> vm.query.value = q; vm.searchActive.value = true },
            onClearSearch = { vm.query.value = ""; vm.searchActive.value = false },
            onOpen = { item ->
                when (item) {
                    is DriveItem.Folder -> { if (vm.tab.value != Tab.FILES) vm.tab.value = Tab.FILES; vm.openFolder(item.f) }
                    is DriveItem.File -> vm.open(item.f)
                }
            },
            onMore = { sheetFor = it },
            onUp = { vm.back() },
            onUpload = { pick.launch(arrayOf("*/*")) },
            onNewFolder = { newFolder = true },
            onSettings = onSettings,
        )
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp))
        openJob?.let { job -> PremiumOpening(job.name, job.done, job.total) { vm.cancelOpen() } }
    }

    sheetFor?.let { item ->
        PremiumItemSheet(
            item = item,
            onDismiss = { sheetFor = null },
            onOpen = { sheetFor = null; when (item) { is DriveItem.Folder -> { vm.tab.value = Tab.FILES; vm.openFolder(item.f) }; is DriveItem.File -> vm.open(item.f) } },
            onStar = { sheetFor = null; vm.star(listOf(item), !item.starred) },
            onRename = { sheetFor = null; renameFor = item },
            onDownload = { sheetFor = null; vm.saveOffline(listOf(item)) },   // v2.9.33: Save offline (stays in Ghost Drive)
            onShare = (item as? DriveItem.File)?.let { f -> { sheetFor = null; vm.shareFile(f.f) } },
            onDelete = { sheetFor = null; vm.delete(listOf(item)) },
        )
    }
    renameFor?.let { item ->
        PremiumNameDialog(tx("Rename", "Naam badlo", "नाम बदलें"), item.name, onDismiss = { renameFor = null }) { n -> renameFor = null; vm.rename(item, n) }
    }
    if (newFolder) PremiumNameDialog(tx("New folder", "Naya folder", "नया फ़ोल्डर"), "", onDismiss = { newFolder = false }) { n -> newFolder = false; vm.newFolder(n) }
    } // main list survives full-screen viewers
    }
}

@Composable
private fun PremiumPlayerOverlay(vm: DriveViewModel, viewer: com.ghostsensei.drive.ui.ActiveViewer?) {
    com.ghostsensei.drive.ui.DrivePlayerOverlay(vm, viewer)
    val showAi by vm.showAiSheet.collectAsState()
    if (viewer is com.ghostsensei.drive.ui.ActiveViewer.Player && showAi) {
        com.ghostsensei.drive.ai.AiAssistantSheet(
            vm = vm,
            currentPlayingItem = (viewer as com.ghostsensei.drive.ui.ActiveViewer.Player).item,
            onDismiss = { vm.showAiSheet.value = false },
            onOpenItem = { item ->
                vm.showAiSheet.value = false
                when (item) {
                    is DriveItem.Folder -> { vm.activeViewer.value = null; vm.openFolder(item.f) }
                    is DriveItem.File -> vm.open(item.f)
                }
            },
        )
    }
}

private data class PremiumRouteSnapshot(
    val tab: Tab, val items: List<DriveItem>, val path: List<String>, val folderKey: String?,
    val query: String, val searching: Boolean,
)

/** Stateless premium home (also used by previews/tests). [transitions] false = no animated container (screenshots). */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PremiumHomeContent(
    tab: Tab, items: List<DriveItem>, path: List<String>, folderKey: String?, query: String, searching: Boolean,
    onTab: (Tab) -> Unit, onQuery: (String) -> Unit, onClearSearch: () -> Unit,
    onOpen: (DriveItem) -> Unit, onMore: (DriveItem) -> Unit, onUp: () -> Unit,
    onUpload: () -> Unit, onNewFolder: () -> Unit, onSettings: () -> Unit,
    now: Long = System.currentTimeMillis(), transitions: Boolean = true,
) {
    val routeStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val cs = MaterialTheme.colorScheme
    var addMenu by remember { mutableStateOf(false) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides cs.onBackground) {
    Box(Modifier.fillMaxSize().testTag("premium_home")) {
        val destination = Triple(if (searching) "search" else tab.name, folderKey, path.size)
        val snapshots = remember { mutableMapOf<Triple<String, String?, Int>, PremiumRouteSnapshot>() }
        snapshots[destination] = PremiumRouteSnapshot(tab, items, path, folderKey, query, searching)
        val body: @Composable (Triple<String, String?, Int>, SharedTransitionScope?, AnimatedVisibilityScope?) -> Unit = { route, shared, scope ->
            val own = snapshots.getValue(route)
            PremiumList(own.tab, own.items, own.path, own.folderKey, own.query, own.searching, onTab, onQuery, onClearSearch, onOpen, onMore, onUp, onSettings, now, shared, scope)
        }
        if (!transitions) body(destination, null, null)
        else androidx.compose.runtime.key(destination.first) { SharedTransitionLayout {
            AnimatedContent(
                targetState = destination,
                transitionSpec = {
                    if (initialState.first == targetState.first && targetState.first == Tab.FILES.name) com.ghostsensei.drive.ui.Motion.sharedAxisX(targetState.third >= initialState.third)
                    else com.ghostsensei.drive.ui.tabSwitchTransition().using(null)
                },
                label = "premiumHome",
            ) { state -> com.ghostsensei.drive.ui.RememberRoute(routeStates, "${state.first}:${state.second ?: "root"}") {
                body(state, this@SharedTransitionLayout, this)
            } }
        }
        } // sibling-tab composition boundary
        // the one action button
        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(24.dp)) {
            Box(
                Modifier.size(64.dp).clip(MaterialTheme.shapes.large).background(cs.primary).clickable { addMenu = true }.testTag("premium_add"),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, tx("New", "Naya"), tint = cs.onPrimary, modifier = Modifier.size(30.dp)) }
            DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                DropdownMenuItem(text = { Text(tx("Upload files", "Files upload karo", "फ़ाइलें अपलोड करें")) }, leadingIcon = { Icon(Icons.Filled.UploadFile, null) },
                    onClick = { addMenu = false; onUpload() }, modifier = Modifier.heightIn(min = 52.dp))
                DropdownMenuItem(text = { Text(tx("New folder", "Naya folder", "नया फ़ोल्डर")) }, leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                    onClick = { addMenu = false; onNewFolder() }, modifier = Modifier.heightIn(min = 52.dp))
            }
        }
    }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PremiumList(
    tab: Tab, items: List<DriveItem>, path: List<String>, folderKey: String?, query: String, searching: Boolean,
    onTab: (Tab) -> Unit, onQuery: (String) -> Unit, onClearSearch: () -> Unit,
    onOpen: (DriveItem) -> Unit, onMore: (DriveItem) -> Unit, onUp: () -> Unit, onSettings: () -> Unit,
    now: Long, shared: SharedTransitionScope?, scope: AnimatedVisibilityScope?,
) {
    val cs = MaterialTheme.colorScheme
    val theme = LocalThemeV3.current
    val clock = LocalThemeClock.current
    val inFolder = tab == Tab.FILES && path.isNotEmpty() && !searching
    val listState = com.ghostsensei.drive.ui.rememberRestorableLazyListState(
        "premium:${tab.name}:${folderKey ?: "root"}:search=${if (searching) query.trim() else ""}",
    )
    LazyColumn(
        Modifier.fillMaxSize().testTag("premium_file_list"),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.statusBarsPadding().padding(top = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GhostBuddy(theme ?: DEFAULT_BUDDY_THEME, clock, Modifier.size(44.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(greeting(now), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        Text("Ghost Drive", style = MaterialTheme.typography.headlineMedium, color = cs.onBackground)
                    }
                    IconButton(onClick = onSettings, modifier = Modifier.size(52.dp)) { Icon(Icons.Filled.Settings, tx("Settings", "Settings"), tint = cs.onBackground) }
                }
                Spacer(Modifier.height(20.dp))
                PremiumSearch(query, onQuery, onClearSearch)
                Spacer(Modifier.height(16.dp))
                if (!searching) PremiumTabs(tab, onTab)
                Spacer(Modifier.height(8.dp))
            }
        }
        if (inFolder) item {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onUp, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tx("Back", "Wapas"), tint = cs.onBackground) }
                val titleMod = if (shared != null && scope != null) with(shared) { Modifier.sharedBounds(rememberSharedContentState("folder:" + folderKey), scope) } else Modifier
                Text(path.last(), style = MaterialTheme.typography.titleLarge, color = cs.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).then(titleMod))
            }
        }
        if (items.isEmpty()) item { PremiumEmpty(searching, tab, theme, clock) }
        items(items, key = { it.key }) { item -> PremiumRow(item, now, onOpen, onMore, shared, scope) }
    }
}

private fun greeting(now: Long): String {
    val h = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..11 -> tx("Good morning", "Good morning", "सुप्रभात")
        in 12..16 -> tx("Good afternoon", "Namaste", "नमस्ते")
        in 17..21 -> tx("Good evening", "Good evening", "शुभ संध्या")
        else -> tx("Hello, night owl", "Raat ke ullu, hello", "नमस्ते")
    }
}

@Composable
private fun PremiumSearch(query: String, onQuery: (String) -> Unit, onClear: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = query, onValueChange = onQuery, singleLine = true,
        placeholder = { Text(tx("Search your drive", "Apni drive mein dhoondo", "अपनी ड्राइव में खोजें")) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = onClear) { Icon(Icons.Filled.Close, tx("Clear", "Hatao")) } },
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh, unfocusedContainerColor = cs.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("premium_search"),
    )
}

@Composable
private fun PremiumTabs(tab: Tab, onTab: (Tab) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tabs = listOf(Tab.HOME to tx("Recent", "Recent", "हाल की"), Tab.FILES to tx("Files", "Files", "फ़ाइलें"), Tab.STARRED to tx("Starred", "Starred", "स्टार"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tabs.forEach { (t, label) ->
            val sel = tab == t
            val bg by animateColorAsState(if (sel) cs.primary else Color.Transparent, label = "tabBg")
            val fg by animateColorAsState(if (sel) cs.onPrimary else cs.onSurfaceVariant, label = "tabFg")
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(bg).clickable { onTab(t) },
                contentAlignment = Alignment.Center,
            ) { Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
        }
    }
}

private val dateFmt = SimpleDateFormat("d MMM", Locale.getDefault())

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PremiumRow(
    item: DriveItem, now: Long, onOpen: (DriveItem) -> Unit, onMore: (DriveItem) -> Unit,
    shared: SharedTransitionScope?, scope: AnimatedVisibilityScope?,
) {
    val cs = MaterialTheme.colorScheme
    val theme = LocalThemeV3.current
    val shape = MaterialTheme.shapes.large
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).themeCard(theme, shape, cs.surfaceContainerLow).clip(shape)
            .combinedClickable(onClick = { onOpen(item) }, onLongClick = { onMore(item) })
            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (icon, tint) = when (item) {
            is DriveItem.Folder -> Icons.Filled.Folder to cs.secondary
            is DriveItem.File -> com.ghostsensei.drive.ui.iconFor(com.ghostsensei.drive.ui.kindOfItem(item.f)).first to cs.primary
        }
        val thumb = (item as? DriveItem.File)?.f?.mini
        val bmp = remember(item.key, thumb) {
            thumb?.let { b -> runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull() }
        }
        Box(Modifier.size(46.dp).clip(MaterialTheme.shapes.medium).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val nameMod = if (item is DriveItem.Folder && shared != null && scope != null) with(shared) { Modifier.sharedBounds(rememberSharedContentState("folder:" + item.f.id), scope) } else Modifier
            Text(item.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = nameMod)
            val meta = when (item) {
                is DriveItem.Folder -> tx("Folder", "Folder", "फ़ोल्डर")
                is DriveItem.File -> {
                    val ms = if (item.f.date < 100_000_000_000L) item.f.date * 1000 else item.f.date
                    formatBytes(item.f.size) + " · " + dateFmt.format(Date(ms))
                }
            }
            Text(meta, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1)
        }
        if (item.starred) Icon(Icons.Filled.Star, null, tint = cs.primary, modifier = Modifier.size(16.dp))
        IconButton(onClick = { onMore(item) }, modifier = Modifier.size(48.dp)) { Icon(Icons.Filled.MoreHoriz, tx("More", "Aur"), tint = cs.onSurfaceVariant) }
    }
}

@Composable
private fun PremiumEmpty(searching: Boolean, tab: Tab, theme: ThemeV3?, clock: State<Float>) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GhostBuddy(theme ?: DEFAULT_BUDDY_THEME, clock, Modifier.size(96.dp), look = if (searching) MascotLook.CLASSIC else (theme ?: DEFAULT_BUDDY_THEME).mascot.takeIf { it != MascotLook.NONE } ?: MascotLook.CLASSIC)
        Spacer(Modifier.height(12.dp))
        Text(
            when {
                searching -> tx("Nothing found", "Kuch nahi mila", "कुछ नहीं मिला")
                tab == Tab.STARRED -> tx("Star a file to keep it here", "File ko star karo, yahan dikhegi", "फ़ाइल को स्टार करें")
                else -> tx("Nothing here yet — tap + to add", "Abhi khali hai — + dabao", "अभी खाली है — + दबाएँ")
            },
            style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun PremiumOpening(name: String, done: Long, total: Long, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp).clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerHigh).padding(24.dp)) {
            Text(tx("Opening", "Khul raha hai", "खुल रहा है"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            if (total > 0) LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
            else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text(tx("Cancel", "Ruko", "रद्द करें")) }
            }
        }
    }
}

@Composable
private fun PremiumItemSheet(
    item: DriveItem, onDismiss: () -> Unit, onOpen: () -> Unit, onStar: () -> Unit, onRename: () -> Unit,
    onDownload: () -> Unit, onShare: (() -> Unit)?, onDelete: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            SheetRow(Icons.Filled.ChevronRight, tx("Open", "Kholo", "खोलें"), onOpen)
            SheetRow(if (item.starred) Icons.Filled.StarBorder else Icons.Filled.Star, if (item.starred) tx("Remove star", "Star hatao", "स्टार हटाएँ") else tx("Add star", "Star karo", "स्टार करें"), onStar)
            SheetRow(Icons.Filled.DriveFileRenameOutline, tx("Rename", "Naam badlo", "नाम बदलें"), onRename)
            SheetRow(Icons.Filled.Download, tx("Save offline", "Offline save karo", "ऑफ़लाइन सेव करें"), onDownload)
            if (onShare != null) SheetRow(Icons.Filled.Share, tx("Share", "Share", "शेयर"), onShare)
            SheetRow(Icons.Filled.Delete, tx("Move to bin", "Bin mein daalo", "बिन में डालें"), onDelete, danger = true)
        }
    }
}

@Composable
private fun SheetRow(icon: ImageVector, label: String, onClick: () -> Unit, danger: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) cs.error else cs.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = if (danger) cs.error else cs.onSurface)
    }
}

@Composable
private fun PremiumNameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(120) }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onDone(name.trim()) }, enabled = name.isNotBlank()) { Text(tx("Done", "Ho gaya", "हो गया")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tx("Cancel", "Ruko", "रद्द करें")) } },
    )
}

// ═════════════════════════════════════════════════════════════════ Premium player chrome

/**
 * Minimal player controls for Premium UI: back + one-line title on top, three big centre buttons,
 * a slim seek bar with times. Everything else (speed, subtitles, Smart Adjust…) lives behind ⋯.
 */
@Composable
fun PremiumPlayerChrome(
    title: String, playing: Boolean, positionMs: Long, durationMs: Long,
    onBack: () -> Unit, onPlayPause: () -> Unit, onSeekTo: (Long) -> Unit, onRewind: () -> Unit, onForward: () -> Unit, onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    val frac = scrub ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Box(modifier.fillMaxSize().testTag("premium_player_chrome")) {
        Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
        Box(Modifier.fillMaxWidth().height(170.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))))
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tx("Back", "Wapas"), tint = Color.White) }
            Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = onMore, modifier = Modifier.size(52.dp)) { Icon(Icons.Filled.MoreHoriz, tx("More", "Aur"), tint = Color.White) }
        }
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            RoundBtn(Icons.Filled.Replay10, tx("Back 10 s", "10 s peeche"), 56.dp, onRewind)
            val big by animateDpAsState(if (playing) 76.dp else 84.dp, label = "playSize")
            Box(Modifier.size(big).clip(CircleShape).background(Color.White).clickable(onClick = onPlayPause), contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) tx("Pause", "Roko") else tx("Play", "Chalao"), tint = Color.Black, modifier = Modifier.size(40.dp))
            }
            RoundBtn(Icons.Filled.Forward10, tx("Forward 10 s", "10 s aage"), 56.dp, onForward)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Slider(
                value = frac, onValueChange = { scrub = it },
                onValueChangeFinished = { scrub?.let { onSeekTo((it * durationMs).toLong()) }; scrub = null },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth().height(36.dp),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(fmtTime((frac * durationMs).toLong()), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(fmtTime(durationMs), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun RoundBtn(icon: ImageVector, cd: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, cd, tint = Color.White, modifier = Modifier.size(28.dp))
    }
}

internal fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

// ═════════════════════════════════════════════════════════════════ Premium settings

/**
 * Premium settings: only what people change often (look, motion, buddy), big rows, then "All settings"
 * which opens the full classic list. Themes open the live picker.
 */
@Composable
fun PremiumSettingsScreen(vm: DriveViewModel, onBack: () -> Unit) {
    val pageStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var page by rememberSaveable { mutableStateOf("") }
    AnimatedContent(targetState = page, transitionSpec = { com.ghostsensei.drive.ui.Motion.fadeThrough() }, label = "premiumSettings") { p ->
        com.ghostsensei.drive.ui.RememberRoute(pageStates, p.ifBlank { "home" }) {
        when (p) {
            "themes" -> Box(Modifier.fillMaxSize().background(solidBackground())) { ThemePickerV3Screen(onBack = { page = "" }) }
            "all" -> com.ghostsensei.drive.ui.SettingsScreen(vm) { page = "" }
            else -> PremiumSettingsHome(onBack = onBack, onThemes = { page = "themes" }, onAll = { page = "all" })
        }
        }
    }
}

@Composable
fun PremiumSettingsHome(onBack: () -> Unit, onThemes: () -> Unit, onAll: () -> Unit) {
    val ctx = LocalContext.current
    remember(ctx) { ThemeV3Prefs.load(ctx.applicationContext ?: ctx); 0 }
    val cs = MaterialTheme.colorScheme
    val themeId by ThemeV3Prefs.themeId.collectAsState()
    val motion by ThemeV3Prefs.motion.collectAsState()
    val buddy by ThemeV3Prefs.buddy.collectAsState()
    val clock = LocalThemeClock.current
    BackHandler { onBack() }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides cs.onBackground) {
    LazyColumn(
        Modifier.fillMaxSize().testTag("premium_settings"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.statusBarsPadding().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tx("Back", "Wapas"), tint = cs.onBackground) }
                Text(tx("Settings", "Settings", "सेटिंग्स"), style = MaterialTheme.typography.headlineMedium, color = cs.onBackground)
            }
        }
        item {
            val t = ThemeCatalogV3.get(themeId)
            PremiumCard {
                Row(Modifier.fillMaxWidth().heightIn(min = 88.dp).clickable(onClick = onThemes).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp, 72.dp).clip(RoundedCornerShape(14.dp))) {
                        if (t != null) MiniThemeScene(t, clock, Modifier.fillMaxSize())
                        else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF15131F), Color(0xFF0B0B10)))))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tx("Theme", "Theme", "थीम"), style = MaterialTheme.typography.titleMedium)
                        Text(t?.name ?: tx("Original Ghost", "Original Ghost"), style = MaterialTheme.typography.bodyMedium, color = cs.primary)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = cs.onSurfaceVariant)
                }
            }
        }
        item {
            PremiumCard {
                Column(Modifier.padding(16.dp)) {
                    Text(tx("Motion", "Animation", "एनिमेशन"), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MotionV3.entries.forEach { m ->
                            FilterChip(selected = motion == m, onClick = { ThemeV3Prefs.setMotion(ctx, m) }, modifier = Modifier.heightIn(min = 44.dp),
                                label = { Text(when (m) { MotionV3.FULL -> tx("Full", "Full"); MotionV3.CALM -> tx("Calm", "Halka"); MotionV3.OFF -> tx("Still", "Band") }) })
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).clickable { ThemeV3Prefs.setBuddy(ctx, !buddy) }, verticalAlignment = Alignment.CenterVertically) {
                        Text(tx("Ghost buddy", "Ghost buddy"), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(checked = buddy, onCheckedChange = { ThemeV3Prefs.setBuddy(ctx, it) })
                    }
                }
            }
        }
        item {
            PremiumCard {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onAll).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("All settings", "Saari settings", "सभी सेटिंग्स"), style = MaterialTheme.typography.titleMedium)
                        Text(tx("Player, privacy, storage, AI, account…", "Player, privacy, storage, AI, account…"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = cs.onSurfaceVariant)
                }
            }
        }
    }
    }
}

@Composable
private fun PremiumCard(content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraLarge
    Box(Modifier.fillMaxWidth().themeCard(LocalThemeV3.current, shape, cs.surfaceContainerLow).clip(shape)) { content() }
}
