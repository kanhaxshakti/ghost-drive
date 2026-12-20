package com.ghostsensei.drive

import com.ghostsensei.drive.core.FullDownloadResume
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.9.47 (Shakti: whole file must complete): after a seek moved the full-download window forward and its
 * tail finished, the skipped hole is refilled from the start - and only on that stop edge, never in a loop,
 * never for plain playback windows, never when the file is already whole.
 */
class FullDownloadResumeTest {

    @Test fun resumeOnlyOnStreamStopEdgeWhileIncomplete() {
        // Tail finished but a seek left a hole: resume from the start.
        assertTrue(FullDownloadResume.shouldResumeFromStart(inFullSet = true, wasActive = true, isActive = false, isComplete = false))
        // Whole file done: nothing to resume.
        assertFalse(FullDownloadResume.shouldResumeFromStart(inFullSet = true, wasActive = true, isActive = false, isComplete = true))
        // Still downloading: no new request.
        assertFalse(FullDownloadResume.shouldResumeFromStart(inFullSet = true, wasActive = true, isActive = true, isComplete = false))
        // Plain playback window (not a player-owned full download): never resume.
        assertFalse(FullDownloadResume.shouldResumeFromStart(inFullSet = false, wasActive = true, isActive = false, isComplete = false))
        // Repeated inactive updates are not an edge: no request loop.
        assertFalse(FullDownloadResume.shouldResumeFromStart(inFullSet = true, wasActive = false, isActive = false, isComplete = false))
    }

    @Test fun delayedConfirmStillRequiresStoppedIncompleteAndPlayerOwned() {
        // Stream stayed stopped, file incomplete and still player-owned: refill the hole from the start.
        assertTrue(FullDownloadResume.shouldConfirmResume(inFullSet = true, isActive = false, isComplete = false))
        // A seek move re-activated the stream meanwhile: the move wins, no competing request.
        assertFalse(FullDownloadResume.shouldConfirmResume(inFullSet = true, isActive = true, isComplete = false))
        // Finished in the meantime: nothing left to do.
        assertFalse(FullDownloadResume.shouldConfirmResume(inFullSet = true, isActive = false, isComplete = true))
        // Player closed (file left the full set): close-cancel is untouched, no restart.
        assertFalse(FullDownloadResume.shouldConfirmResume(inFullSet = false, isActive = false, isComplete = false))
    }

    @Test fun retryBudgetStopsResumesThatMakeNoProgress() {
        // First ever resume: allowed.
        assertTrue(FullDownloadResume.madeProgress(lastResumeSize = null, currentSize = 1000L))
        // Bytes arrived since the last resume: the download is alive, keep going.
        assertTrue(FullDownloadResume.madeProgress(lastResumeSize = 1000L, currentSize = 5000L))
        // Nothing arrived since the last resume (persistent error): no unbounded retry loop.
        assertFalse(FullDownloadResume.madeProgress(lastResumeSize = 5000L, currentSize = 5000L))
        // Size must strictly grow; a smaller reading is not progress either.
        assertFalse(FullDownloadResume.madeProgress(lastResumeSize = 5000L, currentSize = 4000L))
    }
}
