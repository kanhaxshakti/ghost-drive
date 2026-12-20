package com.ghostsensei.drive.viewer

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.ui.geometry.isSpecified

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.PlaybackGate
import com.ghostsensei.drive.ai.PlayerBus
import com.ghostsensei.drive.ai.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** v2.9.8 PDF viewer maths (pure, tested in PdfZoomTest). */
object PdfZoom {
    const val MIN = 1f
    const val MAX = 5f
    const val DOUBLE_TAP = 2.5f

    /** Render bucket for a zoom level, so text is re-rendered sharp when zoomed (1x, 2x, 3x). */
    fun bucket(scale: Float): Int = when { scale < 1.5f -> 1; scale < 2.5f -> 2; else -> 3 }

    /** Bitmap width for a page: viewport × bucket, capped so a page never takes too much memory. */
    fun renderWidth(viewportPx: Int, scale: Float, cap: Int = 2600): Int = (viewportPx * bucket(scale)).coerceIn(1, cap)

    /** Horizontal pan limit at [scale] for a viewport [w] wide (scaled around the centre). */
    fun clampX(x: Float, scale: Float, w: Float): Float { val m = (w * (scale - 1f) / 2f).coerceAtLeast(0f); return x.coerceIn(-m, m) }

    fun toggle(scale: Float): Float = if (scale > 1.05f) MIN else DOUBLE_TAP

    /** "3" → page index 2 when it exists. */
    fun parsePage(input: String, count: Int): Int? = input.trim().toIntOrNull()?.takeIf { it in 1..count }?.minus(1)

    /**
     * v2.9.45 (Shakti: "page counter thik karo"): the current page is the one covering the viewport's
     * vertical MIDDLE — the page actually being read. A tall page whose last pixels sit at the top edge
     * used to keep the counter on the PREVIOUS page the whole time, and one-pixel slivers made it jump;
     * the fallback is the first visible item when the middle covers a gap.
     */
    fun currentPage(indices: IntArray, offsets: IntArray, sizes: IntArray, vpStart: Int, vpEnd: Int, fallbackIndex: Int, pageCount: Int): Int {
        val mid = (vpStart + vpEnd) / 2
        for (i in indices.indices) {
            if (offsets[i] <= mid && offsets[i] + sizes[i] > mid) return (indices[i] + 1).coerceIn(1, pageCount.coerceAtLeast(1))
        }
        return (fallbackIndex + 1).coerceIn(1, pageCount.coerceAtLeast(1))
    }
}

/**
 * Disk-backed page bitmap cache complementing the in-memory [PdfPageCache] so rendered pages in the
 * `[-5, +10]` sliding window survive memory pressure during fast manga-style scrolling.
 */
private class PdfDiskPageCache(baseDir: File) {
    private val dir = File(baseDir, "pdf_page_cache/${java.util.UUID.randomUUID()}").apply { mkdirs() }

    fun get(pageIdx: Int, width: Int): Bitmap? = runCatching {
        val f = File(dir, "p_${pageIdx}_$width.png")
        if (f.isFile && f.length() > 0L) BitmapFactory.decodeFile(f.absolutePath) else null
    }.getOrNull()

    fun put(pageIdx: Int, width: Int, bitmap: Bitmap) {
        runCatching {
            val f = File(dir, "p_${pageIdx}_$width.png")
            if (!f.exists()) {
                val tmp = File.createTempFile("page-", ".part", dir)
                try {
                    val ok = tmp.outputStream().buffered().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
                    if (ok) tmp.renameTo(f)
                } finally { tmp.delete() }
                var bytes = dir.listFiles()?.sumOf { it.length() } ?: 0L
                for (old in dir.listFiles().orEmpty().sortedBy { it.lastModified() }) {
                    if (bytes <= 120L * 1024 * 1024) break
                    val size = old.length()
                    if (old.delete()) bytes -= size
                }
            }
        }
    }

    fun clear() {
        runCatching { dir.deleteRecursively() }
    }
}

/**
 * Fetches or renders one page bitmap from the two-level (memory + disk) sliding-window cache.
 * [PdfRenderer] allows one open page at a time.
 */
private fun cachedPage(
    cache: PdfPageCache<Pair<Int, Int>, Bitmap>,
    diskCache: PdfDiskPageCache?,
    r: PdfRenderer,
    idx: Int,
    w: Int,
    readIsHealthy: () -> Boolean,
    onDims: (PdfPageDims) -> Unit = {},
): Bitmap? {
    if (!readIsHealthy()) return null
    cache.get(idx to w)?.let { hit -> onDims(PdfPageDims(1f, hit.height.toFloat() / hit.width.coerceAtLeast(1))); return hit }
    diskCache?.get(idx, w)?.let { fromDisk ->
        cache.put(idx to w, fromDisk)
        onDims(PdfPageDims(1f, fromDisk.height.toFloat() / fromDisk.width.coerceAtLeast(1)))
        return fromDisk
    }
    val rendered = synchronized(r) { renderPage(r, idx, w) } ?: return null
    val (b, dims) = rendered
    if (!readIsHealthy()) { b.recycle(); return null }
    onDims(dims)
    cache.put(idx to w, b)
    diskCache?.put(idx, w, b)
    return b
}

private fun renderPage(r: PdfRenderer, idx: Int, w: Int): Pair<Bitmap, PdfPageDims>? = runCatching {
    r.openPage(idx).use { page ->
        val dims = PdfPageDims(page.width.toFloat().coerceAtLeast(1f), page.height.toFloat().coerceAtLeast(1f))
        val h = (w.toFloat() * dims.ratio).toInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(android.graphics.Color.WHITE)
        page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        b to dims
    }
}.getOrNull()

@Composable
fun PdfDocumentView(file: File) = PdfDocumentView(
    key = file,
    openDescriptor = { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) },
    parseGeometry = { count ->
        withContext(Dispatchers.IO) {
            val parsed = runCatching {
                java.io.RandomAccessFile(file, "r").use { raf ->
                    PdfBoxParser.parse({ off, len -> readFully(raf, off, len) }, raf.length(), count) { coroutineContext.isActive }
                }
            }.getOrNull()
            // Local file the parser cannot read (encrypted/damaged): PdfRenderer's own page metadata is
            // cheap here (bytes already on disk) and gives TRUE displayed sizes without rendering.
            if (parsed == null) measureWithRenderer(file, count) else parsed
        }
    },
)

/** True displayed dims for every page via PdfRenderer.openPage metadata (no rendering). Local files only. */
private fun measureWithRenderer(file: File, expected: Int): List<PdfPageDims>? = runCatching {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
        PdfRenderer(pfd).use { r ->
            if (r.pageCount != expected) return null
            (0 until r.pageCount).map { i ->
                r.openPage(i).use { pg -> PdfPageDims(pg.width.toFloat().coerceAtLeast(1f), pg.height.toFloat().coerceAtLeast(1f)) }
            }
        }
    }
}.getOrNull()

private fun readFully(raf: java.io.RandomAccessFile, off: Long, len: Int): ByteArray {
    if (off < 0 || off >= raf.length()) return ByteArray(0)
    val buf = ByteArray(minOf(len.toLong(), raf.length() - off).toInt())
    raf.seek(off)
    var n = 0
    while (n < buf.size) { val k = raf.read(buf, n, buf.size - n); if (k <= 0) break; n += k }
    return if (n == buf.size) buf else buf.copyOf(n)
}

@Composable
internal fun PdfDocumentView(
    key: Any,
    openDescriptor: () -> ParcelFileDescriptor,
    onOpenError: (String) -> Unit = {},
    interruptPending: () -> Unit = {},
    readIsHealthy: () -> Boolean = { true },
    diagnostics: PdfDiagnostics? = null,
    parseGeometry: (suspend (pageCount: Int) -> List<PdfPageDims>?)? = null,
) = androidx.compose.runtime.key(key) {
    PdfDocumentContent(key, openDescriptor, onOpenError, interruptPending, readIsHealthy, diagnostics, parseGeometry)
}

@Composable
private fun PdfDocumentContent(
    key: Any,
    openDescriptor: () -> ParcelFileDescriptor,
    onOpenError: (String) -> Unit,
    interruptPending: () -> Unit,
    readIsHealthy: () -> Boolean,
    diagnostics: PdfDiagnostics?,
    parseGeometry: (suspend (Int) -> List<PdfPageDims>?)?,
) {
    val context = LocalContext.current
    val renderGate = remember(key) { Mutex() }
    // PdfRenderer may read a remote index in its constructor. Never construct it on the UI thread.
    val result by produceState<Result<Pair<PdfRenderer, Int>>?>(null, key) {
        var opened: PdfRenderer? = null
        try {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val fd = openDescriptor()
                    try {
                        diagnostics?.record(PdfDiagnostics.Stage.RENDERER_OPEN)
                        val renderer = PdfRenderer(fd).also { opened = it }
                        if (!readIsHealthy()) throw java.io.IOException("PDF source read failed; retry live pages")
                        diagnostics?.record(PdfDiagnostics.Stage.PAGE_COUNT)
                        val count = renderer.pageCount
                        diagnostics?.record(PdfDiagnostics.Stage.READY)
                        renderer to count
                    }
                    catch (e: Exception) { diagnostics?.failure(PdfDiagnostics.Stage.FAILED, e); fd.close(); throw e }
                }
            }
            awaitCancellation()
        } finally {
            interruptPending()
            withContext(NonCancellable + Dispatchers.IO) {
                opened?.let { renderer -> renderGate.withLock { runCatching { renderer.close() } } }
            }
        }
    }
    val openError = result?.exceptionOrNull()?.let { it.message ?: "PDF error" }
    LaunchedEffect(key, openError) { if (openError != null) onOpenError(openError) }
    openError?.let { Text("PDF open error: $it", modifier = Modifier.padding(24.dp)); return }
    val r = result?.getOrNull()?.first
    if (r == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PdfLoading() }; return }
    val pageCount = result?.getOrNull()?.second ?: 0
    val cache = remember(key) { PdfPageCache<Pair<Int, Int>, Bitmap>(PdfPrefetch.CACHE_BYTES) { it.allocationByteCount.toLong() } }
    val diskCache = remember(key) { runCatching { PdfDiskPageCache(context.cacheDir) }.getOrNull() }
    DisposableEffect(diskCache) { onDispose { diskCache?.clear() } }
    // True page geometry: slots reserve their real height before rendering (no fixed-ratio placeholder).
    val geometry = remember(key, pageCount) { PdfPageGeometry(pageCount) }
    val pageStates = remember(key) { PdfPageStates() }
    var geomTick by remember(key) { mutableIntStateOf(0) }
    var stateTick by remember(key) { mutableIntStateOf(0) }
    var retryTick by remember(key) { mutableIntStateOf(0) }
    var firstRendered by remember(key) { mutableStateOf(false) }
    // Parse the document's own page tree once the first page is on screen (never delaying first paint).
    LaunchedEffect(r, pageCount, firstRendered) {
        if (!firstRendered || parseGeometry == null || pageCount <= 0) return@LaunchedEffect
        val dims = parseGeometry.invoke(pageCount) ?: return@LaunchedEffect
        if (dims.size == pageCount) { geometry.seedAll(dims); geomTick++ }
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var zoomAnim by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var jump by remember { mutableStateOf(false) }
    val current by remember { derivedStateOf {
        val li = list.layoutInfo
        val vis = li.visibleItemsInfo
        PdfZoom.currentPage(
            IntArray(vis.size) { vis[it].index },
            IntArray(vis.size) { vis[it].offset },
            IntArray(vis.size) { vis[it].size },
            li.viewportStartOffset,
            li.viewportEndOffset,
            list.firstVisibleItemIndex,
            pageCount,
        )
    } }
    val visiblePages by remember { derivedStateOf {
        list.layoutInfo.visibleItemsInfo.map { it.index }.ifEmpty { listOf((current - 1).coerceAtLeast(0)) }
    } }
    var cacheVersion by remember(key) { mutableIntStateOf(0) }
    val bucket = PdfZoom.bucket(scale)
    val bg = MaterialTheme.colorScheme.background.copy(alpha = 1f)

    BoxWithConstraints(Modifier.fillMaxSize().background(bg)) {
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }
        val pw = PdfZoom.renderWidth(wPx.toInt(), scale)
        val (aheadRadius, behindRadius) = PdfPrefetch.slidingRadiiFor(bucket)
        var visibleFrames by remember(r, pw) { mutableStateOf<Map<Int, ImageBitmap>>(emptyMap()) }
        DisposableEffect(r, pw, visiblePages) { onDispose { interruptPending() } }
        // Sliding-window worker: visible pages first, then exactly +5 ahead / -5 behind, one page at a
        // time (single mutex) so downloads/renders never fan out. A failed page is retried ONLY as that
        // page (bounded, backoff, retried again when it becomes visible) - the document is never reloaded
        // for a single bad page.
        LaunchedEffect(r, pw, visiblePages, aheadRadius, behindRadius, retryTick) {
            visibleFrames = visibleFrames.filterKeys { it in visiblePages }
            cache.trimOutsideWindow { (pageIdx, width) ->
                width == pw && PdfPrefetch.inSlidingWindow(pageIdx, visiblePages, aheadRadius, behindRadius)
            }
            for (idx in PdfPrefetch.prioritizedSlidingWindow(visiblePages, pageCount, aheadRadius, behindRadius)) {
                currentCoroutineContext().ensureActive()
                val visible = idx in visiblePages
                if (!visible && !PlaybackGate.backgroundMayDownload(PlayerBus.openItemId)) continue
                if (!pageStates.shouldRender(idx, cache.contains(idx to pw))) continue
                if (!pageStates.beginLoad(idx)) {
                    // READY or LOADING. A READY page whose bitmap later left every cache must render
                    // again (memory pressure evicts pages the state machine still considers done).
                    if (pageStates.phaseOf(idx).phase != PdfPageStates.Phase.READY || cache.contains(idx to pw)) continue
                    pageStates.manualRetry(idx)
                    if (!pageStates.beginLoad(idx)) continue
                }
                pageStates.withLoadCleanup(idx, onAbandoned = { retryTick++; stateTick++; cacheVersion++ }) {
                    val bitmap = renderGate.withLock {
                        runInterruptible(Dispatchers.IO) {
                            diagnostics?.record(PdfDiagnostics.Stage.PAGE_RENDER)
                            cachedPage(cache, diskCache, r, idx, pw, readIsHealthy, onDims = { dims ->
                                val above = idx < list.firstVisibleItemIndex
                                val delta = geometry.recordAndDelta(idx, dims.ratio, wPx, above)
                                if (delta != 0f) scope.launch { list.dispatchRawDelta(delta) }
                                geomTick++
                            })
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    if (bitmap != null) {
                        pageStates.markReady(idx)
                        firstRendered = true
                        if (visible) visibleFrames = visibleFrames + (idx to bitmap.asImageBitmap())
                        cacheVersion++
                    } else {
                        val entry = pageStates.markFailed(idx)
                        diagnostics?.failure(PdfDiagnostics.Stage.FAILED, java.io.IOException("PDF page ${idx + 1} read or render failed"))
                        // Bounded automatic retry of THIS page only while it stays visible; after the budget
                        // is spent the slot shows an in-place manual retry instead of any document reload.
                        if (visible && pageStates.autoRetryAllowed(idx) && readIsHealthy()) {
                            try { kotlinx.coroutines.delay(PdfPageStates.backoffFor(entry.failures)) } catch (ce: kotlinx.coroutines.CancellationException) { throw ce }
                            retryTick++
                        }
                    }
                    stateTick++
                }
            }
        }
        PdfContinuousPages(
            pageCount = pageCount,
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { p ->
                        val target = PdfZoom.toggle(scale)
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        zoomAnim?.cancel()
                        zoomAnim = scope.launch {
                            androidx.compose.animation.core.animate(scale, target, animationSpec = androidx.compose.animation.core.tween(ZoomMath.ANIM_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { v, _ ->
                                val s0 = scale
                                offsetX = ZoomMath.pdfHorizontal(offsetX, s0, v, p.x, 0f, w)
                                offsetY = ZoomMath.pdfVertical(offsetY, s0, v, p.y, 0f, h) { d -> list.dispatchRawDelta(d) }
                                scale = v
                            }
                            if (target <= PdfZoom.MIN) { scale = 1f; offsetX = 0f; offsetY = 0f }
                        }
                    })
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        zoomAnim?.cancel()
                        do {
                            val event = awaitPointerEvent()
                            val fingers = event.changes.count { it.pressed }
                            if (fingers >= 2 || scale > 1.01f) {
                                val z = if (fingers >= 2) event.calculateZoom() else 1f
                                val pan = event.calculatePan()
                                val c = event.calculateCentroid(useCurrent = false)
                                val s0 = scale
                                val ns = ZoomMath.clampScale(s0 * z, PdfZoom.MIN, PdfZoom.MAX)
                                val w = size.width.toFloat(); val h = size.height.toFloat()
                                val fx = if (c.isSpecified) c.x else w / 2f
                                val fy = if (c.isSpecified) c.y else h / 2f
                                offsetX = ZoomMath.pdfHorizontal(offsetX, s0, ns, fx, pan.x, w)
                                offsetY = ZoomMath.pdfVertical(offsetY, s0, ns, fy, pan.y, h) { d -> list.dispatchRawDelta(d) }
                                scale = ns
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (scale < 1.02f) { scale = 1f; offsetX = 0f; offsetY = 0f }
                    }
                }
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                    transformOrigin = TransformOrigin(0f, 0f)
                },
        ) { idx ->
                val bmp = visibleFrames[idx] ?: remember(r, idx, pw, cacheVersion) { cache.get(idx to pw)?.asImageBitmap() }
                    val b = bmp
                    if (b != null) Image(b, "Page ${idx + 1}", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                    else {
                        // Slots reserve the page's TRUE height (parsed from the document or measured at
                        // render). Never a fabricated ratio: while a page's size is genuinely unknown
                        // (parse still running, or a remote document that defies structural parsing) the
                        // slot is an explicitly marked square "pending" placeholder; the true height lands
                        // via geomTick and above-viewport corrections are scroll-compensated.
                        geomTick.let { }
                        stateTick.let { }
                        val ratio = geometry.ratio(idx)
                        val phase = pageStates.phaseOf(idx)
                        Box(Modifier.fillMaxWidth().aspectRatio(ratio ?: 1f), contentAlignment = Alignment.Center) {
                            if (phase.phase == PdfPageStates.Phase.FAILED && !pageStates.autoRetryAllowed(idx)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(tr("Page ${idx + 1} could not load", "Page ${idx + 1} load nahi hua", "पेज ${idx + 1} लोड नहीं हुआ"))
                                    TextButton(onClick = { pageStates.manualRetry(idx); retryTick++ }) { Text(tr("Retry", "Retry", "फिर कोशिश करें")) }
                                }
                            } else if (ratio == null) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    PdfLoading()
                                    Text("Page ${idx + 1}", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                                }
                            } else PdfLoading()
                        }
                    }
        }
        // "3 / 20" — tap to jump to a page
        Text(
            "$current / $pageCount",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                .clip(RoundedCornerShape(50)).background(Color(0xAA000000)).clickable { jump = true }
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
    if (jump) {
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { jump = false },
            title = { Text(tr("Go to page", "Page pe jao", "पेज पर जाएँ")) },
            text = {
                OutlinedTextField(input, { s -> input = s.filter { it.isDigit() }.take(5) }, singleLine = true,
                    label = { Text("1 – $pageCount") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = {
                TextButton(onClick = {
                    PdfZoom.parsePage(input, pageCount)?.let { p -> scope.launch { list.scrollToItem(p) } }
                    jump = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { jump = false }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
        )
    }
}
