package com.ghostsensei.drive.ui.settings

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.ThemeColorsUtil
import com.ghostsensei.drive.data.ThemeEntry
import com.ghostsensei.drive.data.ThemeIndex
import com.ghostsensei.drive.data.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** v2.9.8 theme store: themes are NOT in the APK. The list + previews come from the Ghost Drive site; a theme is downloaded only on tap. */
private object PreviewCache {
    val mem = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
}

@Composable
private fun RemotePreview(path: String, modifier: Modifier) {
    var bmp by remember(path) { mutableStateOf(PreviewCache.mem.get(path)) }
    LaunchedEffect(path) {
        if (bmp == null && path.isNotBlank()) {
            bmp = withContext(Dispatchers.IO) {
                runCatching { ThemeStore.fetchBytes(path, 400_000).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) } }.getOrNull()
            }?.also { PreviewCache.mem.put(path, it) }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: CircularProgressIndicator(Modifier.size(22.dp).align(Alignment.Center), strokeWidth = 2.dp)
    }
}

@Composable
fun ThemeStoreDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var index by remember { mutableStateOf<ThemeIndex?>(null) }
    var failed by remember { mutableStateOf(false) }
    var cat by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<ThemeEntry?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    val installed by ThemeStore.installed.collectAsState()
    val applied by Graph.prefs.storeTheme.collectAsState()
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        failed = false
        ThemeStore.loadInstalled(ctx)
        index = runCatching { ThemeStore.fetchIndex() }.getOrNull()
        failed = index == null
    }
    // v2.9.9: applying a theme (or going back to default) soft-restarts the screen so every part picks up the new look —
    // same process, same Telegram session, same tab, no permission prompts, no re-login.
    var applying by remember { mutableStateOf<String?>(null) }
    fun applySoftRestart(id: String?, name: String) {
        applying = name
        scope.launch {
            Graph.prefs.setStoreTheme(id)
            kotlinx.coroutines.delay(700)
            val act = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
            if (act != null) act.recreate() else { applying = null; Toast.makeText(ctx, tr("Theme applied", "Theme lag gaya", "थीम लग गई"), Toast.LENGTH_SHORT).show() }
        }
    }
    fun apply(e: ThemeEntry) {
        if (busy != null) return
        busy = e.id
        scope.launch {
            val r = runCatching { if (installed.none { it.id == e.id }) ThemeStore.download(ctx, e) else Unit }
            busy = null
            if (r.isSuccess) {
                open = null
                applySoftRestart(e.id, e.name)
            } else Toast.makeText(ctx, tr("Download failed. Check internet.", "Download nahi hua. Internet check karo.", "डाउनलोड नहीं हुआ। इंटरनेट देखें।"), Toast.LENGTH_SHORT).show()
        }
    }
    applying?.let { nm ->
        Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f)) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(14.dp))
                    Text(tr("Applying $nm…", "$nm lag raha hai…", "$nm लग रहा है…"), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = com.ghostsensei.drive.ui.rememberKeyboardSafeBottom())) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, tr("Close", "Band karo", "बंद करें")) }
                    Column(Modifier.weight(1f)) {
                        Text(tr("Theme store", "Theme store", "थीम स्टोर"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            index?.let { tr("${it.themes.size} themes · download only what you like", "${it.themes.size} themes · jo pasand aaye wahi download", "${it.themes.size} थीम · जो पसंद आए वही डाउनलोड") } ?: "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (applied != null) TextButton(onClick = { applySoftRestart(null, tr("Default", "Default", "डिफ़ॉल्ट")) }) { Text(tr("Use default", "Default theme", "डिफ़ॉल्ट")) }
                }
                val idx = index
                when {
                    idx == null && failed -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(tr("Couldn't load themes. Check internet.", "Themes load nahi hue. Internet check karo.", "थीम लोड नहीं हुईं। इंटरनेट देखें।"))
                        Spacer(Modifier.height(8.dp)); Button(onClick = { reload++ }) { Text(tr("Retry", "Dobara", "फिर से")) }
                    }
                    idx == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else -> {
                        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { FilterChip(selected = cat == null, onClick = { cat = null }, label = { Text(tr("All", "Sab", "सभी")) }) }
                            if (installed.isNotEmpty()) item { FilterChip(selected = cat == "_mine", onClick = { cat = "_mine" }, label = { Text(tr("Downloaded", "Downloaded", "डाउनलोड की गईं")) }) }
                            items(idx.categories, key = { it.id }) { c -> FilterChip(selected = cat == c.id, onClick = { cat = c.id }, label = { Text(c.name) }) }
                        }
                        val list = if (cat == "_mine") idx.themes.filter { e -> installed.any { it.id == e.id } } else ThemeColorsUtil.inCategory(idx, cat)
                        LazyVerticalGrid(GridCells.Adaptive(104.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
                            items(list, key = { it.id }) { e ->
                                val isOn = applied == e.id
                                Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable { open = e }) {
                                    Box {
                                        RemotePreview(e.preview, Modifier.fillMaxWidth().aspectRatio(240f / 427f).clip(RoundedCornerShape(14.dp))
                                            .border(if (isOn) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)))
                                        if (isOn) Box(Modifier.padding(6.dp).size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).align(Alignment.TopEnd), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                                        }
                                        // v2.9.9: premium packs (Ghost Prime: own icons + rounder premium UI) get a small PRIME tag
                                        if (e.premium) Text("PRIME", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF1A1405),
                                            modifier = Modifier.padding(6.dp).align(Alignment.TopStart).clip(RoundedCornerShape(6.dp))
                                                .background(Brush.linearGradient(listOf(Color(0xFFF5D98B), Color(0xFFD4A84B)))).padding(horizontal = 6.dp, vertical = 2.dp))
                                    }
                                    Text(e.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    open?.let { e ->
        val have = installed.any { it.id == e.id }
        Dialog(onDismissRequest = { open = null }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text((index?.categories?.firstOrNull { it.id == e.category }?.name ?: e.category) + " · " + formatBytes(e.bytes),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    RemotePreview(e.preview_large.ifBlank { e.preview }, Modifier.fillMaxWidth(0.78f).aspectRatio(540f / 960f).clip(RoundedCornerShape(16.dp)))
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (have) OutlinedButton(onClick = {
                            if (applied == e.id) Graph.prefs.setStoreTheme(null)
                            ThemeStore.remove(ctx, e.id); open = null
                        }) { Text(tr("Remove", "Hatao", "हटाएँ")) }
                        Button(onClick = { apply(e) }, enabled = busy == null) {
                            if (busy == e.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            else Text(if (have) tr("Apply", "Lagao", "लगाएँ") else tr("Download & apply", "Download karke lagao", "डाउनलोड करके लगाएँ"))
                        }
                    }
                }
            }
        }
    }
}

/** v2.9.8 custom accent: type #RRGGBB (live preview + validation) or pick from a simple palette / hue slider. */
@Composable
fun CustomAccentDialog(initial: Long?, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var text by remember { mutableStateOf(initial?.let { ThemeColorsUtil.toHex(it) } ?: "#") }
    val initialHsv = remember(initial) { FloatArray(3).also { android.graphics.Color.colorToHSV((initial ?: 0xFFA996FFL).toInt(), it) } }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }
    fun selectColor(argb: Long) {
        text=ThemeColorsUtil.toHex(argb)
        val hsv=FloatArray(3);android.graphics.Color.colorToHSV(argb.toInt(),hsv)
        hue=hsv[0];saturation=hsv[1];value=hsv[2]
    }
    fun updateHsv(h:Float,s:Float,v:Float) {
        hue=h;saturation=s;value=v
        text=ThemeColorsUtil.toHex(android.graphics.Color.HSVToColor(floatArrayOf(h,s,v)).toLong() and 0xFFFFFFFFL)
    }
    val parsed = ThemeColorsUtil.parseHex(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Custom colour", "Apna colour", "अपना रंग")) },
        text = {
            Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()), horizontalAlignment=Alignment.CenterHorizontally) {
                ColorWheel(hue,saturation,value,{ h,s -> updateHsv(h,s,value) },Modifier.size(200.dp).testTag("accent_colour_wheel"))
                Text(tr("Brightness", "Brightness", "चमक"),style=MaterialTheme.typography.labelMedium,modifier=Modifier.align(Alignment.Start))
                Slider(value=value,onValueChange={ updateHsv(hue,saturation,it) },valueRange=0f..1f,modifier=Modifier.testTag("accent_brightness"))
                Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(12.dp)).background(parsed?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Text(if (parsed == null) tr("Enter a code like #FF6FB5", "#FF6FB5 jaisa code daalo", "#FF6FB5 जैसा कोड डालें") else ThemeColorsUtil.toHex(parsed), color = if(parsed != null && Color(parsed).luminance()>0.45f) Color.Black else Color.White, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text, onValueChange = { v ->
                        text = ("#" + v.removePrefix("#").filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }.take(6)).uppercase()
                        ThemeColorsUtil.parseHex(text)?.let { selectColor(it) }
                    },
                    singleLine = true, isError = text.length > 1 && parsed == null, label = { Text("#RRGGBB") }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                val swatches = listOf(0xFFFF6FB5, 0xFFB388FF, 0xFF00E5FF, 0xFF00C853, 0xFFFFD600, 0xFFFF6D00, 0xFFFF1744, 0xFF2979FF, 0xFF1DE9B6, 0xFFFFFFFF)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    swatches.forEach { s -> Box(Modifier.size(24.dp).clip(CircleShape).background(Color(s)).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape).clickable { selectColor(s) }) }
                }
            }
        },
        confirmButton = { TextButton(enabled = parsed != null, onClick = { parsed?.let(onSave) }) { Text(tr("Save", "Save karo", "सेव करें")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

/** HSV disk: angle is hue, radius is saturation. Value is the separate brightness slider. */
@Composable
private fun ColorWheel(hue:Float,saturation:Float,value:Float,onPick:(Float,Float)->Unit,modifier:Modifier=Modifier) {
    val latest by rememberUpdatedState(onPick)
    androidx.compose.foundation.Canvas(modifier.pointerInput(Unit) {
        fun pick(p:androidx.compose.ui.geometry.Offset) {
            val dx=p.x-size.width/2f;val dy=p.y-size.height/2f;val r=minOf(size.width,size.height)/2f-8.dp.toPx()
            val h=((kotlin.math.atan2(dy,dx)*180f/kotlin.math.PI.toFloat())+360f)%360f
            latest(h,(kotlin.math.sqrt(dx*dx+dy*dy)/r).coerceIn(0f,1f))
        }
        awaitEachGesture {
            val down=awaitFirstDown();pick(down.position);down.consume()
            do { val event=awaitPointerEvent();event.changes.firstOrNull()?.let { pick(it.position) };event.changes.forEach{it.consume()} }
            while(event.changes.any{it.pressed})
        }
    }) {
        val r=minOf(size.width,size.height)/2f-8.dp.toPx()
        drawCircle(Brush.sweepGradient(listOf(Color.Red,Color.Yellow,Color.Green,Color.Cyan,Color.Blue,Color.Magenta,Color.Red)),r)
        drawCircle(Brush.radialGradient(listOf(Color.White,Color.Transparent),radius=r),r)
        drawCircle(Color.Black.copy(alpha=1f-value),r)
        val theta=hue*kotlin.math.PI.toFloat()/180f
        val marker=center+androidx.compose.ui.geometry.Offset(kotlin.math.cos(theta)*r*saturation,kotlin.math.sin(theta)*r*saturation)
        drawCircle(Color.Black,7.dp.toPx(),marker,style=androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
        drawCircle(Color.White,7.dp.toPx(),marker,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
}
