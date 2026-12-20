package com.ghostsensei.drive.ui

import androidx.compose.ui.graphics.luminance

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.jobs.OfflineProgress
import com.ghostsensei.drive.ui.v3.themeCard
import com.ghostsensei.drive.work.Thumbs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

fun kindOfItem(i: ItemEntity): FileKind = runCatching { FileKind.valueOf(i.kind) }.getOrDefault(FileKind.OTHER)

fun iconFor(kind: FileKind): Pair<ImageVector, Color> = iconForDefault(kind).let { (ic, col) -> com.ghostsensei.drive.data.IconPack.icon("file_" + kind.name.lowercase(), ic) to col }

private fun iconForDefault(kind: FileKind): Pair<ImageVector, Color> = when (kind) {
    FileKind.IMAGE -> Icons.Filled.Image to Color(0xFFE53935)
    FileKind.VIDEO -> Icons.Filled.Movie to Color(0xFFD81B60)
    FileKind.AUDIO -> Icons.Filled.AudioFile to Color(0xFF8E24AA)
    FileKind.PDF -> Icons.Filled.PictureAsPdf to Color(0xFFE53935)
    FileKind.DOC -> Icons.Filled.Description to Color(0xFF1E88E5)
    FileKind.SHEET -> Icons.Filled.TableChart to Color(0xFF43A047)
    FileKind.SLIDES -> Icons.Filled.Slideshow to Color(0xFFFB8C00)
    FileKind.ARCHIVE -> Icons.Filled.FolderZip to Color(0xFF6D4C41)
    FileKind.APK -> Icons.Filled.Android to Color(0xFF7CB342)
    FileKind.TEXT -> Icons.AutoMirrored.Filled.TextSnippet to Color(0xFF546E7A)
    FileKind.CODE -> Icons.Filled.Code to Color(0xFF00897B)
    FileKind.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile to Color(0xFF757575)
}

/**
 * `DiffUtil` item comparator & list diff calculator for [DriveItem] so folder additions, renames,
 * and 100GB+ library updates animate smoothly at 60fps without full-list rebinds or screen resets.
 */
object DriveDiffUtil {
    fun areItemsTheSame(oldItem: DriveItem, newItem: DriveItem): Boolean =
        oldItem.key == newItem.key

    fun areContentsTheSame(oldItem: DriveItem, newItem: DriveItem): Boolean =
        oldItem == newItem

    /** Merges [newItems] against [oldItems] preserving object identity when `areContentsTheSame` is true. */
    fun diffMerge(oldItems: List<DriveItem>, newItems: List<DriveItem>): List<DriveItem> {
        if (oldItems.isEmpty()) return newItems
        val oldByKey = oldItems.associateBy { it.key }
        return newItems.map { next ->
            val prev = oldByKey[next.key]
            if (prev != null && areContentsTheSame(prev, next)) prev else next
        }
    }
}

/**
 * Two-tier Memory + Disk thumbnail cache (`DiskCacheStrategy.ALL` equivalent):
 * Caches both the raw Telegram thumbnail and the decoded/sampled 360px bitmap on local disk (`thumb_disk_cache`)
 * and in an in-memory [LruCache] (400 entries) so 100GB+ video/image libraries scroll at 60fps with zero lag.
 */
object ThumbCache {
    const val DISK_CACHE_STRATEGY_ALL = "ALL"
    private val cache = LruCache<ThumbnailKey, ImageBitmap>(400)
    private val miniCache = LruCache<ThumbnailKey, ImageBitmap>(600)
    private val gate = Semaphore(4)
    private val diskSessionIds = LruCache<ThumbnailScope, String>(8)

    internal data class Session(val scope: ThumbnailScope, val repository: com.ghostsensei.drive.data.DriveRepository, val cacheRoot: File) {
        fun key(messageId: Long) = ThumbnailKey(scope, messageId)
    }

    /** Rejects the account-switch/relaunch gap as well as a torn global snapshot. */
    internal fun capture(): Session? = runCatching {
        val account = com.ghostsensei.drive.data.AccountsStore.currentActiveId()
        val repo = Graph.repo
        val prefs = Graph.prefs
        val database = Graph.db
        val connection = Graph.td.value
        val generation = prefs.offlineGeneration()
        val liveOwner = repo.me.value?.id?.takeIf { it > 0 }
        val storedOwner = com.ghostsensei.drive.data.Accounts.accounts(Graph.app).firstOrNull { it.id == account }?.userId?.takeIf { it > 0 }
        if (liveOwner != null && storedOwner != null && liveOwner != storedOwner) return null
        val owner = liveOwner ?: storedOwner
        if (repo.prefs !== prefs || database.openHelper.databaseName != com.ghostsensei.drive.data.AccountsStore.driveDbName(account)) return null
        val scope = ThumbnailScope(account, generation, repo, prefs, connection, database, owner)
        val snapshot = Session(scope, repo, Graph.app.cacheDir)
        if (com.ghostsensei.drive.data.AccountsStore.currentActiveId() != account || Graph.repo !== repo ||
            Graph.prefs !== prefs || Graph.db !== database || Graph.td.value !== connection || prefs.offlineGeneration() != generation) return null
        snapshot
    }.getOrNull()

    internal fun isCurrent(session: Session): Boolean = capture()?.scope == session.scope

    private fun diskFileFor(session: Session, messageId: Long): File {
        // Known owners retain disk previews across cold starts. Unknown identity stays isolated.
        val stable = thumbnailDiskNamespace(session.scope.account, session.scope.generation, session.scope.ownerId)
        val namespace = stable ?: synchronized(diskSessionIds) {
            diskSessionIds.get(session.scope) ?: ("unverified-" + java.util.UUID.randomUUID()).also { diskSessionIds.put(session.scope, it) }
        }
        return File(session.cacheRoot, "thumb_disk_cache/$namespace/thumb_$messageId.jpg")
    }

    fun peek(id: Long): ImageBitmap? = capture()?.let { peek(it, id) }
    internal fun peek(session: Session, id: Long): ImageBitmap? =
        thumbnailIfCurrent(session.scope, { capture()?.scope }) { cache.get(session.key(id)) }

    /** Captures before waiting for a semaphore. No source or path is resolved from a later session. */
    suspend fun load(item: ItemEntity): ImageBitmap? = load(item, capture())
    internal suspend fun load(item: ItemEntity, session: Session?): ImageBitmap? {
        session ?: return null
        return gate.withPermit {
            if (!isCurrent(session)) return@withPermit null
            peek(session, item.messageId)?.let { return@withPermit it }
            val diskFile = diskFileFor(session, item.messageId)
            if (diskFile.isFile && diskFile.length() > 0L) {
                val bitmap = runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
                if (bitmap != null) return@withPermit publish(session, item.messageId, bitmap, null)
            }
            if (kindOfItem(item) == FileKind.VIDEO) {
                val path = runCatching { session.repository.readyLocalPath(item) }.getOrNull()
                if (!isCurrent(session)) return@withPermit null
                val mid = path?.let { runCatching { middleFrame(it, item.duration) }.getOrNull() }
                if (mid != null) return@withPermit publish(session, item.messageId, mid, diskFile)
            }
            if (!isCurrent(session)) return@withPermit null
            val path = runCatching { session.repository.thumbnailPath(item) }.getOrNull()
            if (!isCurrent(session) || path == null) return@withPermit null
            val bitmap = Thumbs.decodeSampled(path, 360) ?: return@withPermit null
            publish(session, item.messageId, bitmap, diskFile)
        }
    }

    /** Every output remains in the captured namespace. Stale results never enter the current UI/cache key. */
    private fun publish(session: Session, messageId: Long, bitmap: Bitmap, disk: File?): ImageBitmap? {
        if (!isCurrent(session)) { bitmap.recycle(); return null }
        if (disk != null) {
            runCatching {
                check(disk.parentFile!!.isDirectory || disk.parentFile!!.mkdirs())
                val temp = File.createTempFile("thumb-", ".pending", disk.parentFile)
                try {
                    temp.outputStream().buffered().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                    thumbnailIfCurrent(session.scope, { capture()?.scope }) {
                        check(temp.renameTo(disk))
                    }
                } finally { temp.delete() }
            }
        }
        if (!isCurrent(session)) { bitmap.recycle(); return null }
        val image = bitmap.asImageBitmap()
        return thumbnailIfCurrent(session.scope, { capture()?.scope }) {
            cache.put(session.key(messageId), image)
            image
        }
    }

    /** v2.9.53: the frame at the exact middle of a local video file (fallback: nearest sync frame). */
    private fun middleFrame(path: String, durationSec: Int): Bitmap? {
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(path)
            val durMs = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: (if (durationSec > 0) durationSec * 1000L else 0L)
            if (durMs <= 0L) return null
            r.getFrameAtTime(durMs * 500L, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                ?: r.getFrameAtTime(durMs * 500L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { r.release() }
        }
    }

    fun mini(item: ItemEntity): ImageBitmap? = capture()?.let { mini(item, it) }
    internal fun mini(item: ItemEntity, session: Session): ImageBitmap? {
        if (!isCurrent(session)) return null
        miniCache.get(session.key(item.messageId))?.let { return it }
        return item.mini?.let { bytes ->
            val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return@let null
            if (!isCurrent(session)) { bitmap.recycle(); return@let null }
            val image = bitmap.asImageBitmap()
            thumbnailIfCurrent(session.scope, { capture()?.scope }) {
                miniCache.put(session.key(item.messageId), image)
                image
            }
        }
    }
}

@Composable
fun ItemThumb(item: ItemEntity, modifier: Modifier = Modifier, iconSize: Dp = 40.dp) {
    val kind = kindOfItem(item)
    val session = ThumbCache.capture()
    val expected = session?.key(item.messageId)
    val coverRevision by com.ghostsensei.drive.data.ItemCovers.revision.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val customCover by produceState<Pair<Long, ThumbnailValue<ImageBitmap>>?>(null, expected, coverRevision) {
        value = null
        if (session != null && expected != null) {
            val result = withContext(Dispatchers.IO) {
                if (!ThumbCache.isCurrent(session)) null else
                    com.ghostsensei.drive.data.ItemCovers.get(context, session.scope.account, item.messageId)?.let { file ->
                        runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
                    }
            }
            if (result != null && ThumbCache.isCurrent(session)) value = coverRevision to ThumbnailValue(expected, result)
        }
    }
    val wantsThumb = item.thumbFileId != null || item.mini != null || kind == FileKind.VIDEO || (kind == FileKind.IMAGE && item.size < 6_000_000)
    val mini = remember(expected, item.mini) {
        if (session == null || expected == null) null else
            (ThumbCache.peek(session, item.messageId) ?: ThumbCache.mini(item, session))?.let { ThumbnailValue(expected, it) }
    }
    val fallback by produceState<ThumbnailValue<ImageBitmap>?>(mini, expected, item.thumbFileId, item.mini) {
        // produceState retains its state on key changes. Reset AND tag, so not even one recomposition shows old bytes.
        value = mini?.takeIf { it.key == expected }
        if (wantsThumb && session != null && expected != null) {
            val result = withContext(Dispatchers.IO) { ThumbCache.load(item, session) }
            if (result != null && ThumbCache.isCurrent(session)) value = ThumbnailValue(expected, result)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val current = session != null && ThumbCache.isCurrent(session)
        val bm = if (current) customCover?.takeIf { it.first == coverRevision }?.second?.visibleFor(expected) ?: fallback?.visibleFor(expected) else null
        if (bm != null) {
            Image(bm, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (kind == FileKind.VIDEO) {
                Icon(Icons.Filled.PlayCircle, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(iconSize * 0.8f))
            }
        } else {
            val (ic, tint) = iconFor(kind)
            Icon(ic, null, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

fun subtitle(i: ItemEntity): String {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(i.date))
    return "${formatBytes(i.size)} · $date"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemRow(
    item: DriveItem,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
    showReorder: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    location: String? = null,
    onLocation: (() -> Unit)? = null,
    onCancelDownload: (() -> Unit)? = null,
) {
    val selectedInk = if(selected && MaterialTheme.colorScheme.background.luminance()>0.5f) MaterialTheme.colorScheme.onSecondaryContainer else null
    var dragAccumY by remember { mutableFloatStateOf(0f) }
    val rowBg by androidx.compose.animation.animateColorAsState(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, Motion.spec(220), label = "rowSel")
    val v3 = com.ghostsensei.drive.ui.v3.LocalThemeV3.current
    val cardShape = MaterialTheme.shapes.large
    val offlineSnaps by OfflineProgress.snaps.collectAsState()
    val activeOffline = remember(offlineSnaps, item.key) {
        (item as? DriveItem.File)?.let { f -> OfflineProgress.activeForMessage(f.f.messageId) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (v3 != null) Modifier.padding(horizontal = 10.dp, vertical = 3.dp).themeCard(v3, cardShape, MaterialTheme.colorScheme.surfaceContainerLow).clip(cardShape) else Modifier)
            .background(rowBg)
            .pressClick(enabled = !showReorder, onLongClick = if (showReorder) null else onLongClick, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showReorder) {
            Icon(
                Icons.Filled.DragHandle,
                contentDescription = "Drag to reorder",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(24.dp)

            )
        }
        Box(
            Modifier.size(44.dp).clip(if (v3 != null) MaterialTheme.shapes.small else RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            when (item) {
                is DriveItem.Folder -> FolderBadge(item.f.id, 44.dp)
                is DriveItem.File -> ItemThumb(item.f, Modifier.fillMaxSize(), 26.dp)
            }
            if (activeOffline != null) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    val frac = if (activeOffline.total > 0) (activeOffline.done.toFloat() / activeOffline.total).coerceIn(0f, 1f) else null
                    if (frac != null) CircularProgressIndicator(progress = { frac }, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = Color.White)
                    else CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = Color.White)
                }
            }
            androidx.compose.animation.AnimatedVisibility(selected, enter = Motion.enter(), exit = Motion.exit()) {
                Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = selectedInk ?: if (v3 != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f, fill = false))
                if (item.starred) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.Star, null, tint = com.ghostsensei.drive.ui.theme.Brand.Gold, modifier = Modifier.size(15.dp))
                }
            }
            if (activeOffline != null) {
                val totalBytes = if (activeOffline.total > 0) activeOffline.total else (item as? DriveItem.File)?.f?.size ?: 0L
                val dlText = OfflineProgress.formatDownloadingLine(activeOffline.done, totalBytes)
                Text(dlText, style = MaterialTheme.typography.bodySmall, color = selectedInk ?: MaterialTheme.colorScheme.primary, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                if (totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { (activeOffline.done.toFloat() / totalBytes).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
                }
            } else {
                val sub = when (item) {
                    is DriveItem.Folder -> if (FolderPickerLogic.isPlaceholderName(item.name))
                        tr("Folder · ⋮ → Rename", "Folder · naam badlo: ⋮ → Rename", "फ़ोल्डर · नाम बदलो: ⋮ → Rename") else rememberFolderSummary(item.f)
                    is DriveItem.File -> subtitle(item.f)
                }
                Text(sub, style = MaterialTheme.typography.bodySmall, color = selectedInk ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (location != null) {
                Text(
                    tr("in $location", "$location mein", "$location में"),
                    style = MaterialTheme.typography.bodySmall, color = selectedInk ?: MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = if (onLocation != null) Modifier.clip(RoundedCornerShape(6.dp)).pressClick(onLongClick = onLocation, onClick = onLocation).padding(vertical = 2.dp) else Modifier,
                )
            }
        }
        if (activeOffline != null && onCancelDownload != null) {
            IconButton(onClick = onCancelDownload, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Close, contentDescription = tr("Cancel Download", "Download roko", "डाउनलोड रोकें"), tint = MaterialTheme.colorScheme.error)
            }
        }
        if (showReorder) {
            IconButton(onClick = { onMoveUp?.invoke() }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.ArrowUpward, "Move Up", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onMoveDown?.invoke() }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.ArrowDownward, "Move Down", modifier = Modifier.size(18.dp))
            }
        }
        if (!selecting && !showReorder) IconButton(onClick = onMore) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemCard(
    item: DriveItem,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
    showReorder: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val border by androidx.compose.animation.animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, Motion.spec(200), label = "cardBorder")
    val cardBg by androidx.compose.animation.animateColorAsState(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer, Motion.spec(220), label = "cardBg")
    val selScale by androidx.compose.animation.core.animateFloatAsState(if (selected) 0.96f else 1f, Motion.spec(220), label = "cardScale")
    val v3 = com.ghostsensei.drive.ui.v3.LocalThemeV3.current
    val cardShape = if (v3 != null) MaterialTheme.shapes.large else RoundedCornerShape(14.dp)
    Surface(
        shape = cardShape,
        color = if (v3 != null && !selected) Color.Transparent else cardBg,
        contentColor = if(selected && MaterialTheme.colorScheme.background.luminance()>0.5f) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(5.dp).graphicsLayer { scaleX = selScale; scaleY = selScale }
            .then(if (v3 != null) Modifier.themeCard(v3, cardShape, cardBg) else Modifier)
            .clip(cardShape).pressClick(enabled = !showReorder, onLongClick = if (showReorder) null else onLongClick, onClick = onClick),
        border = androidx.compose.foundation.BorderStroke(2.dp, border),
    ) {
        Column {
            Row(Modifier.padding(start = 12.dp, end = 0.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showReorder) Icon(Icons.Filled.DragHandle, "Drag to reorder", Modifier.size(24.dp).padding(end = 4.dp))
                when (item) {
                    is DriveItem.Folder -> FolderBadge(item.f.id, 24.dp)
                    is DriveItem.File -> { val ic = iconFor(kindOfItem(item.f)); Icon(ic.first, null, tint = ic.second, modifier = Modifier.size(18.dp)) }
                }
                Spacer(Modifier.width(8.dp))
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (showReorder) {
                    IconButton(onClick = { onMoveUp?.invoke() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.ArrowUpward, "Up", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { onMoveDown?.invoke() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.ArrowDownward, "Down", modifier = Modifier.size(16.dp))
                    }
                }
                if (!selecting && !showReorder) IconButton(onClick = onMore, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.MoreVert, contentDescription = "More", modifier = Modifier.size(20.dp)) }
                else Spacer(Modifier.height(40.dp))
            }
            if (item is DriveItem.File) {
                Box(
                    Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp).fillMaxWidth().aspectRatio(1.15f)
                        .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    ItemThumb(item.f, Modifier.fillMaxSize(), 56.dp)
                    androidx.compose.animation.AnimatedVisibility(selected, modifier = Modifier.align(Alignment.TopStart), enter = Motion.enter(), exit = Motion.exit()) {
                        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(6.dp).size(26.dp))
                    }
                    if (item.starred) Icon(Icons.Filled.Star, null, tint = com.ghostsensei.drive.ui.theme.Brand.Gold, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp))
                }
            } else if (item is DriveItem.Folder) {
                Box(
                    Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp).fillMaxWidth().aspectRatio(1.6f)
                        .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    FolderBadge(item.f.id, 56.dp)
                    androidx.compose.animation.AnimatedVisibility(selected, modifier = Modifier.align(Alignment.TopStart), enter = Motion.enter(), exit = Motion.exit()) {
                        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(6.dp).size(26.dp))
                    }
                    if (item.starred) Icon(Icons.Filled.Star, null, tint = com.ghostsensei.drive.ui.theme.Brand.Gold, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp))
                }
                Text(rememberFolderSummary(item.f), style = MaterialTheme.typography.labelSmall, color = if(selected && MaterialTheme.colorScheme.background.luminance()>0.5f) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp, end = 8.dp, bottom = 8.dp))
            }
        }
    }
}

@Composable
fun Avatar(letter: String, modifier: Modifier = Modifier) {
    Box(modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Text(letter.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun EmptyState(title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Image(
            painter = androidx.compose.ui.res.painterResource(com.ghostsensei.drive.R.drawable.ic_ghost_big),
            contentDescription = null, modifier = Modifier.size(120.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

