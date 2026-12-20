package com.ghostsensei.drive

import com.ghostsensei.drive.td.FullDownloadOwners
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class FullDownloadOwnersTest {
    @Test fun firstOwnerProtectsUntilLastReaderLeavesAndCloseIsIdempotent() {
        val owners = FullDownloadOwners(); val offline = owners.acquire(7); val other = owners.acquire(7)
        assertTrue(offline.first); assertFalse(other.first); assertTrue(owners.active(7))
        offline.close(); offline.close(); assertTrue(owners.active(7))
        other.close(); assertFalse(owners.active(7)); assertTrue(owners.acquire(7).first)
    }
    @Test fun DifferentFilesAndTdSessionsDoNotShareOwnership() {
        val owners = FullDownloadOwners(); val otherSession = FullDownloadOwners()
        owners.acquire(7); val lease = owners.acquire(8); lease.close()
        assertTrue(owners.active(7)); assertFalse(owners.active(8)); assertFalse(otherSession.active(7))
    }
    @Test fun streamCleanupAndNewFullStartCannotInterleaveInsideDecision() = runBlocking {
        val owners = FullDownloadOwners(); val events = mutableListOf<String>()
        val cleanupEntered = CompletableDeferred<Unit>()
        val cleanup = launch(Dispatchers.Default) { owners.guard(7) {
            events.add("cleanup-start"); cleanupEntered.complete(Unit); delay(30)
            events.add("cleanup-end")
        } }
        cleanupEntered.await()
        val full = launch(Dispatchers.Default) { owners.guard(7) { owners.acquire(7); events.add("full-start") } }
        joinAll(cleanup, full)
        assertEquals(listOf("cleanup-start", "cleanup-end", "full-start"), events)
    }
    @Test fun cancelledReaderDoesNotCancelAnotherOwner() = runBlocking {
        val owners = FullDownloadOwners(); val a = owners.guard(7) { owners.acquire(7) }; val b = owners.guard(7) { owners.acquire(7) }
        var cancels = 0
        owners.guard(7) { a.close(); if (!owners.active(7)) cancels++ }
        assertEquals(0, cancels)
        owners.guard(7) { b.close(); if (!owners.active(7)) cancels++ }
        assertEquals(1, cancels)
    }
}
