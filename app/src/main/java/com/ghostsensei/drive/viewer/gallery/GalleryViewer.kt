package com.ghostsensei.drive.viewer.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.EditorBus
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.ActiveViewer
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.ThumbCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

/** Zoom state of one page (hoisted so the pager knows when the current photo is zoomed). */
@Stable
class PhotoZoom {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Vec.Zero)
    val zoomed: Boolean get() = scale > GalleryMath.ZOOMED_EPS
    fun reset() { scale = 1f; offset = Vec.Zero }
}

/**
 * v2.6 gallery-style full-screen photo viewer (like the phone's Gallery): swipe between the photos of the list that was
 * on screen, pinch / double-tap zoom, pan when zoomed, swipe down to close, tap for full screen. Bottom bar: Send, Edit,
 * Delete (to Trash, with Undo), More (Details, Rename, Move, Star, Set as wallpaper, Ask Ghost AI, Save to phone).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryViewer(
    images: List<ItemEntity>,
    initialMessageId: Long,
    vm: DriveViewModel,
    onClose: () -> Unit,
    onAskAi: (ItemEntity) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = remember(images) { mutableStateListOf<ItemEntity>().apply { addAll(images) } }
    if (pages.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val pagerState = rememberPagerState(initialPage = GalleryMath.startIndex(images.map { it.messageId }, initialMessageId)) { pages.size }
    val zooms = remember { HashMap<Long, PhotoZoom>() }
    fun zoomOf(id: Long) = zooms.getOrPut(id) { PhotoZoom() }
    val current: ItemEntity = pages.getOrNull(pagerState.currentPage) ?: pages.first()
    val currentZoom = zoomOf(current.messageId)

    var barsVisible by remember { mutableStateOf(true) }
    var dismissY by remember { mutableFloatStateOf(0f) }
    var screenH by remember { mutableFloatStateOf(0f) }
    val snack = remember { SnackbarHostState() }
    val undo = remember { TrashUndo<ItemEntity>() }
    val openJob by vm.openJob.collectAsState()

    var showMore by remember { mutableStateOf(false) }
    var detailsFor by remember { mutableStateOf<ItemEntity?>(null) }
    var renameFor by remember { mutableStateOf<ItemEntity?>(null) }
    var moveFor by remember { mutableStateOf<ItemEntity?>(null) }
    var deleteFor by remember { mutableStateOf<ItemEntity?>(null) }
    var deleteIsPermanent by remember { mutableStateOf(false) }
    var wallpaperFor by remember { mutableStateOf<ItemEntity?>(null) }

    BackHandler {
        if (currentZoom.zoomed) currentZoom.reset() else onClose()
    }

    // a photo left behind goes back to 1x
    LaunchedEffect(pagerState.settledPage) {
        val keep = pages.getOrNull(pagerState.settledPage)?.messageId
        zooms.forEach { (id, z) -> if (id != keep) z.reset() }
    }

    // immersive: tap hides the bars and the system bars, like Gallery
    val view = LocalView.current
    DisposableEffect(barsVisible) {
        val win = GalleryImages.findActivity(view.context)?.window
        if (win != null) {
            val c = WindowCompat.getInsetsController(win, view)
            if (barsVisible) c.show(WindowInsetsCompat.Type.systemBars())
            else {
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose {
            GalleryImages.findActivity(view.context)?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    suspend fun refresh(id: Long) {
        val fresh = withContext(Dispatchers.IO) { runCatching { Graph.repo.dao.item(id) }.getOrNull() } ?: return
        val i = pages.indexOfFirst { it.messageId == id }
        if (i >= 0) pages[i] = fresh
    }

    fun removePage(id: Long): Int {
        val idx = pages.indexOfFirst { it.messageId == id }
        if (idx < 0) return -1
        val next = GalleryMath.indexAfterRemoval(pages.size, idx, pagerState.currentPage)
        pages.removeAt(idx)
        zooms.remove(id)
        if (next < 0) onClose() else scope.launch { runCatching { pagerState.scrollToPage(next) } }
        return idx
    }

    fun trash(item: ItemEntity) {
        scope.launch {
            val idx = removePage(item.messageId)
            if (idx < 0) return@launch
            // v2.9.17: same restorable 30-day Bin as every other delete (drawer › Bin › Restore), not a "Trash" folder
            val key = DriveItem.File(item).key
            val ok = withContext(Dispatchers.IO) {
                runCatching { com.ghostsensei.drive.ui.drawer.BinStore.get(context).add(listOf(key)) }.isSuccess
            }
            if (!ok) {
                pages.add(idx.coerceIn(0, pages.size), item)
                vm.toast(tr("Couldn't move to Bin", "Bin mein nahi gaya", "बिन में नहीं गया"))
                return@launch
            }
            undo.trashed(item, idx, item.folderId)
            val r = snack.showSnackbar(
                message = tr("Moved to Bin · restore from drawer › Bin", "Bin mein gaya · drawer › Bin se wapas la sakte ho", "बिन में गया · ड्रॉअर › बिन से वापस ला सकते हो"),
                actionLabel = tr("Undo", "Wapas", "वापस"),
                duration = SnackbarDuration.Long,
            )
            if (r == SnackbarResult.ActionPerformed) {
                val e = undo.undo() ?: return@launch
                val back = withContext(Dispatchers.IO) {
                    runCatching {
                        com.ghostsensei.drive.ui.drawer.BinStore.get(context).remove(listOf(key))
                        Graph.repo.dao.item(e.item.messageId) ?: e.item
                    }.getOrNull()
                }
                if (back != null && pages.none { it.messageId == back.messageId }) {
                    val list = TrashUndo.restoreInto(pages.toList(), e.copy(item = back))
                    pages.clear(); pages.addAll(list)
                    runCatching { pagerState.scrollToPage(e.index.coerceIn(0, pages.size - 1)) }
                }
            } else undo.expire()
        }
    }

    fun deleteForever(item: ItemEntity) {
        scope.launch {
            val idx = removePage(item.messageId)
            // v2.9.6: never deleted in Telegram — taken out of Ghost Drive on this phone only
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    com.ghostsensei.drive.ui.drawer.BinStore.get(context).forget(listOf(DriveItem.File(item).key))
                    Graph.repo.removeLocalCopies(listOf(DriveItem.File(item)))
                }.isSuccess
            }
            if (!ok && idx >= 0) {
                pages.add(idx.coerceIn(0, pages.size), item)
                vm.toast(tr("Delete failed", "Delete nahi hua", "डिलीट नहीं हुआ"))
            } else vm.toast(tr("Removed from Ghost Drive · still in your Telegram", "Ghost Drive se hata diya · Telegram me safe hai", "Ghost Drive से हटा दिया · Telegram में सुरक्षित है"))
        }
    }

    val progress = GalleryMath.dismissProgress(dismissY, screenH)
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { screenH = it.height.toFloat() }
            .background(Color.Black.copy(alpha = 1f - progress))
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = dismissY
                val s = GalleryMath.dismissScale(progress)
                scaleX = s; scaleY = s
            },
            beyondViewportPageCount = 1,
            userScrollEnabled = !currentZoom.zoomed && dismissY == 0f,
            key = { pages.getOrNull(it)?.messageId ?: it.toLong() },
        ) { page ->
            val item = pages.getOrNull(page) ?: return@HorizontalPager
            PhotoPage(
                item = item,
                zoom = zoomOf(item.messageId),
                active = page == pagerState.currentPage,
                onTap = { barsVisible = !barsVisible },
                onDismissDrag = { dy -> dismissY += dy },
                onDismissEnd = { vy ->
                    val h = screenH
                    if (GalleryMath.shouldDismiss(dismissY, vy, h)) {
                        scope.launch {
                            val target = if (dismissY >= 0) h else -h
                            animate(dismissY, target, animationSpec = tween(160)) { v, _ -> dismissY = v }
                            onClose()
                        }
                    } else scope.launch { animate(dismissY, 0f, animationSpec = tween(200)) { v, _ -> dismissY = v } }
                },
            )
        }

        // ---------------- top bar
        AnimatedVisibility(
            visible = barsVisible && dismissY == 0f,
            enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wapas", "वापस"), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(current.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(
                        dateTimeText(current.date) + "  ·  " + GalleryMath.counter(pagerState.currentPage, pages.size),
                        color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1,
                    )
                }
                if (current.starred) Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.padding(end = 12.dp).size(20.dp))
            }
        }

        // ---------------- bottom bar
        AnimatedVisibility(
            visible = barsVisible && dismissY == 0f,
            enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .navigationBarsPadding()
            ) {
                openJob?.let { j ->
                    if (j.total > 0) LinearProgressIndicator(progress = { (j.done.toFloat() / j.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    BarButton(Icons.Filled.Share, tr("Send", "Bhejo", "भेजें")) { vm.shareFile(current) }
                    BarButton(Icons.Filled.Edit, tr("Edit", "Edit", "एडिट")) {
                        // the editor takes the screen; come back to this photo (not the first one tapped) when it closes
                        vm.activeViewer.value = ActiveViewer.ImagePager(pages.toList(), current.messageId)
                        EditorBus.open.value = current.messageId
                    }
                    BarButton(Icons.Filled.Delete, tr("Delete", "Delete", "डिलीट")) {
                        val item = current
                        scope.launch {
                            deleteIsPermanent = false   // v2.9.17: viewer Delete always goes to the restorable Bin
                            deleteFor = item
                        }
                    }
                    BarButton(Icons.Filled.MoreVert, tr("More", "Aur", "और")) { showMore = true }
                }
            }
        }

        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    }

    // ---------------- sheets & dialogs
    if (showMore) {
        val item = current
        GalleryMoreSheet(
            item = item,
            onDismiss = { showMore = false },
            onDetails = { showMore = false; detailsFor = item },
            onRename = { showMore = false; renameFor = item },
            onMove = { showMore = false; moveFor = item },
            onStar = {
                showMore = false
                scope.launch {
                    val on = !item.starred
                    val ok = withContext(Dispatchers.IO) { runCatching { Graph.repo.setStarred(listOf(DriveItem.File(item)), on) }.isSuccess }
                    refresh(item.messageId)
                    vm.toast(if (!ok) tr("Couldn't change star", "Star nahi badla", "स्टार नहीं बदला") else if (on) tr("Starred ⭐", "Star laga diya ⭐", "स्टार लगा दिया ⭐") else tr("Star removed", "Star hata diya", "स्टार हटा दिया"))
                }
            },
            onWallpaper = { showMore = false; wallpaperFor = item },
            onAskAi = { showMore = false; onAskAi(item) },
            onSave = { showMore = false; vm.download(listOf(DriveItem.File(item))) },
            onShowInTelegram = { showMore = false; com.ghostsensei.drive.ui.OpenInTelegram.open(context, item) },
        )
    }
    detailsFor?.let { GalleryDetailsDialog(it) { detailsFor = null } }
    renameFor?.let { item ->
        com.ghostsensei.drive.ui.TextInputDialog(tr("Rename", "Naam badlo", "नाम बदलें"), item.name, "OK", onDismiss = { renameFor = null }) { name ->
            renameFor = null
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { Graph.repo.rename(DriveItem.File(item), name) }.isSuccess }
                refresh(item.messageId)
                if (!ok) vm.toast(tr("Rename failed", "Naam nahi badla", "नाम नहीं बदला"))
            }
        }
    }
    moveFor?.let { item ->
        GalleryFolderPicker(currentFolderId = item.folderId, onDismiss = { moveFor = null }) { target ->
            moveFor = null
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { Graph.repo.move(listOf(DriveItem.File(item)), target) }.getOrDefault(false) }
                refresh(item.messageId)
                vm.toast(if (ok) tr("Moved", "Move ho gaya", "मूव हो गया") else tr("Move failed", "Move nahi hua", "मूव नहीं हुआ"))
            }
        }
    }
    deleteFor?.let { item ->
        GalleryDeleteDialog(item, permanent = deleteIsPermanent, onDismiss = { deleteFor = null }) {
            deleteFor = null
            if (deleteIsPermanent) deleteForever(item) else trash(item)
        }
    }
    wallpaperFor?.let { item ->
        GalleryWallpaperDialog(onDismiss = { wallpaperFor = null }) { which ->
            wallpaperFor = null
            vm.toast(tr("Setting wallpaper…", "Wallpaper laga raha hoon…", "वॉलपेपर लगा रहा हूँ…"))
            scope.launch {
                val r = GalleryImages.setWallpaper(context, item, which)
                vm.toast(
                    if (r.isSuccess) tr("Wallpaper set ✅", "Wallpaper lag gaya ✅", "वॉलपेपर लग गया ✅")
                    else tr("Wallpaper failed: ", "Wallpaper nahi laga: ", "वॉलपेपर नहीं लगा: ") + (r.exceptionOrNull()?.message ?: "")
                )
            }
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .width(76.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1)
    }
}

internal fun dateTimeText(epochMillis: Long): String =
    if (epochMillis <= 0) "" else runCatching {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))
    }.getOrDefault("")

/** One photo: thumbnail at once, then the full image (down-sampled, EXIF-rotated); pinch / double-tap / pan / swipe-down. */
@Composable
private fun PhotoPage(
    item: ItemEntity,
    zoom: PhotoZoom,
    active: Boolean,
    onTap: () -> Unit,
    onDismissDrag: (Float) -> Unit,
    onDismissEnd: (Float) -> Unit,
) {
    val id = item.messageId
    val scope = rememberCoroutineScope()
    var thumb by remember(id) { mutableStateOf(ThumbCache.peek(id) ?: ThumbCache.mini(item)) }
    var full by remember(id) { mutableStateOf<ImageBitmap?>(null) }
    var downloaded by remember(id) { mutableLongStateOf(0L) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var retry by remember(id) { mutableIntStateOf(0) }
    var box by remember { mutableStateOf(Vec.Zero) }

    LaunchedEffect(id) {
        if (ThumbCache.peek(id) == null) withContext(Dispatchers.IO) { runCatching { ThumbCache.load(item) }.getOrNull() }?.let { if (full == null) thumb = it }
    }
    LaunchedEffect(id, retry) {
        error = null
        try {
            val bmp = withContext(Dispatchers.IO) {
                val f = Graph.repo.downloadLocal(item, priority = if (active) 28 else 12) { d, _ -> downloaded = d }
                GalleryImages.boundsOf(f.absolutePath)?.let { GalleryImages.originalSize[id] = it }
                GalleryImages.decode(f.absolutePath)
            }
            if (bmp != null) full = bmp.asImageBitmap()
            else error = tr("Can't show this photo", "Ye photo nahi dikh sakti", "यह फ़ोटो नहीं दिख सकती")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: tr("Download failed", "Download nahi hua", "डाउनलोड नहीं हुआ")
        }
    }
    LaunchedEffect(active, id) { if (active) runCatching { Graph.repo.markOpened(item) } }

    val shown = full ?: thumb
    val fit = GalleryMath.fitSize(shown?.width ?: item.width, shown?.height ?: item.height, box.x, box.y)
    // the gesture blocks below live as long as the page: read the latest values, not the first composition's
    val fitNow by rememberUpdatedState(fit)
    val tapNow by rememberUpdatedState(onTap)
    val dragNow by rememberUpdatedState(onDismissDrag)
    val dragEndNow by rememberUpdatedState(onDismissEnd)
    // v2.9.17: one running zoom animation at a time; a new touch cancels it
    var zoomAnim by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun animTo(s1: Float, o1: Vec, focus: Vec) {
        zoomAnim?.cancel()
        val s0 = zoom.scale
        val o0 = zoom.offset
        zoomAnim = scope.launch {
            animate(0f, 1f, animationSpec = tween(com.ghostsensei.drive.viewer.ZoomMath.ANIM_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { t, _ ->
                val (s, ox) = com.ghostsensei.drive.viewer.ZoomMath.animFrame(s0, o0.x, s1, o1.x, focus.x, t)
                val oy = com.ghostsensei.drive.viewer.ZoomMath.animFrame(s0, o0.y, s1, o1.y, focus.y, t).second
                zoom.scale = s
                zoom.offset = Vec(ox, oy)
            }
            zoom.scale = s1; zoom.offset = o1
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = Vec(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(id) {
                detectTapGestures(
                    onTap = { tapNow() },
                    onDoubleTap = { pos ->
                        // v2.9.17: zoom in exactly at the tapped spot (out on the next double-tap); scale + offset animate
                        // together and the tapped point stays pinned under the finger for the whole animation.
                        val focus = Vec(pos.x - box.x / 2f, pos.y - box.y / 2f)
                        val (s1, o1) = GalleryMath.doubleTap(zoom.scale, zoom.offset, focus, fitNow, box)
                        animTo(s1, o1, focus)
                    },
                )
            }
            .pointerInput(id) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    zoomAnim?.cancel()
                    var pinched = false
                    var mode = 0 // 0 undecided · 1 zoom/pan · 2 swipe-down close · 3 leave it to the pager
                    var acc = Vec.Zero
                    val vt = VelocityTracker()
                    do {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        if (mode != 3) {
                            if (pressed.size >= 2) {
                                if (mode == 2) dragEndNow(0f)
                                mode = 1
                                val z = ev.calculateZoom()
                                val p = ev.calculatePan()
                                val c = ev.calculateCentroid(useCurrent = true)
                                val newS = GalleryMath.clampScale(zoom.scale * z)
                                // v2.9.17: no edge clamp mid-pinch, so the spot between the fingers stays under them; edges on release
                                zoom.offset = GalleryMath.zoomAroundFree(zoom.offset, zoom.scale, newS, Vec(c.x - box.x / 2f, c.y - box.y / 2f), Vec(p.x, p.y))
                                zoom.scale = newS
                                pinched = true
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (pressed.size == 1) {
                                val ch = pressed[0]
                                val d = ch.positionChange()
                                if (mode != 2 && zoom.zoomed) {
                                    mode = 1
                                    zoom.offset = if (pinched) zoom.offset + Vec(d.x, d.y) else GalleryMath.clampOffset(zoom.offset + Vec(d.x, d.y), fit, box, zoom.scale)
                                    if (d.x != 0f || d.y != 0f) ch.consume()
                                } else if (mode == 0) {
                                    acc += Vec(d.x, d.y)
                                    if (abs(acc.y) > slop && abs(acc.y) > abs(acc.x) * 1.3f) mode = 2
                                    else if (abs(acc.x) > slop) mode = 3
                                }
                                if (mode == 2) {
                                    vt.addPosition(ch.uptimeMillis, ch.position)
                                    dragNow(d.y)
                                    ch.consume()
                                }
                            }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (mode == 2) dragEndNow(runCatching { vt.calculateVelocity().y }.getOrDefault(0f))
                    if (mode == 1) {
                        val (s1, o1) = GalleryMath.settle(zoom.scale, zoom.offset, fitNow, box)
                        if (s1 != zoom.scale || o1 != zoom.offset) animTo(s1, o1, Vec.Zero)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (shown != null) {
            Image(
                bitmap = shown,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom.scale; scaleY = zoom.scale
                    translationX = zoom.offset.x; translationY = zoom.offset.y
                },
            )
        }
        val err = error
        when {
            err != null && full == null -> Column(
                Modifier.background(Color(0x99000000), RoundedCornerShape(16.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.BrokenImage, null, tint = Color.White, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(8.dp))
                Text(err, color = Color.White, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { retry++ }) {
                    Icon(Icons.Filled.Refresh, null, tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Retry", "Phir se", "फिर से"), color = Color.White)
                }
            }
            full == null -> Column(
                Modifier.background(if (shown != null) Color(0x66000000) else Color.Transparent, RoundedCornerShape(16.dp)).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // v2.9.8 (Kanha): a clean loading animation only — no MB / KB / % text while a photo opens
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(if (shown != null) 28.dp else 40.dp))
            }
        }
    }
}
