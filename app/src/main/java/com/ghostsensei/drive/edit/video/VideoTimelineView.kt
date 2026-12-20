package com.ghostsensei.drive.edit.video

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.ui.theme.Brand
import kotlin.math.ceil

private val EDGE = 20.dp
private val CLIP_H = 56.dp
private val TILE_W = 40.dp

/** The timeline: clips with thumbnail strips and trim handles, cut markers (transitions), text and music tracks, the playhead. */
@Composable
internal fun TimelineView(
    st: VideoEditorState, onSeek: (Long) -> Unit,
    onSelectTransition: () -> Unit, onSelectText: () -> Unit, onSelectMusic: () -> Unit,
) {
    val p = st.project
    val total = Timeline.totalMs(p).coerceAtLeast(1)
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth().background(Brand.Charcoal)) {
        val viewport = maxWidth
        // fits the video to ~1.4 screens until the user zooms
        var userZoom by remember { mutableFloatStateOf(0f) }
        // Compose can't measure a row much wider than ~260k px: cap the zoom so even a 2-hour video stays under 200k px
        val maxDpPerSec = ((200_000f / density.density - viewport.value) / (total / 1000f)).coerceAtLeast(0.05f)
        val dpPerSec = (if (userZoom > 0f) userZoom else (viewport.value * 1.4f / (total / 1000f)).coerceIn(0.5f, 120f)).coerceAtMost(maxDpPerSec)
        fun xOf(ms: Long): Dp = EDGE + (ms * dpPerSec / 1000f).dp
        fun msOfPx(px: Float): Long = (with(density) { px.toDp() }.value / dpPerSec * 1000f).toLong()
        val contentW = xOf(total) + EDGE + viewport / 2

        // keep the playhead in view while playing
        LaunchedEffect(st.playheadMs, st.playing) {
            if (!st.playing) return@LaunchedEffect
            val x = with(density) { xOf(st.playheadMs).toPx() }
            val vw = with(density) { viewport.toPx() }
            if (x < scroll.value || x > scroll.value + vw * 0.85f) scroll.scrollTo((x - vw * 0.2f).toInt().coerceAtLeast(0))
        }

        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(28.dp).padding(start = 8.dp)) {
                Text(tr("Tap to seek · drag the white handles to trim", "Tap = jump · safed handles kheench ke trim", "टैप = जाएँ · सफ़ेद हैंडल खींचकर ट्रिम"),
                    color = Color.Gray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { userZoom = (dpPerSec / 1.6f).coerceAtLeast(0.2f) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Filled.ZoomOut, tr("Zoom out", "Chhota", "छोटा"), tint = Color.White) }
                IconButton(onClick = { userZoom = (dpPerSec * 1.6f).coerceAtMost(400f) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Filled.ZoomIn, tr("Zoom in", "Bada", "बड़ा"), tint = Color.White) }
            }
            Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                Box(Modifier.width(contentW).height(CLIP_H + 60.dp)
                    .pointerInput(dpPerSec) { detectTapGestures { off -> onSeek(msOfPx(off.x - EDGE.toPx())) } }) {
                    val starts = Timeline.clipStarts(p)
                    p.clips.forEachIndexed { i, c ->
                        val selected = c.id == st.selectedId
                        val w = (Timeline.outMs(c) * dpPerSec / 1000f).dp
                        Box(Modifier.offset(x = xOf(starts[i]), y = 4.dp).width(w).height(CLIP_H)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Brand.Slate)
                            .border(if (selected) 2.dp else 0.5.dp, if (selected) Brand.Gold else Color(0x55FFFFFF), RoundedCornerShape(6.dp))
                            .pointerInput(c.id, dpPerSec) {
                                detectTapGestures { off ->
                                    st.selectedId = c.id
                                    val idx = st.project.clips.indexOfFirst { it.id == c.id }
                                    if (idx >= 0) onSeek(Timeline.clipStarts(st.project)[idx] + msOfPx(off.x))
                                }
                            }) {
                            ClipStrip(st, c, w)
                            Row(Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (c.speed != 1f) Text("${trimZero(c.speed)}× ", color = Brand.Gold, fontSize = 10.sp)
                                if (c.muted || c.volume == 0f) Icon(Icons.AutoMirrored.Filled.VolumeOff, null, tint = Color.White, modifier = Modifier.size(11.dp))
                                Text(Timeline.fmt(Timeline.outMs(c)), color = Color.White, fontSize = 10.sp)
                            }
                        }
                        if (selected) {
                            TrimHandle(st, c.id, left = true, dpPerSec = dpPerSec, modifier = Modifier.offset(x = xOf(starts[i]) - 14.dp, y = 4.dp))
                            TrimHandle(st, c.id, left = false, dpPerSec = dpPerSec, modifier = Modifier.offset(x = xOf(starts[i]) + w, y = 4.dp))
                        }
                    }
                    // cut markers: tap = choose the transition into the next clip
                    p.clips.forEachIndexed { i, c ->
                        val t = runCatching { VTransition.valueOf(c.transitionIn) }.getOrDefault(VTransition.NONE)
                        if (i == 0 && t == VTransition.NONE) return@forEachIndexed
                        val label = when (t) { VTransition.NONE -> "+"; VTransition.FADE -> "F"; VTransition.SLIDE -> "S"; VTransition.ZOOM -> "Z"
                            VTransition.DISSOLVE -> "D"; VTransition.ZOOM_OUT -> "Zo"; VTransition.SLIDE_UP -> "↑"; VTransition.SLIDE_DOWN -> "↓"; VTransition.SLIDE_RIGHT -> "→"; VTransition.SPIN -> "⟳" }
                        Box(Modifier.offset(x = xOf(starts[i]) - 11.dp, y = 4.dp + CLIP_H / 2 - 11.dp).size(22.dp).clip(CircleShape)
                            .background(if (t == VTransition.NONE) Color(0xCC262935) else Brand.Violet)
                            .border(1.dp, Color.White, CircleShape)
                            .clickable { st.selectedId = c.id; onSelectTransition() }, contentAlignment = Alignment.Center) {
                            Text(label, color = Color.White, fontSize = 11.sp)
                        }
                    }
                    // text track
                    p.texts.forEach { t ->
                        val sel = t.id == st.selectedTextId
                        Box(Modifier.offset(x = xOf(t.startMs), y = CLIP_H + 10.dp).width(((t.endMs - t.startMs) * dpPerSec / 1000f).dp.coerceAtLeast(8.dp)).height(20.dp)
                            .clip(RoundedCornerShape(4.dp)).background(if (sel) Brand.Gold else Brand.Electric.copy(alpha = 0.8f))
                            .clickable { st.selectedTextId = t.id; onSelectText() }.padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                            Text("T  ${t.text}", color = if (sel) Color.Black else Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    // music track
                    p.music?.let { m ->
                        val len = (m.endMs - m.startMs).coerceAtLeast(1)
                        val shown = if (m.loop) total else minOf(total, len)
                        Box(Modifier.offset(x = xOf(0), y = CLIP_H + 34.dp).width((shown * dpPerSec / 1000f).dp.coerceAtLeast(8.dp)).height(20.dp)
                            .clip(RoundedCornerShape(4.dp)).background(Color(0xFF2E7D5B))
                            .clickable { onSelectMusic() }.padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                            val pr = st.progress[m.key]
                            Text("♪  ${m.name}" + (pr?.let { "  ${(it * 100).toInt()}%" } ?: ""), color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    // playhead
                    Box(Modifier.offset(x = xOf(st.playheadMs) - 1.dp).width(2.dp).fillMaxHeight().background(Color.White))
                }
            }
        }
    }
}

internal fun trimZero(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else "%.2f".format(f).trimEnd('0').trimEnd('.')

@Composable
private fun TrimHandle(st: VideoEditorState, clipId: String, left: Boolean, dpPerSec: Float, modifier: Modifier) {
    val density = LocalDensity.current
    val zoom by rememberUpdatedState(dpPerSec)
    var acc by remember { mutableFloatStateOf(0f) }
    var base by remember { mutableFloatStateOf(0f) }
    Box(modifier.width(14.dp).height(CLIP_H).clip(RoundedCornerShape(4.dp)).background(Color.White)
        .pointerInput(clipId, left) {
            detectHorizontalDragGestures(
                onDragStart = {
                    val c = st.project.clips.firstOrNull { it.id == clipId }
                    base = (if (left) c?.startMs else c?.endMs)?.toFloat() ?: 0f
                    acc = 0f; st.beginGesture(); st.dragging = true
                },
                onDragEnd = { st.dragging = false },
                onDragCancel = { st.dragging = false },
            ) { change, dx ->
                change.consume()
                acc += dx
                val p = st.project
                val i = p.clips.indexOfFirst { it.id == clipId }
                if (i < 0) return@detectHorizontalDragGestures
                val c = p.clips[i]
                val outMs = with(density) { acc.toDp() }.value / zoom * 1000f
                val src = (base + outMs * c.speed).toLong()
                st.live(if (left) Timeline.setTrimStart(p, i, src) else Timeline.setTrimEnd(p, i, src))
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.width(2.dp).height(18.dp).background(Color.Gray))
    }
}

@Composable
private fun ClipStrip(st: VideoEditorState, c: VClip, width: Dp) {
    if (c.path.isBlank()) {
        val pr = st.progress[c.key]
        val err = st.errors[c.key]
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(when {
                err != null -> tr("Failed", "Fail", "विफल")
                pr != null -> "${(pr * 100).toInt()}%"
                else -> "…"
            }, color = if (err != null) Color(0xFFFF6B6B) else Color.White, fontSize = 11.sp)
        }
        return
    }
    val tiles = ceil(width.value / TILE_W.value).toInt().coerceIn(1, 60)
    val times = (0 until tiles).map { ClipFrames.tileTimeMs(c.startMs, c.endMs, tiles, it) }
    val frames by produceState(initialValue = times.map { ClipFrames.cached(c.path, it) }, c.path, times) {
        value = ClipFrames.frames(c.path, times)
    }
    Row(Modifier.fillMaxSize()) {
        frames.forEach { b ->
            if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.width(TILE_W).fillMaxHeight())
            else Box(Modifier.width(TILE_W).fillMaxHeight().background(Brand.Graphite))
        }
    }
}
