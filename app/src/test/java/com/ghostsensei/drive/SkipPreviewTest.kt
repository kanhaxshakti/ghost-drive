package com.ghostsensei.drive

import com.ghostsensei.drive.player.SkipPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.9.46 (Shakti: lagatar skip karte waqt aage ke ACTUAL frames dikhe): pure rules behind the offscreen
 * skip-target frame preview - when to commit the one real seek, when a preview fetch may start, and which
 * fetch result is still current. The I/O itself lives in SkipPreviewFetcher (phone-verified).
 */
class SkipPreviewTest {

    @Test fun byteTargetIsLinearInTimeAndClampedToTheFile() {
        assertEquals(0L, SkipPreview.byteTarget(0L, 60_000L, 1_000_000L))
        assertEquals(500_000L, SkipPreview.byteTarget(30_000L, 60_000L, 1_000_000L))
        // past the end clamps to the last byte, never beyond the file
        assertEquals(999_999L, SkipPreview.byteTarget(120_000L, 60_000L, 1_000_000L))
        // unknown duration or size: fetch from the head (decoder refines inside the container)
        assertEquals(0L, SkipPreview.byteTarget(5_000L, 0L, 1_000_000L))
        assertEquals(0L, SkipPreview.byteTarget(5_000L, 60_000L, 0L))
    }

    @Test fun oneRealSeekCommitsOnlyAfterTheTapsGoQuiet() {
        assertFalse("nothing pending, nothing to commit", SkipPreview.shouldCommit(-1L, 1_000L, 2_000L))
        assertFalse(
            "still tapping: no seek yet",
            SkipPreview.shouldCommit(60_000L, 1_000L, 1_000L + SkipPreview.COMMIT_AFTER_IDLE_MS - 1),
        )
        assertTrue(
            "quiet for the idle window: commit the latest target",
            SkipPreview.shouldCommit(60_000L, 1_000L, 1_000L + SkipPreview.COMMIT_AFTER_IDLE_MS),
        )
        assertFalse("no tap recorded yet", SkipPreview.shouldCommit(60_000L, 0L, 9_999L))
    }

    @Test fun previewFetchesAreThrottledToOneAtATime() {
        assertTrue("first fetch starts at once", SkipPreview.mayStartFetch(false, -1L, 0L))
        assertFalse("a fetch is already running", SkipPreview.mayStartFetch(true, -1L, 10_000L))
        assertFalse(
            "too soon after the last fetch start",
            SkipPreview.mayStartFetch(false, 1_000L, 1_000L + SkipPreview.FETCH_MIN_INTERVAL_MS - 1),
        )
        assertTrue(
            "throttle window passed",
            SkipPreview.mayStartFetch(false, 1_000L, 1_000L + SkipPreview.FETCH_MIN_INTERVAL_MS),
        )
    }

    @Test fun onlyTheNewestTargetMayShowItsFrame() {
        assertTrue(SkipPreview.isCurrent(7L, 7L))
        assertFalse("a newer tap superseded this fetch: drop its frame", SkipPreview.isCurrent(6L, 7L))
    }
}

/** v2.9.46: a decoded frame may only ever be shown for the video on screen now (main's review list). */
class SkipPreviewFrameGuardTest {

    @Test fun aFrameFromTheCurrentVideoIsAccepted() {
        assertTrue(SkipPreview.acceptFrame(frameFileId = 42, currentFileId = 42))
    }

    @Test fun aStaleFrameFromThePreviousVideoIsRejected() {
        assertFalse(SkipPreview.acceptFrame(frameFileId = 41, currentFileId = 42))
    }

    @Test fun anInvalidFrameIdIsRejected() {
        assertFalse(SkipPreview.acceptFrame(frameFileId = 0, currentFileId = 42))
        assertFalse(SkipPreview.acceptFrame(frameFileId = -1, currentFileId = -1))
    }
}
