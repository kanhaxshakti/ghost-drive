package com.ghostsensei.drive.player.subs

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.ghostsensei.drive.player.PlayerPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Pages of the MX-style subtitle panel. */
enum class SubPage { MAIN, CUSTOMIZE, LINES }

/**
 * v2.9.10: one place for the subtitle state the player and the panel share. The look is global (default for every
 * video); sync, speed and on/off are remembered per video (message id). Every change is live: the overlay and
 * the embedded-track renderer read these values directly.
 */
@Stable
class SubtitleController(private val store: SubtitleStore, private val prefs: PlayerPrefs, val clock: SubtitleClock) {
    var style by mutableStateOf(store.defaultStyle.copy(sizeSp = prefs.subSizeSp).clamped())
    var offsetMs by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)
    var enabled by mutableStateOf(true)
    var page by mutableStateOf(SubPage.MAIN)
    var advancedOpen by mutableStateOf(false)
    var messageId: Long = Long.MIN_VALUE
        private set

    /** Saves the video we leave, then loads the one we open. */
    fun loadFor(id: Long) {
        if (id == messageId) return
        saveVideo()
        messageId = id
        val v = store.video(id)
        offsetMs = v.offsetMs
        speed = v.speed
        enabled = v.enabled
        clock.offsetUs = offsetMs * 1000L
    }

    fun saveVideo() {
        if (messageId == Long.MIN_VALUE) return
        store.saveVideo(messageId, VideoSubState(offsetMs, speed, enabled))
    }

    fun saveStyle() {
        store.defaultStyle = style
        prefs.subSizeSp = style.sizeSp // Settings → Player "subtitle size" stays in step
        prefs.subColor = style.color
        style.preset()?.let { prefs.subBg = it.name }
        prefs.subBottomPadDp = style.bottomMarginDp.coerceAtLeast(8f)
    }

    fun resetStyle() { style = SubStyle().copy(sizeSp = 20f) }

    fun update(f: (SubStyle) -> SubStyle) { style = f(style).clamped() }
}

@Composable
fun rememberSubtitleController(context: Context, prefs: PlayerPrefs, clock: SubtitleClock): SubtitleController {
    val c = remember { SubtitleController(SubtitleStore.of(context), prefs, clock) }
    // live: the embedded renderer reads the offset on the playback thread
    LaunchedEffect(c) { snapshotFlow { c.offsetMs }.collectLatest { c.clock.offsetUs = it * 1000L } }
    // persist (debounced) — look globally, sync/speed/on-off for this video
    LaunchedEffect(c) { snapshotFlow { c.style }.collectLatest { delay(400); c.saveStyle() } }
    LaunchedEffect(c) {
        snapshotFlow { listOf(c.offsetMs, c.speed, c.enabled) }.collectLatest { delay(400); c.saveVideo() }
    }
    DisposableEffect(c) { onDispose { c.saveVideo(); c.saveStyle() } }
    return c
}
