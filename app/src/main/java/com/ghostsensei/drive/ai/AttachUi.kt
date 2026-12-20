package com.ghostsensei.drive.ai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.ItemThumb
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** v2.6: the 📎 pieces of Ghost AI chat — source sheet, drive picker, chips, phone-file helpers. */
internal fun tr(en: String, hing: String, hi: String): String = when (Graph.prefs.lang.value) {
    AppLang.ENGLISH -> com.ghostsensei.drive.core.UiTr.of(en); AppLang.HINDI -> hi; else -> hing
}

internal object PhoneFiles {
    private val thumbs = LruCache<String, ImageBitmap>(40)

    /** Reads name / size / mime of a picked phone file and keeps read access for the background edit. */
    fun attachmentOf(context: Context, uri: Uri): ChatAttachment {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { i -> c.getString(i)?.let { name = it } }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { i -> if (!c.isNull(i)) size = c.getLong(i) }
                }
            }
        }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val kind = ChatAttachment.kindOf(mime, name)
        if (!name.contains('.')) name += when (kind) { "IMAGE" -> ".jpg"; "VIDEO" -> ".mp4"; else -> "" }
        return ChatAttachment.phone(uri.toString(), name, kind, size, mime)
    }

    fun thumb(context: Context, a: ChatAttachment): ImageBitmap? {
        val u = a.uri ?: return null
        thumbs.get(u)?.let { return it }
        val uri = Uri.parse(u)
        val bmp: Bitmap? = runCatching {
            if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(uri, Size(240, 240), null)
            else if (a.isVideo) MediaMetadataRetriever().let { r -> try { r.setDataSource(context, uri); r.getFrameAtTime(0) } finally { runCatching { r.release() } } }
            else {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 320) s *= 2
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
            }
        }.getOrNull()
        return bmp?.asImageBitmap()?.also { thumbs.put(u, it) }
    }
}

/** Thumbnail of an attachment (drive thumb or phone thumb). */
@Composable
fun AttachThumb(a: ChatAttachment, modifier: Modifier) {
    var preview by remember(a.key) { mutableStateOf(false) }
    val thumbModifier = if (a.isImage && !a.isDrive && a.uri != null) modifier.clickable { preview = true } else modifier
    if (preview && a.uri != null) PhoneImagePreview(a.uri, a.name) { preview = false }
    if (a.isDrive) {
        val item by produceState<ItemEntity?>(null, a.messageId) { value = withContext(Dispatchers.IO) { Graph.repo.dao.item(a.messageId) } }
        val it = item
        if (it != null) ItemThumb(it, modifier, iconSize = 22.dp) else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    } else {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val img by produceState<ImageBitmap?>(null, a.uri) { value = withContext(Dispatchers.IO) { PhoneFiles.thumb(ctx, a) } }
        Box(thumbModifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            val bm = img
            if (bm != null) Image(bm, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, modifier = Modifier.size(22.dp))
            if (a.isVideo) Icon(Icons.Filled.PlayCircle, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
        }
    }
}

/** Removable thumbnail chips above the input. */
@Composable
fun AttachmentChips(list: List<ChatAttachment>, onRemove: (ChatAttachment) -> Unit) {
    if (list.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            list.forEach { a ->
                Box(Modifier.size(64.dp)) {
                    AttachThumb(a, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
                    if (!a.isDrive) Icon(Icons.Filled.PhoneAndroid, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(3.dp).size(14.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(1.dp))
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(2.dp).size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).clickable { onRemove(a) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, tr("Remove", "Hatao", "हटाएँ"), tint = Color.White, modifier = Modifier.size(14.dp)) }
                }
            }
        }
        Text(
            tr("${list.size} attached — your next message applies to ${if (list.size == 1) "it" else "them"}", "${list.size} file judi — agla message ${if (list.size == 1) "is" else "in"} pe chalega", "${list.size} फ़ाइल जुड़ी — अगला संदेश इन पर लागू होगा"),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** The 📎 button: paperclip (not the "+" that starts a new chat). */
@Composable
fun AttachButton(count: Int, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.AttachFile, tr("Attach files", "File jodo", "फ़ाइल जोड़ें"), tint = MaterialTheme.colorScheme.primary)
        if (count > 0) Box(Modifier.align(Alignment.TopEnd).size(18.dp).clip(CircleShape).background(Brand.accent), contentAlignment = Alignment.Center) {
            Text("$count", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** "Drive se" / "Phone se" + "Drive mein bhi daalo". */
@Composable
fun AttachSourceSheet(uploadToo: Boolean, onUploadToo: (Boolean) -> Unit, onDrive: () -> Unit, onPhoneMedia: () -> Unit, onPhoneFiles: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Text(tr("Attach", "File jodo", "फ़ाइल जोड़ें"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            SourceRow(Icons.Filled.Cloud, tr("From Drive", "Drive se", "ड्राइव से"), tr("Search, folders, pick many", "Search, folder, kai files ek saath", "खोजें, फ़ोल्डर, कई फ़ाइलें"), onDrive)
            SourceRow(Icons.Filled.PhotoLibrary, tr("From phone — photos & videos", "Phone se — photo/video", "फ़ोन से — फ़ोटो/वीडियो"), tr("Gallery picker", "Gallery se chuno", "गैलरी से चुनें"), onPhoneMedia)
            SourceRow(Icons.Filled.PhoneAndroid, tr("From phone — any file", "Phone se — koi bhi file", "फ़ोन से — कोई भी फ़ाइल"), tr("Files app", "Files app se", "फ़ाइल्स ऐप से"), onPhoneFiles)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Also put phone files in Drive", "Drive mein bhi daalo", "ड्राइव में भी डालें"), style = MaterialTheme.typography.bodyMedium)
                    Text(tr("Off: only the edited result is saved to Drive", "Off: sirf edit hui file drive mein jayegi", "बंद: सिर्फ़ एडिट हुई फ़ाइल ड्राइव में जाएगी"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = uploadToo, onCheckedChange = onUploadToo)
            }
        }
    }
}

@Composable
private fun SourceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Pure filtering for the drive picker (JVM-tested). */
object DrivePick {
    fun normalize(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[_\\-.]+"), " ").trim()

    /** Folders and files to show: inside [folderId], or — while searching — every match in the whole drive. */
    fun visible(items: List<ItemEntity>, folders: List<FolderEntity>, folderId: String?, query: String, filter: PickFilter): Pair<List<FolderEntity>, List<ItemEntity>> {
        val files = items.filter { !it.caption.contains("#gd-rendition") && filter.accepts(it.kind) }
        val q = normalize(query)
        if (q.isNotEmpty()) {
            val words = q.split(" ").filter { it.isNotBlank() }
            val fs = files.filter { f -> val n = normalize(f.name + " " + f.caption); words.all { n.contains(it) } }.sortedByDescending { it.date }
            val fo = folders.filter { f -> val n = normalize(f.name); words.all { n.contains(it) } }.sortedBy { it.name.lowercase(Locale.ROOT) }
            return fo to fs
        }
        val known = folders.map { it.id }.toSet()
        val sub = folders.filter { (it.parentId?.takeIf { p -> p in known }) == folderId }.sortedBy { it.name.lowercase(Locale.ROOT) }
        val here = files.filter { (it.folderId?.takeIf { p -> p in known }) == folderId }.sortedByDescending { it.date }
        return sub to here
    }
}

/**
 * Full-screen drive picker: search, folder navigation, thumbnails, multi-select (the order you tap is kept, for merge).
 * [onPhone] switches to the phone picker for the same request.
 */
@Composable
fun DrivePickerDialog(filter: PickFilter, min: Int, title: String?, onDismiss: () -> Unit, onPhone: () -> Unit, onPicked: (List<ItemEntity>) -> Unit) {
    var items by remember { mutableStateOf<List<ItemEntity>?>(null) }
    var folders by remember { mutableStateOf<List<FolderEntity>>(emptyList()) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            folders = Graph.repo.dao.allFolders()
            items = Graph.repo.dao.allItemsNow()
        }
    }
    var shown by remember { mutableStateOf(filter) }
    var query by remember { mutableStateOf("") }
    val stack = remember { mutableStateListOf<FolderEntity>() }
    val picked = remember { mutableStateListOf<ItemEntity>() }
    val allowed = when (filter) {
        PickFilter.IMAGE -> listOf(PickFilter.IMAGE); PickFilter.VIDEO -> listOf(PickFilter.VIDEO)
        PickFilter.MEDIA -> listOf(PickFilter.MEDIA, PickFilter.IMAGE, PickFilter.VIDEO)
        PickFilter.ANY -> listOf(PickFilter.ANY, PickFilter.IMAGE, PickFilter.VIDEO)
    }
    fun label(f: PickFilter) = when (f) {
        PickFilter.ANY -> tr("All", "Sab", "सब"); PickFilter.MEDIA -> tr("Photos + videos", "Photo + video", "फ़ोटो + वीडियो")
        PickFilter.IMAGE -> tr("Photos", "Photos", "फ़ोटो"); PickFilter.VIDEO -> tr("Videos", "Videos", "वीडियो")
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = com.ghostsensei.drive.ui.rememberKeyboardSafeBottom())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (stack.isNotEmpty() && query.isBlank()) stack.removeAt(stack.lastIndex) else onDismiss() }) {
                        Icon(if (stack.isNotEmpty() && query.isBlank()) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Close, tr("Back", "Wapas", "वापस"))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(tr("Pick from Drive", "Drive se chuno", "ड्राइव से चुनें"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (!title.isNullOrBlank()) Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = onPhone) { Icon(Icons.Filled.PhoneAndroid, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("Phone", "Phone se", "फ़ोन से")) }
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, null) } },
                    placeholder = { Text(tr("Search the whole drive", "Poori drive mein dhoondo", "पूरी ड्राइव में खोजें")) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(24.dp),
                )
                if (allowed.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    allowed.forEach { f -> FilterChip(selected = shown == f, onClick = { shown = f }, label = { Text(label(f)) }) }
                }
                // breadcrumb
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotBlank()) Text(tr("Results in all folders", "Saare folders mein results", "सभी फ़ोल्डर में नतीजे"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else {
                        Text("My Drive", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { stack.clear() }.padding(4.dp))
                        stack.forEachIndexed { i, f ->
                            Text(" › ", style = MaterialTheme.typography.labelLarge)
                            Text(f.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { while (stack.size > i + 1) stack.removeAt(stack.lastIndex) }.padding(4.dp))
                        }
                    }
                }
                val all = items
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (all == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else {
                        val (fs, files) = remember(all, folders, stack.toList(), query, shown) { DrivePick.visible(all, folders, stack.lastOrNull()?.id, query, shown) }
                        if (fs.isEmpty() && files.isEmpty()) Text(tr("Nothing here", "Yahan kuch nahi", "यहाँ कुछ नहीं"), modifier = Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyVerticalGrid(columns = GridCells.Adaptive(104.dp), contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(fs, key = { "f:" + it.id }, span = { GridItemSpan(maxLineSpan) }) { f ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { query = ""; stack.add(f) }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            items(files, key = { "m:" + it.messageId }) { it ->
                                val idx = picked.indexOfFirst { p -> p.messageId == it.messageId }
                                Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                    if (idx >= 0) picked.removeAt(idx) else picked.add(it)
                                }) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                        .then(if (idx >= 0) Modifier.border(3.dp, Brand.accent, RoundedCornerShape(10.dp)) else Modifier)) {
                                        ItemThumb(it, Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), iconSize = 32.dp)
                                        if (idx >= 0) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).clip(CircleShape).background(Brand.accent), contentAlignment = Alignment.Center) {
                                            Text("${idx + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text(it.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp))
                                    Text(formatBytes(it.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 2.dp))
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (min > 1 && picked.size < min) tr("Pick at least $min", "Kam se kam $min chuno", "कम से कम $min चुनें") else tr("${picked.size} selected", "${picked.size} chuni", "${picked.size} चुनी"),
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = { onPicked(picked.toList()) }, enabled = picked.isNotEmpty()) {
                        Text(tr("Attach", "Jodo", "जोड़ें") + if (picked.isNotEmpty()) " (${picked.size})" else "")
                    }
                }
            }
        }
    }
}
