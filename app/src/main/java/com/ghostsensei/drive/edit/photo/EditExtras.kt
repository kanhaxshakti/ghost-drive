package com.ghostsensei.drive.edit.photo

import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.edit.ImageOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val XAccent = Color(0xFF8B7CFF)
private val XPanel = Color(0xFF111218)
private val XChip = Color(0xFF1E2029)
private val XSwatches = listOf(0xFFFFFFFF, 0xFF000000, 0xFF111218, 0xFFF5E6C8, 0xFFFF2D55, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF0A84FF, 0xFF8B7CFF, 0xFFD4AF37).map { it.toInt() }

// ───────────────────────── meme ─────────────────────────

/** Top + bottom meme text layers (bold white, black outline, upper case). */
fun memeLayers(top: String, bottom: String, idGen: () -> Long = { System.nanoTime() }): List<TextLayer> = buildList {
    if (top.isNotBlank()) add(TextLayer(idGen(), MemeMath.text(top), bold = true, shadow = false, effect = TextEffect.MEME, t = BoxTransform(cy = MemeMath.TOP_Y, size = 0.1f)))
    if (bottom.isNotBlank()) add(TextLayer(idGen() + 1, MemeMath.text(bottom), bold = true, shadow = false, effect = TextEffect.MEME, t = BoxTransform(cy = MemeMath.BOTTOM_Y, size = 0.1f)))
}

@Composable
fun MemeDialog(onDismiss: () -> Unit, onDone: (String, String) -> Unit) {
    var top by remember { mutableStateOf("") }
    var bottom by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Meme text", "Meme text", "मीम टेक्स्ट")) },
        text = {
            Column {
                OutlinedTextField(top, { top = it }, label = { Text(tr("Top text", "Upar ka text", "ऊपर का टेक्स्ट")) }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(bottom, { bottom = it }, label = { Text(tr("Bottom text", "Neeche ka text", "नीचे का टेक्स्ट")) }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = top.isNotBlank() || bottom.isNotBlank(), onClick = { onDone(top, bottom) }) { Text(tr("Add", "Lagao", "लगाएँ")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Rehne do", "रद्द करें")) } },
    )
}

// ───────────────────────── watermark ─────────────────────────

data class WatermarkSpec(val text: String, val cell: Int = WatermarkMath.DEFAULT_CELL, val opacity: Float = 0.6f, val size: Float = 0.045f, val color: Int = -0x1)

/** The watermark as a text layer placed for a w×h photo. */
fun watermarkLayer(spec: WatermarkSpec, w: Int, h: Int, id: Long = System.nanoTime()): TextLayer {
    val base = TextLayer(id, spec.text.ifBlank { "Cloud Ghost" }, bold = true, color = spec.color, shadow = true, alpha = spec.opacity.coerceIn(0.05f, 1f),
        t = BoxTransform(size = spec.size.coerceIn(0.015f, 0.3f)))
    val (bw, bh) = runCatching {
        val m = PhotoRenderer.measure(base, w.toFloat(), h.toFloat())
        m.boxW / max(1, w) to m.boxH / max(1, h)
    }.getOrDefault(0.3f to 0.06f)
    val (cx, cy) = WatermarkMath.centre(spec.cell, bw, bh)
    return base.copy(t = base.t.copy(cx = cx, cy = cy))
}

@Composable
fun WatermarkDialog(onDismiss: () -> Unit, onApply: (WatermarkSpec) -> Unit, onBatch: (WatermarkSpec) -> Unit) {
    var text by remember { mutableStateOf(runCatching { Graph.prefs.plainString("edit_watermark_text", "") }.getOrDefault("")) }
    var cell by remember { mutableIntStateOf(WatermarkMath.DEFAULT_CELL) }
    var opacity by remember { mutableFloatStateOf(0.6f) }
    var size by remember { mutableFloatStateOf(0.045f) }
    var color by remember { mutableIntStateOf(-0x1) }
    fun spec(): WatermarkSpec { runCatching { Graph.prefs.setPlainString("edit_watermark_text", text.trim()) }; return WatermarkSpec(text.trim(), cell, opacity, size, color) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Watermark", "Watermark", "वॉटरमार्क")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(text, { text = it }, label = { Text(tr("Your name / logo text", "Tera naam / logo text", "आपका नाम / लोगो टेक्स्ट")) }, singleLine = true)
                Spacer(Modifier.height(10.dp))
                Text(tr("Position", "Jagah", "जगह"), fontSize = 12.sp)
                Column(Modifier.padding(top = 4.dp).border(1.dp, Color.Gray.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(4.dp)) {
                    for (r in 0 until 3) Row {
                        for (c in 0 until 3) {
                            val i = r * 3 + c
                            Box(Modifier.size(width = 54.dp, height = 34.dp).padding(2.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (cell == i) XAccent else Color.Gray.copy(alpha = 0.25f)).clickable { cell = i })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(tr("Opacity", "Opacity", "पारदर्शिता") + " ${(opacity * 100).roundToInt()}%", fontSize = 12.sp)
                Slider(opacity, { opacity = it }, valueRange = 0.1f..1f)
                Text(tr("Size", "Size", "साइज़"), fontSize = 12.sp)
                Slider(size, { size = it }, valueRange = 0.02f..0.12f)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(-0x1, -0x1000000, 0xFFFFCC00.toInt(), 0xFF8B7CFF.toInt(), 0xFFFF2D55.toInt()).forEach { c ->
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c)).border(if (c == color) 3.dp else 1.dp, if (c == color) XAccent else Color.Gray, CircleShape).clickable { color = c })
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { onBatch(spec()) }) { Text(tr("Apply to many photos…", "Kai photos pe lagao…", "कई फ़ोटो पर लगाएँ…"), maxLines = 1) }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(spec()) }) { Text(tr("Add to this photo", "Is photo pe lagao", "इस फ़ोटो पर लगाएँ")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Rehne do", "रद्द करें")) } },
    )
}

/** Watermarks each picked photo and queues it to Drive as a new "(watermark)" file. Returns how many were saved. */
suspend fun batchWatermark(context: android.content.Context, uris: List<Uri>, spec: WatermarkSpec, folderId: String?, progress: (Int, Int) -> Unit): Int =
    withContext(Dispatchers.Default) {
        val sourceAccount=com.ghostsensei.drive.data.Accounts.activeId(context);val sourceRepo=Graph.repo
        fun requireAccount(){check(com.ghostsensei.drive.data.Accounts.activeId(context)==sourceAccount && Graph.repo===sourceRepo){"Account changed. Reopen the tool in its original account."}}
        val out = ArrayList<Uri>()
        uris.forEachIndexed { i, uri ->
            progress(i, uris.size)
            runCatching {
                val src = PhotoRenderer.loadUri(context, uri, 3072) ?: return@runCatching
                val layer = watermarkLayer(spec, src.width, src.height)
                val img = PhotoRenderer.renderFinal(src, null, null, PhotoEditState(layers = listOf(layer)), null)
                val name = runCatching { uri.lastPathSegment?.substringAfterLast('/') }.getOrNull()?.takeIf { it.isNotBlank() } ?: "photo_${i + 1}.jpg"
                val file = File(ImageOps.cacheDir(context), ImageOps.outName(name, "watermark", "jpg"))
                ImageOps.save(img, file, png = false)
                if (img !== src) img.recycle(); src.recycle()
                out += FileProvider.getUriForFile(context, context.packageName + ".files", file)
            }
        }
        progress(uris.size, uris.size)
        if (out.isNotEmpty()) withContext(Dispatchers.Main) { requireAccount();sourceRepo.enqueueUploads(out, folderId, persist = false,expectedExternalAccount=sourceAccount) }
        out.size
    }

// ───────────────────────── collage ─────────────────────────

object CollageRender {
    /** Draws the collage on a w×h canvas. */
    fun draw(c: ACanvas, w: Int, h: Int, photos: List<Bitmap>, cells: List<CollageMath.Cell>, spacingFrac: Float, radiusFrac: Float, bg: Int) {
        c.drawColor(bg)
        val m = min(w, h).toFloat()
        val spacing = spacingFrac * m; val radius = radiusFrac * m
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        cells.forEachIndexed { i, cell ->
            val b = photos.getOrNull(i) ?: return@forEachIndexed
            val r = CollageMath.cellPx(cell, w, h, spacing)
            val dst = RectF(r[0], r[1], r[2], r[3])
            val src = CollageMath.cover(b.width, b.height, dst.width(), dst.height())
            c.save()
            if (radius > 0f) c.clipPath(Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) })
            c.drawBitmap(b, Rect(src[0], src[1], src[0] + src[2], src[1] + src[3]), dst, paint)
            c.restore()
        }
    }

    fun render(photos: List<Bitmap>, cells: List<CollageMath.Cell>, ratio: Float, spacingFrac: Float, radiusFrac: Float, bg: Int, long: Int = 2048): Bitmap {
        val (w, h) = CollageMath.canvas(ratio, long)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        draw(ACanvas(out), w, h, photos, cells, spacingFrac, radiusFrac, bg)
        return out
    }
}

private val CollageRatios = listOf("1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "9:16" to 9f / 16f, "16:9" to 16f / 9f)

/** Collage / grid maker: 2–9 photos from the phone, several layouts per count, spacing, corners, background. Saves to Drive. */
@Composable
fun CollageScreen(onClose: () -> Unit, toast: (String) -> Unit, folderId: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sourceAccount=remember{com.ghostsensei.drive.data.Accounts.activeId(context)};val sourceRepo=remember{Graph.repo}
    val photos = remember { mutableStateListOf<Bitmap>() }
    var layoutIdx by remember { mutableIntStateOf(0) }
    var ratioIdx by remember { mutableIntStateOf(0) }
    var spacing by remember { mutableFloatStateOf(0.015f) }
    var radius by remember { mutableFloatStateOf(0.02f) }
    var bg by remember { mutableIntStateOf(-0x1) }
    var busy by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        busy = tr("Loading photos…", "Photos load ho rahi hain…", "फ़ोटो लोड हो रही हैं…")
        scope.launch {
            val room = (9 - photos.size).coerceAtLeast(0)
            val loaded = withContext(Dispatchers.IO) { uris.take(room).mapNotNull { u -> runCatching { PhotoRenderer.loadUri(context, u, 1280) }.getOrNull() } }
            photos.addAll(loaded); layoutIdx = 0
            if (uris.size > room) toast(tr("Up to 9 photos", "Zyada se zyada 9 photos", "अधिकतम 9 फ़ोटो"))
            busy = null
        }
    }
    BackHandler { if (busy == null) onClose() }
    val n = photos.size
    val layouts = if (n >= 2) CollageMath.layouts(n) else emptyList()
    val cells = layouts.getOrNull(layoutIdx) ?: layouts.firstOrNull() ?: emptyList()
    val ratio = CollageRatios[ratioIdx].second

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                IconButton(onClick = { if (busy == null) onClose() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wapas", "वापस"), tint = Color.White) }
                Text(tr("Collage", "Collage", "कोलाज"), color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                TextButton(onClick = { runCatching { pick.launch("image/*") } }) { Text(tr("+ Photos", "+ Photos", "+ फ़ोटो"), maxLines = 1, softWrap = false) }
                Button(enabled = n >= 2 && busy == null, onClick = {
                    busy = tr("Saving collage…", "Collage save ho raha hai…", "कोलाज सेव हो रहा है…")
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.Default) {
                                val out = CollageRender.render(photos.toList(), cells, ratio, spacing, radius, bg)
                                val file = File(ImageOps.cacheDir(context), ImageOps.outName("Collage.jpg", "${n} photos", "jpg"))
                                ImageOps.save(out, file, png = false); out.recycle()
                                FileProvider.getUriForFile(context, context.packageName + ".files", file)
                            }
                        }.onSuccess { uri ->
                            check(com.ghostsensei.drive.data.Accounts.activeId(context)==sourceAccount && Graph.repo===sourceRepo){"Account changed. Reopen this collage in its original account."}
                            sourceRepo.enqueueUploads(listOf(uri), folderId, persist = false,expectedExternalAccount=sourceAccount)
                            toast(tr("Collage saved, uploading to Drive", "Collage ban gaya, Drive pe upload ho raha hai", "कोलाज बन गया, ड्राइव पर अपलोड हो रहा है"))
                            busy = null; onClose()
                        }.onFailure {
                            busy = null
                            toast(if (it is OutOfMemoryError) tr("Not enough memory, try fewer photos", "Memory kam hai, kam photos lo", "मेमोरी कम है, कम फ़ोटो लें") else (it.message ?: "error"))
                        }
                    }
                }) { Text(tr("Save", "Save", "सेव"), maxLines = 1) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                if (n < 2) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(tr("Pick 2 to 9 photos", "2 se 9 photos chuno", "2 से 9 फ़ोटो चुनें"), color = Color.White, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { runCatching { pick.launch("image/*") } }) { Text(tr("Choose photos", "Photos chuno", "फ़ोटो चुनें")) }
                        if (n == 1) Text(tr("1 picked, add one more", "1 chuni, ek aur lo", "1 चुनी, एक और लें"), color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(top = 8.dp))
                    }
                } else {
                    Canvas(Modifier.fillMaxWidth().aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f)) {
                        val w = size.width.roundToInt().coerceAtLeast(2); val h = size.height.roundToInt().coerceAtLeast(2)
                        drawIntoCanvas { c -> runCatching { CollageRender.draw(c.nativeCanvas, w, h, photos.toList(), cells, spacing, radius, bg) } }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(XPanel).padding(12.dp)) {
                if (layouts.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        layouts.forEachIndexed { i, l ->
                            Box(Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(XChip)
                                .border(2.dp, if (i == layoutIdx) XAccent else Color.Transparent, RoundedCornerShape(8.dp)).clickable { layoutIdx = i }.padding(5.dp)) {
                                Canvas(Modifier.fillMaxSize()) {
                                    l.forEach { cell ->
                                        drawRect(if (i == layoutIdx) XAccent else Color.White.copy(alpha = 0.7f),
                                            androidx.compose.ui.geometry.Offset(cell.l * size.width + 1.5f, cell.t * size.height + 1.5f),
                                            androidx.compose.ui.geometry.Size((cell.w * size.width - 3f).coerceAtLeast(1f), (cell.h * size.height - 3f).coerceAtLeast(1f)))
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CollageRatios.forEachIndexed { i, (label, _) -> FilterChip(selected = ratioIdx == i, onClick = { ratioIdx = i }, label = { Text(label, maxLines = 1, softWrap = false) }) }
                    if (n > 0) TextButton(onClick = { photos.clear(); layoutIdx = 0 }) { Text(tr("Clear", "Saaf", "साफ़"), maxLines = 1, softWrap = false) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Spacing", "Gap", "दूरी"), color = Color.White, fontSize = 13.sp, modifier = Modifier.width(80.dp), maxLines = 1, softWrap = false)
                    Slider(spacing, { spacing = it }, valueRange = 0f..0.06f, modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Corners", "Kone", "कोने"), color = Color.White, fontSize = 13.sp, modifier = Modifier.width(80.dp), maxLines = 1, softWrap = false)
                    Slider(radius, { radius = it }, valueRange = 0f..0.08f, modifier = Modifier.weight(1f))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    XSwatches.forEach { c ->
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c)).border(if (c == bg) 3.dp else 1.dp, if (c == bg) XAccent else Color.White.copy(alpha = 0.4f), CircleShape).clickable { bg = c })
                    }
                }
            }
        }
        busy?.let { msg ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).clickable(enabled = true) { }, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = XAccent); Spacer(Modifier.height(12.dp)); Text(msg, color = Color.White)
                }
            }
        }
    }
}
