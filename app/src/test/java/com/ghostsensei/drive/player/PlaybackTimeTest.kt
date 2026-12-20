package com.ghostsensei.drive.player

import org.junit.Assert.*
import org.junit.Test

class PlaybackTimeTest {
    @Test fun elapsedAndActualTotalAreSeparate() {
        assertEquals("00:24",PlaybackTime.elapsed(24_900L))
        assertEquals("15:16",PlaybackTime.total(916_000L))
        assertEquals("1:02:03",PlaybackTime.total(3_723_000L))
    }
    @Test fun missingDurationNeverPretendsZeroLength() {
        assertEquals("--:--",PlaybackTime.total(0L))
        assertEquals("--:--",PlaybackTime.total(-9223372036854775807L))
        assertEquals("--:--",PlaybackTime.total(Long.MAX_VALUE))
        assertEquals("00:24",PlaybackTime.elapsed(24_000L))
        assertEquals("00:00",PlaybackTime.elapsed(-1L))
    }
    @Test fun subsecondKnownMediaStillHasKnownDuration() {
        assertTrue(PlaybackTime.knownDuration(900L))
        assertEquals("00:00",PlaybackTime.total(900L))
    }
}
