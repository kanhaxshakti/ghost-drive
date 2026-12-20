package com.ghostsensei.drive.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BurstSeekPlanTest {

    @Test
    fun firstTapSeeksImmediatelyFromCurrentPosition() {
        val p = BurstSeek.plan(null, 0L, side = 1, nowMs = 10_000L, currentPosMs = 60_000L, basePosMs = 0L, stepSec = 10, durationMs = 600_000L)
        assertTrue(p.seekNow)
        assertEquals(70_000L, p.targetMs)
        assertEquals(60_000L, p.basePosMs)
        assertEquals(10, p.burst.seconds)
    }

    @Test
    fun continuationTapOnlyMovesPendingTargetFromBurstBase() {
        val first = BurstSeek.plan(null, 0L, side = 1, nowMs = 10_000L, currentPosMs = 60_000L, basePosMs = 0L, stepSec = 10, durationMs = 600_000L)
        val second = BurstSeek.plan(first.burst, first.burst.tapId, side = 1, nowMs = 10_300L, currentPosMs = 70_300L, basePosMs = first.basePosMs, stepSec = 10, durationMs = 600_000L)
        assertFalse(second.seekNow)
        assertEquals(80_000L, second.targetMs) // base 60s + 20s, not current 70.3s + 10s
        assertEquals(60_000L, second.basePosMs)
        assertEquals(20, second.burst.seconds)
        val third = BurstSeek.plan(second.burst, second.burst.tapId, side = 1, nowMs = 10_600L, currentPosMs = 70_600L, basePosMs = second.basePosMs, stepSec = 10, durationMs = 600_000L)
        assertFalse(third.seekNow)
        assertEquals(90_000L, third.targetMs)
        assertEquals(30, third.burst.seconds)
    }

    @Test
    fun oppositeSideStartsANewBurstThatSeeksNow() {
        val first = BurstSeek.plan(null, 0L, side = 1, nowMs = 10_000L, currentPosMs = 60_000L, basePosMs = 0L, stepSec = 10, durationMs = 600_000L)
        val back = BurstSeek.plan(first.burst, first.burst.tapId, side = -1, nowMs = 10_300L, currentPosMs = 70_300L, basePosMs = first.basePosMs, stepSec = 10, durationMs = 600_000L)
        assertTrue(back.seekNow)
        assertEquals(60_300L, back.targetMs) // from the position the user is actually at
        assertEquals(10, back.burst.seconds)
    }

    @Test
    fun tapAfterWindowStartsANewBurst() {
        val first = BurstSeek.plan(null, 0L, side = 1, nowMs = 10_000L, currentPosMs = 60_000L, basePosMs = 0L, stepSec = 10, durationMs = 600_000L)
        val late = BurstSeek.plan(first.burst, first.burst.tapId, side = 1, nowMs = 11_500L, currentPosMs = 71_000L, basePosMs = first.basePosMs, stepSec = 10, durationMs = 600_000L)
        assertTrue(late.seekNow)
        assertEquals(81_000L, late.targetMs)
        assertEquals(10, late.burst.seconds)
    }

    @Test
    fun backwardBurstNeverTargetsBelowZero() {
        val p = BurstSeek.plan(null, 0L, side = -1, nowMs = 1_000L, currentPosMs = 5_000L, basePosMs = 0L, stepSec = 10, durationMs = 600_000L)
        assertEquals(0L, p.targetMs)
    }
}
