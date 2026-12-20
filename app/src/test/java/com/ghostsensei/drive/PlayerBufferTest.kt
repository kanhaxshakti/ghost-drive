package com.ghostsensei.drive

import com.ghostsensei.drive.player.PlayerBuffer
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerBufferTest {
    @Test fun resumePositionIsNotItselfABuffer() {
        assertEquals(0L, PlayerBuffer.snapshot(291_000, 291_000, 1_153_000, 45_000).aheadMs)
        assertEquals("Buffered ahead: 0.0s / 45.0s target", PlayerBuffer.snapshot(291_000, 291_000, 1_153_000, 45_000).label())
    }
    @Test fun actualDurationDoesNotBecomeTargetOrWholeDownloadedFile() {
        assertEquals(12_300L, PlayerBuffer.snapshot(291_000, 303_300, 1_153_000, 45_000).aheadMs)
        assertEquals(60_000L, PlayerBuffer.snapshot(291_000, 351_000, 1_153_000, 45_000).aheadMs)
    }
    @Test fun seekOrUnknownDurationDoesNotShowNegativeBuffer() {
        assertEquals(0L, PlayerBuffer.snapshot(600_000, 300_000, -1, 45_000).aheadMs)
        assertEquals(45_000L, PlayerBuffer.snapshot(600_000, 600_000, -1, 45_000).targetMs)
    }
    @Test fun shortVideoAndEndUseOnlyRemainingTime() {
        assertEquals(PlayerBuffer.Snapshot(1500, 1500), PlayerBuffer.snapshot(8500, 10000, 10000, 45000))
        assertEquals(PlayerBuffer.Snapshot(0, 0), PlayerBuffer.snapshot(10000, 12000, 10000, 45000))
    }
    @Test fun untilLabelIsMeasuredAndNeverBehindPlayhead() {
        assertEquals("Ready till 05:12", PlayerBuffer.untilLabel(291_000, 312_000))
        assertEquals("Ready till 04:51", PlayerBuffer.untilLabel(291_000, 100_000))
        assertEquals("Ready till 1:01:01", PlayerBuffer.untilLabel(0, 3_661_000))
    }
}
