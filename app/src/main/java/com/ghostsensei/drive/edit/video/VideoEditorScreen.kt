package com.ghostsensei.drive.edit.video

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.view.TextureView
import android.view.View
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.ghostsensei.drive.ai.DrivePickerDialog
import com.ghostsensei.drive.ai.PickFilter
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.min

/**
 * v2.6 multi-clip video editor: live preview, timeline with thumbnail strips and trim handles, split, reorder, speed,
 * volume, music, text, transitions, filters, crop/rotate and a background export to the drive as a new file.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoEditorScreen(item: ItemEntity, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = remember { VideoEditorState() }
    var tool by remember { mutableStateOf(EditorTool.CLIP) }
    var picker by remember { mutableStateOf<PickerFor?>(null) }
    var askDiscard by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    LaunchedEffect(item.messageId) { if (st.project.clips.isEmpty()) st.addDrive(scope, ctx, listOf(item)) }

    // ---------------------------------------------------------------- pickers
    val phoneVideos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        st.addPhone(scope, ctx, uris)
    }
    val phoneMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        if (u != null) st.addPhone(scope, ctx, listOf(u), asMusic = true)
    }
    fun pickPhone(f: PickerFor) {
        picker = null
        runCatching {
            if (f == PickerFor.MUSIC) phoneMusic.launch(arrayOf("audio/*", "video/*"))
            else phoneVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        }.onFailure { toast(tr("No picker on this phone", "Is phone mein picker nahi hai", "इस फ़ोन में पिकर नहीं है")) }
    }
    picker?.let { f ->
        DrivePickerDialog(
            filter = if (f == PickerFor.MUSIC) PickFilter.ANY else PickFilter.VIDEO, min = 1,
            title = if (f == PickerFor.MUSIC) tr("Pick music (audio or video)", "Music chuno (audio ya video)", "म्यूज़िक चुनें (ऑडियो या वीडियो)")
                else tr("Add clips", "Clips jodo", "क्लिप जोड़ें"),
            onDismiss = { picker = null }, onPhone = { pickPhone(f) },
            onPicked = { list ->
                picker = null
                if (f == PickerFor.MUSIC) {
                    val m = list.firstOrNull { it.kind == "AUDIO" || it.kind == "VIDEO" || it.mime.startsWith("audio/") || it.mime.startsWith("video/") }
                    if (m == null) toast(tr("Pick an audio or video file", "Audio ya video file chuno", "ऑडियो या वीडियो फ़ाइल चुनें"))
                    else st.setDriveMusic(scope, ctx, m)
                } else st.addDrive(scope, ctx, list)
            },
        )
    }

    // ---------------------------------------------------------------- preview players
    val player = remember { ExoPlayer.Builder(ctx).build() }
    val musicPlayer = remember { ExoPlayer.Builder(ctx).build() }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var previewError by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(s: VideoSize) { videoSize = s }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { currentIndex = player.currentMediaItemIndex }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { st.playing = false; musicPlayer.pause() } }
            override fun onPlayerError(error: PlaybackException) { previewError = true; st.playing = false }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            runCatching { player.release() }; runCatching { musicPlayer.release() }
            st.cleanup()
        }
    }
    // playlist: rebuilt when the clips' files or trims change (not while a handle is dragged)
    val playlistKey = if (st.dragging || !st.allReady) null else st.project.clips.map { Triple(it.path, it.startMs, it.endMs) }
    LaunchedEffect(playlistKey) {
        val key = playlistKey ?: return@LaunchedEffect
        val p = st.project
        val items = key.map { (path, s, e) ->
            MediaItem.Builder().setUri(Uri.fromFile(File(path)))
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s).setEndPositionMs(e).build()).build()
        }
        previewError = false
        val pos = Timeline.locate(p, st.playheadMs)
        player.setMediaItems(items, pos?.index ?: 0, pos?.let { it.sourceMs - p.clips[it.index].startMs } ?: 0L)
        player.prepare()
        currentIndex = player.currentMediaItemIndex
    }
    val musicKey = st.project.music?.takeIf { it.path.isNotBlank() }?.let { Triple(it.path, it.startMs, it.endMs) }
    LaunchedEffect(musicKey) {
        val k = musicKey
        if (k == null) { musicPlayer.stop(); musicPlayer.clearMediaItems(); return@LaunchedEffect }
        musicPlayer.setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(File(k.first)))
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(k.second).setEndPositionMs(k.third).build()).build())
        musicPlayer.prepare()
    }
    // per-clip speed and volume follow the clip under the playhead
    val curClip = st.project.clips.getOrNull(currentIndex)
    LaunchedEffect(curClip?.speed, curClip?.volume, curClip?.muted, st.project.music?.volume, st.project.music?.loop) {
        curClip?.let { c -> player.setPlaybackSpeed(c.speed); player.volume = if (c.muted) 0f else c.volume.coerceIn(0f, 1f) }
        st.project.music?.let { m -> musicPlayer.volume = m.volume.coerceIn(0f, 1f); musicPlayer.repeatMode = if (m.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    }
    fun syncMusic(play: Boolean) {
        val m = st.project.music ?: return
        if (m.path.isBlank()) return
        val len = (m.endMs - m.startMs).coerceAtLeast(1)
        val t = st.playheadMs
        if (t >= len && !m.loop) { musicPlayer.pause(); return }
        musicPlayer.seekTo(t % len)
        if (play) musicPlayer.play() else musicPlayer.pause()
    }
    fun seekTo(t: Long) {
        val p = st.project
        val total = Timeline.totalMs(p)
        st.playheadMs = t.coerceIn(0, (total - 1).coerceAtLeast(0))
        val pos = Timeline.locate(p, st.playheadMs) ?: return
        if (player.mediaItemCount == p.clips.size) player.seekTo(pos.index, pos.sourceMs - p.clips[pos.index].startMs)
        syncMusic(st.playing)
    }
    fun togglePlay() {
        if (!st.allReady) return
        if (st.playing) { player.pause(); st.playing = false; musicPlayer.pause(); return }
        if (st.playheadMs >= Timeline.totalMs(st.project) - 50) seekTo(0)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play(); st.playing = true; syncMusic(true)
    }
    // playhead follows the player
    LaunchedEffect(st.playing) {
        while (st.playing) {
            val p = st.project
            if (player.mediaItemCount == p.clips.size) st.playheadMs = Timeline.timelineMs(p, player.currentMediaItemIndex, player.currentPosition)
            delay(40)
        }
    }
    LaunchedEffect(st.allReady) { if (!st.allReady && st.playing) { player.pause(); musicPlayer.pause(); st.playing = false } }
    LaunchedEffect(st.dragging) { if (st.dragging && st.playing) { player.pause(); musicPlayer.pause(); st.playing = false } }

    val back = { if (st.dirty) askDiscard = true else onClose() }
    BackHandler(onBack = back)

    Column(Modifier.fillMaxSize().background(Brand.Ink).statusBarsPadding().padding(bottom = com.ghostsensei.drive.ui.rememberKeyboardSafeBottom())) { // v2.9.9: text field never under the keyboard
        // ------------------------------------------------------------ top bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wapas", "वापस"), tint = Color.White) }
            Text(tr("Video editor", "Video editor", "वीडियो एडिटर"), color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { st.undo() }, enabled = st.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, tr("Undo", "Undo", "पूर्ववत"), tint = if (st.canUndo) Color.White else Color.Gray) }
            IconButton(onClick = { st.redo() }, enabled = st.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, tr("Redo", "Redo", "फिर से"), tint = if (st.canRedo) Color.White else Color.Gray) }
            Button(onClick = { if (st.allReady) { player.pause(); st.playing = false; musicPlayer.pause(); showExport = true } else if (st.failedClip != null) toast(tr("A clip couldn't be loaded — retry or remove it", "Ek clip load nahi hui — retry karo ya hatao", "एक क्लिप लोड नहीं हुई — फिर कोशिश करें या हटाएँ"))
                else toast(tr("Wait — clips are still downloading", "Ruko — clips abhi download ho rahi hain", "रुकें — क्लिप अभी डाउनलोड हो रही हैं")) },
                enabled = st.project.clips.isNotEmpty()) { Text(tr("Export", "Export", "एक्सपोर्ट")) }
        }

        // ------------------------------------------------------------ preview
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
            Preview(st, player, videoSize, curClip, previewError, onRetry = { st.retry(scope, ctx) }) { togglePlay() }
        }

        // ------------------------------------------------------------ transport row
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            IconButton(onClick = { togglePlay() }) {
                Icon(if (st.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, tr("Play", "Chalao", "चलाएँ"), tint = Color.White)
            }
            Text("${Timeline.fmt(st.playheadMs)} / ${Timeline.fmt(Timeline.totalMs(st.project))}", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            val busy = st.progress.values.toList()
            if (busy.isNotEmpty()) {
                CircularProgressIndicator(progress = { busy.average().toFloat() }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Brand.Cyan)
                Spacer(Modifier.width(6.dp))
                Text(tr("Downloading ${(busy.average() * 100).toInt()}%", "Download ${(busy.average() * 100).toInt()}%", "डाउनलोड ${(busy.average() * 100).toInt()}%"), color = Brand.Cyan, fontSize = 12.sp)
            }
        }

        // ------------------------------------------------------------ timeline
        TimelineView(st, onSeek = { seekTo(it) }, onSelectTransition = { tool = EditorTool.TRANSITION }, onSelectText = { tool = EditorTool.TEXT }, onSelectMusic = { tool = EditorTool.MUSIC })

        // ------------------------------------------------------------ tools
        ToolPanel(st, tool, onSeek = { seekTo(it) },
            onAddClip = { picker = PickerFor.CLIP }, onAddMusic = { picker = PickerFor.MUSIC })
        ToolBar(tool, onTool = { t ->
            when (t) {
                EditorTool.SPLIT -> {
                    val p = Timeline.split(st.project, st.playheadMs)
                    if (p == null) toast(tr("Move the playhead inside a clip (not at its edge)", "Playhead ko clip ke andar le jao (kinare pe nahi)", "प्लेहेड को क्लिप के अंदर ले जाएँ"))
                    else { st.commit(p); toast(tr("Split", "Kaat diya", "काट दिया")) }
                }
                EditorTool.ADD -> picker = PickerFor.CLIP
                else -> tool = t
            }
        })
    }

    if (askDiscard) AlertDialog(
        onDismissRequest = { askDiscard = false },
        title = { Text(tr("Discard edits?", "Edits hata dein?", "बदलाव हटाएँ?")) },
        text = { Text(tr("Your timeline will be lost. Export first to keep it.", "Timeline chali jayegi. Rakhni hai toh pehle Export karo.", "टाइमलाइन चली जाएगी। रखनी है तो पहले एक्सपोर्ट करें।")) },
        confirmButton = { TextButton(onClick = { askDiscard = false; onClose() }) { Text(tr("Discard", "Hatao", "हटाएँ")) } },
        dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(tr("Keep editing", "Edit karte raho", "एडिट जारी रखें")) } },
    )
    if (showExport) ExportDialog(st.project, onDismiss = { showExport = false }) { p ->
        showExport = false
        st.commit(p)
        runCatching {
            VideoExportJobs.enqueue(ctx, p, VideoExportJobs.outName(p))
            st.exported = true
            toast(tr("Exporting in the background — progress is in ⇅ Activity", "Background mein export ho raha hai — % ⇅ Activity mein dikhega", "बैकग्राउंड में एक्सपोर्ट हो रहा है — प्रगति ⇅ गतिविधि में दिखेगी"))
            onClose()
        }.onFailure { toast(it.message ?: "Export") }
    }
}

internal enum class PickerFor { CLIP, MUSIC }

/** The preview: the player on a TextureView (so the filter can be shown), cropped/rotated like the export, with texts and fades on top. */
@OptIn(UnstableApi::class)
@Composable
private fun Preview(st: VideoEditorState, player: ExoPlayer, size: VideoSize, cur: VClip?, error: Boolean, onRetry: () -> Unit, onTap: () -> Unit) {
    val p = st.project
    BoxWithConstraints(Modifier.fillMaxSize().clickable(onClick = onTap), contentAlignment = Alignment.Center) {
        if (p.clips.isEmpty()) {
            Text(tr("No clips — tap Add below.", "Koi clip nahi — neeche Jodo dabao.", "कोई क्लिप नहीं — नीचे जोड़ें दबाएँ।"), color = Color.White)
            return@BoxWithConstraints
        }
        if (!st.allReady) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val failed = st.failedClip
                if (failed == null) {
                    CircularProgressIndicator(color = Brand.Violet)
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Getting your clips ready…", "Clips taiyar ho rahi hain…", "क्लिप तैयार हो रही हैं…"), color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                } else {
                    Text(tr("\"${failed.name}\" couldn't be loaded (${st.errors[failed.key]}).", "\"${failed.name}\" load nahi hui (${st.errors[failed.key]}).", "\"${failed.name}\" लोड नहीं हुई (${st.errors[failed.key]})।"),
                        color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (failed.key.startsWith("m:")) Button(onClick = onRetry) { Text(tr("Retry", "Phir try karo", "फिर कोशिश करें")) }
                        TextButton(onClick = { st.dropClip(failed.id) }) { Text(tr("Remove this clip", "Ye clip hatao", "यह क्लिप हटाएँ")) }
                    }
                }
            }
            return@BoxWithConstraints
        }
        val rot = ((p.rotate % 360) + 360) % 360
        val vw = if (size.width > 0) size.width.toFloat() else (cur?.width?.takeIf { it > 0 } ?: 16).toFloat()
        val vh = if (size.height > 0) size.height.toFloat() else (cur?.height?.takeIf { it > 0 } ?: 9).toFloat()
        val videoAspect = (vw * size.pixelWidthHeightRatio.takeIf { it > 0 }.let { it ?: 1f }) / vh
        val rotatedAspect = if (rot % 180 == 90) 1f / videoAspect else videoAspect
        val (bw, bh) = Timeline.baseSize(p)
        val aspect = runCatching { VAspect.valueOf(p.aspect) }.getOrDefault(VAspect.ORIGINAL)
        val frameAspect = if (aspect == VAspect.ORIGINAL) bw.toFloat() / bh else aspect.ratio
        // the output frame inside the preview area
        val areaW = maxWidth.value; val areaH = maxHeight.value
        val frameW = min(areaW, areaH * frameAspect); val frameH = frameW / frameAspect
        // the rotated video covers (aspect presets) or fits (original) the frame
        val cover = aspect != VAspect.ORIGINAL
        val byWidth = (rotatedAspect > frameAspect) != cover
        val contentW = if (byWidth) frameW else frameH * rotatedAspect
        val contentH = if (byWidth) frameW / rotatedAspect else frameH
        val viewW = if (rot % 180 == 90) contentH else contentW
        val viewH = if (rot % 180 == 90) contentW else contentH
        val filter = runCatching { VFilter.valueOf(cur?.filter ?: "NONE") }.getOrDefault(VFilter.NONE)
        val paint = remember(filter) { if (filter == VFilter.NONE) null else Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(FilterSpecs.androidMatrix(filter))) } }

        Box(Modifier.width(frameW.dp).height(frameH.dp).clip(RoundedCornerShape(0.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { c -> TextureView(c).also { player.setVideoTextureView(it) } },
                // a TextureView always draws through a hardware layer; its layer paint's color filter = the live filter preview
                update = { tv -> tv.setLayerPaint(paint) },
                onRelease = { tv -> player.clearVideoTextureView(tv) },
                modifier = Modifier.requiredSize(viewW.dp, viewH.dp).graphicsLayer { rotationZ = rot.toFloat() },
            )
            // fades (fade / zoom transitions and the outro) shown as a black veil
            val pos = Timeline.locate(p, st.playheadMs)
            if (pos != null) {
                val clipMs = Timeline.outMs(p.clips[pos.index])
                val inT = runCatching { VTransition.valueOf(p.clips[pos.index].transitionIn) }.getOrDefault(VTransition.NONE)
                val nextT = p.clips.getOrNull(pos.index + 1)?.transitionIn?.let { runCatching { VTransition.valueOf(it) }.getOrNull() }
                    ?: if (p.outroFade && pos.index == p.clips.lastIndex) VTransition.FADE else VTransition.NONE
                val inMs = if (inT != VTransition.NONE) Timeline.transitionMs(p, pos.index) else 0
                val outMs = if (nextT != VTransition.NONE) Timeline.transitionOutMs(p, pos.index) else 0
                val f = Timeline.fadeFactor(pos.offsetMs, clipMs, inMs, outMs)
                if (f < 1f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - f)))
            }
            // texts
            val density = LocalDensity.current
            p.texts.filter { Timeline.textVisible(it, st.playheadMs) }.forEach { t ->
                val align = when (runCatching { TextPos.valueOf(t.pos) }.getOrDefault(TextPos.BOTTOM)) {
                    TextPos.TOP -> Alignment.TopCenter; TextPos.CENTER -> Alignment.Center; TextPos.BOTTOM -> Alignment.BottomCenter
                }
                val px = with(density) { (min(frameW, frameH).dp.toPx() * t.size).toSp() }
                // v2.7: text animation + left/centre/right, same curves as the export
                val anim = runCatching { TextAnim.valueOf(t.anim) }.getOrDefault(TextAnim.NONE)
                val fr = VideoAnimMath.text(anim, st.playheadMs - t.startMs, t.endMs - t.startMs)
                val shownText = if (anim == TextAnim.TYPEWRITER) t.text.take(VideoAnimMath.typed(t.text, fr.chars)) else t.text
                val xAlign = androidx.compose.ui.BiasAlignment(t.x.coerceIn(-0.85f, 0.85f), when (align) { Alignment.TopCenter -> -1f; Alignment.Center -> 0f; else -> 1f })
                Box(Modifier.fillMaxSize().padding(vertical = (frameH * 0.08f).dp, horizontal = 6.dp), contentAlignment = xAlign) {
                    Text(shownText, color = Color(t.color.toInt()), fontSize = px, fontWeight = if (t.bold) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.graphicsLayer {
                            alpha = if (anim == TextAnim.NONE) 1f else fr.alpha.coerceIn(0f, 1f)
                            scaleX = fr.scale; scaleY = fr.scale
                            translationY = -fr.dy / 2f * frameH.dp.toPx()
                        }.then(if (t.background && !t.sticker) Modifier.background(Color.Black.copy(alpha = 0.55f)) else Modifier).padding(horizontal = 6.dp))
                }
            }
            if (error) Text(tr("Preview couldn't play this clip (export may still work)", "Preview ye clip nahi chala paya (export phir bhi ho sakta hai)", "प्रीव्यू यह क्लिप नहीं चला पाया"),
                color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.TopCenter).background(Color(0xAA000000)).padding(6.dp))
        }
        if (!st.playing) Box(Modifier.size(56.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(36.dp))
        }
    }
}
