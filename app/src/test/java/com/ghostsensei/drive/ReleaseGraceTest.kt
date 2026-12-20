package com.ghostsensei.drive

import com.ghostsensei.drive.core.ReleaseGrace
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseGraceTest {

    private var now = 5_000_000L

    @After fun cleanup() = ReleaseGrace.reset()

    @Test fun releasedFileStaysInGraceForTheDefaultSixtySecondsThenExpires() {
        ReleaseGrace.clockMs = { now }
        ReleaseGrace.markReleased(42)
        assertTrue(ReleaseGrace.inGrace(42))
        now += ReleaseGrace.GRACE_MS - 1
        assertTrue(ReleaseGrace.inGrace(42))
        now += 2
        assertFalse(ReleaseGrace.inGrace(42))
    }

    @Test fun defaultGraceIsSixtySeconds() {
        org.junit.Assert.assertEquals(60_000L, ReleaseGrace.GRACE_MS)
    }

    @Test fun customWindowIsHonoredPerRelease() {
        ReleaseGrace.clockMs = { now }
        ReleaseGrace.markReleased(42, 600_000L)   // user chose 10 minutes
        now += 61_000L                            // past the default 60 s ...
        assertTrue(ReleaseGrace.inGrace(42))      // ... still kept: the 10-minute choice rules
        now += 600_000L
        assertFalse(ReleaseGrace.inGrace(42))
    }

    @Test fun retainCancelsTheGrace() {
        ReleaseGrace.clockMs = { now }
        ReleaseGrace.markReleased(42)
        now += 10_000L
        ReleaseGrace.retain(42)
        assertFalse(ReleaseGrace.inGrace(42))
        now += 60_000L
        assertFalse(ReleaseGrace.inGrace(42))
    }

    @Test fun reReleaseStartsAFreshWindow() {
        ReleaseGrace.clockMs = { now }
        ReleaseGrace.markReleased(42)
        now += 50_000L
        ReleaseGrace.markReleased(42)
        now += 50_000L
        assertTrue(ReleaseGrace.inGrace(42))
    }

    @Test fun unrelatedFilesAreUntouched() {
        ReleaseGrace.clockMs = { now }
        ReleaseGrace.markReleased(42)
        assertFalse(ReleaseGrace.inGrace(43))
        ReleaseGrace.markReleased(0)   // junk id ignored
        assertFalse(ReleaseGrace.inGrace(0))
    }
}
