package com.ghostsensei.drive.ai.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide holder for the single offline voice engine.
 *
 * Every access to the shared model — load, use, release — plus every pack file mutation
 * (delete/replace) is serialized through one Mutex ([bus]). This gives the guarantees the
 * native lifecycle needs:
 *  - exactly-once release: nulling the reference and releasing happen in the same critical
 *    section, so two concurrent evictions or a shutdown racing a new load cannot double-free
 *    or leak;
 *  - mmap safety: pack deletion/replacement runs through [evictAnd], which first releases a
 *    loaded model and only then touches files, all while [use] cannot be mid-generation;
 *  - ownership: consumers [attach]/[detach]; only the LAST detached consumer schedules eviction,
 *    and the scheduled cleanup re-checks the consumer count INSIDE [bus] before releasing, so a
 *    consumer that attached while the cleanup was queued never loses its model;
 *  - nonblocking disposal: [detach] schedules eviction on a caller-supplied scope and returns
 *    immediately, so screen disposal on the main thread never waits for native teardown;
 *  - cancellation hygiene: a caller cancelled while waiting for [bus] never touches the gate,
 *    the loader or the model; a caller cancelled during a long synchronous native load leaves
 *    the loaded model cached and valid and only skips its own generation.
 *
 * The class is generic so JVM tests drive the exact lifecycle with a fake engine; the native
 * type is never loaded on the host.
 */
internal class ModelCache<T : Any>(private val release: (T) -> Unit) {
    private val bus = Mutex()
    private var cached: T? = null       // read/written only while holding bus
    private var cachedRev = -1L         // read/written only while holding bus
    private val consumers = AtomicLong(0)

    /** Each live consumer (Ghost AI screen, preview dialog) attaches exactly once at creation. */
    fun attach() { consumers.incrementAndGet() }

    /**
     * Balances [attach]. An unmatched detach is ignored: the CAS never lets the count go below
     * zero, so one stray shutdown cannot suppress last-detach eviction for everyone else. The
     * 1 -> 0 transition schedules eviction on [scope] exactly once and returns immediately.
     */
    fun detach(scope: CoroutineScope) {
        while (true) {
            val n = consumers.get()
            if (n <= 0L) return                          // unmatched detach: no-op
            if (consumers.compareAndSet(n, n - 1)) {
                if (n == 1L) scope.launch { evictIfStillUnused() }
                return
            }
        }
    }

    /**
     * Serialized model use. Inside the lock, in order:
     *  1. cancellation check — a caller cancelled while waiting never touches gate/loader;
     *  2. [gate] validates pack state (cannot race a pack deletion: deletions hold this lock);
     *  3. the revision is resolved NOW via [rev], so a remove/reinstall that landed while this
     *     call queued is seen at its current value, never as a stale pre-wait snapshot;
     *  4. the loader runs at most once per revision;
     *  5. cancellation check — a long synchronous native load may have outlived its caller;
     *     the model stays cached and valid, only the dead caller's generation is skipped;
     *  6. [block] (generation + playback) holds the lock, matching the previous
     *     one-native-model-at-a-time behaviour.
     */
    suspend fun <R> use(rev: () -> Long, gate: () -> Unit, loader: () -> T, block: suspend (T) -> R): R = bus.withLock {
        currentCoroutineContext().ensureActive()
        gate()
        val current = rev()
        val existing = cached
        val model = if (existing != null && cachedRev == current) existing else {
            evictLocked()
            loader().also { cached = it; cachedRev = current }
        }
        currentCoroutineContext().ensureActive()
        block(model)
    }

    /**
     * Evict (if any) and run [block] as ONE critical section against [use]: the pack's
     * delete/replace hook. The native session is released before files disappear, and no
     * generation or load can interleave.
     */
    suspend fun <R> evictAnd(block: () -> R): R = bus.withLock { evictLocked(); block() }

    /** Async-safe eviction; never blocks the caller's thread beyond lock acquisition. */
    suspend fun evict() { bus.withLock { evictLocked() } }

    /**
     * Scheduled last-detach eviction. The ownership re-check happens INSIDE the lock: a consumer
     * that attached while this cleanup was queued sees consumers > 0 and the model stays.
     */
    private suspend fun evictIfStillUnused() = bus.withLock {
        if (consumers.get() == 0L) evictLocked()
    }

    private fun evictLocked() {
        val old = cached
        if (old != null) {
            cached = null; cachedRev = -1
            // Leak on failure, never double-release: the reference is already gone.
            runCatching { release(old) }
        }
    }
}

/** The shared offline voice engine cache. */
internal val voiceModelCache = ModelCache<com.k2fsa.sherpa.onnx.OfflineTts> { it.release() }

/** Independent-lifetime scope for evictions scheduled from shutdown(); never cancelled. */
internal val voiceModelCleanup = CoroutineScope(SupervisorJob() + Dispatchers.Default)
