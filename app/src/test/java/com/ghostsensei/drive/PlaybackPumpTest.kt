package com.ghostsensei.drive

import com.ghostsensei.drive.ai.voice.PlaybackInterrupted
import com.ghostsensei.drive.ai.voice.PlaybackIo
import com.ghostsensei.drive.ai.voice.pumpPlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Drives the EXACT production playback loop (pumpPlayback) with a scripted sink and a fake
 * monotonic clock: zero-write stall, perpetual focus pause vs hard deadline, permanent focus
 * loss, cancellation, and full-render completion. No real AudioTrack, no real time passes.
 */
class PlaybackPumpTest {
    private class Fake {
        val clock = AtomicLong(0)
        val head = AtomicLong(0)
        var writeBehavior: (FloatArray, Int, Int) -> Int = { _, _, len -> len }
        val started = AtomicInteger(0)
        fun io(): PlaybackIo = PlaybackIo(
            write = { buf, off, len -> writeBehavior(buf, off, len) },
            head = { head.get() },
            now = { clock.get() },
            sleep = { ms -> clock.addAndGet(ms) },
        )
    }

    private fun pump(
        f: Fake, total: Int = 8000, rate: Int = 8000,
        cancelled: () -> Boolean = { false }, paused: () -> Boolean = { false }, interrupted: () -> Boolean = { false },
    ) = runBlocking {
        pumpPlayback(FloatArray(total), rate, f.io(), cancelled, paused, interrupted) { f.started.incrementAndGet() }
    }

    @Test fun zeroWritesStallWithVisibleErrorNeverStarts() {
        val f = Fake()
        f.writeBehavior = { _, _, _ -> 0 }               // sink accepts nothing, head never moves
        try {
            pump(f)
            fail("zero progress must fail visibly")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("stalled"))
        }
        assertEquals(0, f.started.get())                  // no false "Playing" status
        assertTrue("stall trips near the 2.5s no-progress budget", f.clock.get() in 2_500..3_500)
    }

    @Test fun perpetualFocusPauseStillHitsHardDeadline() {
        val f = Fake()
        try {
            pump(f, paused = { true })                   // paused forever: stall budget resets, deadline must not
            fail("perpetual pause must fail via the hard deadline")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("stalled"))
        }
        // total 8000 @ rate 8000 = 1s expected + 30s grace = 31s of FAKE time, not real time.
        assertTrue("deadline is expected+30s", f.clock.get() > 31_000)
    }

    @Test fun permanentFocusLossInterruptsWithDedicatedSignal() {
        val f = Fake()
        val lost = AtomicBoolean(false)
        var iterations = 0
        f.writeBehavior = { _, _, _ -> iterations++; if (iterations > 3) lost.set(true); 0 }
        try {
            pump(f, interrupted = { lost.get() })
            fail("permanent focus loss must interrupt")
        } catch (_: PlaybackInterrupted) { /* expected: maps to a visible 'interrupted by another app' error */ }
    }

    @Test fun cancellationStopsPumpCleanly() {
        val f = Fake()
        val cancel = AtomicBoolean(false)
        var iterations = 0
        f.writeBehavior = { _, _, _ -> iterations++; if (iterations > 5) cancel.set(true); 0 }
        try {
            pump(f, cancelled = { cancel.get() })
            fail("cancellation must abort the loop")
        } catch (_: CancellationException) { /* expected: silent by design, no error shown */ }
        assertTrue(iterations <= 8)                       // observed promptly, no extra writes after cancel
    }

    @Test fun fullRenderCompletionRequiresEveryFrame() {
        val f = Fake()
        val written = AtomicLong(0)
        f.writeBehavior = { _, _, len -> val n = minOf(1024, len); written.addAndGet(n.toLong()); f.head.set(written.get()); n }
        pump(f, total = 8000, rate = 8000)                // head follows writes exactly: completes
        assertEquals(1, f.started.get())
    }

    @Test fun chunkFullyRenderedBeforeFirstPollStillReportsStarted() {
        val f = Fake()
        f.writeBehavior = { _, _, len -> f.head.addAndGet(len.toLong()); len }   // renders instantly
        pump(f, total = 16, rate = 8000)
        assertEquals(1, f.started.get())
    }

    @Test fun shortRenderAtStallIsFailureNotSuccess() {
        val f = Fake()
        f.writeBehavior = { _, _, len -> len }           // accepts everything
        f.head.set(7_900)                                 // but render freezes just short of 8000
        try {
            pump(f, total = 8000, rate = 8000)
            fail("any render short of full must fail, no tail tolerance")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("stalled"))
        }
    }
}
