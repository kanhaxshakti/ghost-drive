package com.ghostsensei.drive

import com.ghostsensei.drive.ui.PullRefresh
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PullRefreshTest {
    @Test fun onlyExplicitRefreshShowsAndRepeatedPullDoesNotQueueAnother() = runBlocking {
        val pull = PullRefresh()
        assertFalse(pull.active.value)
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        val job = launch { pull.run { calls++; entered.complete(Unit); finish.await() } }
        entered.await()
        assertTrue(pull.active.value)
        pull.run { calls++ }
        assertEquals(1, calls)
        finish.complete(Unit)
        job.join()
        assertFalse(pull.active.value)
        pull.run { calls++ }
        assertEquals(2, calls)
        assertFalse(pull.active.value)
    }

    @Test fun failureClearsIndicatorAndAllowsRetry() = runBlocking {
        val pull = PullRefresh()
        try { pull.run { throw IllegalStateException("test failure") }; fail("failure swallowed") }
        catch (_: IllegalStateException) { }
        assertFalse(pull.active.value)
        var retried = false
        pull.run { retried = true }
        assertTrue(retried)
        assertFalse(pull.active.value)
    }

    @Test fun cancellationClearsIndicator() = runBlocking {
        val pull = PullRefresh()
        val entered = CompletableDeferred<Unit>()
        val job = launch { pull.run { entered.complete(Unit); CompletableDeferred<Unit>().await() } }
        entered.await()
        assertTrue(pull.active.value)
        job.cancelAndJoin()
        assertFalse(pull.active.value)
    }
}
