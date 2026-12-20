package com.ghostsensei.drive.ai.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Flag
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ai.AiSessionEntity
import com.ghostsensei.drive.ui.Markdown
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.delay

/** v2.7 Ghost AI screen colours (our own: black → deep blue, violet/blue accent). */
internal object ChatColors {
    val Top = Color(0xFF000000)
    val Bottom = Color(0xFF071A3D)
    val background: Brush get() = Brush.verticalGradient(0f to Top, 0.55f to Color(0xFF02060F), 1f to Bottom)
    val Pill = Color(0xFF1A1D27)
    val PillBorder = Color(0xFF2C3040)
    val UserBubble = Color(0xFF232838)
    val Text = Color(0xFFE9EAF0)
    val Muted = Color(0xFF9EA3B5)
    val Drawer = Color(0xFF0E1018)
    val Code = Color(0xFF12151F)
    val Link = Color(0xFF8FB4FF)
}

/** Our ghost-sparkle mark (gradient circle + sparkle), used as the AI avatar and on the empty screen. */
@Composable
internal fun GhostMark(size: Int, pulsing: Boolean = false) {
    val scale = if (pulsing) rememberInfiniteTransition(label = "gm").animateFloat(0.85f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "s").value else 1f
    Box(Modifier.size((size * scale).dp).clip(CircleShape).background(Brand.accent), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.AutoAwesome, null, tint = Color.White, modifier = Modifier.size((size * 0.55f * scale).dp))
    }
}

/* ---------------- top bar: model pill ---------------- */

internal data class ModelRow(val choice: ChatUiText.Choice, val title: String, val description: String, val status: String, val size: String, val enabled: Boolean)

@Composable
internal fun ModelPill(label: String, rows: List<ModelRow>, selected: ChatUiText.Choice, onSelect: (ChatUiText.Choice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(ChatColors.Pill).clickable { open = true }.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = ChatColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = ChatColors.Muted, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(min = 280.dp, max = 340.dp).background(ChatColors.Pill)) {
            rows.forEach { r ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(r.title, color = ChatColors.Text, fontWeight = FontWeight.SemiBold)
                                if (r.size.isNotBlank()) Text("  ·  " + r.size, color = ChatColors.Muted, fontSize = 12.sp)
                            }
                            Text(r.description, color = ChatColors.Muted, fontSize = 12.sp)
                            Text(r.status, color = if (r.enabled) ChatColors.Link else ChatColors.Muted, fontSize = 12.sp)
                        }
                    },
                    trailingIcon = { if (r.choice == selected) Icon(Icons.Filled.Check, null, tint = ChatColors.Link) },
                    onClick = { open = false; onSelect(r.choice) },
                )
            }
        }
    }
}

/* ---------------- empty state ---------------- */

private fun suggestionIcon(key: String): ImageVector = when (key) {
    "video" -> Icons.Filled.VideoLibrary; "photo" -> Icons.Filled.Image; "storage" -> Icons.Filled.Storage; else -> Icons.Filled.Face
}

@Composable
internal fun EmptyState(greeting: String, subtitle: String, suggestions: List<ChatUiText.Suggestion>, modifier: Modifier, card: @Composable () -> Unit, onPick: (String) -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GhostMark(56)
        Spacer(Modifier.height(18.dp))
        Text(greeting, style = TextStyle(brush = Brush.horizontalGradient(listOf(Color(0xFF9C8BFF), Color(0xFF5FA8FF)))), fontSize = 28.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 34.sp)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = ChatColors.Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        card()
        Spacer(Modifier.height(12.dp))
        suggestions.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { s ->
                    Row(
                        Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(ChatColors.Pill)
                            .border(1.dp, ChatColors.PillBorder, RoundedCornerShape(16.dp)).clickable { onPick(s.prompt) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(suggestionIcon(s.icon), null, tint = ChatColors.Link, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s.label, color = ChatColors.Text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** "Smart download karo · 3.1 GB" card with progress / pause / resume / error. */
@Composable
internal fun DownloadCard(title: String, wifi: String, slowNote: String?, downloading: Boolean, done: Long, total: Long, error: String?, progressText: String, labels: Triple<String, String, String>, onDownload: () -> Unit, onPause: () -> Unit) {
    Surface(color = ChatColors.Pill, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().border(1.dp, ChatColors.PillBorder, RoundedCornerShape(20.dp))) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Download, null, tint = ChatColors.Link)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = ChatColors.Text, fontWeight = FontWeight.SemiBold)
                    Text(wifi, color = ChatColors.Muted, fontSize = 12.sp)
                }
            }
            slowNote?.let { Text(it, color = Brand.Gold, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            if (downloading || done > 0) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(progress = { if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)))
                Text(progressText, color = ChatColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
            if (!error.isNullOrBlank() && !downloading) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (downloading) TextButton(onClick = onPause) { Icon(Icons.Filled.Pause, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(labels.second) }
                else Box(Modifier.clip(RoundedCornerShape(50)).background(Brand.accent).clickable { onDownload() }.padding(horizontal = 18.dp, vertical = 9.dp)) {
                    Text(if (done > 0) labels.third else labels.first, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/* ---------------- input pill ---------------- */

@Composable
internal fun InputPill(
    value: String, onValueChange: (String) -> Unit, hint: String,
    attachCount: Int, writing: Boolean, listening: Boolean, micLevel: Float,
    onPlus: () -> Unit, onCamera: () -> Unit, onMic: () -> Unit, onSend: () -> Unit, onStop: () -> Unit,
    /** v2.9.16 Speak: null = hidden (offline modes); true/false = the round voice button, on/off. */
    voiceMode: Boolean? = null, onVoiceMode: () -> Unit = {},
) {
    Row(
        // v2.9.45 (Kanha: typing box ke chaaron taraf black border dikhta hai) - outline removed; the
        // pill keeps its own fill and rounded shape, buttons/layout/input unchanged.
        Modifier.testTag("ghost_ai_composer").fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(28.dp)).background(ChatColors.Pill)
            .animateContentSize(animationSpec = tween(durationMillis = 180)).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box {
            IconButton(onClick = onPlus) { Icon(Icons.Filled.Add, "Attach", tint = ChatColors.Text) }
            if (attachCount > 0) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp).clip(CircleShape).background(Brand.Electric), contentAlignment = Alignment.Center) {
                Text(attachCount.toString(), color = Color.White, fontSize = 10.sp)
            }
        }
        Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(if (listening) "🎙 …" else hint, color = ChatColors.Muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value, onValueChange = onValueChange, maxLines = 6,
                textStyle = TextStyle(color = ChatColors.Text, fontSize = 16.sp),
                cursorBrush = SolidColor(ChatColors.Link),
                modifier = Modifier.testTag("ghost_ai_input").fillMaxWidth().padding(vertical = 12.dp),
            )
        }
        Row(Modifier.width(if (voiceMode != null) 144.dp else 96.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (value.isBlank() && !writing) {
                IconButton(onClick = onCamera) { Icon(Icons.Filled.CameraAlt, "Camera", tint = ChatColors.Text) }
            }
            if (writing) {
                Box(Modifier.padding(4.dp).size(40.dp).clip(CircleShape).background(Color.White).clickable { onStop() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Stop, "Stop", tint = Color.Black, modifier = Modifier.size(20.dp))
                }
            } else if (value.isBlank() || listening) {
                val ring = if (listening) (1f + micLevel * 0.35f) else 1f
                Box(Modifier.padding(4.dp).size((40 * ring).dp).clip(CircleShape).background(if (listening) Brand.accent else SolidColor(Color.Transparent)).clickable { onMic() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Mic, "Voice", tint = ChatColors.Text)
                }
                if (voiceMode != null) VoiceModeButton(voiceMode, onVoiceMode)
            } else {
                Box(Modifier.padding(4.dp).size(40.dp).clip(CircleShape).background(Brand.accent).clickable { onSend() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** v2.9.16: round accent "live voice" button at the end of the input bar (Speak / voice conversation, Online only). */
@Composable
private fun VoiceModeButton(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.padding(4.dp).size(40.dp).clip(CircleShape)
            .background(if (on) SolidColor(Color.White) else Brand.accent)
            .clickable(onClick = onClick).testTag("voice_mode_btn"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.GraphicEq, if (on) "Voice mode on" else "Voice mode", tint = if (on) Color.Black else Color.White, modifier = Modifier.size(22.dp))
    }
}

/* ---------------- answer body ---------------- */

/** Markdown answer: text blocks (bold, lists, tappable file names) + code blocks; [streaming] shows a soft blinking cursor. */
@Composable
internal fun MarkdownBody(text: String, streaming: Boolean, color: Color, onKey: (String) -> Unit) {
    val blocks = remember(text) { ChatMarkdown.blocks(text) }
    var cursorOn by remember { mutableStateOf(true) }
    if (streaming) LaunchedEffect(Unit) { while (true) { delay(480); cursorOn = !cursorOn } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEachIndexed { i, b ->
            val last = i == blocks.lastIndex
            when (b) {
                is MdBlock.Text -> {
                    val base = remember(b.md) { Markdown.render(b.md) }
                    val shown = if (streaming && last) buildAnnotatedString {
                        append(base)
                        withStyle(SpanStyle(color = ChatColors.Link.copy(alpha = if (cursorOn) 0.9f else 0.15f))) { append(" ▍") }
                    } else base
                    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                    Text(
                        shown, color = color, fontSize = 16.sp, lineHeight = 24.sp, onTextLayout = { layout = it },
                        modifier = Modifier.pointerInput(base) {
                            detectTapGestures { pos ->
                                val l = layout ?: return@detectTapGestures
                                val off = l.getOffsetForPosition(pos)
                                if (off <= base.length) Markdown.linkAt(base, off.coerceAtMost((base.length - 1).coerceAtLeast(0)))?.let(onKey)
                            }
                        },
                    )
                }
                is MdBlock.Code -> Surface(color = ChatColors.Code, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(b.lang.ifBlank { "code" }, color = ChatColors.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { copyText(ctx, b.code) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.ContentCopy, "Copy", tint = ChatColors.Muted, modifier = Modifier.size(16.dp)) }
                        }
                        Text(b.code, color = ChatColors.Text, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
                    }
                }
            }
        }
        if (blocks.isEmpty() && streaming) TypingDots()
    }
}

@Composable
internal fun TypingDots() {
    val t = rememberInfiniteTransition(label = "dots").animateFloat(0f, 3f, infiniteRepeatable(tween(900), RepeatMode.Restart), label = "d").value
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (i in 0 until 3) {
            val a = if (t.toInt() == i) 1f else 0.3f
            Box(Modifier.size(7.dp).clip(CircleShape).background(ChatColors.Link.copy(alpha = a)))
        }
    }
}

internal fun copyText(context: Context, text: String) {
    runCatching {
        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Ghost AI", text))
    }
}

internal fun shareText(context: Context, text: String, title: String) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Copy · Share · Report · Regenerate under a finished answer. */
@Composable
internal fun AnswerActions(
    reported: Boolean, canRegenerate: Boolean, labels: List<String>, onCopy: () -> Unit, onShare: () -> Unit, onReport: () -> Unit, onRegenerate: () -> Unit,
    speaking: Boolean = false, preparing: Boolean = false, onSpeak: (() -> Unit)? = null, speakLabel: String = "Read aloud",
) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onCopy(); copied = true }, modifier = Modifier.size(36.dp)) {
            Icon(if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy, labels.getOrNull(0), tint = ChatColors.Muted, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Share, labels.getOrNull(1), tint = ChatColors.Muted, modifier = Modifier.size(18.dp)) }
        IconButton(onClick = onReport, enabled = !reported, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Flag, labels.getOrNull(2), tint = if (reported) Brand.Gold else ChatColors.Muted, modifier = Modifier.size(18.dp))
        }
        if (canRegenerate) IconButton(onClick = onRegenerate, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Refresh, labels.getOrNull(3), tint = ChatColors.Muted, modifier = Modifier.size(18.dp)) }
        // v2.9.16: 🔊 read aloud (Ghost AI Online only; null = hidden)
        // v2.9.63: while the voice is being prepared (offline model load + generation, seconds on a phone,
        // silent) show a progress indicator instead of the stop icon, so the wait reads as "working".
        // The button stays tappable the whole time: a tap during preparation cancels, same as a tap while speaking.
    }
    if (onSpeak != null) ReadAloudControl(speaking, preparing, speakLabel, onSpeak)
}

/* ---------------- history drawer ---------------- */

internal data class DrawerLabels(val newChat: String, val search: String, val recent: String, val rename: String, val delete: String, val deleteQ: String, val empty: String, val ok: String, val cancel: String)

@Composable
internal fun HistoryDrawer(sessions: List<AiSessionEntity>, current: Long?, labels: DrawerLabels, onNew: () -> Unit, onPick: (Long) -> Unit, onRename: (Long, String) -> Unit, onDelete: (Long) -> Unit, onSettings: (() -> Unit)? = null, answerStatuses:Map<Long,String> = emptyMap()) {
    var query by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<AiSessionEntity?>(null) }
    var deleting by remember { mutableStateOf<AiSessionEntity?>(null) }
    val shown = remember(sessions, query) { if (query.isBlank()) sessions else sessions.filter { ChatUiText.matches(it.title, query) } }
    Column(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 12.dp, vertical = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(ChatColors.Pill).padding(horizontal = 14.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = ChatColors.Muted, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f).padding(start = 8.dp, top = 12.dp, bottom = 12.dp)) {
                if (query.isEmpty()) Text(labels.search, color = ChatColors.Muted)
                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = ChatColors.Text, fontSize = 15.sp), cursorBrush = SolidColor(ChatColors.Link), modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(ChatColors.UserBubble).clickable { onNew() }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Edit, null, tint = ChatColors.Text, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(labels.newChat, color = ChatColors.Text, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(16.dp))
        Text(labels.recent, color = ChatColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
        if (shown.isEmpty()) Text(labels.empty, color = ChatColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(shown, key = { it.id }) { s ->
                var menu by remember { mutableStateOf(false) }
                Box {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                            .background(if (s.id == current) ChatColors.UserBubble else Color.Transparent)
                            .combinedClickable(onClick = { onPick(s.id) }, onLongClick = { menu = true })
                            .padding(start = 14.dp, end = 0.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        answerStatuses[s.id]?.let{status->AnswerStatusDot(status)}
                        Text(s.title.ifBlank { "…" }, color = ChatColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null, tint = ChatColors.Muted, modifier = Modifier.size(18.dp)) }
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(labels.rename) }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { menu = false; renaming = s })
                        DropdownMenuItem(text = { Text(labels.delete) }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = { menu = false; deleting = s })
                    }
                }
            }
        }
        if (onSettings != null) {
            HorizontalDivider()
            TextButton(onClick=onSettings,modifier=Modifier.fillMaxWidth().testTag("chat_sidebar_settings")) {
                Icon(Icons.Filled.Settings,null);Spacer(Modifier.width(10.dp));Text("Settings",color=ChatColors.Text)
            }
        }
    }
    renaming?.let { s ->
        var name by remember(s.id) { mutableStateOf(s.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(labels.rename) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onRename(s.id, name.trim()); renaming = null }) { Text(labels.ok) } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(labels.cancel) } },
        )
    }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(labels.deleteQ) },
            text = { Text(s.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton(onClick = { onDelete(s.id); deleting = null }) { Text(labels.delete, color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(labels.cancel) } },
        )
    }
}

@Composable
internal fun ThinDivider() = HorizontalDivider(color = ChatColors.PillBorder.copy(alpha = 0.5f))
