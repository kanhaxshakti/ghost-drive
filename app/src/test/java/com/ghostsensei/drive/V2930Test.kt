package com.ghostsensei.drive

import com.ghostsensei.drive.ai.PlaybackGate
import com.ghostsensei.drive.player.StreamWindow
import com.ghostsensei.drive.player.TdDataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.30 (Kanha 1:51 PM): playback resumes after an underrun at 1 s buffered, not 5 s; short files are one window. */
class V2930Test {
    private val mb = 1024L * 1024

    @Test fun resumesAfterUnderrunAtOneSecond() {
        assertEquals(1_000, TdDataSource.REBUFFER_MS)
        assertTrue(TdDataSource.START_BUFFER_MS <= TdDataSource.REBUFFER_MS) // v2.9.32: start is 0, rebuffer resume 1 s
    }

    @Test fun startAndLookAheadKeepTheirOrder() {
        assertTrue(TdDataSource.START_BUFFER_MS <= TdDataSource.MIN_BUFFER_MS)
        assertTrue(TdDataSource.MIN_BUFFER_MS <= TdDataSource.MAX_BUFFER_MS)
        assertTrue(TdDataSource.START_BUFFER_MS <= TdDataSource.REBUFFER_MS)
    }

    @Test fun loadControlStillBuilds() {
        assertTrue(TdDataSource.createLoadControl() != null)
    }

    @Test fun shortFileIsRequestedAsOneWholeWindow() {
        // the two files Kanha's player stuttered on: 1.6 MB / 23.8 s and 1.8 MB / 18 s
        for ((size, dur) in listOf(1_594_448L to 24L, 1_804_621L to 18L)) {
            val w = StreamWindow.windowBytes(size, dur)
            assertTrue(w >= size)
            assertEquals(size, StreamWindow.windowEnd(0L, w, size))
            assertFalse(StreamWindow.needsExtend(readPos = size / 2, windowStart = 0L, windowEnd = size, window = w, fileSize = size))
        }
    }

    @Test fun smoothLongFileWindowCoversLookAhead() {
        // 7.0 MB / 37.8 s: window is 45 s of video at its average bitrate, never below the 2 MB minimum
        val w = StreamWindow.windowBytes(7_004_653L, 38L)
        assertTrue(w >= StreamWindow.MIN_WINDOW)
    }

    @Test fun backgroundDownloadsWaitWhileAVideoIsOpen() {
        assertTrue(PlaybackGate.backgroundMayDownload(0L))
        assertFalse(PlaybackGate.backgroundMayDownload(42L))
    }

    @Test fun probeNeverCancelsTheFileBeingPlayed() {
        assertFalse(PlaybackGate.probeMayCancelOwnFile(openItemId = 42L, probedItemId = 42L))
        assertTrue(PlaybackGate.probeMayCancelOwnFile(openItemId = 42L, probedItemId = 7L))
        assertTrue(PlaybackGate.probeMayCancelOwnFile(openItemId = 0L, probedItemId = 7L))
    }
}
