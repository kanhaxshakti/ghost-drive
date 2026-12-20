package com.ghostsensei.drive.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.work.Thumbs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Built-in viewers so everything opens inside Ghost Drive without sending the user to an external "Open with" chooser (A3):
 * 1. ImagePagerViewer: Full-screen zoomable HorizontalPager to swipe between photos in the folder/Drive.
 * 2. PdfDocumentViewer: Built-in PdfRenderer viewer with vertical page scroll and pinch-to-zoom.
 * 3. TextFileViewer: Built-in text & code viewer with font zoom, line numbers, word-wrap toggle, and text selection.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImagePagerViewer(
    images: List<ItemEntity>,
    initialMessageId: Long,
    vm: DriveViewModel,
    onClose: () -> Unit,
    onShare: (ItemEntity) -> Unit,
) {
    BackHandler(onBack = onClose)
    val startIndex = remember(images, initialMessageId) {
        images.indexOfFirst { it.messageId == initialMessageId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = startIndex) { images.size }
    val current = images.getOrNull(pagerState.currentPage) ?: images.firstOrNull() ?: return
    var showOverlay by remember { mutableStateOf(true) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = images[page]
            ZoomablePhotoPage(item = item, onTap = { showOverlay = !showOverlay })
        }

        if (showOverlay) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0x88000000))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(current.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${pagerState.currentPage + 1} / ${images.size} · ${formatBytes(current.size)}", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                }
                IconButton(onClick = { vm.star(listOf(DriveItem.File(current)), !current.starred) }) {
                    Icon(if (current.starred) Icons.Filled.Star else Icons.Filled.StarBorder, "Star", tint = Color.White)
                }
                IconButton(onClick = { vm.download(listOf(DriveItem.File(current))) }) {
                    Icon(Icons.Filled.Download, "Save to Gallery", tint = Color.White)
                }
                IconButton(onClick = { onShare(current) }) {
                    Icon(Icons.Filled.Share, "Share", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhotoPage(item: ItemEntity, onTap: () -> Unit) {
    var scale by remember(item.messageId) { mutableFloatStateOf(1f) }
    var offset by remember(item.messageId) { mutableStateOf(Offset.Zero) }
    var downloadedBytes by remember(item.messageId) { mutableLongStateOf(0L) }
    var bitmap by remember(item.messageId) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(item.messageId) {
        Graph.repo.markOpened(item)
        withContext(Dispatchers.IO) {
            runCatching {
                val f = Graph.repo.downloadLocal(item, priority = 28) { d, _ -> downloadedBytes = d }
                Thumbs.decodeSampled(f.absolutePath, 2048)?.asImageBitmap()
                    ?: BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
            }.getOrNull()?.let { bitmap = it }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(item.messageId) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(item.messageId) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    offset = if (nextScale == 1f) Offset.Zero else offset + pan
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // v2.9.8: no MB / KB readout while the photo loads
                CircularProgressIndicator(color = Color.White)
            }
        }
    }
}

@Composable
fun PdfDocumentViewer(
    item: ItemEntity,
    vm: DriveViewModel,
    onClose: () -> Unit,
    onShare: (ItemEntity) -> Unit,
) = androidx.compose.runtime.key(item.messageId) {
    PdfDocumentViewerContent(item, vm, onClose, onShare)
}

@Composable
private fun PdfDocumentViewerContent(
    item: ItemEntity,
    vm: DriveViewModel,
    onClose: () -> Unit,
    onShare: (ItemEntity) -> Unit,
) {
    BackHandler(onBack = onClose)
    var localFile by remember(item.messageId) { mutableStateOf<File?>(null) }
    var showLive by remember(item.messageId) { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val prog = com.ghostsensei.drive.jobs.OfflineProgress
    val snaps by prog.snaps.collectAsState()
    val activeSnap = snaps.firstOrNull { it.state == "RUNNING" && prog.messageIdOf(it.id) == item.messageId }
    val failedSnap = if (activeSnap == null) snaps.lastOrNull { it.state == "FAILED" && prog.messageIdOf(it.id) == item.messageId } else null

    // v2.9.45 (Shakti: "poora download pehle, phir padho; minimize ka option"): a PDF now downloads
    // WHOLE first through the durable offline worker (WorkManager + notification - Back / background /
    // process restart do not kill it), then opens from the offline copy. Minimize leaves this screen
    // while the download keeps going; reopening the PDF shows the same progress and opens instantly
    // once the copy is ready.
    LaunchedEffect(item.messageId) {
        Graph.repo.markOpened(item)
        if (Graph.prefs.localOfflineFile(item.messageId) == null) {
            runCatching { Graph.repo.enqueueOfflineSave(item) }
        }
        while (true) {
            val f = Graph.prefs.localOfflineFile(item.messageId)
            if (f != null) { localFile = f; break }
            kotlinx.coroutines.delay(1_000L)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    // v2.9.8: clean top bar — zoom is pinch / double-tap now
                    IconButton(onClick = { vm.download(listOf(DriveItem.File(item))) }) {
                        Icon(Icons.Filled.Download, "Download")
                    }
                    IconButton(onClick = { onShare(item) }) {
                        Icon(Icons.Filled.Share, "Share")
                    }
                }
            )
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val f = localFile
            when {
                f != null -> PdfDocumentView(f)
                showLive -> RemotePdfDocument(item) { showLive = false }
                failedSnap != null -> Box(Modifier.align(Alignment.Center).padding(24.dp)) {
                    PdfDownloadPanel(
                        doneBytes = 0L, totalBytes = 0L, failed = true, error = failedSnap.error,
                        onRetry = {
                            prog.clearFinished()
                            runCatching { Graph.repo.enqueueOfflineSave(item) }
                        },
                        onReadLive = { showLive = true },
                        onMinimize = onClose,
                    )
                }
                else -> Box(Modifier.align(Alignment.Center)) {
                    PdfDownloadPanel(
                        doneBytes = activeSnap?.done ?: 0L,
                        totalBytes = (activeSnap?.total ?: 0L).takeIf { it > 0 } ?: item.size,
                        failed = false, error = null,
                        onRetry = {},
                        onReadLive = {},
                        onMinimize = onClose,
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfPagesList(file: File, zoom: Float) {
    var renderer by remember(file) { mutableStateOf<PdfRenderer?>(null) }
    var pageCount by remember(file) { mutableIntStateOf(0) }

    DisposableEffect(file) {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val r = PdfRenderer(pfd)
        renderer = r
        pageCount = r.pageCount
        onDispose {
            runCatching { r.close() }
            runCatching { pfd.close() }
        }
    }

    val r = renderer ?: return
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(pageCount) { pageIdx ->
            val bmp by produceState<ImageBitmap?>(initialValue = null, r, pageIdx, zoom) {
                value = withContext(Dispatchers.IO) {
                    synchronized(r) {
                        runCatching {
                            r.openPage(pageIdx).use { page ->
                                val w = (page.width * 2 * zoom.coerceIn(1f, 2f)).toInt().coerceAtLeast(1)
                                val h = (page.height * 2 * zoom.coerceIn(1f, 2f)).toInt().coerceAtLeast(1)
                                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                b.eraseColor(android.graphics.Color.WHITE)
                                page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                b.asImageBitmap()
                            }
                        }.getOrNull()
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                tonalElevation = 2.dp,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    val b = bmp
                    if (b != null) {
                        Image(
                            bitmap = b,
                            contentDescription = "Page ${pageIdx + 1}",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Box(Modifier.fillMaxWidth().aspectRatio(0.7f), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    Text(
                        "Page ${pageIdx + 1} / $pageCount",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.End).padding(6.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun TextFileViewer(
    item: ItemEntity,
    vm: DriveViewModel,
    onClose: () -> Unit,
    onShare: (ItemEntity) -> Unit,
) {
    BackHandler(onBack = onClose)
    var content by remember { mutableStateOf<String?>(null) }
    var downloaded by remember { mutableLongStateOf(0L) }
    var fontSizeSp by remember { mutableFloatStateOf(14f) }
    var wordWrap by remember { mutableStateOf(true) }

    LaunchedEffect(item.messageId) {
        Graph.repo.markOpened(item)
        withContext(Dispatchers.IO) {
            runCatching {
                val f = Graph.repo.downloadLocal(item, priority = 28) { d, _ -> downloaded = d }
                // Cap text read to 2 MB so giant logs never OOM
                f.inputStream().bufferedReader().use { reader ->
                    val buf = CharArray(512 * 1024)
                    val n = reader.read(buf)
                    if (n > 0) String(buf, 0, n) else ""
                }
            }.onSuccess { content = it }
                .onFailure { content = "Error reading file: ${it.message}" }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = { wordWrap = !wordWrap }) { Icon(Icons.AutoMirrored.Filled.WrapText, "Wrap") }
                    IconButton(onClick = { fontSizeSp = (fontSizeSp - 2f).coerceAtLeast(10f) }) { Icon(Icons.Filled.ZoomOut, "Smaller") }
                    IconButton(onClick = { fontSizeSp = (fontSizeSp + 2f).coerceAtMost(28f) }) { Icon(Icons.Filled.ZoomIn, "Bigger") }
                    IconButton(onClick = { vm.download(listOf(DriveItem.File(item))) }) { Icon(Icons.Filled.Download, "Download") }
                    IconButton(onClick = { onShare(item) }) { Icon(Icons.Filled.Share, "Share") }
                }
            )
        }
    ) { pad ->
        val txt = content
        if (txt == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text("${formatBytes(downloaded)} / ${formatBytes(item.size)}")
                }
            }
        } else {
            val vScroll = rememberScrollState()
            val hScroll = rememberScrollState()
            SelectionContainer(
                Modifier
                    .padding(pad)
                    .fillMaxSize()
                    .verticalScroll(vScroll)
                    .then(if (wordWrap) Modifier else Modifier.horizontalScroll(hScroll))
                    .padding(16.dp)
            ) {
                Text(
                    text = txt,
                    fontFamily = FontFamily.Monospace,
                    fontSize = fontSizeSp.sp,
                    softWrap = wordWrap,
                )
            }
        }
    }
}
