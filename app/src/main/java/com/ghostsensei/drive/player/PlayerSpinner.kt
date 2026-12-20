package com.ghostsensei.drive.player

import androidx.media3.common.Player

/**
 * v2.9.29 (Kanha 1:24 PM: "loading scan ka koi kam nahi hai… jahan zarurat na ho to hatao"): the loading spinner is shown
 * only while playback wants to play and is actually waiting for data. A paused player, including every Smart Adjust
 * redraw of a paused frame (a seek that Media3 reports as BUFFERING), never shows it. Pure, JVM-tested in V2929Test.
 */
object PlayerSpinner {
    fun showWhileWaiting(playWhenReady: Boolean, playbackState: Int): Boolean =
        playWhenReady && playbackState == Player.STATE_BUFFERING

    /**
     * v2.9.42 (Shakti 5:53 PM: "faltu ka loading animation hatao… jahan jarurat hai wahan aana chahie"): a wait that
     * ends inside this grace never draws the spinner or the buffering chip. A seek into an already-downloaded range
     * re-buffers in a few hundred ms, so only a real data wait that outlives the grace animates. The grace hides the
     * animation, never the wait itself: playback still resumes the moment data is ready.
     */
    const val SHOW_AFTER_MS: Long = 600L

    /** Buffering with no real data wait (the bytes are already on the phone) only draws after this long, as a safety net. */
    const val LOCAL_FALLBACK_MS: Long = 5000L

    /** True when the buffering UI may draw: actually waiting for data AND the wait has outlived the grace. */
    fun showUi(playWhenReady: Boolean, playbackState: Int, bufferingSinceMs: Long, nowMs: Long, networkWait: Boolean = true): Boolean =
        showWhileWaiting(playWhenReady, playbackState) &&
            nowMs - bufferingSinceMs >= (if (networkWait) SHOW_AFTER_MS else LOCAL_FALLBACK_MS)
}

/**
 * True only while a stream reader is really waiting for bytes that are NOT on the phone yet (TdDataSource.fill found
 * nothing available at the playhead). A seek into data that is already local also passes through the player's
 * "buffering" state for a moment while the stream reopens; that must not draw a spinner.
 */
object StreamWait {
    private val waiting = java.util.concurrent.atomic.AtomicInteger(0)
    fun enter() { waiting.incrementAndGet() }
    fun leave() { waiting.updateAndGet { if (it > 0) it - 1 else 0 } }
    fun active(): Boolean = waiting.get() > 0
}
