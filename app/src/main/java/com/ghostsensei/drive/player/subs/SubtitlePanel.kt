package com.ghostsensei.drive.player.subs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.player.SubBgStyle
import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.SubtitleSync
import com.ghostsensei.drive.player.title
import com.ghostsensei.drive.ui.theme.Brand
import kotlin.math.roundToInt

/** One choosable subtitle source in the Open row (embedded track, Drive file, …). */
class SubSource(val label: String, val selected: Boolean, val enabled: Boolean = true, val best: Boolean = false,
    val timingLabel: String? = null, val onClick: () -> Unit)

private val Dim = Color.White.copy(alpha = 0.65f)

/** Chips readable on the dark panel (unselected labels were too dim). */
@Composable
internal fun subChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    labelColor = Color.White.copy(alpha = 0.9f),
    selectedContainerColor = Brand.Violet.copy(alpha = 0.55f),
    selectedLabelColor = Color.White,
)

/**
 * v2.9.10 (Kanha 9:06 PM, MX-style): the subtitle panel. Main page = Open · Synchronization · Speed ·
 * Panel (lines) · Customization ▸. Every control writes [SubtitleController] which the real subtitle renderer reads,
 * so all changes show on the playing video at once. Rows wrap (FlowRow) so nothing is cut at 360 dp.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitlePanel(
    c: SubtitleController,
    onDone: () -> Unit,
    onHeightChanged: (Dp) -> Unit,
    sources: List<SubSource>,
    externalName: String?,
    externalCues: List<SubtitleCue>,
    onOpenDrive: () -> Unit,
    onOpenPhone: () -> Unit,
    onRemoveExternal: () -> Unit,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    pictureRatio: Float = 16f / 9f,
    timingStatus: String? = null,
    onRetryTiming: (() -> Unit)? = null,
) {
    val title = when (c.page) {
        SubPage.MAIN -> tr("Subtitles", "Subtitle", "सबटाइटल")
        SubPage.CUSTOMIZE -> tr("Customization", "Customization", "कस्टमाइज़")
        SubPage.LINES -> tr("Subtitle lines", "Subtitle lines", "सबटाइटल पंक्तियाँ")
    }
    com.ghostsensei.drive.player.adjust.CompactPlayerPanel(
        title = title,
        onDone = { c.page = SubPage.MAIN; onDone() },
        modifier = modifier,
        onHeightChanged = onHeightChanged,
        maxHeightFraction = androidx.compose.ui.platform.LocalConfiguration.current.let {
            SubLayout.panelHeightFraction(it.screenWidthDp.toFloat(), it.screenHeightDp.toFloat(), pictureRatio)
        },
        header = {
            if (c.page != SubPage.MAIN) {
                IconButton(onClick = { c.page = SubPage.MAIN }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wapas", "वापस"), tint = Color.White)
                }
            }
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        actions = { if (c.page == SubPage.MAIN) Switch(checked = c.enabled, onCheckedChange = { c.enabled = it }) },
    ) {
        when (c.page) {
            SubPage.MAIN -> MainPage(c, sources, externalName, externalCues, onOpenDrive, onOpenPhone, onRemoveExternal, timingStatus, onRetryTiming)
            SubPage.CUSTOMIZE -> CustomizePage(c)
            SubPage.LINES -> LinesPage(c, externalCues, positionMs, onSeek)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainPage(
    c: SubtitleController, sources: List<SubSource>, externalName: String?, externalCues: List<SubtitleCue>,
    onOpenDrive: () -> Unit, onOpenPhone: () -> Unit, onRemoveExternal: () -> Unit,
    timingStatus: String?,
    onRetryTiming: (() -> Unit)?,
) {
    Section(tr("Open", "Kholo", "खोलें"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        FilledTonalButton(onClick = onOpenDrive, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(tr("From Drive", "Drive se", "ड्राइव से"), maxLines = 1) }
        OutlinedButton(onClick = onOpenPhone, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(tr("From phone", "Phone se", "फ़ोन से"), color = Color.White, maxLines = 1) }
    }
    timingStatus?.let { Hint(it) }
    if (onRetryTiming != null) TextButton(onClick = onRetryTiming) { Text("Retry timing checks") }
    if (sources.isNotEmpty()) {
        Hint("Green: end timing ±1 min, not dialogue sync.")
        SubtitleSourceList(sources)
    }
    if (externalName != null) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("CC: $externalName", Modifier.weight(1f), color = Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onRemoveExternal) { Text(tr("Remove", "Hatao", "हटाएँ")) }
        }
    }

    Section(tr("Synchronization", "Sync (timing)", "सिंक (समय)"))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { c.offsetMs = SubtitleSync.step(c.offsetMs, -10) }, contentPadding = PaddingValues(4.dp)) { Text("−1s", color = Dim, maxLines = 1) }
        FilledTonalIconButton(onClick = { c.offsetMs = SubtitleSync.step(c.offsetMs, -1) }) { Text("−", fontWeight = FontWeight.Bold, fontSize = 20.sp) }
        Text(
            SubTiming.offsetLabel(c.offsetMs), color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).widthIn(min = 64.dp).clip(RoundedCornerShape(8.dp)).clickable { c.offsetMs = 0L }.padding(vertical = 8.dp),
        )
        FilledTonalIconButton(onClick = { c.offsetMs = SubtitleSync.step(c.offsetMs, 1) }) { Text("+", fontWeight = FontWeight.Bold, fontSize = 20.sp) }
        TextButton(onClick = { c.offsetMs = SubtitleSync.step(c.offsetMs, 10) }, contentPadding = PaddingValues(4.dp)) { Text("+1s", color = Dim, maxLines = 1) }
    }

    Section(tr("Speed", "Speed", "गति"))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
        FilledTonalIconButton(onClick = { c.speed = SubTiming.stepSpeed(c.speed, -1) }) { Text("−", fontWeight = FontWeight.Bold, fontSize = 20.sp) }
        Text(
            SubTiming.speedLabel(c.speed), color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { c.speed = 1f }.padding(vertical = 8.dp),
        )
        FilledTonalIconButton(onClick = { c.speed = SubTiming.stepSpeed(c.speed, 1) }) { Text("+", fontWeight = FontWeight.Bold, fontSize = 20.sp) }
    }
    if (externalCues.isEmpty()) Hint(tr("Speed works on subtitle files (Drive / phone).", "Speed subtitle files pe chalti hai (Drive / phone).", "स्पीड सबटाइटल फ़ाइलों पर चलती है।"))

    NavRow(tr("Panel (list of lines)", "Panel (saari lines)", "पैनल (सारी पंक्तियाँ)")) { c.page = SubPage.LINES }
    NavRow(tr("Customization", "Customization (look)", "कस्टमाइज़ (रूप)")) { c.page = SubPage.CUSTOMIZE }

    Section(tr("Size", "Size", "आकार"))
    SliderRow(c.style.sizeSp, SubStyle.SIZE_MIN..SubStyle.SIZE_MAX, "${c.style.sizeSp.roundToInt()}") { v -> c.update { it.copy(sizeSp = v) } }
    ColorRow(c.style.color) { col -> c.update { it.copy(color = col) } }
    LookChips(c)
    // v2.9.48 (Shakti, Nov 20): a real up/down control on the MAIN page — the drag alone was unreliable on his phone.
    Section(tr("Position (up/down)", "Position (upar/neeche)", "स्थिति (ऊपर/नीचे)"))
    SliderRow(c.style.bottomMarginDp, 0f..SubStyle.MARGIN_MAX, "${c.style.bottomMarginDp.roundToInt()}") { v -> c.update { it.copy(bottomMarginDp = v) } }
    Hint(tr("Position: use the slider, or drag the subtitle up or down on the video", "Position: slider se badlo, ya subtitle ko video pe ungli se upar/neeche khiskao", "स्थिति: स्लाइडर से बदलें, या सबटाइटल को वीडियो पर उंगली से ऊपर/नीचे खिसकाएँ"))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookChips(c: SubtitleController) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        val p = c.style.preset()
        SubBgStyle.entries.forEach { st -> FilterChip(colors = subChipColors(), selected = p == st, onClick = { c.update { it.withPreset(st) } }, label = { Text(st.title(), maxLines = 1) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomizePage(c: SubtitleController) {
    val s = c.style
    Section(tr("Layout", "Layout", "लेआउट"))
    Label(tr("Alignment", "Alignment", "संरेखण"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(SubAlign.LEFT to tr("Left", "Left", "बाएँ"), SubAlign.CENTER to tr("Center", "Center", "बीच"), SubAlign.RIGHT to tr("Right", "Right", "दाएँ")).forEach { (a, l) ->
            FilterChip(colors = subChipColors(), selected = s.align == a, onClick = { c.update { it.copy(align = a) } }, label = { Text(l, maxLines = 1) })
        }
    }
    Label(tr("Bottom margin", "Neeche se doori", "नीचे से दूरी"))
    SliderRow(s.bottomMarginDp, 0f..SubStyle.MARGIN_MAX, "${s.bottomMarginDp.roundToInt()}") { v -> c.update { it.copy(bottomMarginDp = v) } }
    CheckRow(tr("Fit subtitles into video size", "Subtitle video ke andar rakho", "सबटाइटल वीडियो के अंदर रखें"), s.fitToVideo) { v -> c.update { it.copy(fitToVideo = v) } }

    Section(tr("Text", "Text", "टेक्स्ट"))
    Label(tr("Font", "Font", "फ़ॉन्ट"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SubFont.entries.forEach { f ->
            FilterChip(colors = subChipColors(), selected = s.font == f, onClick = { c.update { it.copy(font = f) } }, label = { Text(f.title(), maxLines = 1) })
        }
    }
    Label(tr("Size", "Size", "आकार"))
    SliderRow(s.sizeSp, SubStyle.SIZE_MIN..SubStyle.SIZE_MAX, "${s.sizeSp.roundToInt()}") { v -> c.update { it.copy(sizeSp = v) } }
    Label(tr("Scale", "Scale", "स्केल"))
    SliderRow(s.scalePct.toFloat(), SubStyle.SCALE_MIN.toFloat()..SubStyle.SCALE_MAX.toFloat(), "${s.scalePct}%") { v -> c.update { it.copy(scalePct = v.roundToInt()) } }
    Label(tr("Color", "Rang", "रंग"))
    ColorRow(s.color) { col -> c.update { it.copy(color = col) } }
    CheckRow(tr("Bold", "Bold (mota)", "बोल्ड"), s.bold) { v -> c.update { it.copy(bold = v) } }
    LookChips(c)
    CheckRow(tr("Background", "Background", "बैकग्राउंड"), s.bgOn) { v -> c.update { it.copy(bgOn = v) } }
    if (s.bgOn) ColorRow(s.bgColor, keepAlpha = true) { col -> c.update { it.copy(bgColor = col) } }
    CheckRow(tr("Border", "Border (outline)", "बॉर्डर"), s.borderOn) { v -> c.update { it.copy(borderOn = v) } }
    if (s.borderOn) {
        ColorRow(s.borderColor) { col -> c.update { it.copy(borderColor = col) } }
        Label(tr("Border width", "Border motai", "बॉर्डर मोटाई"))
        SliderRow(s.borderWidth, 0.5f..6f, "%.1f".format(s.borderWidth)) { v -> c.update { it.copy(borderWidth = v) } }
    }
    NavRow(if (c.advancedOpen) tr("Advanced ▾", "Advanced ▾", "उन्नत ▾") else tr("Advanced ▸", "Advanced ▸", "उन्नत ▸"), arrow = false) { c.advancedOpen = !c.advancedOpen }
    if (c.advancedOpen) {
        CheckRow(tr("Shadow", "Shadow (chhaya)", "छाया"), s.shadowOn) { v -> c.update { it.copy(shadowOn = v) } }
        Label(tr("Letter spacing", "Akshar doori", "अक्षर दूरी"))
        SliderRow(s.letterSpacing, -0.05f..0.3f, "%.2f".format(s.letterSpacing)) { v -> c.update { it.copy(letterSpacing = v) } }
        Label(tr("Line spacing", "Line doori", "पंक्ति दूरी"))
        SliderRow(s.lineSpacing, 0.9f..2f, "%.2f".format(s.lineSpacing)) { v -> c.update { it.copy(lineSpacing = v) } }
        Label(tr("Opacity", "Opacity", "अपारदर्शिता"))
        SliderRow(s.opacity, 0.2f..1f, "${(s.opacity * 100).roundToInt()}%") { v -> c.update { it.copy(opacity = v) } }
    }
    Spacer(Modifier.height(6.dp))
    TextButton(onClick = { c.resetStyle() }) { Text(tr("Reset to default", "Default pe wapas", "डिफ़ॉल्ट पर वापस")) }
}

@Composable
private fun LinesPage(c: SubtitleController, cues: List<SubtitleCue>, positionMs: Long, onSeek: (Long) -> Unit) {
    if (cues.isEmpty()) {
        Hint(tr("The list shows lines of a subtitle file (Drive / phone). Embedded tracks are shown live only.",
            "List subtitle file ki lines dikhati hai (Drive / phone). Video ke andar wale track sirf live dikhte hain.",
            "सूची सबटाइटल फ़ाइल की पंक्तियाँ दिखाती है। वीडियो के अंदर वाले ट्रैक सिर्फ़ लाइव दिखते हैं।"))
        return
    }
    val cur = SubTiming.cueIndexAt(cues, positionMs, c.offsetMs, c.speed)
    // a window around the current line keeps this light even for 2,000-line files
    val from = (cur - 15).coerceAtLeast(0)
    val to = (from + 40).coerceAtMost(cues.size)
    for (i in from until to) {
        val cue = cues[i]
        val on = i == cur
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (on) Brand.Violet.copy(alpha = 0.30f) else Color.Transparent)
                .clickable { onSeek(SubTiming.seekTargetMs(cue, c.offsetMs, c.speed)) }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Text(clock(SubTiming.seekTargetMs(cue, c.offsetMs, c.speed)), color = Dim, fontSize = 12.sp, modifier = Modifier.width(56.dp))
            Text(cue.text, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun SubFont.title(): String = when (this) {
    SubFont.DEFAULT -> tr("Default", "Default", "डिफ़ॉल्ट")
    SubFont.SANS -> "Sans"
    SubFont.SERIF -> "Serif"
    SubFont.MONO -> "Mono"
    SubFont.CONDENSED -> tr("Condensed", "Patla", "पतला")
    SubFont.MEDIUM -> tr("Medium", "Medium", "मीडियम")
    SubFont.CASUAL -> "Casual"
    SubFont.CURSIVE -> tr("Cursive", "Cursive", "कर्सिव")
}

@Composable
internal fun Section(t: String) {
    Text(t, color = Brand.Cyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
}

@Composable
internal fun Label(t: String) { Text(t, color = Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }

@Composable
internal fun Hint(t: String) { Text(t, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp)) }

@Composable
private fun NavRow(t: String, arrow: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (arrow) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Dim)
    }
}

@Composable
internal fun CheckRow(t: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, colors = CheckboxDefaults.colors(checkedColor = Brand.Violet, uncheckedColor = Dim))
        Text(t, color = Color.White, fontSize = 14.sp)
    }
}

@Composable
internal fun SliderRow(value: Float, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = value.coerceIn(range), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Brand.Violet, inactiveTrackColor = Color.White.copy(alpha = 0.22f)),
        )
        Text(label, color = Color.White, modifier = Modifier.widthIn(min = 40.dp), textAlign = TextAlign.End, maxLines = 1, fontSize = 13.sp)
    }
}

/** Swatches that WRAP (never cut at 360 dp) + a custom colour (hue + brightness). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorRow(selected: Int, keepAlpha: Boolean = false, onPick: (Int) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val alpha = if (keepAlpha) (selected ushr 24) and 0xFF else 0xFF
    fun withA(rgb: Int) = (alpha shl 24) or (rgb and 0xFFFFFF)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        SubStyle.SWATCHES.forEachIndexed { idx, col ->
            val on = (selected and 0xFFFFFF) == (col and 0xFFFFFF)
            Box(Modifier.testTag("sub_swatch_$idx").size(30.dp).clip(CircleShape).background(Color(col)).border(2.dp, if (on) Brand.Cyan else Color.Gray, CircleShape).clickable { onPick(withA(col)) })
        }
        Box(
            Modifier.size(30.dp).clip(CircleShape)
                .background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                .border(2.dp, if (custom) Brand.Cyan else Color.Gray, CircleShape).clickable { custom = !custom },
        )
    }
    if (custom) {
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(selected, it) }
        Column {
            SliderRow(hsv[0], 0f..360f, tr("Hue", "Rang", "रंग")) { h -> onPick(withA(android.graphics.Color.HSVToColor(floatArrayOf(h, hsv[1].coerceAtLeast(0.6f), hsv[2].coerceAtLeast(0.6f))))) }
            SliderRow(hsv[2], 0f..1f, tr("Light", "Roshni", "चमक")) { v -> onPick(withA(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], v)))) }
            if (keepAlpha) SliderRow(alpha / 255f, 0f..1f, "${alpha * 100 / 255}%") { a -> onPick(((a * 255).roundToInt() shl 24) or (selected and 0xFFFFFF)) }
        }
    }
}
