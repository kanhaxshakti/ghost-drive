package com.ghostsensei.drive.player

/** One double-tap seek "burst": side (-1 back / +1 forward), total seconds so far, and an id per tap. */
data class SeekBurst(val side: Int, val seconds: Int, val tapId: Long)

/**
 * v2.9.44 (Shakti 7:44 AM: "skip Karu 2 tap karke to fir ye bar bar ho"): rapid double-taps used to fire one real
 * seek PER TAP - every seek reopens the stream at a not-yet-downloaded point, so each tap in a burst started its
 * own data wait and its own spinner, one after another. Now the burst is planned here: the FIRST tap of a burst
 * seeks at once (single double-tap stays instant), and CONTINUATION taps only update the counter and move the
 * pending target; the player seeks once, shortly after the last tap. The download/playback pipeline is untouched.
 */
data class BurstSeekPlan(val burst: SeekBurst, val basePosMs: Long, val seekNow: Boolean, val targetMs: Long)

object BurstSeek {
    /** A rejected seek has no new burst to publish. Calls the real guard exactly once. */
    fun issue(plan: BurstSeekPlan, seek: (Long) -> Boolean): BurstSeekPlan? =
        if (seek(plan.targetMs)) plan else null

    /** Two taps this close together are one burst (matches the ripple counter window). */
    const val WINDOW_MS = 900L
    /** A continuation burst seeks this long after the LAST tap, so a triple/quad tap costs one seek, not many. */
    const val APPLY_QUIET_MS = 400L
    /** v2.9.45: a burst seek that never lands (failed/rejected) stops blocking the next one after this. */
    const val IN_FLIGHT_TIMEOUT_MS = 1500L
    /** A rendered frame this close to the issued burst target counts as that seek's picture having landed. */
    const val FRAME_LAND_TOLERANCE_MS = 2000L

    /**
     * v2.9.45 (Shakti: repeated skip pe actual frame bhi dikhe): burst seeks are DEPTH-ONE - at most one
     * real seek is in flight; each continuation tap's target seeks as soon as the previous seek lands
     * (Player position-discontinuity), so the picture keeps following his taps instead of only updating
     * after he stops. How fast frames land is the phone's seek speed - no timing is promised.
     */
    fun shouldIssueNext(inFlight: Boolean, pendingTargetMs: Long): Boolean = !inFlight && pendingTargetMs >= 0L

    /**
     * [prev]/[prevAtMs] the burst so far, [basePosMs] the position where the current burst started.
     * First tap: seek immediately from the current position. Continuation: keep the burst's original base and
     * return the absolute target for base + total, to be applied after [APPLY_QUIET_MS] of quiet.
     */
    fun plan(prev: SeekBurst?, prevAtMs: Long, side: Int, nowMs: Long, currentPosMs: Long, basePosMs: Long, stepSec: Int, durationMs: Long): BurstSeekPlan {
        val continuation = prev != null && prev.side == side && nowMs - prevAtMs < WINDOW_MS
        val total = if (continuation) prev!!.seconds + stepSec else stepSec
        val base = if (continuation) basePosMs else currentPosMs
        val target = SeekRules.skipTarget(base, side * (total * 1000L), durationMs)
        return BurstSeekPlan(SeekBurst(side, total, nowMs), base, seekNow = !continuation, targetMs = target)
    }
}

/**
 * v2.9.46 (Shakti: lagatar skip karte waqt aage ke ACTUAL frames dikhe, sirf time ka number nahi):
 * during a double-tap burst the player does NOT seek per tap. Taps only move the target; a throttled
 * offscreen preview fetcher shows the latest target's real frame WHILE he keeps tapping (stale targets
 * dropped, one fetch at a time); ONE real seek lands [COMMIT_AFTER_IDLE_MS] after the last tap.
 * Pure decisions live here (JVM-tested); the I/O lives in [SkipPreviewFetcher].
 */
object SkipPreview {
    /** The burst is over (commit one real seek) when the last tap is this old. */
    const val COMMIT_AFTER_IDLE_MS = 500L
    /** Minimum gap between two preview fetch starts - TDLib's single window is moved per fetch. */
    const val FETCH_MIN_INTERVAL_MS = 400L
    /** Longest one preview fetch waits for the target's bytes before giving up (time text remains). */
    const val FETCH_BUDGET_MS = 2_500L
    /** Bytes fetched at the target for the frame decode (a few seconds of video). */
    const val PREVIEW_WINDOW_BYTES = 6L * 1024 * 1024
    /** This much must be on the phone at the target before decoding is worth trying. */
    const val MIN_FRAME_BYTES = 1L * 1024 * 1024

    /** Byte offset to fetch for a frame at [targetMs] (linear estimate; the decoder refines inside the container). */
    fun byteTarget(targetMs: Long, durationMs: Long, fileSize: Long): Long {
        if (targetMs <= 0 || durationMs <= 0 || fileSize <= 0) return 0L
        val est = (targetMs.toDouble() / durationMs * fileSize).toLong()
        return est.coerceIn(0L, (fileSize - 1).coerceAtLeast(0L))
    }

    /** True when a waiting target should now become the one real seek: last tap older than [COMMIT_AFTER_IDLE_MS]. */
    fun shouldCommit(pendingTargetMs: Long, lastTapAt: Long, now: Long): Boolean =
        pendingTargetMs >= 0 && lastTapAt > 0 && now - lastTapAt >= COMMIT_AFTER_IDLE_MS

    /** Throttle: a new fetch may start only when none runs and [FETCH_MIN_INTERVAL_MS] passed since the last start. */
    fun mayStartFetch(inFlight: Boolean, lastFetchStartAt: Long, now: Long): Boolean =
        !inFlight && (lastFetchStartAt < 0 || now - lastFetchStartAt >= FETCH_MIN_INTERVAL_MS)

    /** Only the newest generation's result may be shown; older fetch results are dropped. */
    fun isCurrent(gen: Long, latestGen: Long): Boolean = gen == latestGen

    /**
     * A decoded frame may only be shown for the file that is on screen RIGHT NOW: the fetcher survives a
     * video change (remember(gateway)), so a frame that finished decoding for the previous video must never
     * appear over the new one, and a frame from another account is impossible to accept.
     */
    fun acceptFrame(frameFileId: Int, currentFileId: Int): Boolean = frameFileId > 0 && frameFileId == currentFileId
}
