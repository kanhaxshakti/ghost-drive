package com.ghostsensei.drive.player.adjust

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Vignette
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WbIncandescent
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.Dialog
import androidx.media3.common.util.UnstableApi
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val PanelBg = Color(0xD90B0C10)
private val Dim = Color.White.copy(alpha = 0.62f)

@Composable
fun CompactPlayerPanel(
    title: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onHeightChanged: (Dp) -> Unit = {},
    header: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    maxHeightFraction: Float = 0.4f,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val maxH = (LocalConfiguration.current.screenHeightDp * maxHeightFraction.coerceIn(0.2f, 0.8f)).dp
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxH)
            .onSizeChanged { with(density) { onHeightChanged(it.height.toDp()) } }
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(PanelBg)
            .pointerInput(Unit) { detectTapGestures { } }
            .navigationBarsPadding()
            .padding(horizontal = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (header != null) header() else {
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            actions?.invoke(this)
            IconButton(onClick = onDone, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Check, tr("Done", "Ho gaya", "हो गया"), tint = Brand.Cyan)
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp), content = content)
    }
}

@UnstableApi
@Composable
fun SmartAdjustOverlay(controller: SmartAdjustController, modifier: Modifier = Modifier) {
    if (!controller.panelOpen) return
    Row(modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundIcon(Icons.Filled.Refresh, tr("Reset", "Reset", "रीसेट"), enabled = controller.active, onClick = { controller.reset() })
        val held = controller.compare
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (held) Brand.Violet else Color.Black.copy(alpha = 0.55f))
                .pointerInput(controller) {
                    detectTapGestures(onPress = {
                        controller.setCompareHeld(true)
                        try { tryAwaitRelease() } finally { controller.setCompareHeld(false) }
                    })
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Compare, tr("Hold to compare", "Dabake rakho: original", "दबाकर रखें: मूल"), tint = Color.White, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, desc: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f), modifier = Modifier.size(20.dp)) }
}

@UnstableApi
@Composable
fun SmartAdjustPanel(controller: SmartAdjustController, modifier: Modifier = Modifier, onHeightChanged: (Dp) -> Unit = {}) {
    if (!controller.panelOpen) return
    var manage by remember { mutableStateOf(false) }
    CompactPlayerPanel(
        title = "Smart Adjust",
        onDone = { controller.done() },
        modifier = modifier,
        onHeightChanged = onHeightChanged,
        header = {
            val on = controller.rememberForVideo
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable { controller.toggleRememberForVideo() }.testTag("sa_pin"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (on) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    tr("Keep this look for this video only", "Ye look sirf is video ke liye", "यह लुक सिर्फ़ इस वीडियो के लिए"),
                    tint = if (on) Brand.Cyan else Dim, modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            TabText(tr("Filter", "Filter", "फ़िल्टर"), controller.tab == 0, "sa_tab_filter") { controller.tab = 0 }
            Spacer(Modifier.width(18.dp))
            TabText(tr("Adjust", "Adjust", "एडजस्ट"), controller.tab == 1, "sa_tab_adjust") { controller.tab = 1 }
        },
        actions = { Spacer(Modifier.width(32.dp)) },
    ) {
        if (controller.tab == 0) FilterTab(controller, onManage = { manage = true }) else AdjustTab(controller)
    }
    if (manage) FilterManageDialog(controller) { manage = false }
}

@Composable
private fun TabText(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val color by animateColorAsState(if (selected) Color.White else Dim, label = "tab")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).testTag(tag).padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text(label, color = color, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
        Box(Modifier.padding(top = 3.dp).width(28.dp).height(2.dp).background(if (selected) Color.White else Color.Transparent))
    }
}

/**
 * Live adjustment slider: applies changes immediately in [onValueChange] (`onProgressChanged`)
 * rather than waiting for [onValueChangeFinished] (`onStopTrackingTouch`) so transitions render
 * smoothly in real time while dragging on both paused frames and playing video.
 */
@Composable
private fun ValueSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    tag: String = "sa_slider",
    onDone: () -> Unit = {},
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { next -> onChange(next) },
            onValueChangeFinished = onDone,
            valueRange = range,
            enabled = enabled,
            modifier = Modifier.weight(1f).height(32.dp).testTag(tag),
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                disabledThumbColor = Color.White.copy(alpha = 0.3f), disabledActiveTrackColor = Color.White.copy(alpha = 0.2f),
            ),
        )
        Text(
            value.roundToInt().let { if (range.start < 0f && it > 0) "+$it" else "$it" },
            color = if (enabled) Color.White else Dim, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.width(36.dp),
        )
    }
}

/* ---------------- Filter tab ---------------- */

internal fun categoryColor(cat: String): Color = Color(Presets.CATEGORY_COLORS[cat] ?: 0xFF7C5CFF)

@UnstableApi
@Composable
private fun FilterTab(c: SmartAdjustController, onManage: () -> Unit) {
    val st = c.state
    val cats = c.visibleCategories
    val strip = remember(cats) { cats.flatMap { Presets.inCategory(it) } }
    val listState = rememberLazyListState()
    val chipState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val visibleCat by remember(strip) { derivedStateOf { strip.getOrNull(listState.firstVisibleItemIndex)?.category ?: cats.firstOrNull() } }
    LaunchedEffect(Unit) {
        val i = strip.indexOfFirst { it.id == st.filterId }
        if (i > 0) listState.scrollToItem(i)
    }
    LaunchedEffect(visibleCat) { val i = cats.indexOf(visibleCat); if (i >= 0) chipState.animateScrollToItem((i - 1).coerceAtLeast(0)) }
    LazyRow(state = chipState, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().testTag("sa_cats"), contentPadding = PaddingValues(vertical = 2.dp)) {
        items(cats, key = { it }) { cat ->
            val sel = cat == visibleCat
            Text(
                cat, color = if (sel) Color.Black else Dim, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Color.White else Color.Transparent)
                    .clickable {
                        val i = strip.indexOfFirst { it.category == cat }
                        if (i >= 0) scope.launch { listState.animateScrollToItem(i) }
                    }.testTag("sa_cat_$cat").padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
    ValueSlider(st.intensity.toFloat(), 0f..100f, enabled = st.filterId != null, tag = "sa_intensity", onDone = { c.engine.requestRedraw() }) { c.setIntensity(it.roundToInt()) }
    Row(verticalAlignment = Alignment.Top) {
        val origSel = st.filterId == null
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp).clickable { c.selectFilter(null) }.testTag("sa_original")) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.10f))
                    .border(if (origSel) 2.dp else 0.dp, if (origSel) Color.White else Color.Transparent, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Block, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(22.dp)) }
            Text(tr("ORIGINAL", "ORIGINAL", "मूल"), color = if (origSel) Color.White else Dim, fontSize = 8.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
        }
        Spacer(Modifier.width(6.dp))
        LazyRow(state = listState, contentPadding = PaddingValues(end = 4.dp), modifier = Modifier.weight(1f).testTag("sa_strip")) {
            itemsIndexed(strip, key = { _, p -> p.id }) { idx, p ->
                val selected = st.filterId == p.id
                val firstOfCat = idx > 0 && strip[idx - 1].category != p.category
                Row {
                    if (firstOfCat) Spacer(Modifier.width(8.dp))
                    Column(Modifier.width(60.dp).clickable { c.selectFilter(p.id) }.testTag("sa_preset_${p.id}")) {
                        Box(Modifier.size(60.dp).background(Brush.linearGradient(listOf(Brand.Slate, Brand.Graphite)))) {
                            val img = c.thumbs[p.id]
                            if (img != null) Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.size(60.dp))
                            if (selected) Box(Modifier.size(60.dp).border(2.dp, Color.White))
                        }
                        Box(Modifier.width(60.dp).height(15.dp).background(categoryColor(p.category).copy(alpha = if (selected) 1f else 0.85f)), contentAlignment = Alignment.Center) {
                            Text(p.name, color = Color.Black.copy(alpha = 0.85f), fontSize = 8.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
                        }
                    }
                }
            }
            item(key = "manage") {
                Box(
                    Modifier.padding(start = 10.dp).size(48.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.10f))
                        .clickable(onClick = onManage).testTag("sa_manage"),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Settings, tr("Filter Manage", "Filter Manage", "फ़िल्टर मैनेज"), tint = Color.White, modifier = Modifier.size(22.dp)) }
            }
        }
    }
}

@UnstableApi
@Composable
private fun FilterManageDialog(c: SmartAdjustController, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF15161B)).padding(12.dp).heightIn(max = 520.dp).testTag("sa_manage_dialog")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Filter Manage", "Filter Manage", "फ़िल्टर मैनेज"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { c.resetCategories() }) { Text(tr("Reset", "Reset", "रीसेट"), color = Dim, fontSize = 12.sp) }
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Check, tr("Done", "Ho gaya", "हो गया"), tint = Brand.Cyan) }
            }
            LazyColumn {
                items(c.categoryOrder, key = { it }) { cat ->
                    val hidden = cat in c.hiddenCategories
                    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { c.toggleCategoryHidden(cat) }, modifier = Modifier.size(40.dp).testTag("sa_eye_$cat")) {
                            Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null, tint = if (hidden) Dim else Color.White, modifier = Modifier.size(20.dp))
                        }
                        Box(Modifier.size(10.dp).clip(CircleShape).background(categoryColor(cat)))
                        Spacer(Modifier.width(8.dp))
                        Text(cat, color = if (hidden) Dim else Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text("${Presets.inCategory(cat).size}", color = Dim, fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
                        IconButton(onClick = { c.moveCategory(cat, -1) }, modifier = Modifier.size(36.dp).testTag("sa_up_$cat")) { Icon(Icons.Filled.ArrowUpward, tr("Move up", "Upar", "ऊपर"), tint = Dim, modifier = Modifier.size(18.dp)) }
                        IconButton(onClick = { c.moveCategory(cat, 1) }, modifier = Modifier.size(36.dp).testTag("sa_down_$cat")) { Icon(Icons.Filled.ArrowDownward, tr("Move down", "Neeche", "नीचे"), tint = Dim, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
        }
    }
}

/* ---------------- Adjust tab ---------------- */

internal val BAND_COLORS = listOf(
    Color(0xFFFF4D4D), Color(0xFFFF922B), Color(0xFFFFD43B), Color(0xFF51CF66),
    Color(0xFF3BC9DB), Color(0xFF4C6EF5), Color(0xFF9775FA), Color(0xFFE64980),
)

private fun toolIcon(t: AdjustTool): ImageVector = when (t) {
    AdjustTool.AI -> Icons.Filled.AutoAwesome
    AdjustTool.BRIGHTNESS -> Icons.Filled.Brightness6
    AdjustTool.CONTRAST -> Icons.Filled.Contrast
    AdjustTool.WARMTH -> Icons.Filled.Thermostat
    AdjustTool.TINT -> Icons.Filled.FormatColorFill
    AdjustTool.SATURATION -> Icons.Filled.InvertColors
    AdjustTool.CURVE -> Icons.AutoMirrored.Filled.ShowChart
    AdjustTool.HSL -> Icons.Filled.Palette
    AdjustTool.FADE -> Icons.Filled.Gradient
    AdjustTool.HIGHLIGHT -> Icons.Filled.WbSunny
    AdjustTool.SHADOW -> Icons.Filled.NightsStay
    AdjustTool.TONE -> Icons.Filled.Tonality
    AdjustTool.COLOR -> Icons.Filled.WbIncandescent
    AdjustTool.HUE -> Icons.Filled.Colorize
    AdjustTool.VIGNETTE -> Icons.Filled.Vignette
    AdjustTool.SHARPEN -> Icons.Filled.FilterCenterFocus
    AdjustTool.GRAIN -> Icons.Filled.Grain
    AdjustTool.FILM_GRAIN -> Icons.Filled.MovieFilter
    AdjustTool.AUTO -> Icons.Filled.AutoFixHigh
}

internal fun toolLabel(t: AdjustTool): String = when (t) {
    AdjustTool.AI -> tr("AI Enhance", "AI Enhance", "AI एन्हांस")
    AdjustTool.BRIGHTNESS -> tr("Lightness", "Lightness", "रोशनी")
    AdjustTool.CONTRAST -> tr("Contrast", "Contrast", "कंट्रास्ट")
    AdjustTool.WARMTH -> tr("Warmth", "Warmth", "गर्माहट")
    AdjustTool.TINT -> tr("Tint", "Tint", "टिंट")
    AdjustTool.SATURATION -> tr("Saturation", "Saturation", "रंग गहराई")
    AdjustTool.CURVE -> tr("Curve", "Curve", "कर्व")
    AdjustTool.HSL -> "HSL"
    AdjustTool.FADE -> tr("Fade", "Fade", "फ़ेड")
    AdjustTool.HIGHLIGHT -> tr("Highlight", "Highlight", "हाइलाइट")
    AdjustTool.SHADOW -> tr("Shadow", "Shadow", "छाया")
    AdjustTool.TONE -> tr("Color", "Color", "रंग")
    AdjustTool.COLOR -> tr("Temp / Tint", "Temp / Tint", "तापमान / टिंट")
    AdjustTool.HUE -> tr("Hue", "Hue", "ह्यू")
    AdjustTool.VIGNETTE -> tr("Vignette", "Vignette", "विनेट")
    AdjustTool.SHARPEN -> tr("Sharpen", "Sharpen", "शार्प")
    AdjustTool.GRAIN -> tr("Grain", "Grain", "ग्रेन")
    AdjustTool.FILM_GRAIN -> tr("Film Grain", "Film Grain", "फ़िल्म ग्रेन")
    AdjustTool.AUTO -> tr("Auto", "Auto", "ऑटो")
}

@UnstableApi
@Composable
private fun AdjustTab(c: SmartAdjustController) {
    val t = c.tool
    when (t) {
        AdjustTool.AI -> AiControls(c)
        AdjustTool.HSL -> HslControls(c)
        AdjustTool.TONE -> ToneControls(c)
        else -> ValueSlider(
            value = c.toolValue(),
            range = t.min..t.max,
            enabled = t.hasSlider,
            onDone = { c.engine.requestRedraw() },
        ) { c.setToolValue(it) }
    }
    val tools = remember { AdjustTool.ROW }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp), modifier = Modifier.testTag("sa_tools")) {
        itemsIndexed(tools, key = { _, x -> x.name }) { _, tool ->
            val sel = tool == t
            val dot = c.toolChanged(tool)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(60.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !(tool == AdjustTool.AUTO && c.busy)) { c.selectTool(tool) }
                    .testTag("sa_tool_${tool.name}")
                    .padding(vertical = 4.dp),
            ) {
                Icon(toolIcon(tool), null, tint = if (sel) Color.White else Dim, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(2.dp))
                Text(toolLabel(tool), color = if (sel) Color.White else Dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.padding(top = 2.dp).size(4.dp).clip(CircleShape).background(if (dot) Color.White else Color.Transparent))
            }
        }
    }
}

@UnstableApi
@Composable
private fun AiControls(c: SmartAdjustController) {
    val mode = c.state.aiMode
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        AiChip(tr("Off", "Off", "बंद"), mode == AiMode.OFF, "sa_ai_OFF") { c.setAiMode(AiMode.OFF) }
        AiChip(tr("Same look", "Ek jaisa", "एक जैसा"), mode == AiMode.SAME, "sa_ai_SAME", enabled = !c.busy) { c.setAiMode(AiMode.SAME) }
        AiChip(tr("Per scene", "Har scene", "हर सीन"), mode == AiMode.PER_SCENE, "sa_ai_PER_SCENE", dim = !c.aiPerSceneAllowed) { c.setAiMode(AiMode.PER_SCENE) }
        val hd = c.state.hdBoost
        Text(
            (if (hd) "✓ " else "") + "HD Boost", color = if (hd) Color.White else Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, fontWeight = if (hd) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1.3f).clip(RoundedCornerShape(50))
                .background(if (hd) Brand.Violet else Color.White.copy(alpha = 0.08f))
                .clickable { c.setHdBoost(!hd) }.testTag("sa_ai_HD").padding(horizontal = 6.dp, vertical = 5.dp),
        )
    }
    ValueSlider(c.state.aiIntensity.toFloat(), 0f..100f, enabled = mode != AiMode.OFF, tag = "sa_ai_intensity", onDone = { c.engine.requestRedraw() }) { c.setAiIntensity(it.roundToInt()) }
}

@Composable
private fun RowScope.AiChip(label: String, selected: Boolean, tag: String, enabled: Boolean = true, dim: Boolean = false, onClick: () -> Unit) {
    Text(
        label, color = when { selected -> Color.Black; dim -> Dim.copy(alpha = 0.4f); else -> Dim }, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.weight(if (tag.endsWith("OFF")) 0.8f else 1.1f).clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(enabled = enabled, onClick = onClick).testTag(tag).padding(horizontal = 6.dp, vertical = 5.dp),
    )
}

@UnstableApi
@Composable
private fun HslControls(c: SmartAdjustController) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        listOf(SubChannel.H to tr("Hue", "Hue", "ह्यू"), SubChannel.S to tr("Saturation", "Saturation", "संतृप्ति"), SubChannel.L to tr("Luminance", "Luminance", "चमक")).forEach { (s, label) ->
            SubChip(label, c.sub == s, "sa_hsl_${s.name}") { c.selectSub(s) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        BAND_COLORS.forEachIndexed { i, col ->
            VerticalBar(c.toolValue(AdjustTool.HSL, c.sub, i), col, "sa_hsl_bar_$i") { v -> c.selectBand(i); c.setToolValue(AdjustTool.HSL, v, c.sub, i) }
        }
    }
}

@Composable
private fun VerticalBar(value: Float, color: Color, tag: String, onChange: (Float) -> Unit) {
    val h = 104.dp
    var heightPx by remember { mutableStateOf(1f) }
    fun valueAt(y: Float) = ((1f - (y / heightPx).coerceIn(0f, 1f)) * 200f - 100f)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(34.dp)) {
        Text(value.roundToInt().let { if (it > 0) "+$it" else "$it" }, color = if (value != 0f) Color.White else Dim, fontSize = 9.sp, maxLines = 1)
        Box(
            Modifier.padding(top = 2.dp).width(28.dp).height(h).testTag(tag)
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { onChange(0f) }, onTap = { o -> onChange(valueAt(o.y)) })
                }
                .pointerInput(Unit) { detectVerticalDragGestures { ch, _ -> ch.consume(); onChange(valueAt(ch.position.y)) } },
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.width(6.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.25f)))))
            val frac = (1f - (value + 100f) / 200f).coerceIn(0f, 1f)
            Box(Modifier.offset(y = (h - 16.dp) * frac).size(16.dp).clip(CircleShape).background(Color.White).border(2.dp, color, CircleShape))
        }
    }
}

@UnstableApi
@Composable
private fun ToneControls(c: SmartAdjustController) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SubChip(tr("Shadows", "Shadows", "छाया"), c.sub == SubChannel.TONE_SH, "sa_tone_sh") { c.selectSub(SubChannel.TONE_SH) }
        SubChip(tr("Highlights", "Highlights", "हाइलाइट"), c.sub == SubChannel.TONE_HL, "sa_tone_hl") { c.selectSub(SubChannel.TONE_HL) }
        Spacer(Modifier.width(6.dp))
        val cur = c.toneHue()
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            items(ToneColors.HUES) { hue ->
                val rgb = AdjustMath.hueToRgb(hue)
                val sel = c.state.manual.splitAmount > 0f && cur == hue
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(Color(rgb[0], rgb[1], rgb[2]))
                        .border(if (sel) 2.dp else 0.dp, Color.White, CircleShape).clickable { c.setToneHue(hue) }.testTag("sa_tone_${hue.roundToInt()}")
                )
            }
        }
    }
    ValueSlider(c.toolValue(), 0f..100f, onDone = { c.engine.requestRedraw() }) { c.setToolValue(it) }
}

@Composable
private fun SubChip(label: String, selected: Boolean, tag: String = "", onClick: () -> Unit) {
    Text(
        label, color = if (selected) Color.Black else Dim, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
        modifier = Modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick).let { if (tag.isNotEmpty()) it.testTag(tag) else it }.padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
