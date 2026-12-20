package com.ghostsensei.drive

import com.ghostsensei.drive.player.BurstSeek
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BurstSeekDepthOneTest {
    @Test fun `pending target waits while a seek is in flight`() {
        assertFalse(BurstSeek.shouldIssueNext(inFlight = true, pendingTargetMs = 30_000L))
    }
    @Test fun `pending target issues once no seek is in flight`() {
        assertTrue(BurstSeek.shouldIssueNext(inFlight = false, pendingTargetMs = 30_000L))
    }
    @Test fun `no pending target issues nothing`() {
        assertFalse(BurstSeek.shouldIssueNext(inFlight = false, pendingTargetMs = -1L))
    }
}
