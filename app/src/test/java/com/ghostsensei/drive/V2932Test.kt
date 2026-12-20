package com.ghostsensei.drive

import com.ghostsensei.drive.player.StreamWindow
import com.ghostsensei.drive.player.TdDataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.32 (Kanha 2:24 and 2:35 PM): no fixed buffer target before the first frame; no byte cap on the download while playing. */
class V2932Test {
    @Test fun firstFrameHasNoFixedBufferTarget() {
        assertEquals(0, TdDataSource.START_BUFFER_MS)
    }

    /** v2.9.34 replaces the uncapped request: the playback request is one window of WINDOW_SECONDS from the playhead. */
    @Test fun playbackDownloadIsOneWindow() {
        assertEquals(120L, StreamWindow.WINDOW_SECONDS) // v2.9.48: 2-minute forward buffer target (was 45 s)
    }

    @Test fun loadControlStillBuildsWithZeroStart() {
        assertTrue(TdDataSource.createLoadControl() != null)
    }
}
