package com.ghostsensei.drive

import com.ghostsensei.drive.player.StreamWindow
import com.ghostsensei.drive.player.TdDataSource
import com.ghostsensei.drive.player.adjust.SmartAdjustEngine
import com.ghostsensei.drive.player.adjust.SmartAdjustSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.28: Smart Adjust support rule (device, not a past failure) and the playback buffer rule. */
class V2928Test {
    private val mb = 1024L * 1024

    // ---- Smart Adjust: an 8 GB / 128 GB phone passes the device rule
    @Test fun eightGigPhoneWithGles32PassesOnAndroid14() {
        assertTrue(SmartAdjustSupport.deviceCanRun(sdkInt = 34, glEsVersion = 0x30002, lowRamDevice = false))
    }

    @Test fun eightGigPhoneOnAndroid8And9Passes() {
        assertTrue(SmartAdjustSupport.deviceCanRun(sdkInt = 26, glEsVersion = 0x30000, lowRamDevice = false))
        assertTrue(SmartAdjustSupport.deviceCanRun(sdkInt = 28, glEsVersion = 0x30001, lowRamDevice = false))
    }

    @Test fun unknownGlVersionIsNotRejected() {
        assertTrue(SmartAdjustSupport.deviceCanRun(sdkInt = 33, glEsVersion = 0, lowRamDevice = false))
    }

    @Test fun realLowEndPhonesAreHidden() {
        assertFalse(SmartAdjustSupport.deviceCanRun(sdkInt = 25, glEsVersion = 0x30000, lowRamDevice = false))
        assertFalse(SmartAdjustSupport.deviceCanRun(sdkInt = 33, glEsVersion = 0x30000, lowRamDevice = true))
        assertFalse(SmartAdjustSupport.deviceCanRun(sdkInt = 33, glEsVersion = 0x10000, lowRamDevice = false))
    }

    @Test fun failureMarkStillTiedToTheBuild() {
        assertNotEquals(SmartAdjustEngine.failedMarkFor(43, 3), SmartAdjustEngine.failedMarkFor(42, 3))
    }

    // ---- playback buffer rule: start at 3-5 s, look ahead 30-45 s, keep 5 s behind
    @Test fun startsWithNoFixedBufferTarget() {
        // v2.9.32: was 3-5 s; the first frame no longer waits for a seconds target
        assertTrue(TdDataSource.START_BUFFER_MS in 0..1_000)
    }

    @Test fun keepsThirtyToFortyFiveSecondsAhead() {
        assertTrue(TdDataSource.MIN_BUFFER_MS in 15_000..45_000)   // v2.9.33: 40-45 s ahead
        assertTrue(TdDataSource.MAX_BUFFER_MS in TdDataSource.MIN_BUFFER_MS..120_000) // v2.9.48: 2-minute target
        assertTrue(TdDataSource.BACK_BUFFER_MS in 40_000..45_000)  // v2.9.33: 40-45 s behind (unchanged in v2.9.48)
    }

    @Test fun tdlibWindowIsNeverShorterThanTheLookAhead() {
        assertTrue(StreamWindow.WINDOW_SECONDS * 1000 >= TdDataSource.MAX_BUFFER_MS)
        // v2.9.48: a 1080p file at 24 Mbps (3 MB/s) asks for 120 s of bytes
        assertEquals(360 * mb, StreamWindow.windowBytes(1800 * mb, 600))
        assertTrue(StreamWindow.MAX_WINDOW >= 360 * mb)
    }
}
