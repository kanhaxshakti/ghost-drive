package com.ghostsensei.drive.edit.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ViewTimeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.ui.theme.Brand

internal enum class EditorTool { ADD, CLIP, SPLIT, SPEED, VOLUME, FILTER, TEXT, MUSIC, TRANSITION, FORMAT }

@Composable
internal fun ToolBar(current: EditorTool, onTool: (EditorTool) -> Unit) {
    data class T(val t: EditorTool, val icon: ImageVector, val label: String)
    val tools = listOf(
        T(EditorTool.ADD, Icons.Filled.Add, tr("Add", "Jodo", "जोड़ें")),
        T(EditorTool.CLIP, Icons.Filled.ViewTimeline, tr("Clip", "Clip", "क्लिप")),
        T(EditorTool.SPLIT, Icons.Filled.ContentCut, tr("Split", "Kaato", "काटें")),
        T(EditorTool.SPEED, Icons.Filled.Speed, tr("Speed", "Speed", "स्पीड")),
        T(EditorTool.VOLUME, Icons.AutoMirrored.Filled.VolumeUp, tr("Volume", "Awaaz", "आवाज़")),
        T(EditorTool.FILTER, Icons.Filled.Palette, tr("Filter", "Filter", "फ़िल्टर")),
        T(EditorTool.TEXT, Icons.Filled.TextFields, tr("Text", "Text", "टेक्स्ट")),
        T(EditorTool.MUSIC, Icons.Filled.MusicNote, tr("Music", "Music", "म्यूज़िक")),
        T(EditorTool.TRANSITION, Icons.Filled.AutoAwesome, tr("Transition", "Transition", "ट्रांज़िशन")),
        T(EditorTool.FORMAT, Icons.Filled.AspectRatio, tr("Crop & rotate", "Crop/ghumao", "क्रॉप/घुमाएँ")),
    )
    Row(Modifier.fillMaxWidth().background(Brand.Charcoal).horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        tools.forEach { t ->
            val sel = t.t == current
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp).clickable { onTool(t.t) }.padding(vertical = 4.dp)) {
                Icon(t.icon, t.label, tint = if (sel) Brand.Gold else Color.White, modifier = Modifier.size(22.dp))
                Text(t.label, color = if (sel) Brand.Gold else Color.White, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun Label(s: String) = Text(s, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)

@Composable
private fun Hint(s: String) = Text(s, color = Color.Gray, fontSize = 12.sp)

@Composable
private fun WChip(selected: Boolean, label: String, onClick: () -> Unit) =
    FilterChip(selected = selected, onClick = onClick, label = { Text(label, fontSize = 12.sp) })

@Composable
internal fun ToolPanel(st: VideoEditorState, tool: EditorTool, onSeek: (Long) -> Unit, onAddClip: () -> Unit, onAddMusic: () -> Unit) {
    val p = st.project
    val i = st.selectedIndex
    val c = p.clips.getOrNull(i)
    Column(Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 210.dp).background(Brand.Graphite).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val needClip = tool in setOf(EditorTool.CLIP, EditorTool.SPEED, EditorTool.VOLUME, EditorTool.FILTER, EditorTool.TRANSITION)
        if (needClip && c == null) {
            Hint(tr("Tap a clip on the timeline first.", "Pehle timeline pe ek clip pe tap karo.", "पहले टाइमलाइन पर एक क्लिप पर टैप करें।"))
            return@Column
        }
        when (tool) {
            EditorTool.ADD, EditorTool.SPLIT, EditorTool.CLIP -> if (c != null) {
                Label("${i + 1}/${p.clips.size} · ${c.name}")
                Hint(tr("Source ${Timeline.fmt(c.startMs)} – ${Timeline.fmt(c.endMs)} · on screen ${Timeline.fmt(Timeline.outMs(c))}",
                    "Original ${Timeline.fmt(c.startMs)} – ${Timeline.fmt(c.endMs)} · video mein ${Timeline.fmt(Timeline.outMs(c))}",
                    "मूल ${Timeline.fmt(c.startMs)} – ${Timeline.fmt(c.endMs)} · वीडियो में ${Timeline.fmt(Timeline.outMs(c))}"))
                ChipRow {
                    OutlinedButton(onClick = { st.commit(Timeline.move(p, i, i - 1)) }, enabled = i > 0) { Text("◀ " + tr("Move", "Khiskao", "खिसकाएँ"), fontSize = 12.sp) }
                    OutlinedButton(onClick = { st.commit(Timeline.move(p, i, i + 1)) }, enabled = i < p.clips.lastIndex) { Text(tr("Move", "Khiskao", "खिसकाएँ") + " ▶", fontSize = 12.sp) }
                    OutlinedButton(onClick = { st.commit(Timeline.duplicate(p, i)) }) { Text(tr("Duplicate", "Copy", "कॉपी"), fontSize = 12.sp) }
                    OutlinedButton(onClick = { st.commit(Timeline.delete(p, i)); st.selectedId = st.project.clips.getOrNull(i.coerceAtMost(st.project.clips.lastIndex))?.id },
                        enabled = p.clips.size > 1) { Text(tr("Delete", "Hatao", "हटाएँ"), fontSize = 12.sp) }
                    Button(onClick = onAddClip) { Text("+ " + tr("Add clip", "Clip jodo", "क्लिप जोड़ें"), fontSize = 12.sp) }
                }
            }
            EditorTool.SPEED -> if (c != null) {
                Label(tr("Speed: ${trimZero(c.speed)}×", "Speed: ${trimZero(c.speed)}×", "स्पीड: ${trimZero(c.speed)}×"))
                ChipRow { listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f).forEach { s -> WChip(c.speed == s, "${trimZero(s)}×") { st.commit(Timeline.setSpeed(p, i, s)) } } }
                Slider(value = c.speed, onValueChange = { st.live(Timeline.setSpeed(st.project, i, (it * 20).toInt() / 20f)) },
                    onValueChangeFinished = { st.commit(st.project) }, valueRange = Timeline.MIN_SPEED..Timeline.MAX_SPEED)
                TextButton(onClick = { st.commit(p.copy(clips = p.clips.map { it.copy(speed = c.speed) }).let(Timeline::normalize)) }) { Text(tr("Apply to all clips", "Sab clips pe lagao", "सभी क्लिप पर लगाएँ")) }
            }
            EditorTool.VOLUME -> if (c != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(tr("Volume ${(c.volume * 100).toInt()}%", "Awaaz ${(c.volume * 100).toInt()}%", "आवाज़ ${(c.volume * 100).toInt()}%"))
                    Spacer(Modifier.weight(1f))
                    Text(tr("Mute", "Mute", "म्यूट"), color = Color.White, fontSize = 12.sp); Spacer(Modifier.width(6.dp))
                    Switch(checked = c.muted, onCheckedChange = { m -> st.commit(p.copy(clips = p.clips.toMutableList().also { it[i] = c.copy(muted = m) })) })
                }
                Slider(value = c.volume, onValueChange = { st.live(Timeline.setVolume(st.project, i, (it * 20).toInt() / 20f)) },
                    onValueChangeFinished = { st.commit(st.project) }, valueRange = 0f..2f)
                Hint(tr("Above 100% is louder in the export (preview plays at most 100%).", "100% se upar export mein tez hoga (preview max 100%).", "100% से ऊपर एक्सपोर्ट में तेज़ होगा।"))
                ChipRow {
                    Text(tr("Sound fade in/out", "Awaaz fade in/out", "आवाज़ फ़ेड इन/आउट"), color = Color.White, fontSize = 12.sp)
                    listOf(0L, 500L, 1000L, 2000L).forEach { ms -> WChip(c.audioFadeMs == ms, if (ms == 0L) tr("Off", "Off", "बंद") else "${ms / 1000.0}s".replace(".0s", "s")) {
                        st.commit(p.copy(clips = p.clips.toMutableList().also { it[i] = c.copy(audioFadeMs = ms) }))
                    } }
                }
                TextButton(onClick = { st.commit(p.copy(clips = p.clips.map { it.copy(volume = c.volume, muted = c.muted, audioFadeMs = c.audioFadeMs) })) }) { Text(tr("Apply to all clips", "Sab clips pe lagao", "सभी क्लिप पर लगाएँ")) }
            }
            EditorTool.FILTER -> if (c != null) {
                Label(tr("Filter", "Filter", "फ़िल्टर"))
                ChipRow {
                    VFilter.entries.forEach { f ->
                        WChip(c.filter == f.name, filterName(f)) { st.commit(p.copy(clips = p.clips.toMutableList().also { it[i] = c.copy(filter = f.name) })) }
                    }
                }
                TextButton(onClick = { st.commit(p.copy(clips = p.clips.map { it.copy(filter = c.filter) })) }) { Text(tr("Apply to all clips", "Sab clips pe lagao", "सभी क्लिप पर लगाएँ")) }
            }
            EditorTool.TRANSITION -> if (c != null) {
                val t = runCatching { VTransition.valueOf(c.transitionIn) }.getOrDefault(VTransition.NONE)
                Label(if (i == 0) tr("Intro (start of the video)", "Intro (video ki shuruaat)", "इंट्रो (वीडियो की शुरुआत)")
                    else tr("Transition into clip ${i + 1}", "Clip ${i + 1} mein transition", "क्लिप ${i + 1} में ट्रांज़िशन"))
                ChipRow {
                    val opts = if (i == 0) listOf(VTransition.NONE, VTransition.FADE, VTransition.ZOOM, VTransition.ZOOM_OUT, VTransition.SPIN) else VTransition.entries
                    opts.forEach { o -> WChip(t == o, transitionName(o)) { st.commit(p.copy(clips = p.clips.toMutableList().also { it[i] = c.copy(transitionIn = o.name) })) } }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { st.commit(p.copy(clips = p.clips.mapIndexed { k, x -> if (k == 0) x else x.copy(transitionIn = c.transitionIn) })) }, enabled = i > 0) {
                        Text(tr("Use on every cut", "Har cut pe lagao", "हर कट पर लगाएँ"))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(tr("Fade out at end", "End mein fade", "अंत में फ़ेड"), color = Color.White, fontSize = 12.sp); Spacer(Modifier.width(6.dp))
                    Switch(checked = p.outroFade, onCheckedChange = { st.commit(p.copy(outroFade = it)) })
                }
                Hint(tr("Fade dips through black. Slide and Zoom are Beta.", "Fade kaale se hokar jata hai. Slide aur Zoom Beta hain.", "फ़ेड काले से होकर जाता है। स्लाइड और ज़ूम बीटा हैं।"))
            }
            EditorTool.TEXT -> TextPanel(st, onSeek)
            EditorTool.MUSIC -> MusicPanel(st, onAddMusic)
            EditorTool.FORMAT -> {
                Label(tr("Frame", "Frame", "फ़्रेम"))
                ChipRow {
                    VAspect.entries.forEach { a ->
                        WChip(p.aspect == a.name, when (a) { VAspect.ORIGINAL -> tr("Original", "Original", "मूल"); VAspect.R9_16 -> "9:16"; VAspect.R16_9 -> "16:9"; VAspect.R1_1 -> "1:1"; VAspect.R4_5 -> "4:5" }) {
                            st.commit(p.copy(aspect = a.name))
                        }
                    }
                }
                Label(tr("Rotate: ${p.rotate}°", "Ghumao: ${p.rotate}°", "घुमाएँ: ${p.rotate}°"))
                ChipRow {
                    OutlinedButton(onClick = { st.commit(p.copy(rotate = (p.rotate + 270) % 360)) }) { Text("↺ 90°") }
                    OutlinedButton(onClick = { st.commit(p.copy(rotate = (p.rotate + 90) % 360)) }) { Text("↻ 90°") }
                }
                Hint(tr("9:16 / 16:9 / 1:1 / 4:5 crop the middle; Original keeps the whole picture.", "9:16 / 16:9 / 1:1 / 4:5 beech ka hissa rakhte hain; Original poori picture.", "क्रॉप बीच का हिस्सा रखता है; मूल पूरी तस्वीर।"))
            }
        }
    }
}

internal fun filterName(f: VFilter): String = when (f) {
    VFilter.NONE -> tr("None", "Koi nahi", "कोई नहीं"); VFilter.VIVID -> tr("Vivid", "Vivid", "विविड"); VFilter.WARM -> tr("Warm", "Garam", "गर्म")
    VFilter.COOL -> tr("Cool", "Thanda", "ठंडा"); VFilter.MONO -> tr("B&W", "B&W", "B&W"); VFilter.SEPIA -> tr("Sepia", "Sepia", "सीपिया")
    VFilter.VINTAGE -> tr("Vintage", "Vintage", "विंटेज"); VFilter.FADED -> tr("Faded", "Faded", "फ़ीका"); VFilter.DRAMA -> tr("Drama", "Drama", "ड्रामा")
    VFilter.NOIR -> tr("Noir", "Noir", "नोयर")
    VFilter.CINEMATIC -> tr("Cinematic", "Cinematic", "सिनेमैटिक"); VFilter.ANIME_POP -> tr("Anime Pop", "Anime Pop", "एनीमे पॉप")
    VFilter.VINTAGE_WARM -> tr("Vintage Warm", "Vintage Warm", "विंटेज वॉर्म"); VFilter.BW_HIGH -> tr("B&W Strong", "B&W Strong", "B&W तेज़")
    VFilter.BW_SOFT -> tr("B&W Soft", "B&W Soft", "B&W सॉफ़्ट"); VFilter.FADE_COOL -> tr("Fade Cool", "Fade Cool", "फ़ेड कूल")
    VFilter.ICE -> tr("Ice", "Ice", "आइस"); VFilter.SUNSET -> tr("Sunset", "Sunset", "सनसेट")
}

internal fun transitionName(t: VTransition): String = when (t) {
    VTransition.NONE -> tr("None", "Koi nahi", "कोई नहीं"); VTransition.FADE -> tr("Fade", "Fade", "फ़ेड")
    VTransition.SLIDE -> tr("Slide (Beta)", "Slide (Beta)", "स्लाइड (बीटा)"); VTransition.ZOOM -> tr("Zoom (Beta)", "Zoom (Beta)", "ज़ूम (बीटा)")
    VTransition.DISSOLVE -> tr("Dissolve (via fade)", "Dissolve (fade se)", "डिज़ॉल्व (फ़ेड से)")
    VTransition.ZOOM_OUT -> tr("Zoom out (Beta)", "Zoom out (Beta)", "ज़ूम आउट (बीटा)")
    VTransition.SLIDE_UP -> tr("Slide up (Beta)", "Slide up (Beta)", "ऊपर स्लाइड (बीटा)")
    VTransition.SLIDE_DOWN -> tr("Slide down (Beta)", "Slide down (Beta)", "नीचे स्लाइड (बीटा)")
    VTransition.SLIDE_RIGHT -> tr("Slide right (Beta)", "Slide right (Beta)", "दाएँ स्लाइड (बीटा)")
    VTransition.SPIN -> tr("Spin (Beta)", "Spin (Beta)", "स्पिन (बीटा)")
}

private val TEXT_COLORS = listOf(0xFFFFFFFF, 0xFFFFC857, 0xFFFF4D4D, 0xFF3FD0FF, 0xFF4CD964, 0xFFFF7AD9, 0xFF000000)

@Composable
private fun TextPanel(st: VideoEditorState, onSeek: (Long) -> Unit) {
    val p = st.project
    val total = Timeline.totalMs(p)
    var adding by remember { mutableStateOf(false) }
    var stickerPick by remember { mutableStateOf(false) }
    val t = p.texts.firstOrNull { it.id == st.selectedTextId }
    ChipRow {
        Button(onClick = { adding = true }) { Text("+ " + tr("Add text", "Text jodo", "टेक्स्ट जोड़ें"), fontSize = 12.sp, maxLines = 1) }
        OutlinedButton(onClick = { stickerPick = true }) { Text("+ " + tr("Sticker", "Sticker", "स्टिकर"), fontSize = 12.sp, maxLines = 1) }
        p.texts.forEach { x -> WChip(x.id == st.selectedTextId, x.text.take(14)) { st.selectedTextId = x.id; onSeek(x.startMs) } }
    }
    if (stickerPick) {
        com.ghostsensei.drive.edit.photo.StickerCatalog.allEmoji.chunked(8).take(10).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { em ->
                    Text(em, fontSize = 24.sp, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        stickerPick = false
                        val np = Timeline.addText(p, em, st.playheadMs)
                        if (np !== p) {
                            val id = np.texts.lastOrNull()?.id
                            st.commit(np.copy(texts = np.texts.map { if (it.id == id) it.copy(sticker = true, background = false, size = 0.14f, pos = TextPos.CENTER.name, anim = TextAnim.POP.name) else it }))
                            st.selectedTextId = id
                        }
                    }.padding(4.dp))
                }
            }
        }
    }
    if (t == null) {
        Hint(tr("Text appears at the playhead for 3 s; drag its range below after adding.", "Text playhead pe 3 sec ke liye aata hai; baad mein range badlo.", "टेक्स्ट प्लेहेड पर 3 सेकंड के लिए आता है।"))
    } else {
        fun upd(f: (VText) -> VText) = st.commit(p.copy(texts = p.texts.map { if (it.id == t.id) f(it) else it }))
        OutlinedTextField(value = t.text, onValueChange = { v -> st.live(p.copy(texts = p.texts.map { if (it.id == t.id) it.copy(text = v) else it })) },
            singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(tr("Text", "Text", "टेक्स्ट")) })
        Hint("${Timeline.fmt(t.startMs)} – ${Timeline.fmt(t.endMs)}")
        if (total > 0) RangeSlider(value = t.startMs.toFloat()..t.endMs.toFloat().coerceAtMost(total.toFloat()),
            onValueChange = { r -> st.live(p.copy(texts = p.texts.map { if (it.id == t.id) it.copy(startMs = r.start.toLong(), endMs = maxOf(r.endInclusive.toLong(), r.start.toLong() + Timeline.MIN_TEXT_MS).coerceAtMost(total)) else it })) },
            onValueChangeFinished = { st.commit(st.project) }, valueRange = 0f..total.toFloat())
        ChipRow {
            OutlinedButton(onClick = { upd { it.copy(startMs = st.playheadMs.coerceAtMost(it.endMs - Timeline.MIN_TEXT_MS).coerceAtLeast(0)) } }) { Text(tr("Start here", "Yahan se", "यहाँ से"), fontSize = 12.sp) }
            OutlinedButton(onClick = { upd { it.copy(endMs = st.playheadMs.coerceAtLeast(it.startMs + Timeline.MIN_TEXT_MS).coerceAtMost(total)) } }) { Text(tr("End here", "Yahan tak", "यहाँ तक"), fontSize = 12.sp) }
            OutlinedButton(onClick = { st.commit(p.copy(texts = p.texts.filter { it.id != t.id })); st.selectedTextId = null }) { Text(tr("Delete", "Hatao", "हटाएँ"), fontSize = 12.sp) }
        }
        ChipRow {
            TEXT_COLORS.forEach { col ->
                Box(Modifier.size(26.dp).clip(CircleShape).background(Color(col.toInt()))
                    .border(if (t.color == col) 3.dp else 1.dp, if (t.color == col) Brand.Gold else Color.Gray, CircleShape)
                    .clickable { upd { it.copy(color = col) } })
            }
        }
        ChipRow {
            TextPos.entries.forEach { pos -> WChip(t.pos == pos.name, when (pos) { TextPos.TOP -> tr("Top", "Upar", "ऊपर"); TextPos.CENTER -> tr("Middle", "Beech", "बीच"); TextPos.BOTTOM -> tr("Bottom", "Neeche", "नीचे") }) { upd { it.copy(pos = pos.name) } } }
            WChip(t.bold, tr("Bold", "Bold", "बोल्ड")) { upd { it.copy(bold = !it.bold) } }
            WChip(t.background, tr("Box", "Box", "बॉक्स")) { upd { it.copy(background = !it.background) } }
        }
        // v2.7 text animation + horizontal position
        ChipRow {
            TextAnim.entries.forEach { a ->
                WChip(t.anim == a.name, when (a) {
                    TextAnim.NONE -> tr("No animation", "Animation nahi", "एनिमेशन नहीं"); TextAnim.FADE -> tr("Fade", "Fade", "फ़ेड")
                    TextAnim.SLIDE -> tr("Slide up", "Slide up", "स्लाइड"); TextAnim.TYPEWRITER -> tr("Typewriter", "Typewriter", "टाइपराइटर")
                    TextAnim.POP -> tr("Pop", "Pop", "पॉप")
                }) { upd { it.copy(anim = a.name) } }
            }
        }
        ChipRow {
            listOf(-0.6f to tr("Left", "Left", "बाएँ"), 0f to tr("Centre", "Beech", "बीच"), 0.6f to tr("Right", "Right", "दाएँ")).forEach { (xv, l) ->
                WChip(kotlin.math.abs(t.x - xv) < 0.01f, l) { upd { it.copy(x = xv) } }
            }
        }
        Hint(tr("Size", "Size", "साइज़"))
        Slider(value = t.size, onValueChange = { v -> st.live(p.copy(texts = p.texts.map { if (it.id == t.id) it.copy(size = v) else it })) },
            onValueChangeFinished = { st.commit(st.project) }, valueRange = 0.03f..0.3f)
    }
    if (adding) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(tr("Add text", "Text jodo", "टेक्स्ट जोड़ें")) },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = false) },
            confirmButton = {
                TextButton(onClick = {
                    adding = false
                    val np = Timeline.addText(p, text, st.playheadMs)
                    if (np !== p) { st.commit(np); st.selectedTextId = np.texts.lastOrNull()?.id }
                }, enabled = text.isNotBlank()) { Text(tr("Add", "Jodo", "जोड़ें")) }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(tr("Cancel", "Rehne do", "रद्द करें")) } },
        )
    }
}

@Composable
private fun MusicPanel(st: VideoEditorState, onAddMusic: () -> Unit) {
    val p = st.project
    val m = p.music
    if (m == null) {
        Hint(tr("Add a song or any video's sound under your clips.", "Clips ke neeche gaana ya kisi video ki awaaz lagao.", "क्लिप के नीचे गाना या किसी वीडियो की आवाज़ लगाएँ।"))
        Button(onClick = onAddMusic) { Text("+ " + tr("Add music", "Music jodo", "म्यूज़िक जोड़ें")) }
        return
    }
    fun upd(f: (VMusic) -> VMusic) = st.commit(p.copy(music = f(m)))
    Label("♪ ${m.name}")
    val pr = st.progress[m.key]
    when {
        st.errors[m.key] != null -> Hint(tr("Couldn't load this file", "Ye file load nahi hui", "यह फ़ाइल लोड नहीं हुई"))
        pr != null || m.path.isBlank() -> Hint(tr("Loading ${((pr ?: 0f) * 100).toInt()}%", "Load ho raha ${((pr ?: 0f) * 100).toInt()}%", "लोड हो रहा ${((pr ?: 0f) * 100).toInt()}%"))
        else -> {
            Hint(tr("Use ${Timeline.fmt(m.startMs)} – ${Timeline.fmt(m.endMs)} of the song", "Gaane ka ${Timeline.fmt(m.startMs)} – ${Timeline.fmt(m.endMs)}", "गाने का ${Timeline.fmt(m.startMs)} – ${Timeline.fmt(m.endMs)}"))
            RangeSlider(value = m.startMs.toFloat()..m.endMs.toFloat(), valueRange = 0f..m.sourceMs.toFloat().coerceAtLeast(1f),
                onValueChange = { r -> st.live(p.copy(music = Timeline.setMusicTrim(m, r.start.toLong(), r.endInclusive.toLong()))) },
                onValueChangeFinished = { st.commit(st.project) })
        }
    }
    Hint(tr("Volume ${(m.volume * 100).toInt()}%", "Awaaz ${(m.volume * 100).toInt()}%", "आवाज़ ${(m.volume * 100).toInt()}%"))
    Slider(value = m.volume, onValueChange = { v -> st.live(p.copy(music = m.copy(volume = (v * 20).toInt() / 20f))) }, onValueChangeFinished = { st.commit(st.project) }, valueRange = 0f..1.5f)
    ChipRow {
        Text(tr("Fade in", "Fade in", "फ़ेड इन"), color = Color.White, fontSize = 12.sp)
        listOf(0L, 1000L, 2000L, 3000L).forEach { ms -> WChip(m.fadeInMs == ms, "${ms / 1000}s") { upd { it.copy(fadeInMs = ms) } } }
    }
    ChipRow {
        Text(tr("Fade out", "Fade out", "फ़ेड आउट"), color = Color.White, fontSize = 12.sp)
        listOf(0L, 1000L, 2000L, 3000L).forEach { ms -> WChip(m.fadeOutMs == ms, "${ms / 1000}s") { upd { it.copy(fadeOutMs = ms) } } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Repeat if shorter than the video", "Video se chhota ho toh repeat", "छोटा हो तो दोहराएँ"), color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = m.loop, onCheckedChange = { l -> upd { it.copy(loop = l) } })
    }
    ChipRow {
        OutlinedButton(onClick = onAddMusic) { Text(tr("Change", "Badlo", "बदलें"), fontSize = 12.sp) }
        OutlinedButton(onClick = { st.commit(p.copy(music = null)) }) { Text(tr("Remove", "Hatao", "हटाएँ"), fontSize = 12.sp) }
        OutlinedButton(onClick = { st.commit(p.copy(clips = p.clips.map { it.copy(muted = true) })) }) { Text(tr("Mute all clips", "Sab clips mute", "सभी क्लिप म्यूट"), fontSize = 12.sp) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Lower clip sound under the music (export)", "Music ke neeche clip ki awaaz kam (export)", "म्यूज़िक के नीचे क्लिप की आवाज़ कम (एक्सपोर्ट)"), color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = p.duckMusic, onCheckedChange = { d -> st.commit(p.copy(duckMusic = d)) })
    }
}

@Composable
internal fun ExportDialog(project: VProject, onDismiss: () -> Unit, onExport: (VProject) -> Unit) {
    var quality by remember {
        mutableIntStateOf(runCatching { VideoAnimMath.qualityFromPref(com.ghostsensei.drive.Graph.prefs.plainString("edit_export_quality", "")) }.getOrNull() ?: project.quality)
    }
    var fps by remember { mutableIntStateOf(project.fps) }
    val p = project.copy(quality = quality, fps = fps)
    val (w, h) = Timeline.outputSize(p)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Export video", "Video export", "वीडियो एक्सपोर्ट")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label(tr("Quality", "Quality", "क्वालिटी"))
                ChipRow { listOf(480 to "480p", 720 to "720p", 1080 to "1080p", 0 to tr("Source", "Original", "मूल")).forEach { (q, l) -> WChip(quality == q, l) { quality = q } } }
                Label(tr("Frame rate", "Frame rate", "फ़्रेम रेट"))
                ChipRow { listOf(0 to tr("Same", "Same", "वही"), 24 to "24", 30 to "30", 60 to "60").forEach { (f, l) -> WChip(fps == f, l) { fps = f } } }
                Hint(tr("A frame rate above the clip's own can't add frames; it stays as recorded.", "Clip se zyada fps nahi ban sakta; jaisa record hua waisa rahega.", "क्लिप से ज़्यादा fps नहीं बन सकता।"))
                Spacer(Modifier.height(4.dp))
                Text("${w}×${h} · ${Timeline.fmt(Timeline.totalMs(p))} · ~${formatBytes(Timeline.estimateBytes(p))}", color = Brand.Cyan, fontSize = 13.sp)
                Hint(tr("Runs in the background (you can close the app). Saved to your drive as a new file; originals stay as they are.",
                    "Background mein chalega (app band kar sakte ho). Drive mein nayi file banegi; original waise hi rahenge.",
                    "बैकग्राउंड में चलेगा। ड्राइव में नई फ़ाइल बनेगी; मूल फ़ाइलें वैसी ही रहेंगी।"))
            }
        },
        confirmButton = { Button(onClick = { onExport(p) }) { Text(tr("Export", "Export karo", "एक्सपोर्ट करें")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Rehne do", "रद्द करें")) } },
    )
}
