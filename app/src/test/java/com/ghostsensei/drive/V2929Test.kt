package com.ghostsensei.drive

import androidx.media3.common.Player
import com.ghostsensei.drive.player.PlayerSpinner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.29 (Kanha 1:24 PM): the loading spinner shows only while playing and waiting for data. */
class V2929Test {
    @Test fun pausedRedrawSeekIsNotALoadingState() {
        // Smart Adjust seeks a paused frame: Media3 reports BUFFERING, but playWhenReady is false
        assertFalse(PlayerSpinner.showWhileWaiting(playWhenReady = false, playbackState = Player.STATE_BUFFERING))
    }

    @Test fun playingAndWaitingForDataShowsSpinner() {
        assertTrue(PlayerSpinner.showWhileWaiting(playWhenReady = true, playbackState = Player.STATE_BUFFERING))
    }

    @Test fun playingAndReadyHasNoSpinner() {
        assertFalse(PlayerSpinner.showWhileWaiting(playWhenReady = true, playbackState = Player.STATE_READY))
    }

    @Test fun pausedAndReadyHasNoSpinner() {
        assertFalse(PlayerSpinner.showWhileWaiting(playWhenReady = false, playbackState = Player.STATE_READY))
    }

    @Test fun endedOrIdleNeverShowsSpinner() {
        assertFalse(PlayerSpinner.showWhileWaiting(playWhenReady = true, playbackState = Player.STATE_ENDED))
        assertFalse(PlayerSpinner.showWhileWaiting(playWhenReady = true, playbackState = Player.STATE_IDLE))
    }

    // v2.9.42 (Shakti 5:53 PM): a wait shorter than the grace never draws the buffering UI; a real wait outliving it does.
    @Test fun waitInsideGraceDrawsNoBufferingUi() {
        assertFalse(PlayerSpinner.showUi(playWhenReady = true, playbackState = Player.STATE_BUFFERING, bufferingSinceMs = 10_000L, nowMs = 10_000L))
        assertFalse(PlayerSpinner.showUi(playWhenReady = true, playbackState = Player.STATE_BUFFERING, bufferingSinceMs = 10_000L, nowMs = 10_000L + PlayerSpinner.SHOW_AFTER_MS - 1))
    }

    @Test fun waitPastGraceDrawsBufferingUi() {
        assertTrue(PlayerSpinner.showUi(playWhenReady = true, playbackState = Player.STATE_BUFFERING, bufferingSinceMs = 10_000L, nowMs = 10_000L + PlayerSpinner.SHOW_AFTER_MS))
    }

    @Test fun pausedOrReadyNeverDrawsBufferingUiEvenPastGrace() {
        assertFalse(PlayerSpinner.showUi(playWhenReady = false, playbackState = Player.STATE_BUFFERING, bufferingSinceMs = 10_000L, nowMs = 60_000L))
        assertFalse(PlayerSpinner.showUi(playWhenReady = true, playbackState = Player.STATE_READY, bufferingSinceMs = 10_000L, nowMs = 60_000L))
    }
}
