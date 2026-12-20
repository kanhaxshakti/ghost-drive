package com.ghostsensei.drive.edit.photo

import android.graphics.Bitmap
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.edit.ImageOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the editor opens: a drive photo, or a photo picked on the phone (its result goes to [folderId], null = My Drive). */
sealed interface PhotoSource {
    val name: String
    data class Drive(val item: ItemEntity) : PhotoSource { override val name: String get() = item.name }
    data class Phone(val uri: Uri, override val name: String, val folderId: String? = null) : PhotoSource
}

private enum class Tool { CROP, FILTER, ADJUST, TEXT, STICKER, DRAW, BLUR, FRAME, BG }

private val Panel = Color(0xFF111218)
// v2.9.50 (Shakti, Nov 20: "blue select kiya phir bhi purple aa raha hai"): the editor's selected-control accent was a
// hardcoded violet that ignored the app's chosen accent (Settings → Appearance). Every composable below now takes
// MaterialTheme.colorScheme.primary as `Accent`, so selected tools/filters/tiles match the user's theme colour.
private val Swatches = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF00C7BE, 0xFF0A84FF, 0xFF5E5CE6,
    0xFFBF5AF2, 0xFFFF2D55, 0xFFF5E6C8, 0xFF8E8E93, 0xFFD4AF37,
).map { it.toInt() }

private fun newId() = System.nanoTime()

@Composable
fun PhotoEditorScreen(item: ItemEntity, onClose: () -> Unit, toast: (String) -> Unit, initialTool: String? = null) =
    PhotoEditorScreen(PhotoSource.Drive(item), onClose, toast, initialTool)

@Composable
fun PhotoEditorScreen(source: PhotoSource, onClose: () -> Unit, toast: (String) -> Unit, initialTool: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sourceAccount=remember(source){com.ghostsensei.drive.data.Accounts.activeId(context)}
    val sourceRepo=remember(source){Graph.repo}
    fun requireSourceAccount(){check(com.ghostsensei.drive.data.Accounts.activeId(context)==sourceAccount && Graph.repo===sourceRepo){"Account changed. Reopen this photo in its original account."}}
    val Accent = MaterialTheme.colorScheme.primary // v2.9.50: theme accent, not the old hardcoded violet

    // ── loading ──
    var srcFile by remember { mutableStateOf<File?>(null) }
    // v2.9.53 (Shakti, Nov 21: AI "Apply" session mein wapas daale, save sirf Export se): after an AI tool
    // applies into the session, this is the new full-quality base for previews, more AI runs and Export.
    var aiBaseFile by remember { mutableStateOf<File?>(null) }
    var aiPending by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    val generation=remember { PhotoSessionGeneration() }
    val privateSessionFiles=remember { mutableSetOf<File>() }
    var cutoutPath by remember { mutableStateOf<String?>(null) }
    var srcPrev by remember { mutableStateOf<Bitmap?>(null) }
    var origSize by remember { mutableStateOf(0 to 0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loadProgress by remember { mutableFloatStateOf(-1f) }
    var enhance by remember { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(source) {
        runCatching {
            when (source) {
                is PhotoSource.Drive -> {
                    requireSourceAccount()
                    val f = sourceRepo.downloadLocal(source.item, priority = 24) { d, t -> if (t > 0) loadProgress = d.toFloat() / t }
                    requireSourceAccount()
                    srcFile = f
                    withContext(Dispatchers.Default) { PhotoRenderer.fileSize(f) to PhotoRenderer.loadFile(f, PREVIEW_SIDE) }
                }
                is PhotoSource.Phone -> withContext(Dispatchers.IO) { PhotoRenderer.uriSize(context, source.uri) to PhotoRenderer.loadUri(context, source.uri, PREVIEW_SIDE) }
            }
        }.onSuccess { (size, bmp) ->
            if (bmp == null) loadError = tr("Can't read this image", "Ye photo khul nahi rahi", "यह फ़ोटो खुल नहीं रही")
            else {
                origSize = if (size.first > 0) size else bmp.width to bmp.height
                srcPrev = bmp
                enhance = withContext(Dispatchers.Default) { AutoLevels.matrix(PhotoRenderer.histogram(bmp)) }
            }
        }.onFailure { loadError = it.message ?: tr("Download failed", "Download nahi hua", "डाउनलोड नहीं हुआ") }
    }

    // background removal
    var cutoutPrev by remember { mutableStateOf<Bitmap?>(null) }
    var bgPicPrev by remember { mutableStateOf<Bitmap?>(null) }
    var bgPicUri by remember { mutableStateOf<Uri?>(null) }
    var bgError by remember { mutableStateOf<String?>(null) }
    // ── state + history + live slider redraw tick ──
    var history by remember { mutableStateOf(UndoStack(PhotoSessionSnapshot())) }
    var st by remember { mutableStateOf(PhotoEditState()) }
    var histVer by remember { mutableIntStateOf(0) }
    var redrawTick by remember { mutableIntStateOf(0) }
    var pixelDrag by remember { mutableStateOf(false) }
    fun commit(next: PhotoEditState = st) { pixelDrag = false; st = next; redrawTick++; if (history.push(PhotoSessionSnapshot(next,aiBaseFile?.absolutePath,cutoutPath,bgPicUri?.toString()))) histVer++ }
    fun live(next: PhotoEditState) {
        if (pixelPart(next.adjust) != pixelPart(st.adjust)) pixelDrag = true
        st = next
        redrawTick++
    }
    suspend fun restore(snapshot:PhotoSessionSnapshot) {
        val token=generation.begin();restoring=true
        try {
            val file=snapshot.basePath?.let{File(it)} ?: srcFile
            val loaded=withContext(Dispatchers.IO) {
                val bitmap=if(file!=null)PhotoRenderer.loadFile(file,PREVIEW_SIDE) else (source as? PhotoSource.Phone)?.let{PhotoRenderer.loadUri(context,it.uri,PREVIEW_SIDE)}
                val dimensions=if(file!=null)PhotoRenderer.fileSize(file) else (source as? PhotoSource.Phone)?.let{PhotoRenderer.uriSize(context,it.uri)} ?: (0 to 0)
                val mask=snapshot.cutoutPath?.let{PhotoRenderer.loadFile(File(it),PREVIEW_SIDE)}
                val picture=snapshot.backgroundUri?.let{PhotoRenderer.loadUri(context,Uri.parse(it),PREVIEW_SIDE)}
                arrayOf(bitmap,dimensions,mask,picture)
            }
            val bmp=loaded[0] as? Bitmap ?: throw java.io.IOException("Can't read the session image")
            val levels=withContext(Dispatchers.Default){AutoLevels.matrix(PhotoRenderer.histogram(bmp))}
            if(generation.current(token)) {
                aiBaseFile=snapshot.basePath?.let{File(it)};cutoutPath=snapshot.cutoutPath
                srcPrev=bmp;origSize=loaded[1] as Pair<Int,Int>;cutoutPrev=loaded[2] as? Bitmap;bgPicPrev=loaded[3] as? Bitmap;bgPicUri=snapshot.backgroundUri?.let{Uri.parse(it)}
                enhance=levels;st=snapshot.edit;histVer++;redrawTick++
            }
        } finally {if(generation.current(token))restoring=false}
    }
    fun undo() { if(restoring || aiPending)return;scope.launch{runCatching{restore(history.undo())}.onFailure{history.redo();toast(it.message ?: "Undo failed")}} }
    fun redo() { if(restoring || aiPending)return;scope.launch{runCatching{restore(history.redo())}.onFailure{history.undo();toast(it.message ?: "Redo failed")}} }
    val dirty = histVer >= 0 && (history.present != PhotoSessionSnapshot() || aiPending)

    var tool by remember { mutableStateOf(initialTool?.uppercase()?.let { s -> Tool.entries.firstOrNull { it.name == s } } ?: Tool.CROP) }
    var comparing by remember { mutableStateOf(false) }
    var selectedId by remember { mutableLongStateOf(0L) }
    var busy by remember { mutableStateOf<String?>(null) }
    var busyFrac by remember { mutableFloatStateOf(-1f) }
    var askDiscard by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf<TextLayer?>(null) }
    var memeDialog by remember { mutableStateOf(false) }
    var wmDialog by remember { mutableStateOf(false) }
    var showCollage by remember { mutableStateOf(false) }
    var batchSpec by remember { mutableStateOf<WatermarkSpec?>(null) }

    // tool settings (not part of the undo history)
    var brushColor by remember { mutableIntStateOf(Swatches[2]) }
    var brushSize by remember { mutableFloatStateOf(0.02f) }
    var brushOpacity by remember { mutableFloatStateOf(1f) }
    var eraser by remember { mutableStateOf(false) }
    var blurPixelate by remember { mutableStateOf(false) }
    var blurRect by remember { mutableStateOf(false) }
    var blurSize by remember { mutableFloatStateOf(0.06f) }
    var blurStrength by remember { mutableFloatStateOf(0.6f) }
    val draft = remember { mutableStateListOf<Float>() }
    var draftRect by remember { mutableStateOf<NRect?>(null) }

    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val b = withContext(Dispatchers.IO) { PhotoRenderer.loadUri(context, uri, PREVIEW_SIDE) }
            if (b == null) toast(tr("Can't read that photo", "Wo photo khul nahi rahi", "वह फ़ोटो खुल नहीं रही"))
            else { bgPicPrev = b; bgPicUri = uri; commit(st.copy(bg = BgMode.Picture(uri.toString()))) }
        }
    }

    val pickBatch = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val spec = batchSpec
        if (uris.isNullOrEmpty() || spec == null) return@rememberLauncherForActivityResult
        busy = tr("Adding watermark…", "Watermark lag raha hai…", "वॉटरमार्क लग रहा है…"); busyFrac = 0f
        scope.launch {
            val n = runCatching {
                batchWatermark(context, uris, spec, when (source) { is PhotoSource.Drive -> source.item.folderId; is PhotoSource.Phone -> source.folderId }) { i, t ->
                    busyFrac = if (t > 0) i.toFloat() / t else -1f
                }
            }.getOrDefault(0)
            busy = null
            toast(tr("$n photos watermarked, uploading to Drive", "$n photos pe watermark lag gaya, Drive pe upload ho rahi hain", "$n फ़ोटो पर वॉटरमार्क लग गया, ड्राइव पर अपलोड हो रही हैं"))
        }
    }

    fun close() { if (busy != null || restoring) return; if (dirty) askDiscard = true else onClose() }
    BackHandler { if (textDialog != null) textDialog = null else if (showSave) showSave = false else close() }

    val cropMode = tool == Tool.CROP
    var geoBmp by remember { mutableStateOf<Bitmap?>(null) }
    var stageBmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(Unit) {
        snapshotFlow {
            val crop = tool == Tool.CROP
            GeoKey(srcPrev, cutoutPrev, bgPicPrev, if (st.bg is BgMode.Picture && bgPicPrev == null) BgMode.Keep else st.bg,
                st.rotation, st.flipH, st.flipV, if (crop) 0f else st.straighten, if (crop) null else st.crop)
        }.conflate().collectLatest { k ->
            val s = k.src ?: return@collectLatest
            val out = withContext(Dispatchers.Default) {
                runCatching {
                    val bg = PhotoRenderer.background(s, k.cutout, k.bg, k.pic)
                    PhotoRenderer.geometry(bg, PhotoEditState(rotation = k.rotation, flipH = k.flipH, flipV = k.flipV, straighten = k.straighten, crop = k.crop ?: NRect.FULL), applyCrop = k.crop != null)
                }.getOrNull()
            }
            if (out != null) { geoBmp = out; if (stageBmp == null) stageBmp = out }
        }
    }
    val proxyCache = remember { arrayOfNulls<Bitmap>(2) }
    LaunchedEffect(Unit) {
        snapshotFlow {
            StageKey(geoBmp, pixelPart(st.adjust), if (tool == Tool.CROP) emptyList() else st.layers.filterIsInstance<RegionLayer>(), pixelDrag)
        }.conflate().collectLatest { k ->
            val g = k.geo ?: return@collectLatest
            val out = withContext(Dispatchers.Default) {
                runCatching {
                    val src = if (k.drag && max(g.width, g.height) > PROXY_SIDE) {
                        if (proxyCache[0] !== g) { proxyCache[1] = PhotoRenderer.scaleToMax(g, PROXY_SIDE); proxyCache[0] = g }
                        proxyCache[1] ?: g
                    } else g
                    PhotoRenderer.pixels(src, PhotoEditState(adjust = k.adjust), k.regions)
                }.getOrNull()
            }
            if (out != null) { stageBmp = out; redrawTick++ }
        }
    }
    val matrix = remember(st.filter, st.filterIntensity, st.adjust, st.autoEnhance, enhance, redrawTick) { st.colorMatrix(enhance) }
    var thumb by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(geoBmp) { geoBmp?.let { g -> thumb = withContext(Dispatchers.Default) { PhotoRenderer.scaleToMax(g, 160) } } }

    val photoRect = remember { FloatArray(4) }

    val turnAnim = remember { Animatable(0f) }
    val flipXAnim = remember { Animatable(1f) }
    val flipYAnim = remember { Animatable(1f) }
    var animBmp by remember { mutableStateOf<Bitmap?>(null) }
    var animCrop by remember { mutableStateOf(NRect.FULL) }
    val aspectAnim = remember { Animatable(1f) }
    var aspectFrom by remember { mutableStateOf(NRect.FULL) }
    var straightening by remember { mutableStateOf(false) }

    fun animateGeo(kind: Int) {
        if (turnAnim.isRunning || flipXAnim.isRunning || flipYAnim.isRunning) return
        val target = when (kind) { 0 -> st.turn(cw = true); 1 -> st.turn(cw = false); 2 -> st.mirror(horizontal = true); else -> st.mirror(horizontal = false) }
        val shown = stageBmp
        if (shown == null) { commit(target); return }
        scope.launch {
            animBmp = shown; animCrop = st.crop
            turnAnim.snapTo(0f); flipXAnim.snapTo(1f); flipYAnim.snapTo(1f)
            val spec = tween<Float>(250, easing = FastOutSlowInEasing)
            runCatching {
                when (kind) {
                    0 -> turnAnim.animateTo(90f, spec); 1 -> turnAnim.animateTo(-90f, spec)
                    2 -> flipXAnim.animateTo(-1f, spec); else -> flipYAnim.animateTo(-1f, spec)
                }
            }
            commit(target)
        }
    }
    fun animateAspect(next: PhotoEditState) {
        aspectFrom = st.crop
        commit(next)
        scope.launch { runCatching { aspectAnim.snapTo(0f); aspectAnim.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }.onFailure { aspectAnim.snapTo(1f) } }
    }

    fun toNorm(o: Offset) = Offset((o.x - photoRect[0]) / max(1f, photoRect[2]), (o.y - photoRect[1]) / max(1f, photoRect[3]))
    fun textAt(o: Offset): TextLayer? {
        val pw = photoRect[2]; val ph = photoRect[3]
        return st.layers.filterIsInstance<TextLayer>().lastOrNull { t ->
            val m = PhotoRenderer.measure(t, pw, ph)
            t.t.hit(o.x - photoRect[0], o.y - photoRect[1], m.boxW, m.boxH, pw, ph)
        }
    }

    fun addText(t: TextLayer) { commit(st.withLayer(t)); selectedId = t.id }

    /** Direct one-click commit & save with optional upscale factor and export quality. */
    fun executeSave() {
        if (busy != null || restoring) return
        showSave = false
        val state = st
        busy = tr("Preparing full-quality photo…", "Full quality photo bana raha hoon…", "फ़ुल क्वालिटी फ़ोटो बना रहा हूँ…"); busyFrac = -1f
        scope.launch {
            runCatching {
                requireSourceAccount()
                val out = withContext(Dispatchers.Default) {
                    renderForSave(context, source, aiBaseFile ?: srcFile, state, cutoutPrev, bgPicUri, enhance) { msg, frac -> busy = msg; busyFrac = frac }
                }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", out)
                val folder = when (source) { is PhotoSource.Drive -> source.item.folderId; is PhotoSource.Phone -> source.folderId }
                requireSourceAccount()
                sourceRepo.enqueueUploads(listOf(uri), folder, persist = false, expectedExternalAccount=sourceAccount)
            }.onSuccess {
                busy = null
                toast(tr("Saved as a new file, uploading to Drive. Original untouched.", "Nayi file ban gayi, Drive pe upload ho rahi hai. Original waisi hi hai.", "नई फ़ाइल बन गई, ड्राइव पर अपलोड हो रही है। मूल फ़ाइल वैसी ही है।"))
                onClose()
            }.onFailure {
                busy = null
                val oom = it is OutOfMemoryError
                toast(if (oom) tr("Not enough memory for this size, try without upscale", "Memory kam hai, bina upscale ke try karo", "मेमोरी कम है, बिना अपस्केल के कोशिश करें") else (it.message ?: "error"))
            }
        }
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { generation.invalidate();privateSessionFiles.forEach{it.delete()} }
    }
    // Full-screen match_parent layout across ALL editor tabs (Crop, Filters, Adjust, Text, Sticker, Draw, Blur, Frame, BG, AI)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // ── top bar ──
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                IconButton(onClick = { close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wapas", "वापस"), tint = Color.White) }
                Text(tr("Edit photo", "Photo edit", "फ़ोटो एडिट"), color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                IconButton(enabled = !restoring && !aiPending && histVer >= 0 && history.canUndo, onClick = { undo() }) {
                    Icon(Icons.AutoMirrored.Filled.Undo, tr("Undo", "Undo", "पहले जैसा"), tint = if (history.canUndo) Color.White else Color.White.copy(alpha = 0.3f))
                }
                IconButton(enabled = !restoring && !aiPending && histVer >= 0 && history.canRedo, onClick = { redo() }) {
                    Icon(Icons.AutoMirrored.Filled.Redo, tr("Redo", "Redo", "दोबारा"), tint = if (history.canRedo) Color.White else Color.White.copy(alpha = 0.3f))
                }
                // v2.9.53 (Xiaomi reference): the top bar keeps only navigation, undo/redo, compare and Export -
                // Watermark and Collage moved down into the tool tab row.
                Box(Modifier.size(44.dp).pointerInput(Unit) {
                    detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false })
                }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Compare, tr("Hold to compare", "Dabaa ke rakho: original", "दबाकर रखें: मूल"), tint = if (comparing) Accent else Color.White)
                }
                Button(enabled = srcPrev != null && busy == null && !restoring && !aiPending, onClick = { selectedId = 0L; executeSave() }) {
                    Text(tr("Export", "Export", "एक्सपोर्ट"), maxLines = 1)
                }
            }

            run {
                // ── full-screen match_parent canvas across all tabs ──
                Box(Modifier.weight(1f).fillMaxSize().testTag("editor_preview"), contentAlignment = Alignment.Center) {
                    val photo = if (comparing) srcPrev else (stageBmp ?: geoBmp ?: srcPrev)
                    when {
                        loadError != null -> Text(loadError!!, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
                        photo == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Accent)
                            if (loadProgress in 0f..1f) { Spacer(Modifier.height(8.dp)); Text("${(loadProgress * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.7f)) }
                        }
                        else -> Canvas(
                            Modifier.fillMaxSize().pointerInput(tool) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (comparing) return@awaitEachGesture
                                    when (tool) {
                                        Tool.CROP -> {
                                            val g = geoBmp ?: return@awaitEachGesture
                                            val n0 = toNorm(down.position)
                                            val handle = CropMath.hit(st.crop, n0.x, n0.y, g.width, g.height) ?: return@awaitEachGesture
                                            val ratio = st.aspect.ratioFor(g.width, g.height)
                                            var c = st.crop
                                            while (true) {
                                                val ev = awaitPointerEvent()
                                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                if (!ch.pressed) break
                                                val d = ch.positionChange()
                                                if (d != Offset.Zero) {
                                                    ch.consume()
                                                    c = CropMath.drag(c, handle, d.x / max(1f, photoRect[2]), d.y / max(1f, photoRect[3]), ratio, g.width, g.height)
                                                    live(st.copy(crop = c))
                                                }
                                            }
                                            commit(st)
                                        }
                                        Tool.DRAW, Tool.BLUR -> {
                                            val rectMode = tool == Tool.BLUR && blurRect
                                            val n0 = toNorm(down.position)
                                            draft.clear(); draftRect = null
                                            if (!rectMode) { draft.add(n0.x); draft.add(n0.y) }
                                            var last = down.position
                                            while (true) {
                                                val ev = awaitPointerEvent()
                                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                if (!ch.pressed) break
                                                ch.consume()
                                                val p = ch.position
                                                if (rectMode) {
                                                    val n = toNorm(p)
                                                    draftRect = NRect(min(n0.x, n.x).coerceIn(0f, 1f), min(n0.y, n.y).coerceIn(0f, 1f), max(n0.x, n.x).coerceIn(0f, 1f), max(n0.y, n.y).coerceIn(0f, 1f))
                                                } else if (hypot(p.x - last.x, p.y - last.y) > 3f) {
                                                    val n = toNorm(p); draft.add(n.x); draft.add(n.y); last = p
                                                }
                                            }
                                            val pts = draft.toList()
                                            val r = draftRect
                                            draft.clear(); draftRect = null
                                            if (tool == Tool.DRAW) {
                                                if (pts.size >= 2) commit(st.withLayer(StrokeLayer(newId(), pts, brushSize, brushColor, brushOpacity, eraser)))
                                            } else if (rectMode) {
                                                if (r != null && r.w > 0.01f && r.h > 0.01f) commit(st.withLayer(RegionLayer(newId(), blurPixelate, r, emptyList(), 0f, blurStrength)))
                                            } else if (pts.size >= 2) {
                                                commit(st.withLayer(RegionLayer(newId(), blurPixelate, null, pts, blurSize, blurStrength)))
                                            }
                                        }
                                        Tool.TEXT, Tool.STICKER -> {
                                            val hit = textAt(down.position)
                                            if (hit == null) { selectedId = 0L; return@awaitEachGesture }
                                            val wasSelected = selectedId == hit.id
                                            selectedId = hit.id
                                            var layer: TextLayer = hit
                                            var moved = false
                                            while (true) {
                                                val ev = awaitPointerEvent()
                                                if (ev.changes.none { it.pressed }) break
                                                val pan = ev.calculatePan(); val zoom = ev.calculateZoom(); val rot = ev.calculateRotation()
                                                if (pan != Offset.Zero || zoom != 1f || rot != 0f) {
                                                    if (!moved && hypot(pan.x, pan.y) < 1f && zoom == 1f && rot == 0f) continue
                                                    moved = true
                                                    layer = layer.copy(t = layer.t.gesture(pan.x, pan.y, zoom, rot, photoRect[2], photoRect[3]))
                                                    live(st.replaceLayer(layer))
                                                    ev.changes.forEach { it.consume() }
                                                }
                                            }
                                            if (moved) commit(st) else if (wasSelected && !layer.sticker) textDialog = layer
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        ) {
                            @Suppress("UNUSED_EXPRESSION") redrawTick
                            val showFrame = !cropMode && !comparing
                            val lay = FrameMath.layout(if (showFrame) st.frame else FrameStyle.NONE, photo.width, photo.height)
                            val fit = fitRect(lay.outW.toFloat(), lay.outH.toFloat(), size.width, size.height)
                            val k = if (lay.outW > 0) fit[2] / lay.outW else 1f
                            photoRect[0] = fit[0] + lay.left * k; photoRect[1] = fit[1] + lay.top * k
                            photoRect[2] = photo.width * k; photoRect[3] = photo.height * k
                            val extra: Layer? = when {
                                draft.size >= 2 && tool == Tool.DRAW -> StrokeLayer(-1, draft.toList(), brushSize, brushColor, brushOpacity, eraser)
                                draft.size >= 2 && tool == Tool.BLUR -> RegionLayer(-1, blurPixelate, null, draft.toList(), blurSize, blurStrength)
                                draftRect != null -> RegionLayer(-1, blurPixelate, draftRect, emptyList(), 0f, blurStrength)
                                else -> null
                            }
                            val animOn = cropMode && !comparing && animBmp != null && animBmp === photo
                            val animDeg = if (animOn) turnAnim.value else 0f
                            val animSx = if (animOn) flipXAnim.value else 1f
                            val animSy = if (animOn) flipYAnim.value else 1f
                            val animK = if (animOn && animDeg != 0f) TurnAnimMath.turnScale(fit[2], fit[3], size.width, size.height, animDeg) else 1f
                            val pcx = fit[0] + fit[2] / 2f; val pcy = fit[1] + fit[3] / 2f
                            val cv = drawContext.canvas
                            cv.save()
                            if (animOn) { cv.translate(pcx, pcy); cv.rotate(animDeg); cv.scale(animK * animSx, animK * animSy); cv.translate(-pcx, -pcy) }
                            drawIntoCanvas { c ->
                                val nc = c.nativeCanvas
                                nc.save(); nc.translate(fit[0], fit[1]); nc.scale(k, k)
                                if (cropMode && !comparing && abs(st.straighten) > 0.01f) {
                                    val w0 = photo.width.toFloat(); val h0 = photo.height.toFloat()
                                    val cs = StraightenMath.coverScale(photo.width, photo.height, st.straighten)
                                    nc.clipRect(0f, 0f, w0, h0)
                                    nc.translate(w0 / 2f, h0 / 2f); nc.rotate(st.straighten); nc.scale(cs, cs); nc.translate(-w0 / 2f, -h0 / 2f)
                                }
                                if (comparing) nc.drawBitmap(photo, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                                else PhotoRenderer.drawComposite(nc, photo, st, matrix, showLayers = !cropMode, showFrame = showFrame, extra = extra)
                                nc.restore()
                            }
                            val px = photoRect[0]; val py = photoRect[1]; val pw = photoRect[2]; val ph = photoRect[3]
                            if (cropMode && !comparing) {
                                val cr = when {
                                    animOn -> animCrop
                                    aspectAnim.value < 1f -> TurnAnimMath.lerp(aspectFrom, st.crop, aspectAnim.value)
                                    else -> st.crop
                                }
                                val l = px + cr.l * pw; val t = py + cr.t * ph; val r = px + cr.r * pw; val b = py + cr.b * ph
                                val dim = Color.Black.copy(alpha = 0.6f)
                                drawRect(dim, Offset(px, py), Size(pw, max(0f, t - py)))
                                drawRect(dim, Offset(px, b), Size(pw, max(0f, py + ph - b)))
                                drawRect(dim, Offset(px, t), Size(max(0f, l - px), max(0f, b - t)))
                                drawRect(dim, Offset(r, t), Size(max(0f, px + pw - r), max(0f, b - t)))
                                val lines = if (straightening) 6 else 3
                                for (i in 1 until lines) {
                                    val gx = l + (r - l) * i / lines.toFloat(); val gy = t + (b - t) * i / lines.toFloat()
                                    val a = if (straightening) 0.28f else 0.35f
                                    drawLine(Color.White.copy(alpha = a), Offset(gx, t), Offset(gx, b), 1f)
                                    drawLine(Color.White.copy(alpha = a), Offset(l, gy), Offset(r, gy), 1f)
                                }
                                drawRect(Color.White.copy(alpha = 0.9f), Offset(l, t), Size(r - l, b - t), style = Stroke(1.5.dp.toPx()))
                                val hl = 26.dp.toPx(); val hw = 5.dp.toPx(); val o = hw / 2f
                                for ((cx, cy) in listOf(l to t, r to t, l to b, r to b)) {
                                    val sx = if (cx == l) 1f else -1f; val sy = if (cy == t) 1f else -1f
                                    val ox = cx - sx * o; val oy = cy - sy * o
                                    drawLine(Color.White, Offset(ox - sx * o, oy), Offset(ox + sx * hl, oy), hw, cap = StrokeCap.Round)
                                    drawLine(Color.White, Offset(ox, oy - sy * o), Offset(ox, oy + sy * hl), hw, cap = StrokeCap.Round)
                                }
                                for ((cx, cy) in listOf((l + r) / 2 to t, (l + r) / 2 to b)) drawLine(Color.White, Offset(cx - 12.dp.toPx(), cy), Offset(cx + 12.dp.toPx(), cy), 4.dp.toPx(), cap = StrokeCap.Round)
                                for ((cx, cy) in listOf(l to (t + b) / 2, r to (t + b) / 2)) drawLine(Color.White, Offset(cx, cy - 12.dp.toPx()), Offset(cx, cy + 12.dp.toPx()), 4.dp.toPx(), cap = StrokeCap.Round)
                            }
                            cv.restore()
                            if (!cropMode && !comparing && (tool == Tool.TEXT || tool == Tool.STICKER)) {
                                st.layers.firstOrNull { it.id == selectedId }?.let { sel ->
                                    if (sel is TextLayer) {
                                        val m = PhotoRenderer.measure(sel, pw, ph)
                                        drawIntoCanvas { c ->
                                            val nc = c.nativeCanvas
                                            nc.save(); nc.translate(px + sel.t.cx * pw, py + sel.t.cy * ph); nc.rotate(sel.t.rotation)
                                            nc.drawRect(-m.boxW / 2, -m.boxH / 2, m.boxW / 2, m.boxH / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                                style = Paint.Style.STROKE; strokeWidth = 2.dp.toPx(); color = Accent.toArgb(); pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
                                            })
                                            nc.restore()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (comparing) Text(tr("Original", "Original", "मूल"), color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
                }

                // ── compact docked tool panel ──
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(Panel).height(232.dp).padding(horizontal = 12.dp, vertical = 8.dp).verticalScroll(rememberScrollState())) {
                    // v2.9.53 (Shakti, Nov 21 app-wide motion): switching tool tabs crossfades the
                    // docked panel instead of snapping between layouts.
                    Crossfade(targetState = tool, animationSpec = tween(180, easing = FastOutSlowInEasing), label = "editorToolPanel") { panelTool ->
                    // v2.9.57: Crossfade stacks sibling emissions like a Box; wrap the panel in one Column
                    // so multi-row panels (Crop) lay out vertically instead of overlapping.
                    Column(Modifier.fillMaxWidth()) {
                    when (panelTool) {
                        Tool.CROP -> CropPanel(st, geoBmp, onLive = { live(it) }, onCommit = { commit(it) }, onDone = { commit() },
                            onAspect = { animateAspect(it) }, onTurn = { animateGeo(it) }, onStraightening = { straightening = it })
                        Tool.FILTER -> FilterPanel(st, thumb, onLive = { live(it) }, onCommit = { commit(it) }, onDone = { commit() })
                        Tool.ADJUST -> AdjustPanel(st, onLive = { live(it) }, onCommit = { commit(it) }, onDone = { commit() })
                        Tool.TEXT -> TextPanel(
                            st, selectedId,
                            onAdd = { textDialog = TextLayer(0L, "") },
                            onEdit = { textDialog = it },
                            onLive = { live(it) }, onCommit = { commit(it) }, onDone = { commit() },
                            onDelete = { id -> commit(st.removeLayer(id)); selectedId = 0L },
                            onMeme = { memeDialog = true }, onWatermark = { wmDialog = true },
                        )
                        Tool.STICKER -> StickerPanel(st, selectedId,
                            onAdd = { e -> addText(TextLayer(newId(), e, sticker = true, shadow = false, t = BoxTransform(size = 0.16f))) },
                            onLive = { live(it) }, onCommit = { commit(it) }, onDone = { commit() },
                            onDelete = { id -> commit(st.removeLayer(id)); selectedId = 0L })
                        Tool.DRAW -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(selected = !eraser, onClick = { eraser = false }, label = { Text(tr("Brush", "Brush", "ब्रश")) })
                                FilterChip(selected = eraser, onClick = { eraser = true }, label = { Text(tr("Eraser", "Rubber", "रबर")) })
                                Spacer(Modifier.weight(1f))
                                TextButton(enabled = st.layers.any { it is StrokeLayer }, onClick = { commit(st.copy(layers = st.layers.filterNot { it is StrokeLayer })) }) {
                                    Text(tr("Clear drawing", "Drawing saaf", "ड्रॉइंग साफ़"))
                                }
                            }
                            LabeledSlider(tr("Size", "Size", "साइज़"), brushSize, 0.004f..0.08f, onChange = { brushSize = it; redrawTick++ })
                            if (!eraser) {
                                LabeledSlider(tr("Opacity", "Opacity", "पारदर्शिता"), brushOpacity, 0.1f..1f, onChange = { brushOpacity = it; redrawTick++ })
                                SwatchRow(brushColor) { brushColor = it; redrawTick++ }
                            }
                        }
                        Tool.BLUR -> {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !blurPixelate, onClick = { blurPixelate = false }, label = { Text(tr("Blur", "Blur", "धुंधला")) })
                                FilterChip(selected = blurPixelate, onClick = { blurPixelate = true }, label = { Text(tr("Pixelate", "Pixel", "पिक्सेल")) })
                                Spacer(Modifier.width(8.dp))
                                FilterChip(selected = !blurRect, onClick = { blurRect = false }, label = { Text(tr("Brush", "Brush", "ब्रश")) })
                                FilterChip(selected = blurRect, onClick = { blurRect = true }, label = { Text(tr("Box", "Box", "बॉक्स")) })
                            }
                            Text(tr("Paint or drag a box over what to hide (faces, numbers…)", "Jo chhupana hai uspe brush chalao ya box banao", "जो छिपाना है उस पर ब्रश चलाएँ या बॉक्स बनाएँ"),
                                color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
                            if (!blurRect) LabeledSlider(tr("Size", "Size", "साइज़"), blurSize, 0.02f..0.2f, onChange = { blurSize = it; redrawTick++ })
                            LabeledSlider(tr("Strength", "Taakat", "तीव्रता"), blurStrength, 0f..1f, onChange = { blurStrength = it; redrawTick++ })
                            TextButton(enabled = st.layers.any { it is RegionLayer }, onClick = { commit(st.copy(layers = st.layers.filterNot { it is RegionLayer })) }) {
                                Text(tr("Remove all blur", "Saara blur hatao", "सारा ब्लर हटाएँ"))
                            }
                        }
                        Tool.FRAME -> {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FrameStyle.entries.forEach { f ->
                                    FilterChip(selected = st.frame == f, onClick = { commit(st.copy(frame = f)) }, label = { Text(frameLabel(f), maxLines = 1, softWrap = false) })
                                }
                            }
                            if (st.frame.usesColor) {
                                Spacer(Modifier.height(8.dp))
                                SwatchRow(st.frameColor) { commit(st.copy(frameColor = it)) }
                            }
                        }
                        Tool.BG -> BgPanel(
                            st,
                            onMode = { commit(st.copy(bg = it)) },
                            onLiveMode = { live(st.copy(bg = it)) }, onDone = { commit() },
                            onPickPhoto = { runCatching { pickBg.launch("image/*") } },
                        )
                    }
                    }
                    }
                }
            }

            // ── tool tabs ──
            Row(Modifier.fillMaxWidth().background(Panel).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp)) {
                Tool.entries.forEach { t ->
                    val sel = tool == t
                    Column(
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = !restoring) { if(aiPending){toast("Apply or discard the AI preview first");return@clickable}; tool = t; if (t != Tool.TEXT && t != Tool.STICKER) selectedId = 0L }.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(toolIcon(t), null, tint = if (sel) Accent else Color.White.copy(alpha = 0.8f))
                        Text(toolLabel(t), color = if (sel) Accent else Color.White.copy(alpha = 0.8f), fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
                // v2.9.53 (Xiaomi reference): Watermark and Collage live in the tool row, not the top bar.
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = busy == null) { wmDialog = true }.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.TextFields, null, tint = Color.White.copy(alpha = 0.8f))
                    Text(tr("Watermark", "Watermark", "वॉटरमार्क"), color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, maxLines = 1, softWrap = false)
                }
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = busy == null) { showCollage = true }.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.Dashboard, null, tint = Color.White.copy(alpha = 0.8f))
                    Text(tr("Collage", "Collage", "कोलाज"), color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, maxLines = 1, softWrap = false)
                }
            }
        }

        // ── busy overlay ──
        (busy ?: if(restoring) "Loading edit preview…" else null)?.let { msg ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    if (busyFrac in 0f..1f) LinearProgressIndicator(progress = { busyFrac }, color = Accent, modifier = Modifier.width(220.dp))
                    else CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(12.dp))
                    Text(msg, color = Color.White, textAlign = TextAlign.Center)
                }
            }
        }
    }

    if (askDiscard) AlertDialog(
        onDismissRequest = { askDiscard = false },
        title = { Text(tr("Discard edits?", "Edit chhod dein?", "बदलाव छोड़ दें?")) },
        text = { Text(tr("Your changes are not saved.", "Badlaav save nahi hue hain.", "बदलाव सेव नहीं हुए हैं।")) },
        confirmButton = { TextButton(onClick = { askDiscard = false; onClose() }) { Text(tr("Discard", "Chhod do", "छोड़ दें")) } },
        dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(tr("Keep editing", "Edit karte raho", "एडिट जारी रखें")) } },
    )

    textDialog?.let { d ->
        TextEditDialog(d, onDismiss = { textDialog = null }, onDone = { t ->
            textDialog = null
            if (t.text.isBlank()) { if (d.id != 0L) { commit(st.removeLayer(d.id)); selectedId = 0L }; return@TextEditDialog }
            if (d.id == 0L) addText(t.copy(id = newId())) else commit(st.replaceLayer(t))
        })
    }

    if (memeDialog) MemeDialog(onDismiss = { memeDialog = false }, onDone = { top, bottom ->
        memeDialog = false
        val ls = memeLayers(top, bottom)
        if (ls.isNotEmpty()) { commit(ls.fold(st) { acc, l -> acc.withLayer(l) }); selectedId = ls.last().id }
    })
    if (wmDialog) WatermarkDialog(
        onDismiss = { wmDialog = false },
        onApply = { spec ->
            wmDialog = false
            val b = stageBmp
            val l = watermarkLayer(spec, b?.width ?: 1000, b?.height ?: 1000)
            commit(st.withLayer(l)); selectedId = l.id
        },
        onBatch = { spec -> wmDialog = false; batchSpec = spec; runCatching { pickBatch.launch("image/*") } },
    )
    if (showCollage) androidx.compose.ui.window.Dialog(
        onDismissRequest = { showCollage = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        CollageScreen(onClose = { showCollage = false }, toast = toast,
            folderId = when (source) { is PhotoSource.Drive -> source.item.folderId; is PhotoSource.Phone -> source.folderId })
    }


}

const val PREVIEW_SIDE = 1600

internal suspend fun renderForSave(
    context: android.content.Context, source: PhotoSource, srcFile: File?, st: PhotoEditState, cutoutPrev: Bitmap?, bgPicUri: Uri?,
    enhance: FloatArray?, losslessSession:Boolean=false, progress: (String, Float) -> Unit,
): File {
    // v2.9.53: when a session base file exists (original download OR an applied AI result) it wins over the uri.
    val (ow, oh) = if (srcFile != null) PhotoRenderer.fileSize(srcFile) else when (source) {
        is PhotoSource.Drive -> 0 to 0
        is PhotoSource.Phone -> PhotoRenderer.uriSize(context, source.uri)
    }
    if(!com.ghostsensei.drive.edit.UpscaleBudget.canRenderFull(ow,oh,com.ghostsensei.drive.edit.UpscaleBudget.availableBudget(context)))
        throw java.io.IOException("Not enough available memory to render full dimensions. No smaller copy was saved.")
    val side = max(ow, oh).coerceAtLeast(1)
    try {
            progress(tr("Loading full photo…", "Poori photo load ho rahi hai…", "पूरी फ़ोटो लोड हो रही है…"), -1f)
            val full = (if (srcFile != null) PhotoRenderer.loadFile(srcFile, side) else when (source) {
                is PhotoSource.Drive -> null
                is PhotoSource.Phone -> PhotoRenderer.loadUri(context, source.uri, side)
            }) ?: throw java.io.IOException(tr("Can't read this image", "Ye photo khul nahi rahi", "यह फ़ोटो खुल नहीं रही"))
            val cut = if (st.hasBgEdit && cutoutPrev != null) cutoutPrev?.let { PhotoRenderer.maskWith(full, it) } else null
            val pic = (st.bg as? BgMode.Picture)?.let { bgPicUri?.let { u -> PhotoRenderer.loadUri(context, u, max(full.width, full.height)) } }
            val phases = listOf(
                tr("Background…", "Background…", "बैकग्राउंड…"), tr("Crop & straighten…", "Crop aur seedha…", "क्रॉप और सीधा…"),
                tr("Adjustments…", "Adjustments…", "एडजस्टमेंट…"), tr("Text, stickers, frame…", "Text, sticker, frame…", "टेक्स्ट, स्टिकर, फ़्रेम…"),
            )
            var out = PhotoRenderer.renderFinal(full, cut, pic, st, enhance) { i -> progress(phases[i.coerceIn(0, 3)], (i + 1) / 5f) }
            val sourceHasAlpha = full.hasAlpha()
            if (full !== out) full.recycle(); cut?.recycle(); pic?.recycle()
            progress(tr("Saving…", "Save ho raha hai…", "सेव हो रहा है…"), 0.95f)
            val suffix = "edited"
            val png = losslessSession || st.needsPng || sourceHasAlpha || out.hasAlpha()
            val file = File.createTempFile("photo-session-",if(png)".png" else ".jpg",ImageOps.cacheDir(context))
            ImageOps.save(out, file, png = png, quality = 100)
            out.recycle()
            return file
    } catch (e: OutOfMemoryError) {
        throw java.io.IOException("Not enough memory to export full dimensions. No smaller copy was saved.", e)
    }
}

// ───────────────────────── panels ─────────────────────────

private fun toolLabel(t: Tool) = when (t) {
    Tool.CROP -> tr("Crop", "Crop", "क्रॉप"); Tool.FILTER -> tr("Filters", "Filter", "फ़िल्टर"); Tool.ADJUST -> tr("Adjust", "Adjust", "एडजस्ट")
    Tool.TEXT -> tr("Text", "Text", "टेक्स्ट"); Tool.STICKER -> tr("Stickers", "Sticker", "स्टिकर"); Tool.DRAW -> tr("Draw", "Draw", "ड्रॉ")
    Tool.BLUR -> tr("Blur", "Blur", "ब्लर"); Tool.FRAME -> tr("Frames", "Frame", "फ़्रेम"); Tool.BG -> tr("Canvas", "Canvas", "कैनवस")
}

private fun toolIcon(t: Tool) = when (t) {
    Tool.CROP -> Icons.Filled.Crop; Tool.FILTER -> Icons.Filled.PhotoFilter; Tool.ADJUST -> Icons.Filled.Tune; Tool.TEXT -> Icons.Filled.TextFields
    Tool.STICKER -> Icons.Filled.EmojiEmotions; Tool.DRAW -> Icons.Filled.Brush; Tool.BLUR -> Icons.Filled.BlurOn; Tool.FRAME -> Icons.Filled.Wallpaper
    Tool.BG -> Icons.Filled.Layers
}

private fun frameLabel(f: FrameStyle) = when (f) {
    FrameStyle.NONE -> tr("None", "Koi nahi", "कोई नहीं"); FrameStyle.THIN -> tr("Thin", "Patla", "पतला"); FrameStyle.THICK -> tr("Thick", "Mota", "मोटा")
    FrameStyle.ROUNDED -> tr("Rounded", "Gol kone", "गोल कोने"); FrameStyle.POLAROID -> "Polaroid"; FrameStyle.FILM -> tr("Film", "Film", "फ़िल्म")
    FrameStyle.DOUBLE -> tr("Double line", "Double line", "डबल लाइन"); FrameStyle.GRADIENT -> tr("Gradient", "Gradient", "ग्रेडिएंट")
    FrameStyle.NEON -> tr("Neon", "Neon", "नियॉन"); FrameStyle.VIGNETTE -> tr("Vignette", "Vignette", "विनेट"); FrameStyle.TORN -> tr("Torn paper", "Phata kagaz", "फटा कागज़")
    FrameStyle.FILMSTRIP -> tr("Film strip", "Film strip", "फ़िल्म स्ट्रिप"); FrameStyle.CARD -> tr("Card", "Card", "कार्ड"); FrameStyle.INSTANT -> tr("Instant", "Instant", "इंस्टेंट")
    FrameStyle.STAMP -> tr("Stamp", "Stamp", "स्टैम्प"); FrameStyle.CORNERS -> tr("Corners", "Kone", "कोने"); FrameStyle.GOLD -> tr("Gold", "Gold", "गोल्ड")
    FrameStyle.BRUSH -> tr("Brush", "Brush", "ब्रश")
}

private fun effectLabel(fx: TextEffect) = if (Graph.prefs.lang.value == com.ghostsensei.drive.data.AppLang.HINDI) fx.hi else com.ghostsensei.drive.core.UiTr.of(fx.en)

private fun filterLabel(f: PhotoFilter) = if (Graph.prefs.lang.value == com.ghostsensei.drive.data.AppLang.HINDI) f.hi else com.ghostsensei.drive.core.UiTr.of(f.en)

/**
 * Live adjustment slider: applies filter/adjustment changes immediately in [onValueChange] (`onProgressChanged`)
 * rather than waiting for [onValueChangeFinished] (`onStopTrackingTouch`).
 */
@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onDone: () -> Unit = {}, center: Float? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.width(96.dp), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        Slider(
            value = value.coerceIn(range),
            onValueChange = { next -> onChange(next) },
            valueRange = range,
            onValueChangeFinished = onDone,
            modifier = Modifier.weight(1f),
        )
        val shown = if (center != null) ((value - center) / (range.endInclusive - center) * 100).roundToInt() else ((value - range.start) / (range.endInclusive - range.start) * 100).roundToInt()
        Text("$shown", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun SwatchRow(selected: Int, onPick: (Int) -> Unit) {
    val Accent = MaterialTheme.colorScheme.primary // v2.9.50: theme accent
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Swatches.forEach { c ->
            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                .border(if (c == selected) 3.dp else 1.dp, if (c == selected) Accent else Color.White.copy(alpha = 0.4f), CircleShape)
                .clickable { onPick(c) })
        }
    }
}

@Composable
private fun CropPanel(
    st: PhotoEditState, geo: Bitmap?, onLive: (PhotoEditState) -> Unit, onCommit: (PhotoEditState) -> Unit, onDone: () -> Unit,
    onAspect: (PhotoEditState) -> Unit = onCommit, onTurn: (Int) -> Unit = {}, onStraightening: (Boolean) -> Unit = {},
) {
    val Accent = MaterialTheme.colorScheme.primary // v2.9.50: theme accent
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AspectPreset.entries.forEach { a ->
            val sel = st.aspect == a
            Row(
                Modifier.clip(RoundedCornerShape(18.dp))
                    .background(if (sel) Accent.copy(alpha = 0.22f) else ChipBg)
                    .border(1.dp, if (sel) Accent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .clickable {
                        val g = geo
                        val crop = if (g == null || a == AspectPreset.FREE) st.crop else CropMath.fitAspect(a.ratioFor(g.width, g.height), g.width, g.height, st.crop)
                        onAspect(st.copy(aspect = a, crop = crop))
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RatioIcon(a, geo, if (sel) Accent else Color.White.copy(alpha = 0.8f))
                Spacer(Modifier.width(6.dp))
                Text(when (a) { AspectPreset.FREE -> tr("Free", "Free", "फ़्री"); AspectPreset.ORIGINAL -> tr("Original", "Original", "मूल"); else -> a.label },
                    color = if (sel) Accent else Color.White, fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        ToolIconButton(Icons.AutoMirrored.Filled.RotateLeft, tr("Left", "Left", "बाएँ")) { onTurn(1) }
        ToolIconButton(Icons.AutoMirrored.Filled.RotateRight, tr("Right", "Right", "दाएँ")) { onTurn(0) }
        ToolIconButton(Icons.Filled.Flip, tr("Mirror", "Mirror", "मिरर")) { onTurn(2) }
        ToolIconButton(Icons.Filled.Flip, tr("Flip", "Flip", "फ़्लिप"), iconRotation = 90f) { onTurn(3) }
        ToolIconButton(Icons.Filled.Refresh, tr("Reset", "Reset", "रीसेट"), enabled = st.crop != NRect.FULL || st.straighten != 0f || st.rotation != 0 || st.flipH || st.flipV || st.aspect != AspectPreset.FREE) {
            onAspect(st.copy(crop = NRect.FULL, straighten = 0f, aspect = AspectPreset.FREE, rotation = 0, flipH = false, flipV = false))
        }
    }
    Spacer(Modifier.height(4.dp))
    StraightenDial(
        value = st.straighten,
        onChange = { onLive(st.copy(straighten = it)) },
        onDragging = onStraightening,
        onDone = onDone,
    )
}

private val ChipBg = Color(0xFF1E2029)

@Composable
private fun RatioIcon(a: AspectPreset, geo: Bitmap?, tint: Color) {
    Canvas(Modifier.size(16.dp)) {
        val r = when (a) {
            AspectPreset.FREE -> null
            else -> a.ratioFor(geo?.width ?: 4, geo?.height ?: 3)
        }
        val sw = 1.5.dp.toPx()
        if (r == null) {
            val l = size.width * 0.12f; val t = size.height * 0.12f; val rr = size.width * 0.88f; val b = size.height * 0.88f; val m = size.width * 0.28f
            for ((x, y, sx, sy) in listOf(listOf(l, t, 1f, 1f), listOf(rr, t, -1f, 1f), listOf(l, b, 1f, -1f), listOf(rr, b, -1f, -1f))) {
                drawLine(tint, Offset(x, y), Offset(x + sx * m, y), sw); drawLine(tint, Offset(x, y), Offset(x, y + sy * m), sw)
            }
        } else {
            val box = size.width * 0.86f
            val w = if (r >= 1f) box else box * r; val h = if (r >= 1f) box / r else box
            drawRoundRect(tint, Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), style = Stroke(sw))
        }
    }
}

@Composable
private fun ToolIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, iconRotation: Float = 0f, onClick: () -> Unit) {
    val tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f)
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp).width(56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(ChipBg), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp).rotate(iconRotation))
        }
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StraightenDial(value: Float, onChange: (Float) -> Unit, onDragging: (Boolean) -> Unit, onDone: () -> Unit) {
    val Accent = MaterialTheme.colorScheme.primary // v2.9.50: theme accent
    val haptic = LocalHapticFeedback.current
    val pxPerDeg = with(LocalDensity.current) { 7.dp.toPx() }
    val cur by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val dragging by rememberUpdatedState(onDragging)
    val done by rememberUpdatedState(onDone)
    var active by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            StraightenDialMath.label(value), color = if (active) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (active) Accent else ChipBg).padding(horizontal = 10.dp, vertical = 2.dp),
        )
        Canvas(
            Modifier.fillMaxWidth().height(38.dp)
                .pointerInput(Unit) {
                    var raw = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { raw = cur; active = true; dragging(true) },
                        onDragEnd = { active = false; dragging(false); done() },
                        onDragCancel = { active = false; dragging(false); done() },
                    ) { ch, dx ->
                        ch.consume()
                        val prev = StraightenDialMath.snap(raw)
                        raw = StraightenDialMath.dragTo(raw, dx, pxPerDeg)
                        val next = StraightenDialMath.snap(raw)
                        if (StraightenDialMath.crossedTick(prev, next)) runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        if (next != cur) change(next)
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { change(0f); done() }) },
        ) {
            val cx = size.width / 2f
            val hgt = size.height
            for (d in -45..45) {
                val x = cx + (d - value) * pxPerDeg
                if (x < -4f || x > size.width + 4f) continue
                val major = d % 15 == 0; val mid = d % 5 == 0
                val len = when { major -> hgt * 0.62f; mid -> hgt * 0.44f; else -> hgt * 0.26f }
                val fade = (1f - kotlin.math.abs(x - cx) / (size.width / 2f)).coerceIn(0.15f, 1f)
                drawLine(Color.White.copy(alpha = (if (major) 0.95f else 0.55f) * fade), Offset(x, hgt - len), Offset(x, hgt), if (major) 2.dp.toPx() else 1.dp.toPx(), cap = StrokeCap.Round)
            }
            drawLine(Accent, Offset(cx, hgt * 0.08f), Offset(cx, hgt), 3.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Accent, 3.dp.toPx(), Offset(cx, hgt * 0.08f))
        }
    }
}

@Composable
internal fun FilterPanel(st: PhotoEditState, thumb: Bitmap?, onLive: (PhotoEditState) -> Unit, onCommit: (PhotoEditState) -> Unit, onDone: () -> Unit) {
    val Accent = MaterialTheme.colorScheme.primary // v2.9.50: theme accent
    val img = remember(thumb) { thumb?.asImageBitmap() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { PhotoPresetStore.open(ctx) }
    var mine by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = !mine, onClick = { mine = false }, label = { Text(tr("Filters", "Filters", "फ़िल्टर"), maxLines = 1, softWrap = false) })
        FilterChip(selected = mine, onClick = { mine = true }, label = { Text(tr("My presets", "My presets", "मेरे प्रीसेट"), maxLines = 1, softWrap = false) },
            modifier = Modifier.testTag("tab_my_presets"))
    }
    if (mine) { MyPresetsRow(st, thumb, store, onCommit); return }
    if (st.filter != PhotoFilter.NONE) {
        LabeledSlider(tr("Intensity", "Taakat", "तीव्रता"), st.filterIntensity, 0f..1f, onChange = { onLive(st.copy(filterIntensity = it)) }, onDone = onDone)
    } else Spacer(Modifier.height(4.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(PhotoFilter.entries.toList()) { f ->
            val sel = st.filter == f
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp).clickable {
                onCommit(st.copy(filter = f, filterIntensity = if (st.filter == f) st.filterIntensity else 1f))
            }) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).border(if (sel) 2.dp else 0.dp, if (sel) Accent else Color.Transparent, RoundedCornerShape(10.dp)).background(Color.DarkGray)) {
                    if (img != null) Image(img, filterLabel(f), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        colorFilter = if (f == PhotoFilter.NONE) null else ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(f.matrix())))
                }
                Text(filterLabel(f), color = if (sel) Accent else Color.White, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun AdjustPanel(st: PhotoEditState, onLive: (PhotoEditState) -> Unit, onCommit: (PhotoEditState) -> Unit, onDone: () -> Unit) {
    val a = st.adjust
    fun set(f: (Adjustments) -> Adjustments) = onLive(st.copy(adjust = f(a)))
    val done = onDone
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.AutoFixHigh, null, tint = Color.White); Spacer(Modifier.width(8.dp))
        Text(tr("Auto-enhance", "Auto-enhance", "ऑटो-एन्हांस"), color = Color.White, modifier = Modifier.weight(1f))
        Switch(checked = st.autoEnhance, onCheckedChange = { onCommit(st.copy(autoEnhance = it)) })
        TextButton(enabled = !a.isNeutral, onClick = { onCommit(st.copy(adjust = Adjustments())) }) { Text(tr("Reset", "Reset", "रीसेट"), maxLines = 1, softWrap = false) }
    }
    LabeledSlider(tr("Brightness", "Roshni", "चमक"), a.brightness, -1f..1f, { v -> set { it.copy(brightness = v) } }, done, center = 0f)
    LabeledSlider(tr("Contrast", "Contrast", "कंट्रास्ट"), a.contrast, -1f..1f, { v -> set { it.copy(contrast = v) } }, done, center = 0f)
    LabeledSlider(tr("Saturation", "Rang", "रंग"), a.saturation, -1f..1f, { v -> set { it.copy(saturation = v) } }, done, center = 0f)
    LabeledSlider(tr("Warmth", "Garmahat", "गर्माहट"), a.warmth, -1f..1f, { v -> set { it.copy(warmth = v) } }, done, center = 0f)
    LabeledSlider(tr("Tint", "Tint", "टिंट"), a.tint, -1f..1f, { v -> set { it.copy(tint = v) } }, done, center = 0f)
    LabeledSlider(tr("Highlights", "Highlights", "हाइलाइट्स"), a.highlights, -1f..1f, { v -> set { it.copy(highlights = v) } }, done, center = 0f)
    LabeledSlider(tr("Shadows", "Shadows", "शैडो"), a.shadows, -1f..1f, { v -> set { it.copy(shadows = v) } }, done, center = 0f)
    LabeledSlider(tr("Vignette", "Vignette", "विनेट"), a.vignette, 0f..1f, { v -> set { it.copy(vignette = v) } }, done)
    LabeledSlider(tr("Sharpen", "Sharp", "शार्प"), a.sharpen, 0f..1f, { v -> set { it.copy(sharpen = v) } }, done)
    LabeledSlider(tr("Blur", "Blur", "ब्लर"), a.blur, 0f..1f, { v -> set { it.copy(blur = v) } }, done)
}

@Composable
private fun TextPanel(
    st: PhotoEditState, selectedId: Long, onAdd: () -> Unit, onEdit: (TextLayer) -> Unit,
    onLive: (PhotoEditState) -> Unit, onCommit: (PhotoEditState) -> Unit, onDone: () -> Unit, onDelete: (Long) -> Unit,
    onMeme: () -> Unit = {}, onWatermark: () -> Unit = {},
) {
    val sel = st.layers.firstOrNull { it.id == selectedId } as? TextLayer
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = onAdd) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text(tr("Add text", "Text likho", "टेक्स्ट लिखें"), maxLines = 1, softWrap = false) }
        OutlinedButton(onClick = onMeme) { Text(tr("Meme", "Meme", "मीम"), color = Color.White, maxLines = 1, softWrap = false) }
        OutlinedButton(onClick = onWatermark) { Text(tr("Watermark", "Watermark", "वॉटरमार्क"), color = Color.White, maxLines = 1, softWrap = false) }
        if (sel != null && !sel.sticker) {
            IconButton(onClick = { onEdit(sel) }) { Icon(Icons.Filled.Edit, tr("Edit", "Badlo", "बदलें"), tint = Color.White) }
            IconButton(onClick = { onCommit(st.bringToFront(sel.id)) }) { Icon(Icons.Filled.FlipToFront, tr("Bring to front", "Aage lao", "आगे लाएँ"), tint = Color.White) }
            IconButton(onClick = { onDelete(sel.id) }) { Icon(Icons.Filled.Delete, tr("Delete", "Hatao", "हटाएँ"), tint = Color.White) }
        }
    }
    if (sel == null || sel.sticker) {
        Text(tr("Tap a text to select it; drag to move, pinch to resize and turn. Tap again to edit.",
            "Text pe tap karke chuno; kheench ke hilao, do ungli se bada/chhota aur ghumao. Dobara tap = edit.",
            "टेक्स्ट पर टैप करके चुनें; खींचकर हिलाएँ, दो उँगलियों से बड़ा/छोटा करें और घुमाएँ। फिर से टैप = एडिट।"),
            color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
        return
    }
    fun upd(t: TextLayer) = onCommit(st.replaceLayer(t))
    LabeledSlider(tr("Size", "Size", "साइज़"), sel.t.size, 0.02f..0.3f, { v -> onLive(st.replaceLayer(sel.copy(t = sel.t.copy(size = v)))) }, onDone)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextEffect.entries.forEach { fx ->
            FilterChip(selected = sel.effect == fx, onClick = {
                upd(sel.copy(effect = fx, text = if (fx == TextEffect.MEME) MemeMath.text(sel.text) else sel.text))
            }, label = { Text(effectLabel(fx), maxLines = 1, softWrap = false) })
        }
    }
    LabeledSlider(tr("Opacity", "Opacity", "पारदर्शिता"), sel.alpha, 0.1f..1f, { v -> onLive(st.replaceLayer(sel.copy(alpha = v))) }, onDone)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FontKind.entries.forEach { f -> FilterChip(selected = sel.font == f, onClick = { upd(sel.copy(font = f)) }, label = { Text(f.label) }) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = sel.bold, onClick = { upd(sel.copy(bold = !sel.bold)) }, label = { Text("B", fontWeight = FontWeight.Bold) })
        FilterChip(selected = sel.italic, onClick = { upd(sel.copy(italic = !sel.italic)) }, label = { Text("I", fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) })
        FilterChip(selected = sel.stroke, onClick = { upd(sel.copy(stroke = !sel.stroke)) }, label = { Text(tr("Outline", "Outline", "आउटलाइन")) })
        FilterChip(selected = sel.shadow, onClick = { upd(sel.copy(shadow = !sel.shadow)) }, label = { Text(tr("Shadow", "Shadow", "छाया")) })
        FilterChip(selected = sel.background, onClick = { upd(sel.copy(background = !sel.background)) }, label = { Text(tr("Label", "Patti", "पट्टी")) })
    }
    Text(tr("Colour", "Rang", "रंग"), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
    SwatchRow(sel.color) { upd(sel.copy(color = it)) }
    if (sel.effect == TextEffect.GRADIENT || sel.effect == TextEffect.BOX || sel.effect == TextEffect.PILL) {
        Text(if (sel.effect == TextEffect.GRADIENT) tr("Second colour", "Doosra rang", "दूसरा रंग") else tr("Box colour", "Box ka rang", "बॉक्स का रंग"), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        SwatchRow(sel.color2) { upd(sel.copy(color2 = it)) }
    }
    if (sel.stroke || sel.effect == TextEffect.OUTLINE || sel.effect == TextEffect.HARD_SHADOW || sel.effect == TextEffect.LONG_SHADOW) {
        Text(tr("Outline / shadow colour", "Outline / shadow ka rang", "आउटलाइन / छाया का रंग"), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        SwatchRow(sel.strokeColor) { upd(sel.copy(strokeColor = it)) }
    }
}

@Composable
private fun StickerPanel(
    st: PhotoEditState, selectedId: Long, onAdd: (String) -> Unit,
    onLive: (PhotoEditState) -> Unit, onCommit: (PhotoEditState) -> Unit, onDone: () -> Unit, onDelete: (Long) -> Unit,
) {
    val sel = st.layers.firstOrNull { it.id == selectedId } as? TextLayer
    var pack by remember { mutableIntStateOf(0) }
    if (sel != null && sel.sticker) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sel.shape?.label ?: sel.text, fontSize = 24.sp, color = Color.White, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Slider(value = sel.t.size.coerceIn(0.04f, 0.6f), onValueChange = { v -> onLive(st.replaceLayer(sel.copy(t = sel.t.copy(size = v)))) },
                valueRange = 0.04f..0.6f, onValueChangeFinished = onDone, modifier = Modifier.weight(1f))
            IconButton(onClick = { onCommit(st.bringToFront(sel.id)) }) { Icon(Icons.Filled.FlipToFront, null, tint = Color.White) }
            IconButton(onClick = { onDelete(sel.id) }) { Icon(Icons.Filled.Delete, tr("Delete", "Hatao", "हटाएँ"), tint = Color.White) }
        }
        if (sel.shape != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = sel.stroke, onClick = { onCommit(st.replaceLayer(sel.copy(stroke = !sel.stroke))) }, label = { Text(tr("Outline", "Outline", "आउटलाइन"), maxLines = 1) })
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) { SwatchRow(sel.color) { onCommit(st.replaceLayer(sel.copy(color = it))) } }
            }
        }
        LabeledSlider(tr("Opacity", "Opacity", "पारदर्शिता"), sel.alpha, 0.1f..1f, { v -> onLive(st.replaceLayer(sel.copy(alpha = v))) }, onDone)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = pack == 0, onClick = { pack = 0 }, label = { Text(tr("Shapes", "Shapes", "आकार"), maxLines = 1, softWrap = false) })
        StickerCatalog.packs.forEachIndexed { i, p ->
            FilterChip(selected = pack == i + 1, onClick = { pack = i + 1 }, label = { Text(tr(p.en, p.hinglish, p.hi), maxLines = 1, softWrap = false) })
        }
    }
    val items: List<String> = if (pack == 0) StickerCatalog.shapes.map { it.text } else StickerCatalog.packs.getOrNull(pack - 1)?.items ?: emptyList()
    items.chunked(8).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { e ->
                val shape = ShapeKind.fromText(e)
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).clickable { onAdd(e) }, contentAlignment = Alignment.Center) {
                    if (shape != null) ShapePreview(shape) else Text(e, fontSize = 26.sp, maxLines = 1)
                }
            }
            repeat(8 - row.size) { Spacer(Modifier.size(40.dp)) }
        }
    }
}

@Composable
private fun ShapePreview(shape: ShapeKind) {
    Canvas(Modifier.size(30.dp)) {
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            nc.save(); nc.translate(size.width / 2f, size.height / 2f)
            runCatching { TextArt.drawShape(nc, shape, size.minDimension * 0.9f, android.graphics.Color.rgb(255, 204, 0), false, android.graphics.Color.BLACK) }
            nc.restore()
        }
    }
}

@Composable
private fun BgPanel(st: PhotoEditState, onMode: (BgMode) -> Unit, onLiveMode: (BgMode) -> Unit, onDone: () -> Unit, onPickPhoto: () -> Unit) {
    Text(tr("Fill behind transparent pixels only. The photo background is not removed.","Sirf transparent hisson ke peeche rang/photo. Background nahi hatega.","सिर्फ़ पारदर्शी हिस्सों के पीछे रंग/फ़ोटो। बैकग्राउंड नहीं हटेगा।"),color=Color.White.copy(alpha=0.7f),style=MaterialTheme.typography.bodySmall)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = st.bg == BgMode.Keep, onClick = { onMode(BgMode.Keep) }, label = { Text(tr("Original", "Original", "मूल")) })
        FilterChip(selected = st.bg == BgMode.Transparent, onClick = { onMode(BgMode.Transparent) }, label = { Text(tr("Transparent (PNG)", "Transparent (PNG)", "पारदर्शी (PNG)")) })
        FilterChip(selected = st.bg is BgMode.Blur, onClick = { onMode(BgMode.Blur()) }, label = { Text(tr("Blur original", "Peeche blur", "पीछे ब्लर")) })
        FilterChip(selected = st.bg is BgMode.Picture, onClick = onPickPhoto, leadingIcon = { Icon(Icons.Filled.Image, null, Modifier.size(16.dp)) }, label = { Text(tr("Photo from phone", "Phone se photo", "फ़ोन से फ़ोटो")) })
    }
    (st.bg as? BgMode.Blur)?.let { b ->
        LabeledSlider(tr("Blur", "Blur", "ब्लर"), b.strength, 0f..1f, onChange = { onLiveMode(BgMode.Blur(it)) }, onDone = onDone)
    }
    Spacer(Modifier.height(6.dp))
    Text(tr("Colour", "Rang", "रंग"), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
    SwatchRow((st.bg as? BgMode.Solid)?.color ?: 0) { onMode(BgMode.Solid(it)) }
}

@Composable
private fun TextEditDialog(initial: TextLayer, onDismiss: () -> Unit, onDone: (TextLayer) -> Unit) {
    var text by remember { mutableStateOf(initial.text) }
    var font by remember { mutableStateOf(initial.font) }
    var color by remember { mutableIntStateOf(initial.color) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) tr("Add text", "Text likho", "टेक्स्ट लिखें") else tr("Edit text", "Text badlo", "टेक्स्ट बदलें")) },
        text = {
            Column {
                OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 1, maxLines = 4, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(tr("Type here", "Yahan likho", "यहाँ लिखें")) })
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FontKind.entries.forEach { f -> FilterChip(selected = font == f, onClick = { font = f }, label = { Text(f.label) }) }
                }
                Spacer(Modifier.height(8.dp))
                SwatchRow(color) { color = it }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(initial.copy(text = text.trimEnd(), font = font, color = color)) }) { Text(tr("Done", "Ho gaya", "हो गया")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

private data class GeoKey(
    val src: Bitmap?, val cutout: Bitmap?, val pic: Bitmap?, val bg: BgMode, val rotation: Int, val flipH: Boolean, val flipV: Boolean,
    val straighten: Float, val crop: NRect?,
)
private data class StageKey(val geo: Bitmap?, val adjust: Adjustments, val regions: List<RegionLayer>, val drag: Boolean)
private fun pixelPart(a: Adjustments) = Adjustments(highlights = a.highlights, shadows = a.shadows, vignette = a.vignette, sharpen = a.sharpen, blur = a.blur)
private const val PROXY_SIDE = 900
