package com.ghostsensei.drive

import com.ghostsensei.drive.player.adjust.AdjustJson
import com.ghostsensei.drive.player.adjust.AdjustState
import com.ghostsensei.drive.player.adjust.AiMode
import com.ghostsensei.drive.player.adjust.AutoGrade
import com.ghostsensei.drive.player.adjust.FrameTap
import com.ghostsensei.drive.player.adjust.GpuUniforms
import com.ghostsensei.drive.player.adjust.AdjustParams
import com.ghostsensei.drive.player.adjust.GradeLook
import com.ghostsensei.drive.player.adjust.GradeQuality
import com.ghostsensei.drive.player.adjust.GradeSmoother
import com.ghostsensei.drive.player.adjust.FrameSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** v2.9.11 AI Enhance auto-grade: histogram / levels maths, smoothing, guards, slider scaling, low-end path. */
class V2911EnhanceTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    private fun frame(w: Int, h: Int, f: (Int, Int) -> Int) = IntArray(w * h) { f(it % w, it / w) }
    private fun luma(c: FloatArray) = 0.299f * c[0] + 0.587f * c[1] + 0.114f * c[2]

    /* ---------- histogram / percentiles / levels ---------- */

    @Test fun percentilesOfAKnownHistogram() {
        val h = IntArray(256); for (i in 0..199) h[i + 28] = 1          // flat 28..227, 200 values
        assertEquals(28 / 255f, AutoGrade.percentile(h, 0f), 1e-4f)
        assertEquals(28 / 255f, AutoGrade.percentile(h, 0.005f), 1e-4f)     // 1st value
        assertEquals(127 / 255f, AutoGrade.percentile(h, 0.5f), 1e-4f)      // 100th value
        assertEquals(226 / 255f, AutoGrade.percentile(h, 0.995f), 1e-4f)
        assertEquals(227 / 255f, AutoGrade.percentile(h, 1f), 1e-4f)
        assertEquals(0.42f, AutoGrade.percentile(IntArray(256), 0.5f, 0.42f), 0f)   // empty → fallback
        assertEquals(0.5f, AutoGrade.fractionBelow(h, 128 / 255f), 0.01f)
        assertEquals(0f, AutoGrade.fractionAbove(h, 1f), 0f)
    }

    @Test fun washedOutFrameGetsLevelsStretchedAndContrast() {
        // a flat, foggy picture: 60..180
        val px = frame(96, 54) { x, y -> val v = 60 + (x * 120 / 95); rgb(v, v, v + (y % 3)) }
        val s = AutoGrade.analyze(px, 96, 54)
        val look = AutoGrade.lookFor(s, hdBoost = false, sourceHeight = 1080)
        assertTrue("black lifted from 0 $look", look.black > 0.15f || look.black == AutoGrade.MAX_BLACK)
        assertTrue("white pulled down $look", look.white < 0.8f || look.white == AutoGrade.MIN_WHITE)
        assertTrue("never more than the darkest 0.5 %", look.black <= s.p005 + 1e-4f)
        assertTrue("never past the brightest 0.5 %", look.white >= s.p995 - 1e-4f || look.white == AutoGrade.MIN_WHITE)
        assertTrue("S-curve on top $look", look.sCurve >= 0.04f)
        // the stretch is the main contrast fix: 60 → 180 spans far more of the range afterwards
        val lo = luma(AutoGrade.applyPixel(look, 60 / 255f, 60 / 255f, 60 / 255f)); val hi = luma(AutoGrade.applyPixel(look, 180 / 255f, 180 / 255f, 180 / 255f))
        assertTrue("stretched $lo..$hi", hi - lo > (120 / 255f) * 1.3f && lo >= 0f && hi < 1f)
        assertEquals(0f, look.sharpen, 0f); assertEquals(0f, look.deband, 0f)            // HD Boost off
    }

    @Test fun wellExposedFrameIsLeftMostlyAlone() {
        val px = frame(96, 54) { x, y -> val v = (x * 255 / 95); rgb(v, (v + y * 2) % 256, 255 - v) }
        val look = AutoGrade.lookFor(AutoGrade.analyze(px, 96, 54), hdBoost = false, sourceHeight = 1080)
        assertEquals(0f, look.black, 0f); assertEquals(1f, look.white, 0f)
        assertEquals(1f, look.gamma, 0.06f)
        assertTrue(look.sCurve <= 0.15f)
    }

    @Test fun darkFrameLiftsShadowsWithToneMappingNotJustBrightness() {
        val px = frame(96, 54) { x, y -> val v = 8 + ((x + y) % 50); rgb(v, v, v + 2) }
        val s = AutoGrade.analyze(px, 96, 54)
        val look = AutoGrade.lookFor(s, hdBoost = true, sourceHeight = 720)
        assertTrue("shadow lift $look", look.shadowLift >= 0.3f)
        assertTrue("mid gamma opens $look", look.gamma < 1f)
        assertTrue("night stays night: gamma limited", look.gamma >= 0.88f)
        // local tone mapping keeps local detail: two neighbours on the same base stay apart
        val a = AutoGrade.applyPixel(look, 0.10f, 0.10f, 0.10f, base0 = 0.12f)
        val b = AutoGrade.applyPixel(look, 0.14f, 0.14f, 0.14f, base0 = 0.12f)
        assertTrue("brighter", luma(a) > 0.10f)
        assertTrue("detail kept", luma(b) - luma(a) >= 0.04f * 0.9f)
    }

    @Test fun colourCastIsRemovedButLimitedAndLumaNeutral() {
        val blue = frame(96, 54) { x, y -> val v = 60 + (x + y) % 120; rgb(v, v + 4, v + 40) }
        val look = AutoGrade.lookFor(AutoGrade.analyze(blue, 96, 54), hdBoost = false, sourceHeight = 1080)
        assertTrue("warmer $look", look.wbR > 1f && look.wbB < 1f)
        listOf(look.wbR, look.wbG, look.wbB).forEach { assertTrue(it in 0.85f..1.15f) }
        assertEquals(1f, 0.299f * look.wbR + 0.587f * look.wbG + 0.114f * look.wbB, 0.03f)
        // black & white footage: no colour moves at all
        val bw = frame(96, 54) { x, _ -> val v = 30 + x * 2; rgb(v, v, v) }
        val l2 = AutoGrade.lookFor(AutoGrade.analyze(bw, 96, 54), hdBoost = false, sourceHeight = 1080)
        assertEquals(1f, l2.wbR, 0.001f); assertEquals(1f, l2.wbB, 0.001f); assertEquals(0f, l2.vibrance, 0f)
    }

    @Test fun noiseEstimateSeesGrainAndDrivesDenoise() {
        val rnd = Random(7)
        val clean = frame(64, 64) { _, _ -> rgb(120, 120, 120) }
        val noisy = frame(64, 64) { _, _ -> val n = rnd.nextInt(-20, 21); rgb(120 + n, 120 + n, 120 + n) }
        val wide = frame(96, 54) { x, _ -> val v = 40 + x * 2; rgb(v, v, v) }
        val sc = AutoGrade.analyze(wide, 96, 54, clean, 64, 64); val sn = AutoGrade.analyze(wide, 96, 54, noisy, 64, 64)
        assertEquals(0f, sc.noise, 1e-4f)
        assertTrue("noise ${sn.noise}", sn.noise > 0.03f)
        val ln = AutoGrade.lookFor(sn, hdBoost = true, sourceHeight = 480)
        val lc = AutoGrade.lookFor(sc, hdBoost = true, sourceHeight = 480)
        assertTrue(ln.denoise > 0.2f); assertEquals(0f, lc.denoise, 0f)
        assertTrue("noisy → less sharpening", ln.sharpen < lc.sharpen)
        assertEquals(0f, AutoGrade.lookFor(sn, true, 480, GradeQuality.LITE).denoise, 0f)   // LITE: no denoise
    }

    @Test fun hdBoostIsStrongerOnLowResSources() {
        val px = frame(96, 54) { x, y -> val v = (x * 255 / 95); rgb(v, (v + y) % 256, 128) }
        val s = AutoGrade.analyze(px, 96, 54)
        val p480 = AutoGrade.lookFor(s, true, 480).sharpen
        val p720 = AutoGrade.lookFor(s, true, 720).sharpen
        val p1080 = AutoGrade.lookFor(s, true, 1080).sharpen
        val p2160 = AutoGrade.lookFor(s, true, 2160).sharpen
        assertTrue("$p480 > $p720 > $p1080 > $p2160", p480 > p720 && p720 > p1080 && p1080 > p2160 && p2160 > 0f)
        assertTrue(AutoGrade.lookFor(s, true, 480).deband > AutoGrade.lookFor(s, true, 1080).deband)
    }

    /* ---------- clamp guards ---------- */

    @Test fun guardsKeepEverythingInRange() {
        val wild = GradeLook(black = 0.6f, white = 0.3f, gamma = 0.1f, shadowLift = 5f, highlightRecover = -1f, localContrast = 3f,
            sCurve = 2f, wbR = 2f, wbG = 0f, wbB = 1f, vibrance = 9f, skinProtect = 4f, denoise = 3f, sharpen = 9f, deband = 9f)
        val g = AutoGrade.guard(wild)
        assertTrue(g.black in 0f..AutoGrade.MAX_BLACK); assertTrue(g.white in AutoGrade.MIN_WHITE..1f)
        assertTrue(g.white - g.black >= AutoGrade.MIN_RANGE - 1e-6f)
        assertTrue(g.gamma in 0.75f..1.3f); assertTrue(g.shadowLift <= 0.8f); assertTrue(g.highlightRecover >= 0f)
        assertTrue(g.localContrast <= 0.6f && g.sCurve <= 0.5f && g.vibrance <= 0.45f && g.sharpen <= 1f && g.deband <= 1f)
        assertTrue(g.wbR <= 1.15f && g.wbG >= 0.85f)
    }

    @Test fun noCrushedBlacksNoBlownWhitesAtMaxStrength() {
        val strong = AutoGrade.scale(GradeLook(black = 0.1f, white = 0.85f, gamma = 0.8f, shadowLift = 0.6f, highlightRecover = 0.6f,
            localContrast = 0.4f, sCurve = 0.35f, wbR = 1.1f, wbG = 0.97f, wbB = 0.9f, vibrance = 0.3f, skinProtect = 0.8f), 100)
        // deep shadow detail survives: values just above black stay distinct and above 0
        val d1 = AutoGrade.applyPixel(strong, 0.13f, 0.13f, 0.13f); val d2 = AutoGrade.applyPixel(strong, 0.17f, 0.17f, 0.17f)
        assertTrue("shadow detail kept ${luma(d1)} ${luma(d2)}", luma(d2) > luma(d1) + 0.01f)
        // highlights roll off: bright gradations stay distinct below 1
        val h1 = AutoGrade.applyPixel(strong, 0.80f, 0.80f, 0.80f); val h2 = AutoGrade.applyPixel(strong, 0.84f, 0.84f, 0.84f)
        assertTrue("highlight detail kept ${luma(h1)} ${luma(h2)}", luma(h2) > luma(h1) + 0.003f)
        assertTrue(luma(h2) < 1f)
        // monotonic tone curve for every allowed strength
        for (sl in listOf(0f, 0.4f, 0.8f)) for (hr in listOf(0f, 0.4f, 0.8f)) {
            var prev = -1f
            for (i in 0..100) { val v = AutoGrade.toneCurve(i / 100f, sl, hr); assertTrue("monotonic sl=$sl hr=$hr at $i", v >= prev - 1e-6f); prev = v }
            assertEquals(0f, AutoGrade.toneCurve(0f, sl, hr), 1e-6f); assertEquals(1f, AutoGrade.toneCurve(1f, sl, hr), 1e-6f)
        }
        assertEquals(0.5f, AutoGrade.softClip(0.5f), 0f); assertTrue(AutoGrade.softClip(1.4f) < 1f); assertTrue(AutoGrade.softClip(0.95f) > AutoGrade.softClip(0.92f))
    }

    @Test fun skinIsProtectedFromVibrance() {
        val look = GradeLook(vibrance = 0.4f, skinProtect = 1f)
        val skin = floatArrayOf(0.85f, 0.62f, 0.50f)
        val out = AutoGrade.applyPixel(look, skin[0], skin[1], skin[2])
        assertTrue(AutoGrade.skinWeight(skin[0], skin[1], skin[2]) > 0.8f)
        for (i in 0..2) assertEquals(skin[i], out[i], 0.02f)
        val sky = AutoGrade.applyPixel(look, 0.45f, 0.55f, 0.70f)
        assertTrue("muted sky gets more colour", sky[2] - sky[0] > 0.70f - 0.45f)
        assertEquals(0f, AutoGrade.skinWeight(0.3f, 0.5f, 0.8f), 0f)
    }

    /* ---------- slider / preset scaling ---------- */

    @Test fun sliderScalesTheWholeLook() {
        val l = GradeLook(black = 0.06f, white = 0.92f, gamma = 0.9f, shadowLift = 0.3f, highlightRecover = 0.2f, localContrast = 0.25f,
            sCurve = 0.2f, wbR = 1.05f, wbG = 0.99f, wbB = 0.95f, vibrance = 0.2f, skinProtect = 0.8f, denoise = 0.2f, sharpen = 0.5f, deband = 0.5f)
        assertEquals(GradeLook.IDENTITY, AutoGrade.scale(l, 0))
        val nat = AutoGrade.scale(l, AutoGrade.NATURAL_AT); val half = AutoGrade.scale(l, 35); val max = AutoGrade.scale(l, 100)
        assertEquals(l.shadowLift, nat.shadowLift, 1e-5f); assertEquals(l.black, nat.black, 1e-5f)
        assertEquals(l.shadowLift / 2f, half.shadowLift, 1e-5f); assertEquals(1f + (l.gamma - 1f) / 2f, half.gamma, 1e-5f)
        assertTrue(max.sharpen > nat.sharpen && max.vibrance > nat.vibrance)
        assertEquals(0.8f, half.skinProtect, 0f)                                         // protection never scaled down
        assertEquals(AutoGrade.guard(max), max)                                          // always inside the guards
        assertEquals(60, AutoGrade.AUTO_PRESET)
    }

    /* ---------- temporal smoothing ---------- */

    @Test fun smoothingEasesWithoutFlickerAndSnapsWhenPaused() {
        val a = GradeLook.IDENTITY; val b = GradeLook(shadowLift = 0.4f, sharpen = 0.5f)
        val one = GradeSmoother.step(a, b, 33L, AutoGrade.TAU_SCENE_MS)
        assertTrue(one.shadowLift > 0f && one.shadowLift < 0.04f)                        // a small step per frame
        var cur = a; var prev = 0f; var t = 0
        while (cur != b && t < 400) { cur = GradeSmoother.step(cur, b, 33L, AutoGrade.TAU_CUT_MS); assertTrue(cur.shadowLift >= prev); prev = cur.shadowLift; t++ }
        assertEquals(b, cur)                                                              // lands exactly
        assertTrue("cut converges in < 2 s, took ${t * 33} ms", t * 33 < 2000)
        assertEquals(b, GradeSmoother.step(a, b, 1500L, AutoGrade.TAU_SCENE_MS))          // paused redraw: snap
        assertEquals(b, GradeSmoother.step(a, b, Long.MAX_VALUE, AutoGrade.TAU_SCENE_MS)) // first frame
        assertEquals(a, GradeSmoother.step(a, b, 0L, AutoGrade.TAU_SCENE_MS))
        // inside a scene the target moves only part of the way; a cut takes it whole
        val f1 = AutoGrade.follow(a, b, cut = false); assertEquals(0.4f * AutoGrade.SCENE_BLEND, f1.shadowLift, 1e-6f)
        assertEquals(b, AutoGrade.follow(a, b, cut = true)); assertEquals(b, AutoGrade.follow(null, b, cut = false))
    }

    @Test fun steadySceneGivesSteadyTarget() {
        val rnd = Random(3)
        var target: GradeLook? = null
        val looks = (0 until 12).map {
            val px = frame(96, 54) { x, y -> val v = 30 + (x + y) % 100 + rnd.nextInt(-3, 4); rgb(v, v + 3, v + 10) }
            target = AutoGrade.follow(target, AutoGrade.lookFor(AutoGrade.analyze(px, 96, 54), true, 720), cut = false); target!!
        }
        for (i in 6 until looks.size) assertEquals("no pumping", looks[i - 1].gamma, looks[i].gamma, 0.02f)
    }

    /* ---------- low-end path / plumbing ---------- */

    @Test fun lowEndPathSelection() {
        assertEquals(GradeQuality.LITE, GradeQuality.select(lowRam = true, totalMemMb = 8000, cores = 8, glEsVersion = 0x30002))
        assertEquals(GradeQuality.LITE, GradeQuality.select(false, 2048, 8, 0x30002))
        assertEquals(GradeQuality.LITE, GradeQuality.select(false, 6000, 2, 0x30002))
        assertEquals(GradeQuality.LITE, GradeQuality.select(false, 6000, 8, 0x20000))        // ES 2 only
        assertEquals(GradeQuality.FULL, GradeQuality.select(false, 6000, 8, 0x30002))
        assertEquals(GradeQuality.FULL, GradeQuality.select(false, 6000, 8, 0))              // unknown GL: trust the rest
    }

    @Test fun frameTapAndBypassRules() {
        val tap = FrameTap()
        assertFalse(tap.due(1000, 0))
        tap.requestOnce.set(true); assertTrue(tap.due(1000, 999))
        tap.publish(FrameSample(IntArray(4), 2, 2, IntArray(4), 2, 2, 1)); assertFalse(tap.requestOnce.get())
        tap.wantEveryMs = 600; assertFalse(tap.due(1000, 600)); assertTrue(tap.due(1200, 600))
        // compare always bypasses; AI on alone is not neutral
        assertTrue(GpuUniforms.of(AdjustParams.NEUTRAL, compare = false).bypass)
        assertFalse(GpuUniforms.of(AdjustParams.NEUTRAL, false, GradeLook(sharpen = 0.3f)).bypass)
        assertTrue(GpuUniforms.of(AdjustParams.NEUTRAL, true, GradeLook(sharpen = 0.3f)).bypass)
    }

    @Test fun stateKeepsHdBoostAndAiOnIsNotNeutral() {
        assertFalse(AdjustState(aiMode = AiMode.SAME).isNeutral)
        assertTrue(AdjustState().isNeutral)
        val s = AdjustState(aiMode = AiMode.PER_SCENE, aiIntensity = 55, hdBoost = false)
        val back = AdjustJson.decode(AdjustJson.encode(s))!!
        assertFalse(back.hdBoost); assertEquals(AiMode.PER_SCENE, back.aiMode); assertEquals(55, back.aiIntensity)
        assertTrue(AdjustJson.decode("""{"v":2,"intensity":80}""")!!.hdBoost)             // old saves: HD Boost on
        assertNotEquals(GradeLook.IDENTITY, AutoGrade.startLook(true, 720))
        assertEquals(0f, AutoGrade.startLook(false, 720).sharpen, 0f)
    }

    @Test fun noFourKWordingInTheAdjustUi() {
        val dir = java.io.File("src/main/java/com/ghostsensei/drive/player/adjust")
        if (!dir.isDirectory) return
        dir.listFiles { f -> f.name.endsWith(".kt") }!!.forEach { f ->
            val strings = Regex("tr\\(([^)]*)\\)").findAll(f.readText()).joinToString(" ") { it.groupValues[1] }
            assertFalse("${f.name} UI text says 4K", Regex("\\b4K\\b", RegexOption.IGNORE_CASE).containsMatchIn(strings))
        }
    }
}
