package com.ghostsensei.drive.player.adjust

/**
 * v2.9.10 (Kanha 8:49 PM): Smart Adjust must show on a PAUSED frame too.
 *
 * Root cause of the old behaviour: a paused redraw did `seekTo(currentPosition)`. Media3 1.4.1 drops a seek whose
 * position equals the current one in whole milliseconds while the player is READY/BUFFERING
 * (ExoPlayerImplInternal.seekToInternal: "seek to the current position, do nothing"), so the frame was never
 * re-rendered and the GPU effect never saw the new values.
 *
 * Fix: every paused redraw is a REAL seek that lands on the same picture. The position at the first redraw is the
 * anchor; redraws alternate between anchor + 1 ms and anchor (so two in a row never ask for the same millisecond, and
 * repeated slider moves never drift). Near the end it uses anchor - 1 ms instead of + 1 ms. Playing, or any jump
 * of more than 1 ms (user seek, A-B loop, next item), takes a fresh anchor. Pure logic, JVM-tested.
 */
class PausedRedraw {
    private var anchorMs = -1L
    private var flip = false

    /** Playback started or the user moved the position: the next paused redraw picks a fresh anchor. */
    fun reset() {
        anchorMs = -1L
        flip = false
    }

    /**
     * Where to seek for the next redraw, or null when none is needed / possible (playing, not ready, effects not
     * installed, unknown position).
     */
    fun nextTarget(isPlaying: Boolean, ready: Boolean, installed: Boolean, positionMs: Long, durationMs: Long): Long? {
        if (isPlaying) { reset(); return null }
        if (!ready || !installed || positionMs < 0L) return null
        if (anchorMs < 0L || kotlin.math.abs(positionMs - anchorMs) > 1L) { anchorMs = positionMs; flip = false }
        flip = !flip
        if (!flip) return anchorMs
        val up = anchorMs + 1L
        return if (durationMs > 0L && up >= durationMs) (anchorMs - 1L).coerceAtLeast(0L) else up
    }

    companion object {
        /** Slider moves are coalesced into one redraw per 60fps frame window (16ms). */
        const val DEBOUNCE_MS = 16L
        /**
         * The player is still busy with the previous seek: try again this many times. v2.9.29: 12 (about 1 s) gave up on
         * long-GOP files, where one exact seek decodes from the last keyframe (5 s GOP = up to ~300 frames), so the last slider
         * value never reached the screen. 150 (about 12 s) covers that; a dead player still stops retrying.
         */
        const val MAX_RETRIES = 150
    }
}
