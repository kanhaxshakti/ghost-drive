package com.ghostsensei.drive.core

import java.util.concurrent.ConcurrentHashMap

/**
 * v2.9.43 (Kanha: "back chalaya toh 30 second baad temporary delete; galti se back ho gaya toh 30s ke andar wapas
 * ja sake"): when the player releases a streamed file, its TDLib phone copy is NOT deleted at once. The file id is
 * stamped here, and the actual CancelDownloadFile + DeleteFile runs only after the grace; reopening the video
 * inside the window calls [retain] and nothing is deleted. While a file id is in grace, the periodic cache trim
 * leaves its local copy alone too. Pure time/map logic, JVM-tested.
 *
 * v2.9.46 (Shakti: "cache clear kitni der baad ho, section mein setting chahiye; default 1 minute"): the window is
 * per release ([markReleased] carries the configured value at close time); the default is 60 s.
 */
object ReleaseGrace {
    const val GRACE_MS = 60_000L

    private val releasedAt = ConcurrentHashMap<Int, Long>()
    private val windowMs = ConcurrentHashMap<Int, Long>()

    /** Test hook: clock. Production uses the wall clock. */
    @Volatile var clockMs: () -> Long = { System.currentTimeMillis() }

    /** The player closed/switched away from this file: the grace window starts now, lasting [graceMs]. */
    fun markReleased(fileId: Int, graceMs: Long = GRACE_MS) {
        if (fileId > 0) {
            releasedAt[fileId] = clockMs()
            windowMs[fileId] = graceMs
        }
    }

    /** The same video is open again: cancel the pending cleanup. */
    fun retain(fileId: Int) {
        if (fileId > 0) {
            releasedAt.remove(fileId)
            windowMs.remove(fileId)
        }
    }

    /** True while [fileId] is inside its after-close window; expires lazily. */
    fun inGrace(fileId: Int): Boolean {
        val t = releasedAt[fileId] ?: return false
        if (clockMs() - t < (windowMs[fileId] ?: GRACE_MS)) return true
        releasedAt.remove(fileId)
        windowMs.remove(fileId)
        return false
    }

    /** Test hook: forget everything. */
    fun reset() {
        releasedAt.clear()
        windowMs.clear()
        clockMs = { System.currentTimeMillis() }
    }
}
