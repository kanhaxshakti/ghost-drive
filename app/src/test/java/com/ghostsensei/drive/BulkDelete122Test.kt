package com.ghostsensei.drive

import com.ghostsensei.drive.core.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BulkDelete122Test {
    @Test fun hundredFilesAdvanceOnlyAfterServerAcknowledgement() = runBlocking {
        val states = mutableListOf<DeleteProgress>()
        var calls = 0
        val result = BulkDelete.run((1L..100).associateWith { setOf(it) }, { true }, {
            calls++; assertEquals(0, states.last().completed); assertEquals(100, it.size)
        }, progress = states::add)
        assertEquals(1, calls); assertEquals(100, result.completed); assertFalse(result.running)
    }
    @Test fun splitFileCountsOnceAndSecondBatchFailureStaysUncertain() = runBlocking {
        var calls = 0
        val files = linkedMapOf(1L to (1L..101).toSet(), 102L to setOf(102L))
        val result = BulkDelete.run(files, { true }, { if (++calls == 2) error("neutral failure") }, progress = {})
        assertEquals(0, result.completed); assertEquals(2, result.uncertain); assertEquals(0, result.pending)
    }
    @Test fun earlierAcknowledgedFilesSurviveLaterFailure() = runBlocking {
        var calls = 0
        val result = BulkDelete.run((1L..150).associateWith { setOf(it) }, { true }, { if (++calls == 2) error("neutral failure") }, progress = {})
        assertEquals(100, result.completed); assertEquals(50, result.uncertain)
        assertEquals((1L..100).toSet(), result.completedIds)
    }
    @Test fun accountSwitchStopsBeforeNextBatchAndNeverRetries() = runBlocking {
        var valid = true; var calls = 0
        val result = BulkDelete.run((1L..150).associateWith { setOf(it) }, { valid }, { calls++; valid = false }, progress = {})
        assertEquals(1, calls); assertEquals(100, result.completed); assertEquals(50, result.pending); assertEquals(0, result.uncertain)
    }
    @Test fun interruptionDoesNotPretendDispatchedBatchWasCancelled() = runBlocking {
        val states = mutableListOf<DeleteProgress>()
        try { BulkDelete.run(mapOf(1L to setOf(1L)), { true }, { throw CancellationException() }, progress = states::add); fail() }
        catch (_: CancellationException) { }
        assertEquals(1, states.last().uncertain); assertEquals(0, states.last().completed); assertFalse(states.last().running)
    }
    @Test fun emptyAndInvalidPlansDoNotSend() = runBlocking {
        assertEquals(0, BulkDelete.run(emptyMap(), { true }, { fail() }, progress = {}).total)
        try { BulkDelete.run(mapOf(1L to emptySet()), { true }, { fail() }, progress = {}); fail() }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun splitFilePartiallyAcceptedBeforeAccountSwitchIsNotPending() = runBlocking {
        var valid = true
        val result = BulkDelete.run(mapOf(1L to (1L..101).toSet()), { valid }, { valid = false }, progress = {})
        assertEquals(0, result.completed); assertEquals(1, result.uncertain); assertEquals(0, result.pending)
    }
    @Test fun localCallbackFailureKeepsRemoteAcknowledgement() = runBlocking {
        val result = BulkDelete.run(mapOf(1L to setOf(1L)), { true }, {}, acknowledged = { error("local fixture") }, progress = {})
        assertEquals(1, result.completed); assertEquals(0, result.uncertain)
    }

}
