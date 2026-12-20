package com.ghostsensei.drive.td

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Per TDLib session: full-file readers own the request until download/verification completes or cancels. */
class FullDownloadOwners {
    private val counts = ConcurrentHashMap<Int, Int>()
    private val gates = ConcurrentHashMap<Int, Mutex>()
    fun active(fileId: Int): Boolean = (counts[fileId] ?: 0) > 0
    /** Start/stop decisions and stream requests for one file share this gate; awaiting the download does not. */
    suspend fun <T> guard(fileId: Int, action: suspend () -> T): T = gates.getOrPut(fileId) { Mutex() }.withLock { action() }
    fun acquire(fileId: Int): Lease {
        var first = false
        counts.compute(fileId) { _, n -> first = n == null; (n ?: 0) + 1 }
        return Lease(fileId, first)
    }
    inner class Lease internal constructor(private val fileId: Int, val first: Boolean) {
        private val closed = AtomicBoolean(false)
        fun close() {
            if (closed.compareAndSet(false, true)) counts.computeIfPresent(fileId) { _, n -> if (n <= 1) null else n - 1 }
        }
    }
}
