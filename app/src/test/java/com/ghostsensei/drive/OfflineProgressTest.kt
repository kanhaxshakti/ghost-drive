package com.ghostsensei.drive

import com.ghostsensei.drive.jobs.OfflineProgress
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class OfflineProgressTest {
    @Test fun realBytesBecomeVisibleAndCompletionReachesOneHundred() {
        val id = OfflineProgress.begin(91001, "sample.mp4", 1000)
        OfflineProgress.progress(id, 270, 1000)
        val row = OfflineProgress.snaps.value.first { it.id == id }
        assertEquals(270L, row.done)
        assertEquals("RUNNING", row.state)
        OfflineProgress.finish(id)
        assertEquals(1000L, OfflineProgress.snaps.value.first { it.id == id }.done)
        assertEquals("SUCCEEDED", OfflineProgress.snaps.value.first { it.id == id }.state)
        OfflineProgress.clearFinished()
        assertFalse(OfflineProgress.snaps.value.any { it.id == id })
    }
    @Test fun errorIsNotPresentedAsCompletion() {
        val id = OfflineProgress.begin(91002, "bad.mp4", 1000)
        OfflineProgress.progress(id, 500, 1000)
        OfflineProgress.finish(id, error = "network error")
        val row = OfflineProgress.snaps.value.first { it.id == id }
        assertEquals("FAILED", row.state)
        assertEquals(500L, row.done)
        assertEquals("network error", row.error)
        OfflineProgress.clearFinished()
    }
    @Test fun cancelUsesActualDownloadJob() {
        val job = Job()
        val id = OfflineProgress.begin(91003, "cancel.mp4", 1000, job)
        OfflineProgress.cancel(id)
        assertTrue(job.isCancelled)
        OfflineProgress.finish(id, cancelled = true)
        assertEquals("CANCELLED", OfflineProgress.snaps.value.first { it.id == id }.state)
        OfflineProgress.clearFinished()
    }
    @Test fun progressCannotMutateFinishedRow() {
        val id = OfflineProgress.begin(91004, "done.mp4", 1000)
        OfflineProgress.finish(id)
        OfflineProgress.progress(id, 1, 1000)
        assertEquals(1000L, OfflineProgress.snaps.value.first { it.id == id }.done)
        OfflineProgress.clearFinished()
    }
    @Test fun repeatedSavesOfSameFileHaveSeparateCancellationHandles() {
        val a = Job()
        val b = Job()
        val idA = OfflineProgress.begin(91005, "same.pdf", 1000, a)
        val idB = OfflineProgress.begin(91005, "same.pdf", 1000, b)
        assertNotEquals(idA, idB)
        OfflineProgress.cancel(idA)
        assertTrue(a.isCancelled)
        assertFalse(b.isCancelled)
        OfflineProgress.finish(idA, cancelled = true)
        OfflineProgress.finish(idB)
        OfflineProgress.clearFinished()
    }
    @Test fun unknownTotalStillReportsActualDownloadedBytes() {
        val id = OfflineProgress.begin(91006, "unknown.pdf", 0)
        OfflineProgress.progress(id, 2048, 0)
        assertEquals(2048L, OfflineProgress.snaps.value.first { it.id == id }.done)
        OfflineProgress.finish(id)
        OfflineProgress.clearFinished()
    }
}
