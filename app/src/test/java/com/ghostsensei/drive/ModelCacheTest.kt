package com.ghostsensei.drive

import com.ghostsensei.drive.ai.voice.ModelCache
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Drives the shared-model lifecycle with a fake engine: overlapping consumers, concurrent
 * shutdown/evict/load/new consumer, revision reload, cancellation and failure paths. The
 * native OfflineTts never loads on the host; these tests pin the ownership/serialization
 * contract that the integrator's native proof then exercises for real.
 */
class ModelCacheTest {
    private class Fake(val id: Int) { @Volatile var released = false }

    private fun awaitTrue(timeoutMs: Long = 5000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) fail("condition not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    @Test fun concurrentConsumersShareOneModelAndOnlyLastDetachReleasesExactlyOnce() = runBlocking {
        val loads = AtomicInteger(); val releases = AtomicInteger()
        val cache = ModelCache({ f: Fake ->
            check(!f.released) { "double release" }; f.released = true; releases.incrementAndGet()
        })
        cache.attach(); cache.attach()   // e.g. chat screen + preview dialog
        val gate = CountDownLatch(1)
        val jobs = (1..8).map {
            async(Dispatchers.Default) {
                gate.await()
                cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) { m -> delay(5); m.id }
            }
        }
        gate.countDown()
        val results = jobs.awaitAll()
        assertEquals(1, loads.get())                       // one load served every consumer
        assertTrue(results.all { it == 1 })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        cache.detach(scope)                                // first consumer (preview) leaves
        delay(150)
        assertEquals(0, releases.get())                    // chat still active: no release
        cache.detach(scope)                                // last consumer leaves
        awaitTrue { releases.get() == 1 }
        assertEquals(1, loads.get())
        scope.cancel()
    }

    @Test fun concurrentEvictionsShutdownAndNewUsesNeverDoubleRelease() = runBlocking {
        val loads = AtomicInteger(); val releases = AtomicInteger()
        val cache = ModelCache({ f: Fake ->
            check(!f.released) { "double release" }; f.released = true; releases.incrementAndGet()
        })
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}
        val gate = CountDownLatch(1)
        val evictions = (1..5).map { async(Dispatchers.Default) { gate.await(); cache.evict() } }
        val evictAnds = (1..5).map { async(Dispatchers.Default) { gate.await(); cache.evictAnd {} } }
        val uses = (1..20).map { async(Dispatchers.Default) { gate.await(); cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {} } }
        gate.countDown()
        (evictions + evictAnds + uses).awaitAll()
        cache.evict()                                      // final settle
        assertEquals("every loaded instance released exactly once", loads.get(), releases.get())
    }

    @Test fun revisionChangeEvictsStaleAndLoadsReplacementExactlyOnce() = runBlocking {
        val loads = AtomicInteger(); val releases = AtomicInteger()
        val cache = ModelCache({ f: Fake ->
            check(!f.released) { "double release" }; f.released = true; releases.incrementAndGet()
        })
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}
        assertEquals(1, loads.get())
        cache.use({ 2L }, {}, { Fake(loads.incrementAndGet()) }) {}   // remove/reinstall bumped revision
        assertEquals(2, loads.get())
        assertEquals(1, releases.get())
        cache.use({ 2L }, {}, { Fake(loads.incrementAndGet()) }) {}
        assertEquals(2, loads.get())                            // new revision is cached
    }

    @Test fun gateFailureNeverLoadsOrCachesAndLaterUseWorks() = runBlocking {
        val loads = AtomicInteger()
        val cache = ModelCache({ f: Fake -> f.released = true })
        try {
            cache.use({ 1L }, { throw IllegalStateException("not ready") }, { Fake(loads.incrementAndGet()) }) {}
            fail("gate failure must propagate")
        } catch (e: IllegalStateException) { assertEquals("not ready", e.message) }
        assertEquals(0, loads.get())
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}
        assertEquals(1, loads.get())
    }

    @Test fun loaderFailureDoesNotPoisonCacheAndCannotDoubleReleasePriorModel() = runBlocking {
        val loads = AtomicInteger(); val releases = AtomicInteger()
        val cache = ModelCache({ f: Fake ->
            check(!f.released) { "double release" }; f.released = true; releases.incrementAndGet()
        })
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}   // loads=1, cached
        try {
            cache.use({ 2L }, {}, { loads.incrementAndGet(); throw OutOfMemoryError("native") }) {}
            fail("loader failure must propagate")
        } catch (_: OutOfMemoryError) {}
        assertEquals(1, releases.get())                          // stale model released once during reload attempt
        cache.use({ 2L }, {}, { Fake(loads.incrementAndGet()) }) {}   // retry succeeds, cache not poisoned
        assertEquals(3, loads.get())
        assertEquals(1, releases.get())
    }

    @Test fun unmatchedDetachIsIgnoredAndBalancedPairStillEvicts() = runBlocking {
        // The count is CAS-guarded at zero: a stray detach (defensive/shutdown race) cannot push
        // it negative, so it can never suppress the last-detach eviction of a later balanced pair.
        val loads = AtomicInteger(); val releases = AtomicInteger()
        val cache = ModelCache({ f: Fake -> f.released = true; releases.incrementAndGet() })
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        cache.detach(scope)                                      // unmatched: ignored, count stays 0
        cache.detach(scope)                                      // twice: still ignored
        delay(150)
        assertEquals(0, releases.get())
        cache.attach(); cache.detach(scope)                      // balanced pair: last detach evicts
        awaitTrue { releases.get() == 1 }
        scope.cancel()
    }

    @Test fun newAttachBeforeScheduledCleanupKeepsModel() = runBlocking {
        // Deterministic paused-cleanup race: hold the bus with a blocked use, detach the last
        // consumer (cleanup queues behind the lock and cannot run yet), attach a new consumer,
        // then unblock. The cleanup's in-lock re-check must see the live consumer and keep the
        // model; without the re-check the new consumer's model would be released under it.
        val loads = AtomicInteger(); val releases = AtomicInteger()
        val cache = ModelCache({ f: Fake ->
            check(!f.released) { "double release" }; f.released = true; releases.incrementAndGet()
        })
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}
        cache.attach()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val entered = CountDownLatch(1); val releaseBlock = CountDownLatch(1)
        val holder = async(Dispatchers.Default) {
            cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) { entered.countDown(); releaseBlock.await() }
        }
        entered.await()                                          // holder owns the bus
        cache.detach(scope)                                      // last consumer: cleanup queued, blocked on bus
        cache.attach()                                           // new consumer arrives before cleanup runs
        releaseBlock.countDown()
        holder.await()
        delay(200)
        assertEquals("a consumer that attached before cleanup ran must keep the model", 0, releases.get())
        cache.detach(scope)                                      // now truly last: evicts
        awaitTrue { releases.get() == 1 }
        scope.cancel()
    }

    @Test fun revisionResolvedInsideLockSeesReinstallNotStalePreWaitValue() = runBlocking {
        // A use queued behind the lock must load against the revision that is current WHEN it
        // enters the lock, not the value a pre-wait snapshot would have frozen. A stale-rev
        // caller would otherwise evict a fresh model or tag a new load with an old revision.
        val loads = AtomicInteger(); val releases = AtomicInteger()
        val cache = ModelCache({ f: Fake ->
            check(!f.released) { "double release" }; f.released = true; releases.incrementAndGet()
        })
        val rev = AtomicLong(1)
        cache.use({ rev.get() }, {}, { Fake(loads.incrementAndGet()) }) {}
        val entered = CountDownLatch(1); val releaseBlock = CountDownLatch(1)
        val holder = async(Dispatchers.Default) {
            cache.use({ rev.get() }, {}, { Fake(loads.incrementAndGet()) }) { entered.countDown(); releaseBlock.await() }
        }
        entered.await()
        val waiter = async(Dispatchers.Default) {
            cache.use({ rev.get() }, {}, { Fake(loads.incrementAndGet()) }) {}
        }
        delay(50)                                                // waiter is queued on the bus
        rev.set(2)                                               // remove/reinstall landed while it waited
        releaseBlock.countDown()
        holder.await(); waiter.await()
        assertEquals(2, loads.get())                             // exactly one reload, at the CURRENT revision
        assertEquals(1, releases.get())
        cache.use({ rev.get() }, {}, { Fake(loads.incrementAndGet()) }) {}
        assertEquals("the queued call cached under rev 2, not its stale pre-wait value", 2, loads.get())
    }

    @Test fun cancelledWhileWaitingForLockNeverLoadsOrGenerates() = runBlocking {
        val loads = AtomicInteger(); var blockRan = false
        val cache = ModelCache({ f: Fake -> f.released = true })
        cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) {}
        val entered = CountDownLatch(1); val releaseBlock = CountDownLatch(1)
        val holder = async(Dispatchers.Default) {
            cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) { entered.countDown(); releaseBlock.await() }
        }
        entered.await()
        val waiter = async(Dispatchers.Default) {
            cache.use({ 1L }, {}, { Fake(loads.incrementAndGet()) }) { blockRan = true }
        }
        delay(50)
        waiter.cancelAndJoin()                                   // cancelled while queued on the bus
        releaseBlock.countDown()
        holder.await()
        delay(100)
        assertEquals("a cancelled waiter must never load", 1, loads.get())
        assertFalse("a cancelled waiter must never generate", blockRan)
    }
}
