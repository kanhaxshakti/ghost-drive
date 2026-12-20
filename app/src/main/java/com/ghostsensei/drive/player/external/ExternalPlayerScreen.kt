package com.ghostsensei.drive.player.external

import android.app.Activity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.player.MorphPlayPause
import com.ghostsensei.drive.player.PlayerGestures
import com.ghostsensei.drive.player.PlayerPrefs
import com.ghostsensei.drive.player.PlayerSystem
import com.ghostsensei.drive.player.PlayerSystemEffects
import com.ghostsensei.drive.player.formatTime
import com.ghostsensei.drive.player.rememberInPip
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.delay

/** Compact Ghost Player for a file from another app: play/pause, seek, ±10 s double-tap, speed, aspect, rotate, PiP. */
@OptIn(UnstableApi::class)
@Composable
fun ExternalPlayerScreen(
    activity: Activity,
    player: ExoPlayer?,
    source: ExternalSource?,
    error: String?,
    popupPending: Boolean,
    onPopupConsumed: () -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onRotate: () -> Unit,
) {
    val prefs = remember { PlayerPrefs(activity) }
    val inPip by rememberInPip(activity)
    var isPlaying by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var videoW by remember { mutableIntStateOf(0) }
    var videoH by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    var speed by remember { mutableFloatStateOf(1f) }
    var resize by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var menu by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    // v2.9.16: every speed is free (2.9.15's Premium gate on 2x removed)
    var tapTick by remember { mutableIntStateOf(0) }
    var seekHint by remember { mutableStateOf<String?>(null) }
    val isAudio = source?.isAudio == true

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(p: Boolean) { isPlaying = p }
            override fun onVideoSizeChanged(v: VideoSize) { videoW = v.width; videoH = v.height }
        }
        player?.addListener(l)
        onDispose { player?.removeListener(l) }
    }
    LaunchedEffect(player) {
        while (true) {
            player?.let { p ->
                if (!dragging) position = p.currentPosition.coerceAtLeast(0L)
                duration = p.duration.takeIf { it > 0 } ?: 0L
            }
            delay(300)
        }
    }
    // auto-hide the controls while a video plays
    LaunchedEffect(controls, isPlaying, tapTick, dragging) {
        if (controls && isPlaying && !isAudio && !dragging) { delay(prefs.controlsTimeoutSec * 1000L); controls = false }
    }
    LaunchedEffect(seekHint) { if (seekHint != null) { delay(650); seekHint = null } }
    // "Ghost Pop-up": straight into the floating window once the picture size is known (or after a short wait)
    LaunchedEffect(popupPending, videoW, videoH, isAudio) {
        if (!popupPending) return@LaunchedEffect
        if (isAudio) { onPopupConsumed(); return@LaunchedEffect }
        if (videoW <= 0) delay(1200)
        if (!PlayerSystem.enterPip(activity, videoW, videoH)) {
            runCatching {
                android.widget.Toast.makeText(activity, tr("Pop-up isn't allowed on this phone", "Is phone pe pop-up allowed nahi", "इस फ़ोन पर पॉप-अप की अनुमति नहीं"), android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        onPopupConsumed()
    }
    if (player != null) {
        PlayerSystemEffects(
            activity = activity, player = player, isPlaying = isPlaying, isVideo = !isAudio,
            videoW = videoW, videoH = videoH, autoPip = prefs.autoPip, backgroundPlay = prefs.backgroundPlay || isAudio, inPip = inPip,
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (player != null && !isAudio) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        this.player = player
                    }
                },
                update = { v -> v.resizeMode = resize; if (v.player !== player) v.player = player },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (isAudio && !inPip) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(150.dp).clip(CircleShape).background(Brand.Graphite),
                    contentAlignment = Alignment.Center,
                ) { Image(painterResource(R.drawable.ic_ghost_big), null, Modifier.size(96.dp)) }
                Spacer(Modifier.height(20.dp))
                Text(source?.title.orEmpty(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tr("Audio · Ghost Player", "Audio · Ghost Player", "ऑडियो · Ghost Player"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
        }

        // taps: single = show/hide controls, double = ±10 s (sides) / play-pause (middle)
        if (!inPip) {
            Box(
                Modifier.fillMaxSize().pointerInput(player) {
                    detectTapGestures(
                        onTap = { controls = !controls; tapTick++ },
                        onDoubleTap = { o ->
                            val p = player ?: return@detectTapGestures
                            when (PlayerGestures.doubleTapSide(o.x, size.width.toFloat())) {
                                -1 -> { p.seekTo((p.currentPosition - 10_000L).coerceAtLeast(0L)); seekHint = "−10s" }
                                1 -> { p.seekTo(p.currentPosition + 10_000L); seekHint = "+10s" }
                                else -> if (p.isPlaying) p.pause() else p.play()
                            }
                            tapTick++
                        },
                    )
                }
            )
        }
        seekHint?.let {
            Text(it, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 18.dp, vertical = 10.dp))
        }
        error?.let {
            Text(it, color = Color.White, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.Center).padding(24.dp).clip(CircleShape).background(Color(0xCC300000)).padding(horizontal = 18.dp, vertical = 12.dp))
        }

        AnimatedVisibility(visible = (controls || isAudio) && !inPip, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                // top bar
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color(0x66000000)).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wapas", "वापस"), tint = Color.White) }
                    Text(source?.title.orEmpty(), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Box {
                        IconButton(onClick = { speedMenu = true }) { Icon(Icons.Filled.Speed, tr("Speed", "Speed", "गति"), tint = Color.White) }
                        DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            ExternalPlayerLogic.SPEEDS.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text((if (s == speed) "✓ " else "") + ExternalPlayerLogic.speedLabel(s)) },
                                    onClick = {
                                        speedMenu = false
                                        speed = s; player?.playbackParameters = PlaybackParameters(s)
                                    },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("More", "Aur", "और"), tint = Color.White) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(tr("Save to Ghost Drive", "Ghost Drive mein save karo", "Ghost Drive में सेव करो")) },
                                leadingIcon = { Icon(Icons.Filled.CloudUpload, null) },
                                onClick = { menu = false; onSave() },
                            )
                            if (!isAudio) {
                                DropdownMenuItem(
                                    text = { Text(tr("Pop-up (small window)", "Pop-up (chhoti window)", "पॉप-अप (छोटी विंडो)")) },
                                    leadingIcon = { Icon(Icons.Filled.PictureInPictureAlt, null) },
                                    onClick = { menu = false; PlayerSystem.enterPip(activity, videoW, videoH) },
                                )
                                DropdownMenuItem(
                                    text = { Text(tr("Aspect: ", "Aspect: ", "आकार: ") + aspectLabel(resize)) },
                                    leadingIcon = { Icon(Icons.Filled.AspectRatio, null) },
                                    onClick = { resize = nextResize(resize) },
                                )
                                DropdownMenuItem(
                                    text = { Text(tr("Rotate", "Ghumao (rotate)", "घुमाओ")) },
                                    leadingIcon = { Icon(Icons.Filled.ScreenRotation, null) },
                                    onClick = { menu = false; onRotate() },
                                )
                            }
                        }
                    }
                }

                // bottom: seek bar + transport
                Column(
                    Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Color(0x66000000)).padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val shown = if (dragging) dragPos.toLong() else position
                        Text(formatTime(shown), color = Color.White, fontSize = 12.sp)
                        Slider(
                            value = shown.coerceIn(0L, duration.coerceAtLeast(1L)).toFloat(),
                            valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                            onValueChange = { dragging = true; dragPos = it },
                            onValueChangeFinished = { player?.seekTo(dragPos.toLong()); position = dragPos.toLong(); dragging = false },
                            enabled = duration > 0,
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Brand.Violet, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text(if (duration > 0) formatTime(duration) else "--:--", color = Color.White, fontSize = 12.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { player?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) }; tapTick++ }) {
                            Icon(Icons.Filled.Replay10, "-10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.width(18.dp))
                        Box(
                            Modifier.size(60.dp).clip(CircleShape).background(Brand.Violet)
                                .pointerInput(player) { detectTapGestures { player?.let { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_ENDED) it.seekTo(0); it.play() } }; tapTick++ } },
                            contentAlignment = Alignment.Center,
                        ) { MorphPlayPause(isPlaying, Modifier.size(34.dp)) }
                        Spacer(Modifier.width(18.dp))
                        IconButton(onClick = { player?.let { it.seekTo(it.currentPosition + 10_000L) }; tapTick++ }) {
                            Icon(Icons.Filled.Forward10, "+10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
private fun nextResize(m: Int): Int = when (m) {
    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
}

@OptIn(UnstableApi::class)
private fun aspectLabel(m: Int): String = when (m) {
    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> tr("Crop", "Crop", "क्रॉप")
    AspectRatioFrameLayout.RESIZE_MODE_FILL -> tr("Stretch", "Stretch", "खींचो")
    else -> tr("Fit", "Fit", "फ़िट")
}
