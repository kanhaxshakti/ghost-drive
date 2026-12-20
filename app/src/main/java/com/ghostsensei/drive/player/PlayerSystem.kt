package com.ghostsensei.drive.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.Context
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession

/** v2.6 Ghost Player system glue: PiP (button + auto on Home), background audio, pause when hidden. */
object PlayerSystem {

    fun pipParams(videoW: Int, videoH: Int, autoEnter: Boolean): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26) return null
        val (n, d) = PlayerMath.pipAspect(videoW, videoH)
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(n, d))
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(autoEnter)
            b.setSeamlessResizeEnabled(false) // video: avoid a stretched cross-fade while resizing
        }
        return b.build()
    }

    /** Enters PiP now; false when the phone / activity does not allow it. */
    fun enterPip(activity: Activity?, videoW: Int, videoH: Int): Boolean {
        if (activity == null || Build.VERSION.SDK_INT < 26) return false
        val pm = activity.packageManager
        if (!pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        val p = pipParams(videoW, videoH, autoEnter = false) ?: return false
        return runCatching { activity.enterPictureInPictureMode(p) }.getOrDefault(false)
    }

    /** The open player's MediaSession (lock screen / headset / PiP controls / background notification). */
    @OptIn(UnstableApi::class)
    fun createSession(context: Context, player: ExoPlayer): MediaSession? = runCatching {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val b = MediaSession.Builder(context, player).setId("ghost_player_" + System.nanoTime())
        if (launch != null) {
            launch.addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            b.setSessionActivity(
                PendingIntent.getActivity(context, 7, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        }
        b.build()
    }.getOrNull()
}

/** True while the activity shows the player as a small PiP window. */
@Composable
fun rememberInPip(activity: Activity?): State<Boolean> {
    val state = remember { mutableStateOf(activity?.let { Build.VERSION.SDK_INT >= 24 && it.isInPictureInPictureMode } ?: false) }
    val ca = activity as? ComponentActivity
    DisposableEffect(ca) {
        val l = Consumer<PictureInPictureModeChangedInfo> { info -> state.value = info.isInPictureInPictureMode }
        ca?.addOnPictureInPictureModeChangedListener(l)
        onDispose { ca?.removeOnPictureInPictureModeChangedListener(l) }
    }
    return state
}

/**
 * - Android 12+: PiP auto-enters on Home while a video plays (setAutoEnterEnabled), switched off when the player closes.
 * - Android 8–11: the same through onUserLeaveHint.
 * - App hidden (not PiP) or the PiP window closed: pause, unless "Play in background" is on.
 */
@Composable
fun PlayerSystemEffects(
    activity: Activity?,
    player: ExoPlayer,
    isPlaying: Boolean,
    isVideo: Boolean,
    videoW: Int,
    videoH: Int,
    autoPip: Boolean,
    backgroundPlay: Boolean,
    inPip: Boolean,
) {
    val autoNow = isPlaying && autoPip && isVideo
    // Manual entry supplies its own params. Reapply the Home policy after every PiP transition.
    LaunchedEffect(autoNow, videoW, videoH, inPip) {
        if (activity != null && Build.VERSION.SDK_INT >= 26) {
            PlayerSystem.pipParams(videoW, videoH, autoNow)?.let { p -> runCatching { activity.setPictureInPictureParams(p) } }
        }
    }
    DisposableEffect(activity) {
        onDispose {
            // never leave auto-PiP on for the drive screens
            if (activity != null && Build.VERSION.SDK_INT >= 31) {
                PlayerSystem.pipParams(16, 9, autoEnter = false)?.let { p -> runCatching { activity.setPictureInPictureParams(p) } }
            }
        }
    }

    val autoPipNow by rememberUpdatedState(autoPip)
    val isVideoNow by rememberUpdatedState(isVideo)
    val wNow by rememberUpdatedState(videoW)
    val hNow by rememberUpdatedState(videoH)
    val bgNow by rememberUpdatedState(backgroundPlay)
    val ca = activity as? ComponentActivity
    if (Build.VERSION.SDK_INT in 26..30) {
        DisposableEffect(ca) {
            val r = Runnable {
                if (autoPipNow && isVideoNow && player.isPlaying) PlayerSystem.enterPip(ca, wNow, hNow)
            }
            ca?.addOnUserLeaveHintListener(r)
            onDispose { ca?.removeOnUserLeaveHintListener(r) }
        }
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, player) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) {
                val pip = activity != null && Build.VERSION.SDK_INT >= 24 && activity.isInPictureInPictureMode
                if (!pip && !bgNow) player.pause()
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    // PiP window closed with ✕ (activity left stopped, no longer in PiP): pause unless background play
    LaunchedEffect(inPip) {
        if (!inPip && !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !bgNow) player.pause()
    }
}
