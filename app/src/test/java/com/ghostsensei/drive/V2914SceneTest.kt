package com.ghostsensei.drive

import com.ghostsensei.drive.player.adjust.AutoGrade
import com.ghostsensei.drive.player.adjust.GradeLook
import com.ghostsensei.drive.player.adjust.GradeSmoother
import com.ghostsensei.drive.player.adjust.SceneGradeStabilizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * v2.9.14 "Per scene": steady inside a scene, one smooth change per real cut, fades / black frames ignored.
 * Frames go through the real analysis ([AutoGrade.analyze] + [AutoGrade.lookFor]) like on the phone.
 */
class V2914SceneTest {
    private val w = 96; private val h = 54

    /** A synthetic scene: colour gradient + a block that moves, sensor noise, overall brightness [gain]. */
    private fun frame(scene: Int, t: Int, rnd: Random, gain: Float = 1f): IntArray {
        val px = IntArray(w * h)
        val ox = (t * 2) % 40
        for (y in 0 until h) for (x in 0 until w) {
            var r: Float; var g: Float; var b: Float
            if (scene == 0) { r = 0.15f + 0.25f * x / w; g = 0.25f + 0.2f * y / h; b = 0.45f + 0.2f * x / w }      // cool, dim
            else { r = 0.75f - 0.2f * y / h; g = 0.55f + 0.1f * x / w; b = 0.25f + 0.1f * y / h }                  // warm, bright
            if (x in (20 + ox) until (34 + ox) && y in 15 until 35) { r = 0.9f; g = 0.85f; b = 0.8f }               // moving object
            val n = { (rnd.nextFloat() - 0.5f) * 0.06f }
            fun c(v: Float) = ((v * gain + n()).coerceIn(0f, 1f) * 255f).toInt()
            px[y * w + x] = (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
        }
        return px
    }

    private class Feed(val st: SceneGradeStabilizer = SceneGradeStabilizer()) {
        val pushes = mutableListOf<Pair<Long, GradeLook>>()
        fun feed(px: IntArray, w: Int, h: Int, now: Long) {
            val s = AutoGrade.analyze(px, w, h)
            val r = st.feed(s.signature, s.meanLuma, s.p99, AutoGrade.lookFor(s, false, 720), now)
            if (r.changed) pushes += now to r.target!!
        }
    }

    private fun maxDiff(a: GradeLook, b: GradeLook): Float {
        val x = a.toArray(); val y = b.toArray(); var m = 0f
        for (i in x.indices) m = maxOf(m, abs(x[i] - y[i])); return m
    }

    @Test fun noisyOneSceneStaysStable() {
        val rnd = Random(7); val f = Feed()
        val tick = SceneGradeStabilizer.TICK_MS
        for (i in 0 until 90) f.feed(frame(0, i, rnd), w, h, i * tick)       // 30 s of one moving, noisy shot
        assertEquals("only the first analysis sets a look", 1, f.pushes.size)
        assertEquals(0, f.st.cuts)
        // the old 2.9.13 follow() loop on the same frames moved every tick (that was the "upar-neeche")
        var old: GradeLook? = null; var moves = 0
        val rnd2 = Random(7)
        for (i in 0 until 90) {
            val s = AutoGrade.analyze(frame(0, i, rnd2), w, h)
            val n = AutoGrade.follow(old, AutoGrade.lookFor(s, false, 720), cut = false)
            if (old != null && maxDiff(old, n) > 1e-4f) moves++
            old = n
        }
        assertTrue("2.9.13 loop drifted $moves times", moves > 10)
    }

    @Test fun hardCutGivesExactlyOneSmoothTransition() {
        val rnd = Random(3); val f = Feed()
        val tick = SceneGradeStabilizer.TICK_MS
        for (i in 0 until 12) f.feed(frame(0, i, rnd), w, h, i * tick)
        for (i in 12 until 30) f.feed(frame(1, i, rnd), w, h, i * tick)
        assertEquals(1, f.st.cuts); assertEquals(2, f.pushes.size)
        val (cutAt, b) = f.pushes[1]
        assertTrue("cut confirmed within ~0.7 s", cutAt - 12 * tick <= 2 * tick)
        val a = f.pushes[0].second
        assertTrue("the two scenes really differ", maxDiff(a, b) > 0.03f)
        // GPU side at 60 fps: monotonic per field, per-frame step bounded, done in ~0.6–1.2 s
        var shown = a; var ms = 0L; val dt = 16L
        val prev = a.toArray()
        while (shown != b && ms < 3000) {
            val next = GradeSmoother.stepLimited(shown, b, dt, SceneGradeStabilizer.TAU_MS)
            val p = shown.toArray(); val n = next.toArray(); val t = b.toArray()
            for (i in p.indices) {
                val lim = GradeSmoother.MAX_RATE_PER_S[i] * dt / 1000f + 0.0045f
                assertTrue("field $i jumped", abs(n[i] - p[i]) <= lim)
                if (n[i] != t[i]) assertTrue("field $i not monotonic", (n[i] - p[i]) * (t[i] - prev[i]) >= -1e-6f)
            }
            shown = next; ms += dt
        }
        assertEquals(b, shown)
        assertTrue("transition took $ms ms", ms in 300L..1500L)
    }

    @Test fun fadeToBlackAndBackIsIgnored() {
        val rnd = Random(11); val f = Feed()
        val tick = SceneGradeStabilizer.TICK_MS
        var i = 0
        repeat(8) { f.feed(frame(0, i, rnd), w, h, i * tick); i++ }
        for (k in 0 until 6) { f.feed(frame(0, i, rnd, 1f - (k + 1) / 6f), w, h, i * tick); i++ }   // 2 s fade out
        repeat(4) { f.feed(frame(0, i, rnd, 0f), w, h, i * tick); i++ }                             // black
        for (k in 0 until 6) { f.feed(frame(0, i, rnd, (k + 1) / 6f), w, h, i * tick); i++ }        // fade in
        repeat(8) { f.feed(frame(0, i, rnd), w, h, i * tick); i++ }
        assertEquals("no change through the fade", 1, f.pushes.size)
    }

    @Test fun fadeIntoANewSceneLandsOnTheNewSceneOnly() {
        val rnd = Random(5); val f = Feed()
        val tick = SceneGradeStabilizer.TICK_MS
        var i = 0
        repeat(8) { f.feed(frame(0, i, rnd), w, h, i * tick); i++ }
        for (k in 0 until 6) { f.feed(frame(0, i, rnd, 1f - (k + 1) / 6f), w, h, i * tick); i++ }
        repeat(3) { f.feed(frame(1, i, rnd, 0f), w, h, i * tick); i++ }
        for (k in 0 until 6) { f.feed(frame(1, i, rnd, (k + 1) / 6f), w, h, i * tick); i++ }
        repeat(8) { f.feed(frame(1, i, rnd), w, h, i * tick); i++ }
        assertEquals("exactly one change", 2, f.pushes.size)
        val ref = AutoGrade.lookFor(AutoGrade.analyze(frame(1, 99, Random(1)), w, h), false, 720)
        assertTrue("the new look is the new scene's, not a mid-fade one", maxDiff(ref, f.pushes[1].second) < 0.05f)
    }

    @Test fun flashFrameAndQuickCutsAreRateLimited() {
        val rnd = Random(9); val st = SceneGradeStabilizer(); val f = Feed(st)
        val tick = SceneGradeStabilizer.TICK_MS
        var i = 0
        repeat(6) { f.feed(frame(0, i, rnd), w, h, i * tick); i++ }
        f.feed(frame(1, i, rnd), w, h, i * tick); i++                      // one-frame flash
        repeat(6) { f.feed(frame(0, i, rnd), w, h, i * tick); i++ }
        assertEquals(1, f.pushes.size)
        // A→B→A cuts 0.66 s apart: at most one change per 1.5 s
        repeat(2) { f.feed(frame(1, i, rnd), w, h, i * tick); i++ }
        repeat(2) { f.feed(frame(0, i, rnd), w, h, i * tick); i++ }
        repeat(2) { f.feed(frame(1, i, rnd), w, h, i * tick); i++ }
        repeat(10) { f.feed(frame(1, i, rnd), w, h, i * tick); i++ }
        for (k in 1 until f.pushes.size) assertTrue(f.pushes[k].first - f.pushes[k - 1].first >= SceneGradeStabilizer.MIN_SCENE_MS)
        assertTrue(f.pushes.size <= 3)
        assertEquals(maxDiff(f.pushes.last().second, AutoGrade.lookFor(AutoGrade.analyze(frame(1, 0, Random(2)), w, h), false, 720)) < 0.05f, true)
    }

    @Test fun analysisRateIsTwoToFourFps() {
        assertTrue(SceneGradeStabilizer.TICK_MS in 250L..500L)
        assertTrue(SceneGradeStabilizer.TICK_MS_LITE in 250L..500L)
        assertTrue(SceneGradeStabilizer.MIN_SCENE_MS >= 1500L)
    }

    @Test fun stepLimitedSnapsWhenPausedAndClampsWhenPlaying() {
        val a = GradeLook.IDENTITY
        val b = GradeLook(black = 0.1f, gamma = 0.8f, shadowLift = 0.6f, wbR = 1.1f, sharpen = 0.8f)
        assertEquals(b, GradeSmoother.stepLimited(a, b, 1500L, SceneGradeStabilizer.TAU_MS))
        assertEquals(a, GradeSmoother.stepLimited(a, b, 0L, SceneGradeStabilizer.TAU_MS))
        val one = GradeSmoother.stepLimited(a, b, 33L, 1L).toArray()      // even a tiny tau cannot jump
        for (i in one.indices) assertTrue(abs(one[i] - a.toArray()[i]) <= GradeSmoother.MAX_RATE_PER_S[i] * 0.033f + 1e-5f)
    }
}
