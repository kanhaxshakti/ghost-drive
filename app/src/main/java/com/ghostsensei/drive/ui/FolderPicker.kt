package com.ghostsensei.drive.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** v2.9.4: pure rules of the folder picker (Move to / Where to save?), unit-tested. */
object FolderPickerLogic {
    const val DEFAULT_NEW_FOLDER = "New folder"
    const val OLD_DEFAULT = "Untitled folder"
    private val placeholder = Regex("""^(Untitled folder|New folder)( \(\d+\))?$""")

    /** A folder still carrying a default name ("Untitled folder", "New folder (2)") — worth a rename hint. */
    fun isPlaceholderName(name: String): Boolean = placeholder.matches(name.trim())

    /** Folders shown inside [at] (null = My Drive): not the ones being moved, not binned, sorted by name. */
    fun children(all: List<FolderEntity>, at: String?, exclude: Set<String>, hidden: Set<String>): List<FolderEntity> =
        all.filter { it.parentId == at && it.id !in exclude && it.id !in hidden }
            .sortedWith(compareBy<FolderEntity> { it.name.lowercase() }.thenBy { it.id })

    /** Where the picker may stand: an unknown, binned or excluded folder falls back to the nearest valid parent, then My Drive. */
    fun resolveAt(at: String?, all: List<FolderEntity>, exclude: Set<String>, hidden: Set<String>): String? {
        if (at == null) return null
        val byId = all.associateBy { it.id }
        val chain = ArrayList<String>()
        val seen = HashSet<String>()
        var cur: String? = at
        while (cur != null && seen.add(cur)) {
            val f = byId[cur] ?: break
            chain += f.id
            cur = f.parentId
        }
        if (chain.isEmpty()) return null
        var ok: String? = null
        for (id in chain.asReversed()) {
            if (id in exclude || id in hidden) break
            ok = id
        }
        return ok
    }

    /** "My Drive › Photos › 2026" as (folder id or null, label) pairs, root first; cycle-safe. */
    fun breadcrumbs(at: String?, all: List<FolderEntity>, root: String = "My Drive"): List<Pair<String?, String>> {
        val byId = all.associateBy { it.id }
        val parts = ArrayList<Pair<String?, String>>()
        val seen = HashSet<String>()
        var cur = at?.let { byId[it] }
        while (cur != null && seen.add(cur.id)) { parts += cur.id to cur.name; cur = cur.parentId?.let { byId[it] } }
        return listOf<Pair<String?, String>>(null to root) + parts.asReversed()
    }

    /** One level up from [at] (null stays at My Drive). */
    fun parentOf(at: String?, all: List<FolderEntity>): String? = at?.let { id -> all.firstOrNull { it.id == id }?.parentId }

    /** The confirm button: off only where the items already are (Move); Upload/Save can pick anywhere. */
    fun canConfirm(at: String?, alreadyIn: String?, hasAlreadyIn: Boolean): Boolean = !(hasAlreadyIn && at == alreadyIn)

    /** For Move: the folder every selected item is in, if they all share one. */
    fun commonParent(items: List<DriveItem>): Pair<Boolean, String?> {
        if (items.isEmpty()) return false to null
        val parents = items.map { when (it) { is DriveItem.Folder -> it.f.parentId; is DriveItem.File -> it.f.folderId } }.toSet()
        return if (parents.size == 1) true to parents.first() else false to null
    }

    /** Folder ids being moved (they and everything under them can't be a target). */
    fun movingFolderIds(items: List<DriveItem>): Set<String> = items.filterIsInstance<DriveItem.Folder>().map { it.f.id }.toSet()
}

/**
 * Folder picker for Move, Upload, and "Save to Ghost Drive".
 * When creating a new folder (`+ New folder`), updates the folder list smoothly without hard-refreshing or closing
 * the screen, and automatically navigates inside the newly created folder (`rawAt = created.id`) so the user can
 * upload into it immediately.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderPickerDialog(
    title: String,
    confirmLabel: String,
    startAt: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
    exclude: Set<String> = emptySet(),
    alreadyIn: String? = null,
    hasAlreadyIn: Boolean = false,
    subtitle: String? = null,
    onCreated: ((String) -> Unit)? = null,
    destinationRepository: com.ghostsensei.drive.data.DriveRepository? = null,
    destinationValid: () -> Boolean = { true },
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded by remember {
        runCatching { (destinationRepository ?: Graph.repo).dao.allFoldersFlow().map<List<FolderEntity>, List<FolderEntity>?> { it } }.getOrElse { flowOf(emptyList()) }
    }.collectAsState(initial = null)
    // Optimistically merged newly-created folders so there is zero frame gap or screen reset before Room emits
    var optimisticCreated by remember { mutableStateOf<List<FolderEntity>>(emptyList()) }
    val all = remember(loaded, optimisticCreated) {
        ((loaded ?: emptyList()) + optimisticCreated).distinctBy { it.id }
    }
    val binKeys by remember { runCatching { com.ghostsensei.drive.ui.drawer.BinStore.get(ctx).entries }.getOrNull() ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap()) }.collectAsState()
    val removedKeys by remember { runCatching { com.ghostsensei.drive.ui.drawer.BinStore.get(ctx).removed }.getOrNull() ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap()) }.collectAsState()
    val hidden = remember(binKeys, removedKeys, all) {
        com.ghostsensei.drive.ui.drawer.BinMath.hiddenFolders(binKeys.keys + removedKeys.keys, all.associate { it.id to it.parentId })
    }
    var busyFlag by remember { mutableStateOf(false) }
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = busyFlag
    val folderStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var rawAt by rememberSaveable { mutableStateOf(startAt) }
    val at = if (loaded == null && optimisticCreated.isEmpty()) rawAt
        else FolderPickerLogic.resolveAt(rawAt, all, exclude, hidden)
    val children = remember(all, at, exclude, hidden) { FolderPickerLogic.children(all, at, exclude, hidden) }
    val crumbs = remember(at, all) { FolderPickerLogic.breadcrumbs(at, all, tr("My Drive", "My Drive", "My Drive")) }
    var showNew by remember { mutableStateOf(false) }
    var renameFor by remember { mutableStateOf<FolderEntity?>(null) }
    fun toast(s: String) = runCatching { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show() }

    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(query, children, all, exclude, hidden) {
        if (query.isBlank()) children
        else all.filter { it.id !in exclude && it.id !in hidden && it.name.contains(query.trim(), ignoreCase = true) }.sortedBy { it.name.lowercase() }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (query.isNotBlank()) query = "" else if (at != null) rawAt = FolderPickerLogic.parentOf(at, all) },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true),
    ) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { onDismiss() }) {
            androidx.compose.material3.Surface(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f).align(Alignment.BottomCenter)
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {},
                shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp,
            ) {
                Column(Modifier.fillMaxSize().padding(bottom = rememberKeyboardSafeBottom())) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(width = 36.dp, height = 4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { if (at != null && query.isBlank()) rawAt = FolderPickerLogic.parentOf(at, all) else if (query.isNotBlank()) query = "" else onDismiss() }) {
                            Icon(if (at != null || query.isNotBlank()) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Close, tr("Back", "Peeche", "पीछे"))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    androidx.compose.material3.OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text(tr("Search folders", "Folder dhoondo", "फ़ोल्डर खोजें")) },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    if (query.isBlank()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        crumbs.forEachIndexed { i, (id, label) ->
                            if (i > 0) Icon(Icons.Filled.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            val last = i == crumbs.lastIndex
                            Text(
                                label, style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                                color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary, maxLines = 1,
                                modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).clickable(enabled = !last) { rawAt = id }.padding(horizontal = 6.dp, vertical = 8.dp),
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 4.dp))
                    val routeKey = if (query.isBlank()) "picker:folder:${at ?: "root"}" else "picker:search"
                    RememberRoute(folderStates, routeKey) {
                        val listState = rememberRestorableLazyListState(routeKey)
                        LazyColumn(Modifier.weight(1f), state = listState) {
                            if (query.isBlank()) item(key = "_new") {
                                Row(
                                    Modifier.fillMaxWidth().clickable(enabled = !busy) { showNew = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.CreateNewFolder, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Text(tr("New folder", "Naya folder", "नया फ़ोल्डर"), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                            if (shown.isEmpty()) item(key = "_empty") {
                                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Filled.Folder, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outlineVariant)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        if (query.isNotBlank()) tr("No folder matches", "Aisa koi folder nahi", "ऐसा कोई फ़ोल्डर नहीं")
                                        else tr("No folders inside. You can move here, or make a new one.", "Andar koi folder nahi. Yahin move karo ya naya banao.", "अंदर कोई फ़ोल्डर नहीं। यहीं मूव करें या नया बनाएँ।"),
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                }
                            }
                            items(shown, key = { it.id }) { f ->
                                var menu by remember { mutableStateOf(false) }
                                val here = hasAlreadyIn && f.id == alreadyIn
                                Row(
                                    Modifier.fillMaxWidth()
                                        .animateItem()
                                        .combinedClickable(onClick = { query = ""; rawAt = f.id }, onLongClick = { renameFor = f })
                                        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FolderBadge(f.id, 40.dp)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = if (here) FontWeight.Bold else FontWeight.Normal)
                                        Text(
                                            if (here) tr("Current folder", "Abhi yahin hain", "अभी यहीं हैं") else rememberFolderSummary(f),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                        )
                                    }
                                    Box {
                                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("More", "Aur", "और")) }
                                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            DropdownMenuItem(
                                                text = { Text(tr("Rename", "Naam badlo", "नाम बदलें")) },
                                                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                                                onClick = { menu = false; renameFor = f },
                                            )
                                        }
                                    }
                                    Icon(Icons.Filled.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    if (hasAlreadyIn && at == alreadyIn) Text(
                        tr("Already in this folder", "Pehle se isi folder mein", "पहले से इसी फ़ोल्डर में"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 8.dp),
                    )
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        androidx.compose.material3.OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text(tr("Cancel", "Cancel", "रद्द करें")) }
                        androidx.compose.material3.Button(
                            onClick = { if (destinationValid()) onPick(at) else onDismiss() }, modifier = Modifier.weight(1f),
                            enabled = !busy && (loaded != null || optimisticCreated.isNotEmpty()) && query.isBlank() && FolderPickerLogic.canConfirm(at, alreadyIn, hasAlreadyIn),
                        ) { Text(confirmLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }

    if (showNew) TextInputDialog(
        tr("New folder", "Naya folder", "नया फ़ोल्डर"), FolderPickerLogic.DEFAULT_NEW_FOLDER, tr("Create", "Banao", "बनाओ"),
        onDismiss = { showNew = false },
    ) { name ->
        showNew = false
        val parent = at
        busyFlag = true
        scope.launch {
            val operationRepository = destinationRepository ?: Graph.repo
            val r = withContext(Dispatchers.IO) { runCatching {
                com.ghostsensei.drive.player.external.ExternalSavePolicy.requireDestination(destinationValid)
                operationRepository.createFolder(name, parent)
            } }
            busyFlag = false
            r.onSuccess { created ->
                // Update list smoothly without screen reset and auto-navigate inside the newly created folder
                optimisticCreated = (optimisticCreated + created).distinctBy { it.id }
                pendingId = created.id
                query = ""
                rawAt = created.id
                toast(tr("Folder created: ${created.name}", "Folder ban gaya: ${created.name}", "फ़ोल्डर बन गया: ${created.name}"))
                onCreated?.invoke(created.id)
            }.onFailure {
                toast(tr("Couldn't create the folder: ${it.message}", "Folder nahi bana: ${it.message}", "फ़ोल्डर नहीं बना: ${it.message}"))
            }
        }
    }
    renameFor?.let { f ->
        TextInputDialog(tr("Rename folder", "Folder ka naam badlo", "फ़ोल्डर का नाम बदलें"), f.name, "OK", onDismiss = { renameFor = null }) { name ->
            renameFor = null
            scope.launch {
                val operationRepository = destinationRepository ?: Graph.repo
                val r = withContext(Dispatchers.IO) { runCatching {
                    com.ghostsensei.drive.player.external.ExternalSavePolicy.requireDestination(destinationValid)
                    operationRepository.rename(DriveItem.Folder(f), name)
                } }
                r.onFailure { toast(tr("Couldn't rename: ${it.message}", "Naam nahi badla: ${it.message}", "नाम नहीं बदला: ${it.message}")) }
            }
        }
    }
}
