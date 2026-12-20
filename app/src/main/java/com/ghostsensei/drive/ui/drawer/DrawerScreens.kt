package com.ghostsensei.drive.ui.drawer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.jobs.OfflineProgress
import com.ghostsensei.drive.jobs.WorkSnap
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.EmptyState
import com.ghostsensei.drive.ui.ItemRow
import com.ghostsensei.drive.ui.ItemThumb
import com.ghostsensei.drive.ui.rememberRestorableLazyListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** v2.7: the page for a drawer item. Back (button or gesture) returns to the Drive tabs. */
@Composable
fun DrawerPageHost(
    page: DrawerPage,
    vm: DriveViewModel,
    onBack: () -> Unit,
    onMore: (DriveItem) -> Unit,
) {
    BackHandler(onBack = onBack)
    when (page) {
        DrawerPage.ADDITIONAL -> com.ghostsensei.drive.additional.AdditionalScreen(onBack)
        DrawerPage.ABOUT -> com.ghostsensei.drive.ui.AboutScreen(onBack)
        DrawerPage.RECENT -> RecentPage(vm, onBack, onMore)
        DrawerPage.OFFLINE -> OfflinePage(vm, onBack, onMore)
        DrawerPage.BIN -> BinPage(vm, onBack)
        DrawerPage.STORAGE -> StoragePage(vm, onBack)
        DrawerPage.HELP -> HelpPage(onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageScaffold(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Back", "वापस")) } },
                title = { Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad -> content(pad) }
}

private fun bucketTitle(b: Int): String = when (b) {
    0 -> tr("Today", "Aaj", "आज")
    1 -> tr("This week", "Is hafte", "इस हफ़्ते")
    else -> tr("Earlier", "Pehle", "पहले")
}

@Composable
private fun RecentPage(vm: DriveViewModel, onBack: () -> Unit, onMore: (DriveItem) -> Unit) {
    val items by vm.recentAll.collectAsState()
    val now = remember { System.currentTimeMillis() }
    val listState = rememberRestorableLazyListState("drawer:recent")
    PageScaffold(tr("Recent", "Recent", "हाल की"), onBack) { pad ->
        if (items.isEmpty()) {
            EmptyState(tr("Nothing recent", "Abhi kuch recent nahi", "अभी कुछ हाल का नहीं"), tr("Files you open or add show up here.", "Jo files khologe ya daaloge, yahan dikhengi.", "जो फ़ाइलें खोलोगे या डालोगे, यहाँ दिखेंगी।"), Modifier.padding(pad))
            return@PageScaffold
        }
        val grouped = items.groupBy { RecentMath.bucket(RecentMath.touchedAt(it.lastOpenedAt, it.date), now) }.toSortedMap()
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState) {
            grouped.forEach { (b, list) ->
                item(key = "h$b") { SectionTitle(bucketTitle(b)) }
                items(list, key = { "r" + it.messageId }) { f -> FileRow(vm, f, onMore) }
            }
        }
    }
}

@Composable
private fun OfflinePage(vm: DriveViewModel, onBack: () -> Unit, onMore: (DriveItem) -> Unit) {
    val items by vm.offline.collectAsState()
    val snaps by OfflineProgress.snaps.collectAsState()
    val completedIds = remember(items) { items.map { it.messageId }.toSet() }
    // Active / pending offline downloads that are not yet 100% completed
    val activeDownloads = remember(snaps, completedIds) {
        snaps.filter { it.state == "RUNNING" && OfflineProgress.messageIdOf(it.id) !in completedIds }
    }
    val pendingItems by produceState<Map<Long, ItemEntity>>(emptyMap(), activeDownloads) {
        val ids = activeDownloads.mapNotNull { OfflineProgress.messageIdOf(it.id) }.distinct()
        value = if (ids.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
            ids.mapNotNull { id -> runCatching { Graph.repo.dao.item(id) }.getOrNull() }.associateBy { it.messageId }
        }
    }
    val listState = rememberRestorableLazyListState("drawer:offline")
    PageScaffold(tr("Offline", "Offline", "ऑफ़लाइन"), onBack) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState) {
            if (items.isNotEmpty()) item(key = "_summary") {
                val total = items.sumOf { if (it.size > 0) it.size else 0L }
                Text(
                    tr("${items.size} files · ${formatBytes(total)} on this phone", "${items.size} files · ${formatBytes(total)} is phone par", "${items.size} फ़ाइलें · ${formatBytes(total)} फ़ोन पर"),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            item(key = "_hint") {
                Text(
                    tr("Only files you downloaded yourself (⋮ › Save offline). Playing, viewing or sharing never adds a file here. ⋮ › Remove from offline frees the phone copy; the file stays in your Drive and Telegram.",
                        "Sirf wo files jo tumne khud download ki (⋮ › Offline save karo). Play, dekhna ya share karne se file yahan nahi aati. ⋮ › Offline se hatao se phone ki copy hategi; file Drive aur Telegram me rahegi.",
                        "सिर्फ़ वो फ़ाइलें जो तुमने ख़ुद डाउनलोड कीं (⋮ › ऑफ़लाइन सेव करें)। चलाने, देखने या शेयर करने से फ़ाइल यहाँ नहीं आती। ⋮ › ऑफ़लाइन से हटाएँ से फ़ोन की कॉपी हटेगी; फ़ाइल Drive और Telegram में रहेगी।"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (activeDownloads.isNotEmpty()) {
                item(key = "_dl_head") {
                    SectionTitle(tr("Downloading", "Download ho raha hai", "डाउनलोड हो रहा है"))
                }
                items(activeDownloads, key = { "dl_" + it.id }) { snap ->
                    val msgId = OfflineProgress.messageIdOf(snap.id)
                    val entity = msgId?.let { pendingItems[it] }
                    PendingOfflineRow(
                        snap = snap,
                        item = entity,
                        onCancel = {
                            if (entity != null) vm.cancelDownload(DriveItem.File(entity))
                            else OfflineProgress.cancel(snap.id)
                        },
                        onMore = entity?.let { e -> { onMore(DriveItem.File(e)) } },
                    )
                }
            }
            if (items.isEmpty() && activeDownloads.isEmpty()) item(key = "_empty") {
                EmptyState(tr("No offline files", "Koi offline file nahi", "कोई ऑफ़लाइन फ़ाइल नहीं"), tr("Use ⋮ › Save offline on any file.", "Kisi bhi file pe ⋮ › Offline save karo dabao.", "किसी भी फ़ाइल पर ⋮ › ऑफ़लाइन सेव करें दबाओ।"))
            }
            if (items.isNotEmpty() && activeDownloads.isNotEmpty()) {
                item(key = "_ready_head") {
                    SectionTitle(tr("Ready offline", "Offline tayyar", "ऑफ़लाइन तैयार"))
                }
            }
            items(items, key = { "o" + it.messageId }) { f -> FileRow(vm, f, onMore) }
        }
    }
}

@Composable
private fun PendingOfflineRow(
    snap: WorkSnap,
    item: ItemEntity?,
    onCancel: () -> Unit,
    onMore: (() -> Unit)?,
) {
    val totalBytes = if (snap.total > 0) snap.total else item?.size ?: 0L
    val frac = if (totalBytes > 0) (snap.done.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    val statusLine = if (snap.phase == "Verifying offline copy") {
        tr("Verifying offline copy…", "Offline copy check ho rahi hai…", "ऑफ़लाइन कॉपी जाँची जा रही है…")
    } else {
        OfflineProgress.formatDownloadingLine(snap.done, totalBytes)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (item != null) ItemThumb(item, Modifier.fillMaxSize(), 26.dp)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                if (frac != null) CircularProgressIndicator(progress = { frac }, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = Color.White)
                else CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = Color.White)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(snap.name ?: item?.name ?: "file", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(statusLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            if (frac != null) LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onCancel) {
            Text(tr("Cancel", "Roko", "रोकें"), color = MaterialTheme.colorScheme.error)
        }
        if (onMore != null) {
            IconButton(onClick = onMore) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
        }
    }
}

@Composable
private fun FileRow(vm: DriveViewModel, f: ItemEntity, onMore: (DriveItem) -> Unit) {
    val item = DriveItem.File(f)
    ItemRow(
        item = item,
        selected = false,
        selecting = false,
        onClick = { vm.open(f) },
        onLongClick = { onMore(item) },
        onMore = { onMore(item) },
        onCancelDownload = { vm.cancelDownload(item) },
    )
}

@Composable
private fun SectionTitle(t: String) {
    Text(t, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp))
}

// ---------------------------------------------------------------- Bin

@Composable
private fun BinPage(vm: DriveViewModel, onBack: () -> Unit) {
    val entries by vm.binItems.collectAsState()
    val auto by vm.binAutoEmpty.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmForever by remember { mutableStateOf<DriveItem?>(null) }
    var previewImage by remember { mutableStateOf<DriveItem.File?>(null) }
    var sel by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(entries) { val keys = entries.map { it.first.key }.toSet(); if (sel.any { it !in keys }) sel = sel.filter { it in keys }.toSet() }
    val now = remember(entries) { System.currentTimeMillis() }
    if (sel.isNotEmpty()) BackHandler { sel = emptySet() }
    val listState = rememberRestorableLazyListState("drawer:bin")
    PageScaffold(if (sel.isEmpty()) tr("Bin", "Bin", "बिन") else tr("${sel.size} selected", "${sel.size} selected", "${sel.size} चुनी गईं"), onBack, actions = {
        if (sel.isNotEmpty()) {
            TextButton(onClick = { sel = if (sel.size == entries.size) emptySet() else entries.map { it.first.key }.toSet() }) {
                Text(if (sel.size == entries.size) tr("Clear", "Hatao", "हटाओ") else tr("Select all", "Sab chuno", "सब चुनो"))
            }
            TextButton(onClick = { val pick = entries.map { it.first }.filter { it.key in sel }; sel = emptySet(); vm.restoreFromBin(pick) }) {
                Text(tr("Restore", "Wapas lao", "वापस लाओ"), fontWeight = FontWeight.SemiBold)
            }
        } else if (entries.isNotEmpty()) {
            if (entries.size > 1) TextButton(onClick = { vm.restoreAllFromBin() }) { Text(tr("Restore all", "Sab wapas lao", "सब वापस लाओ")) }
            TextButton(onClick = { confirmEmpty = true }) { Text(tr("Empty Bin", "Bin khali karo", "बिन खाली करो"), color = MaterialTheme.colorScheme.error) }
        }
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState) {
            item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()) {
                    Row(Modifier.toggleable(value = auto, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { vm.setBinAutoEmpty(it) }).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Auto-delete after 30 days", "30 din baad apne aap delete", "30 दिन बाद अपने आप डिलीट"), fontWeight = FontWeight.SemiBold)
                            Text(
                                tr("After 30 days Bin items leave Ghost Drive but stay in your Telegram. Only \"Delete permanently\" or \"Empty Bin\" remove them from Telegram for good.", "30 din baad Bin ki files Ghost Drive se hat jayengi par Telegram me rahengi. Sirf \"Delete permanently\" ya \"Empty Bin\" unhe Telegram se hamesha ke liye hatate hain.", "30 दिन बाद बिन की फ़ाइलें Ghost Drive से हटेंगी पर Telegram में रहेंगी। सिर्फ़ \"Delete permanently\" या \"Empty Bin\" उन्हें Telegram से हमेशा के लिए हटाते हैं।"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = auto, onCheckedChange = null)
                    }
                }
            }
            if (entries.isEmpty()) item {
                EmptyState(tr("Bin is empty", "Bin khali hai", "बिन खाली है"), tr("Deleted files wait here so you can restore them.", "Delete ki hui files yahan rehti hain, wapas la sakte ho.", "डिलीट की हुई फ़ाइलें यहाँ रहती हैं, वापस ला सकते हो।"))
            }
            items(entries, key = { "b" + it.first.key }) { (item, at) ->
                BinRow(item, if (auto) BinMath.daysLeft(at, now) else -1, onRestore = { vm.restoreFromBin(listOf(item)) }, onForever = { confirmForever = item },
                    selecting = sel.isNotEmpty(), selected = item.key in sel, onSelect = { sel = BinBatch.toggle(sel, item.key) }, onPreview = { previewImage = item as? DriveItem.File })
            }
        }
    }
    previewImage?.let { entry ->
        BinImagePreview(entry.f, onClose={previewImage=null},
            onRestore={ previewImage=null; vm.restoreFromBin(listOf(entry)) },
            onDelete={ previewImage=null; confirmForever=entry })
    }
    if (confirmEmpty) com.ghostsensei.drive.ui.PermanentDeleteConfirm(
        tr("all ${entries.size} item(s)", "saari ${entries.size} file(s)", "सारी ${entries.size} फ़ाइलें"),
        onDismiss = { confirmEmpty = false },
        count = entries.size,
    ) { confirmEmpty = false; vm.emptyBin() }
    confirmForever?.let { it ->
        com.ghostsensei.drive.ui.PermanentDeleteConfirm("\"${it.name}\"", onDismiss = { confirmForever = null }, count = 1) { confirmForever = null; vm.deletePermanently(listOf(it)) }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun BinRow(item: DriveItem, daysLeft: Int, onRestore: () -> Unit, onForever: () -> Unit, selecting: Boolean = false, selected: Boolean = false, onSelect: () -> Unit = {}, onPreview: () -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth()
        .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
        .combinedClickable(onClick = { if (selecting) onSelect() else if(item is DriveItem.File && item.f.kind == com.ghostsensei.drive.core.FileKind.IMAGE.name) onPreview() else menu = true }, onLongClick = onSelect)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selecting) { Checkbox(checked = selected, onCheckedChange = { onSelect() }); Spacer(Modifier.width(4.dp)) }
        when (item) {
            is DriveItem.File -> ItemThumb(item.f, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
            is DriveItem.Folder -> Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val size = (item as? DriveItem.File)?.f?.size?.let { formatBytes(it) + " · " } ?: ""
            val left = when {
                daysLeft < 0 -> tr("Kept until you delete it", "Jab tak tum delete na karo", "जब तक तुम डिलीट न करो")
                daysLeft == 0 -> tr("Leaves Ghost Drive on next start", "Agli baar app kholne pe Ghost Drive se hategi", "अगली बार ऐप खोलने पर Ghost Drive से हटेगी")
                else -> tr("$daysLeft days left", "$daysLeft din baaki", "$daysLeft दिन बाकी")
            }
            Text(size + left, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!selecting) IconButton(onClick = onRestore) { Icon(Icons.Filled.RestoreFromTrash, tr("Restore", "Wapas lao", "वापस लाओ"), tint = MaterialTheme.colorScheme.primary) }
        if (!selecting) Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(tr("Restore", "Wapas lao", "वापस लाओ")) }, leadingIcon = { Icon(Icons.Filled.RestoreFromTrash, null) }, onClick = { menu = false; onRestore() })
                DropdownMenuItem(
                    text = { Text(tr("Delete permanently", "Hamesha ke liye delete", "हमेशा के लिए डिलीट"), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Filled.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onForever() },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Storage

@Composable
private fun StoragePage(vm: DriveViewModel, onBack: () -> Unit) {
    val b by vm.storage.collectAsState()
    val binEntries by vm.binItems.collectAsState()
    val binBytes = binEntries.sumOf { (it.first as? DriveItem.File)?.f?.size ?: 0L }
    val listState = rememberRestorableLazyListState("drawer:storage")
    PageScaffold(tr("Storage", "Storage", "स्टोरेज"), onBack) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(formatBytes(b.totalBytes), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        tr("used · Almost unlimited* · ${b.totalCount} files in Telegram", "use hua · Lagbhag unlimited* · ${b.totalCount} files Telegram mein", "इस्तेमाल · लगभग असीमित* · ${b.totalCount} फ़ाइलें Telegram में"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "* " + tr("Storage is on Telegram, which states no fixed limit; Telegram's rules apply. One file max 2 GB (Premium 4 GB).",
                            "Storage Telegram ka hai, koi fixed limit nahi batayi gayi; Telegram ke rules lagu. Ek file max 2 GB (Premium 4 GB).",
                            "स्टोरेज Telegram का है, कोई तय सीमा नहीं बताई गई; Telegram के नियम लागू। एक फ़ाइल अधिकतम 2 GB (Premium 4 GB)।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    StorageStackBar(b, height = 12)
                }
            }
            items(b.slices, key = { it.category.name }) { s ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(storageColor(s.category)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(storageLabel(s.category), fontWeight = FontWeight.Medium)
                        Text(if (s.count == 1) tr("1 file", "1 file", "1 फ़ाइल") else tr("${s.count} files", "${s.count} files", "${s.count} फ़ाइलें"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                            if (s.fraction > 0f) Box(Modifier.fillMaxWidth(s.fraction.coerceIn(0.01f, 1f)).height(4.dp).clip(RoundedCornerShape(50)).background(storageColor(s.category)))
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatBytes(s.bytes), fontWeight = FontWeight.SemiBold)
                        Text("${(s.fraction * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Text(
                    tr("Bin: ${formatBytes(binBytes)} (still in Telegram until emptied). Files live in your Telegram Saved Messages, so there is no storage limit.",
                        "Bin: ${formatBytes(binBytes)} (khali karne tak Telegram mein). Files tere Telegram Saved Messages mein hain, isliye koi limit nahi.",
                        "बिन: ${formatBytes(binBytes)} (खाली करने तक Telegram में)। फ़ाइलें Telegram Saved Messages में हैं, इसलिए कोई सीमा नहीं।"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Help & feedback

private data class Faq(val q: String, val a: String)

private fun faqs(): List<Faq> = listOf(
    Faq(tr("How do I upload files?", "File upload kaise karun?", "फ़ाइल अपलोड कैसे करूँ?"),
        tr("Tap + New › Upload or Photos & videos. Uploads keep going in the background; see them in the drawer › Uploads.",
            "+ New › Upload ya Photos & videos dabao. Upload background mein chalta rehta hai, drawer › Uploads mein dekho.",
            "+ New › Upload या Photos & videos दबाओ। अपलोड बैकग्राउंड में चलता है, ड्रॉअर › Uploads में देखो।")),
    Faq(tr("Where are my files stored?", "Meri files kahan save hoti hain?", "मेरी फ़ाइलें कहाँ सेव होती हैं?"),
        tr("In your own Telegram Saved Messages. Telegram states no fixed total limit, so it's almost unlimited — Telegram's rules apply, and one file can be up to 2 GB (4 GB with Premium).",
            "Tere apne Telegram Saved Messages mein. Telegram ne koi fixed total limit nahi batayi, isliye lagbhag unlimited — Telegram ke rules lagu, aur ek file max 2 GB (Premium pe 4 GB).",
            "तुम्हारे अपने Telegram Saved Messages में। Telegram ने कोई तय कुल सीमा नहीं बताई, इसलिए लगभग असीमित — Telegram के नियम लागू, और एक फ़ाइल अधिकतम 2 GB (Premium पर 4 GB)।")),
    Faq(tr("Can I watch a video without downloading it?", "Video bina download kiye dekh sakte hain?", "क्या वीडियो बिना डाउनलोड किए देख सकते हैं?"),
        tr("Yes. Tap it and Ghost Player streams it at once. Quality, speed, subtitles and bookmarks are in the player.",
            "Haan. Tap karo, Ghost Player turant stream karega. Quality, speed, subtitles, bookmarks player mein hain.",
            "हाँ। टैप करो, Ghost Player तुरंत स्ट्रीम करेगा। क्वालिटी, स्पीड, सबटाइटल प्लेयर में हैं।")),
    Faq(tr("What can Ghost AI do?", "Ghost AI kya kar sakta hai?", "Ghost AI क्या कर सकता है?"),
        tr("Find, sort and explain your files, answer in your language, and edit photos (\"blur this photo\"). If it can't do something it says so.",
            "Files dhoondhna, sort karna, batana, teri bhasha mein jawab, aur photo edit (\"isko blur karke do\"). Jo nahi kar sakta, seedha bolega.",
            "फ़ाइलें ढूँढना, सॉर्ट करना, तुम्हारी भाषा में जवाब, और फ़ोटो एडिट। जो नहीं कर सकता, सीधा बोलेगा।")),
    Faq(tr("Does Ghost AI send my files anywhere?", "Ghost AI meri files kahin bhejta hai?", "क्या Ghost AI मेरी फ़ाइलें कहीं भेजता है?"),
        tr("The Light and Smart models run on your phone. Only Online mode (your own Ghost AI key) sends your message to an online AI service.",
            "Light aur Smart model phone pe hi chalte hain. Sirf Online mode (teri Ghost AI key) message online AI service ko bhejta hai.",
            "Light और Smart मॉडल फ़ोन पर ही चलते हैं। सिर्फ़ Online मोड (तुम्हारी Ghost AI key) मैसेज ऑनलाइन AI सर्विस को भेजता है।")),
    Faq(tr("How do the AI photo tools work?", "AI photo tools kaise chalte hain?", "AI फ़ोटो टूल कैसे चलते हैं?"),
        tr("Open a photo › Edit › AI: Erase, Ultra HD, Cutout, Bokeh, Sky, Expand, face blur. The model downloads once, then works offline. The result is saved as a new (AI) copy.",
            "Photo kholo › Edit › AI: Erase, Ultra HD, Cutout, Bokeh, Sky, Expand, face blur. Model ek baar download hota hai, phir offline chalta hai. Result nayi (AI) copy mein save hota hai.",
            "फ़ोटो खोलो › Edit › AI। मॉडल एक बार डाउनलोड होता है, फिर ऑफ़लाइन चलता है। नतीजा नई (AI) कॉपी में सेव होता है।")),
    Faq(tr("I deleted a file by mistake", "Galti se file delete ho gayi", "गलती से फ़ाइल डिलीट हो गई"),
        tr("If you chose \"Move to Bin\": drawer › Bin › Restore. After 30 days Bin items leave Ghost Drive (you can turn that off) but stay in your Telegram Saved Messages. \"Delete permanently\" and \"Empty Bin\" delete from Telegram too and can't be undone.",
            "Agar \"Move to Bin\" kiya tha: Drawer › Bin › Wapas lao. 30 din baad Bin ki files Ghost Drive se hat jaati hain (band bhi kar sakte ho) par Telegram Saved Messages me rehti hain. \"Delete permanently\" aur \"Empty Bin\" Telegram se bhi delete karte hain, wapas nahi aati.",
            "अगर \"Move to Bin\" किया था: ड्रॉअर › बिन › वापस लाओ। 30 दिन बाद बिन की फ़ाइलें Ghost Drive से हटती हैं पर Telegram Saved Messages में रहती हैं। \"Delete permanently\" और \"Empty Bin\" Telegram से भी हटाते हैं, वापस नहीं आतीं।")),
    Faq(tr("Does Ghost Drive keep files on my phone?", "Kya Ghost Drive phone pe files rakhta hai?", "क्या Ghost Drive फ़ोन पर फ़ाइलें रखता है?"),
        tr("No. Your files live in your Telegram. ⋮ › Save offline keeps a copy inside Ghost Drive, and ⋮ › Save to Gallery saves to your phone Gallery / Downloads. Playing and viewing use a small temporary cache that clears itself (Settings › Storage › Clear cache).",
            "Nahi. Files tere Telegram me rehti hain. ⋮ › Offline save karo se copy Ghost Drive me rehti hai, aur ⋮ › Gallery mein save karo se phone me save hoti hai.",
            "नहीं। फ़ाइलें तुम्हारे Telegram में रहती हैं। ⋮ › ऑफ़लाइन सेव करें से कॉपी Ghost Drive में रहती है, और ⋮ › गैलरी में सेव करें से फ़ोन में सेव होती है।")),
    Faq(tr("Is my data private?", "Mera data private hai?", "क्या मेरा डेटा प्राइवेट है?"),
        tr("Yes. Everything stays between your phone and your Telegram account. Details: drawer › About › Privacy.",
            "Haan. Sab kuch tere phone aur tere Telegram account ke beech rehta hai. Details: drawer › About › Privacy.",
            "हाँ। सब कुछ तुम्हारे फ़ोन और Telegram अकाउंट के बीच रहता है। विवरण: ड्रॉअर › About › Privacy।")),
)

@Composable
private fun HelpPage(onBack: () -> Unit) {
    val list = remember { faqs() }
    var open by remember { mutableStateOf(-1) }
    val listState = rememberRestorableLazyListState("drawer:help")
    PageScaffold(tr("Help & feedback", "Help & feedback", "मदद और सुझाव"), onBack) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(list.size) { i ->
                val f = list[i]
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { open = if (open == i) -1 else i }.animateContentSize(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.q, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Icon(if (open == i) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                        }
                        if (open == i) {
                            Spacer(Modifier.height(8.dp))
                            Text(f.a, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                Surface(color = Color.Transparent, modifier = Modifier.padding(16.dp).fillMaxWidth()) {
                    Column {
                        Text(tr("Feedback", "Feedback", "सुझाव"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            tr("Found a bug or have an idea? Message Cloud Ghost on Instagram: @offical_ghost_drive.",
                                "Koi bug mila ya idea hai? Cloud Ghost ko Instagram pe message karo: @offical_ghost_drive.",
                                "कोई बग मिला या आइडिया है? Cloud Ghost को Instagram पर मैसेज करो: @offical_ghost_drive।"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        com.ghostsensei.drive.ui.CreditFooter()
                    }
                }
            }
        }
    }
}
