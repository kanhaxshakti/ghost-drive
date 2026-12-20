package com.ghostsensei.drive.player

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * v2.6 "Play in background": the open Ghost Player's MediaSession lives here while the app is in the
 * background, so Android keeps the audio playing as a foreground media-playback service with the usual
 * media notification (play/pause/seek, lock screen, headset buttons). The player itself stays owned by
 * PlayerScreen (same ExoPlayer, same TDLib stream); this service only hosts its session.
 */
class GhostPlaybackService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        val s = PlaybackHolder.session
        if (s == null) { stopSelf(); return }
        runCatching { addSession(s) }
        PlaybackHolder.service = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = PlaybackHolder.session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // swiped away from recents: stop unless it is actually playing
        val p = PlaybackHolder.session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        if (PlaybackHolder.service === this) PlaybackHolder.service = null
        PlaybackHolder.session?.let { runCatching { removeSession(it) } }
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            if (PlaybackHolder.session == null) return
            // started while the app is in the foreground (the toggle / player open), so plain startService is allowed;
            // Media3 promotes it to a foreground service as soon as the player plays.
            runCatching { context.startService(Intent(context, GhostPlaybackService::class.java)) }
        }

        fun stop(context: Context) {
            PlaybackHolder.service?.let { svc -> PlaybackHolder.session?.let { runCatching { svc.removeSession(it) } } }
            runCatching { context.stopService(Intent(context, GhostPlaybackService::class.java)) }
        }
    }
}

/** The one live session of the open player (null when the player is closed). Main thread only. */
@OptIn(UnstableApi::class)
object PlaybackHolder {
    @Volatile var session: MediaSession? = null
    @Volatile var service: GhostPlaybackService? = null
}
