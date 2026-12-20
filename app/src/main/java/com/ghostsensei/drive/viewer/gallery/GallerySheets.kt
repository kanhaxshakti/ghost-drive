package com.ghostsensei.drive.viewer.gallery

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

/** Repository-facing helpers of the viewer. */
object GalleryActions {
    /** Same folder Ghost AI's "delete" uses (repo.ensureFolder("Trash") at the root). */
    const val TRASH = "Trash"

    /** True when the photo already sits in the root Trash folder (then Delete is permanent). */
    suspend fun isInTrash(item: ItemEntity): Boolean {
        val fid = item.folderId ?: return false
        return runCatching { Graph.repo.dao.allFolders().any { it.id == fid && it.parentId == null && it.name == TRASH } }.getOrDefault(false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GalleryMoreSheet(
    item: ItemEntity,
    onDismiss: () -> Unit,
    onDetails: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onStar: () -> Unit,
    onWallpaper: () -> Unit,
    onAskAi: () -> Unit,
    onSave: () -> Unit,
    onShowInTelegram: () -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            MoreRow(Icons.Filled.AutoAwesome, tr("Ask Ghost AI about this photo", "Ghost AI se poochho", "Ghost AI से पूछें"), onAskAi)
            MoreRow(Icons.Filled.Info, tr("Details", "Details", "जानकारी"), onDetails)
            MoreRow(Icons.Filled.DriveFileRenameOutline, tr("Rename", "Naam badlo", "नाम बदलें"), onRename)
            MoreRow(Icons.AutoMirrored.Filled.DriveFileMove, tr("Move to folder", "Folder mein bhejo", "फ़ोल्डर में भेजें"), onMove)
            MoreRow(
                if (item.starred) Icons.Filled.Star else Icons.Filled.StarBorder,
                if (item.starred) tr("Remove star", "Star hatao", "स्टार हटाएँ") else tr("Add star", "Star lagao", "स्टार लगाएँ"),
                onStar,
            )
            MoreRow(Icons.Filled.Wallpaper, tr("Set as wallpaper", "Wallpaper lagao", "वॉलपेपर लगाएँ"), onWallpaper)
            MoreRow(Icons.Filled.Download, tr("Save to phone", "Phone mein save karo", "फ़ोन में सेव करें"), onSave)
            MoreRow(Icons.AutoMirrored.Filled.Chat, androidx.compose.ui.res.stringResource(com.ghostsensei.drive.R.string.action_show_in_telegram), onShowInTelegram)
        }
    }
}

@Composable
private fun MoreRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(18.dp))
        Text(text)
    }
}

@Composable
internal fun GalleryDetailsDialog(item: ItemEntity, onDismiss: () -> Unit) {
    val folderPath by produceState(initialValue = "…", item.folderId) {
        value = withContext(Dispatchers.IO) {
            runCatching { GalleryImages.folderPath(item.folderId, Graph.repo.dao.allFolders()) }.getOrDefault("—")
        }
    }
    val res by produceState(initialValue = if (item.width > 0 && item.height > 0) item.width to item.height else GalleryImages.originalSize[item.messageId], item.messageId) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching { Graph.repo.dao.allMediaInfo().firstOrNull { it.messageId == item.messageId && it.ok && it.width > 0 }?.let { it.width to it.height } }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Details", "Details", "जानकारी")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailLine(tr("Name", "Naam", "नाम"), item.name)
                if (item.customName != null) DetailLine(tr("Telegram name", "Telegram naam", "Telegram नाम"), item.tgName)
                DetailLine(tr("Size", "Size", "साइज़"), formatBytes(item.size))
                DetailLine(tr("Type", "Type", "प्रकार"), item.mime.ifBlank { "image" })
                DetailLine(tr("Resolution", "Resolution", "रेज़ोल्यूशन"), res?.let { (w, h) -> "$w × $h (${"%.1f".format(w * h / 1_000_000f)} MP)" } ?: "—")
                DetailLine(tr("Date", "Date", "तारीख"), dateTimeText(item.date).ifBlank { "—" })
                DetailLine(tr("Folder", "Folder", "फ़ोल्डर"), folderPath)
                if (item.starred) DetailLine(tr("Starred", "Star", "स्टार"), "⭐")
                if (item.caption.isNotBlank()) DetailLine(tr("Caption", "Caption", "कैप्शन"), item.caption)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
    }
}

/** Folder picker for Move — v2.9.4: the shared picker (+ New folder, Rename, breadcrumbs), starting where the photo is. */
@Composable
internal fun GalleryFolderPicker(currentFolderId: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    com.ghostsensei.drive.ui.FolderPickerDialog(
        title = tr("Move to", "Kahan move karein?", "कहाँ मूव करें?"),
        confirmLabel = tr("Move here", "Yahan move karo", "यहाँ मूव करो"),
        startAt = currentFolderId,
        onDismiss = onDismiss,
        onPick = onPick,
        alreadyIn = currentFolderId,
        hasAlreadyIn = true,
    )
}

@Composable
internal fun GalleryDeleteDialog(item: ItemEntity, permanent: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (permanent) tr("Delete forever?", "Hamesha ke liye delete?", "हमेशा के लिए डिलीट?") else tr("Delete 1 photo?", "1 photo delete karein?", "1 फ़ोटो डिलीट करें?")) },
        text = {
            Text(
                if (permanent) tr(
                    "\"${item.name}\" is already in Trash. This removes it from Ghost Drive. It stays in your Telegram Saved Messages — Ghost Drive never deletes anything in Telegram.",
                    "\"${item.name}\" pehle se Trash mein hai. Ye Ghost Drive se hat jayegi. Tere Telegram Saved Messages me rahegi — Ghost Drive Telegram me kabhi kuch delete nahi karta.",
                    "\"${item.name}\" पहले से Trash में है। यह Ghost Drive से हट जाएगी, Telegram Saved Messages में रहेगी — Ghost Drive Telegram में कभी कुछ डिलीट नहीं करता।",
                ) else tr(
                    "\"${item.name}\" goes to the Bin. Undo right away, or restore it from drawer › Bin for 30 days.",
                    "\"${item.name}\" Bin mein jayegi. Turant Undo karo, ya 30 din tak drawer › Bin se wapas la sakte ho.",
                    "\"${item.name}\" बिन में जाएगी। तुरंत Undo करें, या 30 दिन तक ड्रॉअर › बिन से वापस ला सकते हैं।",
                )
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(if (permanent) tr("Delete", "Delete", "डिलीट") else tr("Move to Bin", "Bin mein daalo", "बिन में डालो"), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

@Composable
internal fun GalleryWallpaperDialog(onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Set as wallpaper", "Wallpaper lagao", "वॉलपेपर लगाएँ")) },
        text = {
            Column {
                listOf(
                    GalleryImages.WALL_HOME to tr("Home screen", "Home screen", "होम स्क्रीन"),
                    GalleryImages.WALL_LOCK to tr("Lock screen", "Lock screen", "लॉक स्क्रीन"),
                    GalleryImages.WALL_BOTH to tr("Both", "Dono", "दोनों"),
                ).forEach { (flag, label) ->
                    Text(label, Modifier.fillMaxWidth().clickable { onPick(flag) }.padding(vertical = 14.dp))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}
