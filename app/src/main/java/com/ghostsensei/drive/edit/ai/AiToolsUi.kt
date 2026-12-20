package com.ghostsensei.drive.edit.ai

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Paint as APaint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.edit.ImageOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** The AI tab's tools (tile order = what the user sees). */
enum class AiTool(val op: String) {
    ERASE("ERASE"), ULTRA_HD("UPSCALE"), CUTOUT("CUTOUT"), BOKEH("BOKEH"), SKY("SKY"), EXPAND("EXPAND_9_16"),
    BLUR_FACES("BLUR_FACES"), PIXELATE_FACES("PIXELATE_FACES");

    fun title(): String = when (this) {
        ERASE -> tr("AI Erase", "AI Erase", "AI इरेज़"); ULTRA_HD -> tr("AI Ultra HD", "AI Ultra HD", "AI अल्ट्रा HD")
        CUTOUT -> tr("AI Cutout", "AI Cutout", "AI कटआउट"); BOKEH -> tr("AI Bokeh", "AI Bokeh", "AI बोकेह")
        SKY -> tr("AI Sky", "AI Sky", "AI आसमान"); EXPAND -> tr("Expand", "Expand", "एक्सपैंड")
        BLUR_FACES -> tr("Blur faces", "Chehre blur", "चेहरे ब्लर"); PIXELATE_FACES -> tr("Pixelate faces", "Chehre pixelate", "चेहरे पिक्सलेट")
    }

    companion object {
        fun fromInitial(s: String?): AiTool? = when (s?.uppercase()) {
            "AI_ERASE" -> ERASE; "AI_ULTRA_HD", "AI_UPSCALE" -> ULTRA_HD; "AI_CUTOUT" -> CUTOUT; "AI_BOKEH" -> BOKEH
            "AI_SKY" -> SKY; "AI_EXPAND" -> EXPAND; "AI_BLUR_FACES" -> BLUR_FACES; "AI_PIXELATE_FACES" -> PIXELATE_FACES
            else -> null
        }
    }
}

// v2.9.50 (Shakti, Nov 20): selected AI-tool tiles took a hardcoded violet that ignored the app's chosen accent.
// AiToolsWorkspace now reads MaterialTheme.colorScheme.primary as `AccentC` (the user's theme colour).
private val PanelC = Color(0xFF111218)

private class Stroke2(val pts: List<Offset>, val size: Float)

private fun skyLabel(index: Int): String = when (index) {
    0 -> tr("Blue sky", "Neela aasmaan", "नीला आसमान")
    1 -> tr("Sunset", "Sunset", "सूर्यास्त")
    2 -> tr("Golden hour", "Golden hour", "गोल्डन आवर")
    3 -> tr("Night + stars", "Raat + taare", "रात + तारे")
    4 -> tr("Clouds", "Baadal", "बादल")
    5 -> tr("Pink dreamy", "Pink dreamy", "गुलाबी आसमान")
    else -> AiMath.SKIES.getOrNull(index)?.nameHinglish ?: "Sky"
}

/**
 * The photo editor's "AI" tab: full-screen preview area (with erase brush and hold-to-compare) + tool tiles + options.
 * Preview and Apply stay in the editor. Export is the only final-save action.
 */
@Composable
fun AiToolsWorkspace(
    preview: Bitmap?,
    sourceName: String,
    folderId: String?,
    loadFull: suspend (maxSide: Int) -> Bitmap?,
    /** v2.9.53: ✓ Apply hands the full-quality result file back to the editor as its new session base. */
    onApplyIntoSession: suspend (File) -> Unit,
    onSaved: () -> Unit,
    toast: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialTool: AiTool? = null,
    expandState: androidx.compose.runtime.MutableState<ExpandGeometry?>? = null,
    onPendingChanged:(Boolean)->Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val AccentC = MaterialTheme.colorScheme.primary // v2.9.50: theme accent, not the old hardcoded violet
    var tool by remember { mutableStateOf(initialTool ?: AiTool.ERASE) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var resultOp by remember { mutableStateOf<String?>(null) }
    var resultArg by remember { mutableStateOf<Double?>(null) }
    var comparing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var frac by remember { mutableFloatStateOf(-1f) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var askModel by remember { mutableStateOf<AskModel?>(null) }
    // Editor AI jobs stay private to this editing session. Only the editor Export may publish.
    val trackId:String? = null
    SideEffect { onPendingChanged(busy!=null || result!=null) }
    DisposableEffect(Unit) { onDispose { onPendingChanged(false) } }
    com.ghostsensei.drive.jobs.JobsPill.Hide(busy != null)
    // options
    var strength by remember { mutableFloatStateOf(0.6f) }
    var skyIdx by remember { mutableIntStateOf(0) }
    var skyPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var expandOp by remember { mutableStateOf("EXPAND_9_16") }
    var customExpand by remember { mutableStateOf(false) }
    val localExpand = remember { mutableStateOf<ExpandGeometry?>(null) }
    val geometryState = expandState ?: localExpand
    fun currentExpand(): ExpandGeometry? = preview?.let { geometryState.value ?: ExpandGeometry.preset(it.width,it.height,9,16) }
    var resultGeometry by remember { mutableStateOf<ExpandGeometry?>(null) }
    var upFactor by remember { mutableIntStateOf(2) }
    var brush by remember { mutableFloatStateOf(0.05f) }
    val strokes = remember { mutableStateListOf<Stroke2>() }
    val current = remember { mutableStateListOf<Offset>() }
    val skyThumbs = remember { mutableStateListOf<ImageBitmap>() }
    LaunchedEffect(Unit) {
        if (skyThumbs.isEmpty()) {
            val t = withContext(Dispatchers.Default) { (0 until AiMath.SKIES.size).map { AiPhotoOps.skyBitmap(it, 120, 80, 80).asImageBitmap() } }
            skyThumbs.addAll(t)
        }
    }
    val pickSky = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val b = withContext(Dispatchers.IO) { com.ghostsensei.drive.edit.photo.PhotoRenderer.loadUri(context, uri, 2048) }
            if (b == null) toast(tr("Can't read that photo", "Wo photo khul nahi rahi", "वह फ़ोटो खुल नहीं रही")) else { skyPhoto = b; skyIdx = -1 }
        }
    }

    fun opAndArg(): Pair<String, Double?> = when (tool) {
        AiTool.BOKEH -> "BOKEH" to strength.toDouble()
        AiTool.SKY -> "SKY" to max(0, skyIdx).toDouble()
        AiTool.EXPAND -> expandOp to null
        AiTool.ULTRA_HD -> "UPSCALE" to upFactor.toDouble()
        else -> tool.op to null
    }

    fun maskFor(w: Int, h: Int): Bitmap? {
        if (strokes.isEmpty()) return null
        val m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = ACanvas(m); val long = max(w, h).toFloat()
        val p = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = APaint.Style.STROKE; strokeCap = APaint.Cap.ROUND; strokeJoin = APaint.Join.ROUND }
        for (s in strokes) {
            p.strokeWidth = s.size * long
            if (s.pts.size == 1) { p.style = APaint.Style.FILL; c.drawCircle(s.pts[0].x * w, s.pts[0].y * h, s.size * long / 2, p); p.style = APaint.Style.STROKE; continue }
            val path = android.graphics.Path(); path.moveTo(s.pts[0].x * w, s.pts[0].y * h)
            for (pt in s.pts.drop(1)) path.lineTo(pt.x * w, pt.y * h)
            c.drawPath(path, p)
        }
        return m
    }

    fun ramGb(): Double = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi); mi.totalMem / 1e9
    }.getOrDefault(4.0)

    fun launchBusy(msg: String, block: suspend ((Float) -> Unit) -> Unit) {
        if (busy != null) return
        busy = msg; frac = -1f; error = null
        job = scope.launch {
            try {
                block { f -> frac = f }
            } catch (e: kotlinx.coroutines.CancellationException) {
                toast(tr("Cancelled", "Cancel ho gaya", "रद्द किया"))
            } catch (e: AiToolException) {
                error = e.userMessage
            } catch (e: OutOfMemoryError) {
                error = tr("Not enough memory on phone. Try a smaller photo.", "Phone ki memory kam pad gayi. Chhoti photo pe try karo", "फ़ोन की मेमोरी कम पड़ गई। छोटी फ़ोटो पर कोशिश करें")
            } catch (e: Exception) {
                error = (e.message ?: e.javaClass.simpleName)
            } finally {
                busy = null; frac = -1f; job = null
            }
        }
    }

    fun withModels(op: String, go: () -> Unit) {
        val missing = AiOpSpec.modelsFor(op).mapNotNull { AiModels.byId(it) }.filter { !AiModels.isReady(context, it) && it.zipBytes > 20_000_000 }
        if (missing.isEmpty()) { go(); return }
        val m = missing.first()
        val weak = ramGb() < 3.5
        val optional = AiOpSpec.modelOptional(op)
        val text = buildString {
            append(tr(
                "${m.title}: downloads a ~${m.sizeMb} MB AI model on first use (one-time, works offline afterwards). Use Wi-Fi.",
                "${m.title}: pehli baar ~${m.sizeMb} MB ka AI model download hoga (sirf ek baar, phir bina internet chalega). Wi-Fi pe karo.",
                "${m.title}: पहली बार ~${m.sizeMb} MB का AI मॉडल डाउनलोड होगा (सिर्फ़ एक बार, फिर बिना इंटरनेट चलेगा)। Wi-Fi पर करें।"
            ))
            if (weak) append("\n\n" + tr(
                "Your phone has limited RAM (~${"%.1f".format(ramGb())} GB); this tool may run slowly.",
                "Tere phone mein RAM kam hai (~${"%.1f".format(ramGb())} GB), ye tool dheema chal sakta hai ya fail ho sakta hai.",
                "आपके फ़ोन में RAM कम है (~${"%.1f".format(ramGb())} GB), यह टूल धीमा चल सकता है।"
            ))
            if (optional) append("\n\n" + tr(
                "Can also run without downloading the model (standard fill, Beta).",
                "Bina model ke bhi chalega (simple blur fill, Beta).",
                "बिना मॉडल के भी चलेगा (सामान्य ब्लर फ़िल, Beta)।"
            ))
        }
        askModel = AskModel(text, m, optional, go)
    }

    /**
     * v2.9.53 (Shakti, Nov 21: "Apply dabate hi nayi photo save ho jaati hai - iski jagah result ka preview
     * aur ✓ Apply ho, phir usi photo par aage edit kar sake; final save sirf upar Export se"):
     * Start = process a PREVIEW and show it (hold-to-compare already on the result). No file is saved here.
     */
    fun runPreview() {
        val src = preview ?: return
        val (op, arg) = opAndArg()
        if (tool == AiTool.ERASE && strokes.isEmpty()) {
            toast(tr("Paint over the object you want to remove first", "Pehle us cheez pe brush chalao jo hatani hai", "पहले उस चीज़ पर ब्रश चलाएँ जिसे हटाना है"))
            return
        }
        withModels(op) {
            launchBusy(tr("AI processing…", "AI kaam kar raha hai…", "AI प्रोसेस कर रहा है…")) { prog ->
                val mask = if (op == "ERASE") withContext(Dispatchers.Default) { maskFor(src.width, src.height) } else null
                val geometry = if (tool == AiTool.EXPAND) currentExpand() else null
                val out = if (geometry != null) AiPhotoOps.expandCustom(context, src, geometry, prog)
                    else AiPhotoOps.apply(context, src, op, arg, mask, if (op == "SKY" && skyIdx < 0) skyPhoto else null, prog)
                currentCoroutineContext().ensureActive()
                resultGeometry = geometry
                result = out; resultOp = op; resultArg = arg
            }
        }
    }

    /**
     * v2.9.53: ✓ Apply re-runs the SAME op at full quality and hands the file to the editor as its new
     * session base - no new Drive file, no upload, the editor stays open for more editing.
     */
    fun applyIntoSession() {
        val op = resultOp ?: return
        val arg = resultArg
        withModels(op) {
            launchBusy(tr("Applying at full quality…", "Full quality mein laga raha hoon…", "फ़ुल क्वालिटी में लगा रहा हूँ…")) { prog ->
                val full = withContext(Dispatchers.IO) { loadFull(Int.MAX_VALUE) }
                    ?: throw AiToolException(tr("Can't read this photo", "Photo khul nahi rahi", "फ़ोटो खुल नहीं रही"))
                val mask = if (op == "ERASE") withContext(Dispatchers.Default) { maskFor(full.width, full.height) } else null
                val geometry = resultGeometry
                val cached = withContext(Dispatchers.Default) {
                    result?.takeIf { preview != null && full.sameAs(preview) }
                }
                val out = if (cached != null) cached
                    else if (geometry != null && op.startsWith("EXPAND_")) AiPhotoOps.expandCustom(context, full, geometry, prog)
                    else AiPhotoOps.apply(context, full, op, arg, mask, if (op == "SKY" && skyIdx < 0) skyPhoto else null, prog)
                currentCoroutineContext().ensureActive()
                val file = withContext(Dispatchers.IO) {
                    File.createTempFile("session-ai-", ".png", ImageOps.cacheDir(context)).also { ImageOps.save(out, it, true, quality = 100) }
                }
                try {
                currentCoroutineContext().ensureActive()
                withContext(Dispatchers.Main) {
                    onApplyIntoSession(file)
                    result = null; resultOp = null; resultArg = null; comparing = false
                    strokes.clear()
                }
                } catch(e:Exception) { file.delete();throw e }
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        // ── full-screen preview ──
        BoxWithConstraints(Modifier.weight(1f).fillMaxSize().testTag("editor_preview"), contentAlignment = Alignment.Center) {
            val shown = if (comparing || result == null) preview else result
            // v2.9.53 (Xiaomi reference): Expand shows the would-be canvas - checkered grown area,
            // the photo at its place inside it, a white border and a % badge (below the Canvas).
            val expandPadPrev = if (tool == AiTool.EXPAND && result == null && shown != null)
                AiMath.ratioOf(expandOp)?.let { r -> AiMath.expandPad(shown.width, shown.height, r.first, r.second) } else null
            if (shown == null) CircularProgressIndicator(color = AccentC)
            else if (tool == AiTool.EXPAND && result == null) {
                val g = currentExpand()!!
                ExpandCanvas(shown,g,customExpand,{ geometryState.value=it },Modifier.fillMaxSize())
            } else {
                val bw = constraints.maxWidth.toFloat(); val bh = constraints.maxHeight.toFloat()
                val s = min(bw / shown.width, bh / shown.height)
                val dw = shown.width * s; val dh = shown.height * s
                val ox = (bw - dw) / 2; val oy = (bh - dh) / 2
                val img = remember(shown) { shown.asImageBitmap() }
                val drawing = tool == AiTool.ERASE && result == null
                Canvas(Modifier.fillMaxSize().pointerInput(drawing, ox, oy, dw, dh) {
                    if (!drawing) return@pointerInput
                    fun norm(o: Offset) = Offset(((o.x - ox) / dw).coerceIn(0f, 1f), ((o.y - oy) / dh).coerceIn(0f, 1f))
                    detectDragGestures(
                        onDragStart = { current.clear(); current.add(norm(it)) },
                        onDrag = { ch, _ -> current.add(norm(ch.position)) },
                        onDragEnd = { if (current.isNotEmpty()) strokes.add(Stroke2(current.toList(), brush)); current.clear() },
                        onDragCancel = { current.clear() },
                    )
                }.pointerInput(drawing, ox, oy, dw, dh) {
                    if (!drawing) return@pointerInput
                    detectTapGestures { o -> strokes.add(Stroke2(listOf(Offset(((o.x - ox) / dw).coerceIn(0f, 1f), ((o.y - oy) / dh).coerceIn(0f, 1f))), brush)) }
                }) {
                    if (expandPadPrev != null && (expandPadPrev.newW > shown.width || expandPadPrev.newH > shown.height)) {
                        val s2 = min(bw / expandPadPrev.newW, bh / expandPadPrev.newH)
                        val ew = expandPadPrev.newW * s2; val eh = expandPadPrev.newH * s2
                        val ex = (bw - ew) / 2; val ey = (bh - eh) / 2
                        // (no clipRect wrapper: unresolved in this Compose setup; the 1px cell overlap is
                        // covered by the white border drawn below)
                        drawRect(Color(0xFF2A2A2E), Offset(ex, ey), androidx.compose.ui.geometry.Size(ew, eh))
                        run {
                            val cells = 18
                            val cw = ew / cells; val chh = eh / cells
                            // v2.9.57: 0 until cells (19th column/row used to spill one full cell past the
                            // right/bottom edge); the remaining 1px cell overlap is covered by the border.
                            for (iy in 0 until cells) for (ix in 0 until cells) {
                                if ((ix + iy) % 2 == 0) drawRect(Color(0xFF3F3F44), Offset(ex + ix * cw, ey + iy * chh), androidx.compose.ui.geometry.Size(cw + 1f, chh + 1f))
                            }
                        }
                        drawRect(Color.White.copy(alpha = 0.85f), Offset(ex, ey), androidx.compose.ui.geometry.Size(ew, eh), style = Stroke(width = 2f))
                        drawImage(img, dstOffset = IntOffset((ex + expandPadPrev.offX * s2).toInt(), (ey + expandPadPrev.offY * s2).toInt()), dstSize = IntSize((shown.width * s2).toInt(), (shown.height * s2).toInt()))
                    } else {
                        drawImage(img, dstOffset = IntOffset(ox.toInt(), oy.toInt()), dstSize = IntSize(dw.toInt(), dh.toInt()))
                    }
                    if (drawing) {
                        val long = max(dw, dh)
                        fun paint(pts: List<Offset>, size: Float) {
                            if (pts.isEmpty()) return
                            if (pts.size == 1) { drawCircle(Color(0x88FF3B30), size * long / 2, Offset(ox + pts[0].x * dw, oy + pts[0].y * dh)); return }
                            val path = androidx.compose.ui.graphics.Path().apply {
                                moveTo(ox + pts[0].x * dw, oy + pts[0].y * dh); pts.drop(1).forEach { lineTo(ox + it.x * dw, oy + it.y * dh) }
                            }
                            drawPath(path, Color(0x88FF3B30), style = Stroke(width = size * long, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        strokes.forEach { paint(it.pts, it.size) }
                        paint(current.toList(), brush)
                    }
                }
            }
            if (result != null) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.6f))
                .pointerInput(Unit) { detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false }) }
                .padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(if (comparing) tr("Before", "Pehle", "पहले") else tr("Hold: before", "Dabao: pehle", "दबाएँ: पहले"), color = Color.White, fontSize = 12.sp)
            }
            busy?.let { msg ->
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        if (frac in 0f..1f) LinearProgressIndicator(progress = { frac }, color = AccentC, modifier = Modifier.width(220.dp))
                        else CircularProgressIndicator(color = AccentC)
                        Spacer(Modifier.height(10.dp))
                        Text(msg + if (frac in 0f..1f) " ${(frac * 100).toInt()}%" else "", color = Color.White, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { job?.cancel() }) { Text(tr("Cancel", "Cancel", "रद्द करें"), color = Color.White) }

                        }
                        Spacer(Modifier.height(6.dp))

                    }
                }
            }

        }

        // ── panel ──
        Column(Modifier.fillMaxWidth().height(232.dp).background(PanelC).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                // v2.9.53 (Shakti, Nov 21 app-wide motion): switching AI tools crossfades the
                // options instead of snapping between layouts.
                Crossfade(targetState = tool, animationSpec = tween(180, easing = FastOutSlowInEasing), label = "aiToolOptions") { panelTool ->
                Column(Modifier.fillMaxWidth()) {
                when (panelTool) {
                    AiTool.ERASE -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Brush", "Brush", "ब्रश"), color = Color.White, fontSize = 12.sp)
                            Slider(value = brush, onValueChange = { brush = it }, valueRange = 0.01f..0.15f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                            TextButton(enabled = strokes.isNotEmpty() && result == null, onClick = { strokes.removeAt(strokes.lastIndex) }) { Text(tr("Undo", "Undo", "पहले जैसा")) }
                            TextButton(enabled = strokes.isNotEmpty() || result != null, onClick = { strokes.clear(); result = null; resultOp = null }) { Text(tr("Clear", "Saaf", "साफ़")) }
                        }
                    }
                    AiTool.BOKEH -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Strength", "Taakat", "ताक़त"), color = Color.White, fontSize = 12.sp)
                        Slider(value = strength, onValueChange = { strength = it }, valueRange = 0f..1f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                    }
                    AiTool.SKY -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        skyThumbs.forEachIndexed { i, th ->
                            val lbl = skyLabel(i)
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { skyIdx = i }) {
                                Image(th, lbl, contentScale = ContentScale.Crop, modifier = Modifier.size(60.dp, 40.dp).clip(RoundedCornerShape(6.dp))
                                    .border(2.dp, if (skyIdx == i) AccentC else Color.Transparent, RoundedCornerShape(6.dp)))
                                Text(lbl, color = Color.White, fontSize = 10.sp)
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { pickSky.launch("image/*") }) {
                            Box(Modifier.size(60.dp, 40.dp).clip(RoundedCornerShape(6.dp)).background(Color.DarkGray)
                                .border(2.dp, if (skyIdx < 0) AccentC else Color.Transparent, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("+", color = Color.White) }
                            Text(tr("Custom photo", "Apni photo", "अपनी फ़ोटो"), color = Color.White, fontSize = 10.sp)
                        }
                    }
                    AiTool.EXPAND -> Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = customExpand, onClick = { customExpand = true }, label = { Text("Custom") }, modifier=Modifier.testTag("expand_custom"))
                        listOf("EXPAND_9_16" to "9:16", "EXPAND_1_1" to "1:1", "EXPAND_4_5" to "4:5", "EXPAND_16_9" to "16:9").forEach { (o, l) ->
                            FilterChip(selected = !customExpand && expandOp == o, onClick = { expandOp = o; customExpand=false; preview?.let { p -> AiMath.ratioOf(o)?.let { r -> geometryState.value=ExpandGeometry.preset(p.width,p.height,r.first,r.second) } } }, label = { Text(l) })
                        }
                        Text("Beta", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFFFCC00)).padding(horizontal = 4.dp))
                    }
                    AiTool.ULTRA_HD -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = upFactor == 2, onClick = { upFactor = 2 }, label = { Text("2×") })
                        FilterChip(selected = upFactor == 4, onClick = { upFactor = 4 }, label = { Text("4×") })
                    }
                    AiTool.CUTOUT -> {}
                    AiTool.BLUR_FACES, AiTool.PIXELATE_FACES -> {}
                }
                }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (result != null) {
                        // v2.9.53: a result preview is up - ✓ Apply puts it back INTO the editing session (no save,
                        // no upload), Discard drops it. The final save happens only from the editor's top Export.
                        OutlinedButton(
                            enabled = busy == null && trackId == null,
                            onClick = { result = null; resultOp = null; resultArg = null },
                            modifier = Modifier.weight(1f),
                        ) { Text(tr("Discard", "Hatao", "हटाएँ"), color = Color.White) }
                        Button(
                            enabled = busy == null && trackId == null,
                            onClick = { applyIntoSession() },
                            modifier = Modifier.weight(2f).testTag("ai_apply"),
                        ) { Text(tr("✓ Apply", "✓ Apply", "✓ लगाएँ")) }
                    } else {
                        Button(
                            enabled = preview != null && busy == null && trackId == null,
                            onClick = { runPreview() },
                            modifier = Modifier.fillMaxWidth().testTag("ai_start"),
                        ) {
                            val label = when {
                                tool == AiTool.ULTRA_HD -> tr("Preview Ultra HD", "Ultra HD preview dekho", "अल्ट्रा HD प्रीव्यू")
                                else -> tr("Start", "Start", "शुरू करें")
                            }
                            Text(label)
                        }
                    }
                }
            }
            val unlocked = runCatching { com.ghostsensei.drive.core.PremiumGate.aiEditsUnlocked() }.getOrDefault(true)
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("AI edits", "AI edits", "AI एडिट"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                Text("PREMIUM", color = Color(0xFF1A1405), fontWeight = FontWeight.Bold, fontSize = 10.sp,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFE0A526)).padding(horizontal = 6.dp, vertical = 2.dp))
                Spacer(Modifier.weight(1f))
                if (!unlocked) androidx.compose.material3.Icon(Icons.Filled.Lock, tr("Locked", "Locked", "लॉक"), tint = Color.White)
            }
            if (!unlocked) {
                Text(tr("AI edits are part of Ghost Drive Premium.", "AI edits Ghost Drive Premium mein hain.", "AI एडिट Ghost Drive प्रीमियम में हैं।"),
                    color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
            }
            if (unlocked) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp, start = 6.dp, end = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AiTool.entries.forEach { t ->
                    val sel = t == tool
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (sel) AccentC.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                        .clickable(enabled = busy == null) { if (tool != t) { tool = t; result = null; resultOp = null; resultGeometry=null; error = null; comparing = false } }
                        .padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text("✦", color = if (sel) AccentC else Color.White, fontSize = 14.sp)
                        Text(t.title(), color = if (sel) AccentC else Color.White, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }

    askModel?.let { ask ->
        AlertDialog(
            onDismissRequest = { askModel = null },
            title = { Text(tr("Download AI model?", "AI model download karein?", "AI मॉडल डाउनलोड करें?")) },
            text = { Text(ask.text) },
            confirmButton = {
                TextButton(onClick = {
                    askModel = null
                    launchBusy(tr("Downloading AI model…", "AI model download ho raha hai…", "AI मॉडल डाउनलोड हो रहा है…")) { prog ->
                        AiModels.ensure(context, ask.model) { d, t -> if (t > 0) prog(d.toFloat() / t) }
                    }
                    val dl = job
                    scope.launch { dl?.join(); if (AiModels.isReady(context, ask.model)) ask.go() }
                }) { Text(tr("Download", "Download", "डाउनलोड")) }
            },
            dismissButton = {
                Row {
                    if (ask.optional) TextButton(onClick = { askModel = null; ask.go() }) { Text(tr("Without model", "Bina model", "बिना मॉडल")) }
                    TextButton(onClick = { askModel = null }) { Text(tr("Cancel", "Cancel", "रद्द करें")) }
                }
            },
        )
    }
}

private class AskModel(val text: String, val model: AiModels.Model, val optional: Boolean, val go: () -> Unit)
