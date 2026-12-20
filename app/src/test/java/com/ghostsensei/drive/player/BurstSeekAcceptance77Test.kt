package com.ghostsensei.drive.player

import org.junit.Assert.*
import org.junit.Test

/** A burst is a requested seek, never proof of a rendered frame. */
class BurstSeekAcceptance77Test {
    private fun plan() = BurstSeek.plan(null, 0L, 1, 10_000L, 24_000L, 0L, 10, 1_043_000L)

    @Test fun rejectedSeekPublishesNoBurstAndCallsGuardOnce() {
        var calls = 0
        var target = -1L
        val issued = BurstSeek.issue(plan()) { calls++; target = it; false }
        assertEquals(1, calls)
        assertEquals(34_000L, target)
        assertNull(issued)
    }

    @Test fun acceptedSeekPublishesTheExactRequestedPlanAndCallsGuardOnce() {
        val request = plan()
        var calls = 0
        val issued = BurstSeek.issue(request) { calls++; assertEquals(request.targetMs, it); true }
        assertEquals(1, calls)
        assertSame(request, issued)
    }

    @Test fun repeatedRejectionCannotAccumulateAnOverlayTarget() {
        var visible: BurstSeekPlan? = null
        repeat(8) { index ->
            val actual = 24_000L + index * 200L
            val now = 10_000L + index * 200L
            val request = BurstSeek.plan(visible?.burst, visible?.burst?.tapId ?: 0L, 1,
                now, actual, visible?.basePosMs ?: 0L, 10, 1_043_000L)
            visible = BurstSeek.issue(request) { false }
            assertEquals(actual + 10_000L, request.targetMs)
            assertNull(visible)
        }
    }

    @Test fun previouslyAcceptedBurstIsClearedIfNextRequestIsRejected() {
        val first = BurstSeek.issue(plan()) { true }!!
        val next = BurstSeek.plan(first.burst, first.burst.tapId, 1, 10_200L,
            34_200L, first.basePosMs, 10, 1_043_000L)
        assertEquals(44_000L, next.targetMs)
        assertNull(BurstSeek.issue(next) { false })
    }
}
