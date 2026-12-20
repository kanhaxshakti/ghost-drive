package com.ghostsensei.drive

import com.ghostsensei.drive.ghostball.GbCaptureAction
import com.ghostsensei.drive.ghostball.GbCopyFlow
import com.ghostsensei.drive.ghostball.GbCopyPlacement
import com.ghostsensei.drive.ghostball.GbSelfCapture
import com.ghostsensei.drive.ghostball.GbThumbs
import com.ghostsensei.drive.ghostball.GbEntry
import com.ghostsensei.drive.ghostball.GbLevel
import com.ghostsensei.drive.player.adjust.Presets
import com.ghostsensei.drive.ghostball.GbSelfCaptureGuard
import com.ghostsensei.drive.ghostball.GbWindowMix
import com.ghostsensei.drive.ghostball.GbLayerMode
import com.ghostsensei.drive.ghostball.GhostBallLogic
import com.ghostsensei.drive.ghostball.GhostBallShaders
import com.ghostsensei.drive.player.adjust.AdjustMath
import com.ghostsensei.drive.player.adjust.AdjustParams
import com.ghostsensei.drive.player.adjust.AdjustState
import com.ghostsensei.drive.player.adjust.AdjustTool
import com.ghostsensei.drive.player.adjust.GpuUniforms
import com.ghostsensei.drive.player.adjust.ToolValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v2.9.20 Ghost Ball copy layer: Brightness like Ghost Player, one prompt only, no dim/stacking on refusal. */
class GhostBallCopyV2920Test {
    private var clock = 10_000L
    private fun luma(c: FloatArray) = 0.299f * c[0] + 0.587f * c[1] + 0.114f * c[2]
    private fun src(rel: String): File = listOf(File("src/main/$rel"), File("app/src/main/$rel")).first { it.exists() }

    // ---------- brightness = Ghost Player ----------
    @Test fun brightnessUniformIsThePlayersOwn() {
        for (v in listOf(10f, 50f, 100f, -40f)) {
            val e = AdjustState(manual = ToolValues.set(AdjustParams.NEUTRAL, AdjustTool.BRIGHTNESS, v))
            // Ghost Ball pushes GpuUniforms.of(effect.effective()) — exactly what Ghost Player's SmartAdjustGlEffect gets
            val ball = GpuUniforms.of(e.effective(), compare = false).coeffs
            val player = AdjustMath.coeffs(AdjustParams(brightness = v))
            assertEquals(player.bright, ball.bright, 1e-6f)
            assertEquals(v / 100f * 0.25f, ball.bright, 1e-6f)
            assertEquals(1f, ball.contrast, 1e-6f)
        }
    }

    @Test fun brightnessUpMakesMidGreyBrighter() {
        // the copy layer runs the player's shader; AdjustMath.apply is the same maths on the CPU
        val c = AdjustMath.coeffs(AdjustParams(brightness = 50f))
        val out = AdjustMath.apply(floatArrayOf(0.5f, 0.5f, 0.5f), c)
        assertTrue(luma(out) > 0.5f)
        assertEquals(0.625f, out[0], 1e-4f)
    }

    @Test fun shaderLineIsThePlayersBrightnessLine() {
        assertTrue(GhostBallShaders.ADJUST_FRAGMENT.contains("c = clamp((c + uBright - 0.5) * uContrast + 0.5, 0.0, 1.0);"))
        assertTrue(GhostBallShaders.ADJUST_FRAGMENT.contains("gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);"))   // opaque output
    }

    // ---------- colour fallback (Android 13 and older) never darkens a brightening effect ----------
    @Test fun brightnessUpFallbackIsWhiteNeverDark() {
        for (v in listOf(10f, 30f, 60f, 100f)) {
            val l = GhostBallLogic.fitLayer(AdjustParams(brightness = v))
            assertTrue("b=$v visible", l.visible)
            val r = (l.rgb shr 16) and 0xFF; val g = (l.rgb shr 8) and 0xFF; val b = l.rgb and 0xFF
            assertTrue("b=$v rgb=${Integer.toHexString(l.rgb)}", r >= 240 && g >= 240 && b >= 240)
        }
    }

    @Test fun noFallbackLayerMovesBrightnessTheWrongWay() {
        assertTrue(GhostBallLogic.layerAgrees(0.1, 0.05))
        assertFalse(GhostBallLogic.layerAgrees(0.1, -0.05))
        assertFalse(GhostBallLogic.layerAgrees(-0.1, 0.05))
        assertTrue(GhostBallLogic.layerAgrees(0.0, -0.05))
        for (v in listOf(20f, 50f, 100f)) for (tool in listOf(AdjustTool.BRIGHTNESS, AdjustTool.SHADOW, AdjustTool.HIGHLIGHT)) {
            val p = ToolValues.set(AdjustParams.NEUTRAL, tool, v)
            val l = GhostBallLogic.fitLayer(p)
            if (!l.visible) continue
            val lc = floatArrayOf(((l.rgb shr 16) and 0xFF) / 255f, ((l.rgb shr 8) and 0xFF) / 255f, (l.rgb and 0xFF) / 255f)
            assertTrue("$tool $v layer must not darken", luma(lc) >= 0.534f - 0.01f)   // 0.534 = mean of the fit grid
        }
    }

    // ---------- which layer ----------
    @Test fun android14UsesOnlyTheCopyLayer() {
        assertEquals(GbLayerMode.NONE, GhostBallLogic.layerMode(neutral = true, copySupported = true, copyRunning = true))
        assertEquals(GbLayerMode.COPY, GhostBallLogic.layerMode(false, true, true))
        assertEquals(GbLayerMode.WAIT, GhostBallLogic.layerMode(false, true, false))   // prompt open / refused: nothing drawn
        assertEquals(GbLayerMode.WAIT, GhostBallLogic.layerMode(false, false, false))   // Android 13 and older: nothing either
    }

    // ---------- one prompt, no loop, no stacking ----------
    @Test fun hundredQuickChangesAskOnce() {
        val f = GbCopyFlow(copySupported = true) { clock }
        var asks = 0
        // v2.9.21: effects never ask; 100 quick Share taps → still exactly one prompt
        repeat(100) { i -> f.onEffect(neutral = false, finalPick = i % 3 == 0, copyRunning = false); if (f.onShare(copyRunning = false)) asks++; clock += 20 }
        assertEquals(1, asks)
        assertEquals(1, f.consentRequests)
        assertTrue(f.consentPending)
        // while waiting for Android's answer nothing is drawn (no colour layer, nothing stacked)
        assertEquals(GbLayerMode.WAIT, f.layer(neutral = false, copyRunning = false))
    }

    @Test fun dragAloneNeverAsks() {
        val f = GbCopyFlow(true) { clock }
        repeat(50) { assertFalse(f.onEffect(false, finalPick = false, copyRunning = false)); clock += 16 }
        assertEquals(0, f.consentRequests)
    }

    @Test fun refusalLeavesNothingOnScreenAndOneMessage() {
        val f = GbCopyFlow(true) { clock }
        assertTrue(f.onShare(false))                                  // v2.9.21: only Share asks
        assertTrue(f.onRefused(wantMessage = true))                  // the one clear message
        assertFalse(f.consentPending)
        assertEquals(GbLayerMode.WAIT, f.layer(false, false))         // = Layer.NONE on screen, no dim
        // picks right after the refusal: no new prompt, no new message
        repeat(30) { f.onEffect(false, true, false); clock += 100 }
        assertEquals(1, f.consentRequests)
        assertFalse(f.onRefused(wantMessage = true))
        // a later Share tap asks again — once (v2.9.21: picks never do)
        clock += GhostBallLogic.REASK_GAP_MS
        assertTrue(f.onShare(false))
        assertFalse(f.onShare(false))
        assertEquals(2, f.consentRequests)
    }

    @Test fun runningCopyNeverAsksAgain() {
        val f = GbCopyFlow(true) { clock }
        assertTrue(f.onShare(false)); f.onGranted()
        repeat(100) { assertFalse(f.onEffect(it % 2 == 0, true, copyRunning = true)) }
        assertEquals(1, f.consentRequests)
    }

    @Test fun android13NeverAsks() {
        val f = GbCopyFlow(false) { clock }
        assertFalse(f.onEffect(false, true, false))
        assertFalse(f.onShare(false))
        assertEquals(GbLayerMode.WAIT, f.layer(false, false))
        assertFalse(f.onRefused(true))
    }

    // ---------- capture kept while Ghost Ball is on ----------
    @Test fun originalKeepsTheCaptureOffReleasesIt() {
        assertEquals(GbCaptureAction.KEEP_PAUSED, GhostBallLogic.captureOnChange(neutral = true, ghostBallOn = true))
        assertEquals(GbCaptureAction.KEEP_DRAWING, GhostBallLogic.captureOnChange(neutral = false, ghostBallOn = true))
        assertEquals(GbCaptureAction.RELEASE, GhostBallLogic.captureOnChange(neutral = true, ghostBallOn = false))
        assertEquals(GbCaptureAction.RELEASE, GhostBallLogic.captureOnChange(neutral = false, ghostBallOn = false))
    }

    @Test fun serviceWiring() {
        val svc = src("java/com/ghostsensei/drive/ghostball/GhostBallService.kt").readText()
        // ORIGINAL pauses instead of releasing; refusal goes through the single flow; no colour layer on Android 14+
        assertTrue(svc.contains("GbCaptureAction.KEEP_PAUSED"))
        assertTrue(svc.contains("flow.onEffect("))
        assertTrue(svc.contains("GbLayerMode.WAIT -> GhostBallState.setLayer(GhostBallState.Layer.NONE)"))
        val act = src("java/com/ghostsensei/drive/ghostball/GhostBallCaptureActivity.kt").readText()
        assertTrue(act.contains("MediaProjectionConfig.createConfigForUserChoice()"))
        assertFalse(act.contains("Toast"))
    }

    // ---------- self-capture ("Entire screen") guard without phone-maker callbacks ----------
    private fun markerPixels(blend: Int = 0): IntArray = IntArray(12) { k ->
        val want = (GbSelfCapture.COLOURS[k / 3] shr (16 - 8 * (k % 3))) and 0xFF
        // 80 % window over some app pixel: 0.8·marker + 0.2·app
        (0.8f * want + 0.2f * blend).toInt()
    }

    @Test fun markerInCaptureStopsAbsentContinues() {
        assertTrue(GbSelfCapture.matches(markerPixels(0)))
        assertTrue(GbSelfCapture.matches(markerPixels(255)))
        assertFalse(GbSelfCapture.matches(IntArray(12) { 128 }))          // ordinary grey app content
        assertFalse(GbSelfCapture.matches(IntArray(12) { 255 }))          // white page
        assertFalse(GbSelfCapture.matches(IntArray(12)))                   // black
        val g = GbSelfCaptureGuard()
        assertFalse(g.onRead(false)); assertFalse(g.onRead(false))        // absent → continue
        assertFalse(g.onRead(true)); assertTrue(g.confirming)             // first hit → check the very next frame
        assertTrue(g.onRead(true))                                        // confirmed → stop
        val g2 = GbSelfCaptureGuard()
        assertFalse(g2.onRead(true)); assertFalse(g2.onRead(false)); assertFalse(g2.onRead(true))  // a one-off doesn't stop
    }

    @Test fun markerChecksFirstFramesThenEveryTwoSeconds() {
        for (f in 0 until GbSelfCapture.CHECK_FIRST_FRAMES) assertTrue(GbSelfCapture.shouldCheck(f, 0L, false))
        assertFalse(GbSelfCapture.shouldCheck(50, 500L, false))
        assertTrue(GbSelfCapture.shouldCheck(50, 2_000L, false))
        assertTrue(GbSelfCapture.shouldCheck(50, 10L, confirming = true))
    }

    @Test fun markerSpotsLandOnTheMarkerInTheCapture() {
        val outW = 1220; val outH = 2712; val capW = 1080; val capH = 2400
        val cell = GbSelfCapture.cellPx(outW, capW)
        assertTrue(cell * capW / outW >= 3 - 1)
        for (right in listOf(true, false)) {
            val o = GbSelfCapture.markerOrigin(outW, outH, cell, right)
            if (right) assertEquals(outW - 2 * cell, o[0]) else assertEquals(0, o[0])
            for (i in 0 until 4) {
                val c = GbSelfCapture.cellRect(i, o)
                val sp = GbSelfCapture.captureSpot(i, o, outW, outH, capW, capH)
                // the capture spot maps back inside its own cell
                val bx = sp[0] * outW.toFloat() / capW; val by = sp[1] * outH.toFloat() / capH
                assertTrue("cell $i x", bx >= c[0] - 1 && bx <= c[0] + c[2] + 1)
                assertTrue("cell $i y", by >= c[1] - 1 && by <= c[1] + c[3] + 1)
            }
        }
        // top-left cell is above bottom-left in GL coordinates (origin bottom-left)
        val o = GbSelfCapture.markerOrigin(outW, outH, cell, false)
        assertTrue(GbSelfCapture.cellRect(0, o)[1] > GbSelfCapture.cellRect(2, o)[1])
    }

    // ---------- exact placement ----------
    @Test fun placementFillsTheDisplayAndIgnoresInsets() {
        // full-screen app content → exactly the display; status-bar / nav-bar insets play no part
        assertEquals(listOf(0, 0, 1220, 2712), GbCopyPlacement.place(1220, 2712, 1220, 2712).toList())
        assertEquals(listOf(0, 0, 1220, 2712), GbCopyPlacement.place(1220, 2712, 1080, 2400).toList())
        // GL viewport of a full rect starts at 0 — never shifted down by a status bar
        assertEquals(listOf(0, 0, 1220, 2712), GbCopyPlacement.viewport(intArrayOf(0, 0, 1220, 2712), 2712).toList())
        // other shapes: no stretch
        val r = GbCopyPlacement.place(1080, 2400, 1080, 1200)
        assertEquals(0, r[1]); assertEquals(1080, r[2]); assertEquals(1200, r[3])
        // unknown → nothing drawn
        assertEquals(listOf(0, 0, 0, 0), GbCopyPlacement.place(1080, 2400, 0, 0).toList())
        assertEquals(listOf(1080, 2400), GbCopyPlacement.captureSize(1080, 2400).toList())
        assertEquals(listOf(1080, 2400), GbCopyPlacement.captureSize(1440, 3200).toList())
    }

    // ---------- display looks exactly the same ----------
    @Test fun neutralShaderIsPassThrough() {
        val n = GpuUniforms.of(AdjustState().effective(), compare = false)
        assertTrue(n.paramsNeutral)                                   // → uBypass = 1: output pixel == input pixel
        assertTrue(GhostBallShaders.ADJUST_FRAGMENT.contains("if (uBypass > 0.5) { gl_FragColor = vec4(src.rgb, 1.0); return; }"))
        val c = AdjustMath.coeffs(AdjustParams.NEUTRAL)
        for (v in listOf(0f, 0.1f, 0.5f, 0.9f, 1f)) {
            val out = AdjustMath.apply(floatArrayOf(v, v * 0.5f, 1f - v), c)
            assertEquals(v, out[0], 1e-4f); assertEquals(v * 0.5f, out[1], 1e-4f); assertEquals(1f - v, out[2], 1e-4f)
        }
    }

    @Test fun eightyPercentWindowStillShowsTheFullEffect() {
        val a = 0.8f
        for (o in listOf(0.1f, 0.4f, 0.7f)) for (e in listOf(o, o + 0.1f, o - 0.05f)) {
            val seen = GbWindowMix.seen(GbWindowMix.out(e, o, a), o, a)
            assertEquals(e, seen, 1e-4f)
        }
        // nothing applied → exactly the original
        assertEquals(0.37f, GbWindowMix.seen(GbWindowMix.out(0.37f, 0.37f, a), 0.37f, a), 1e-5f)
        assertTrue(GhostBallShaders.COMP_FRAGMENT.contains("(e - (1.0 - uWinA) * o) / uWinA"))
    }

    // ---------- Reset + another app ----------
    @Test fun resetPutsEverythingBackToOriginal() {
        val r = GhostBallLogic.resetAll()
        assertTrue(r.isNeutral)
        assertEquals(AdjustState(), r)
    }

    @Test fun anotherAppAsksOnceMore() {
        val f = GbCopyFlow(true) { clock }
        assertTrue(f.onShare(false)); f.onGranted()
        assertTrue(f.onAnotherApp())
        assertFalse(f.onAnotherApp())                                 // never two prompts
        assertEquals(2, f.consentRequests)
    }

    // ---------- wheel previews / icons (no letters) ----------
    @Test fun everyFilterHasAPreviewEveryToolAnIcon() {
        val sample = GbThumbs.sample()
        assertEquals(GbThumbs.SIZE * GbThumbs.SIZE, sample.size)
        for (p in Presets.ALL) {
            val e = GbEntry(p.id, GbEntry.Kind.PRESET)
            val params = GbThumbs.paramsFor(e)
            assertTrue("preset ${p.id} has a preview", params != null)
            assertEquals(sample.size, GbThumbs.render(params!!).size)
        }
        for (cat in Presets.CATEGORIES) assertTrue("category $cat", GbThumbs.paramsFor(GbEntry(cat, GbEntry.Kind.CATEGORY)) != null)
        // ORIGINAL = the untouched sample
        assertEquals(sample.toList(), GbThumbs.render(GbThumbs.paramsFor(GbEntry("original", GbEntry.Kind.ORIGINAL))!!).toList())
        // a real filter changes the sample
        val first = Presets.ALL.first { !GbThumbs.paramsFor(GbEntry(it.id, GbEntry.Kind.PRESET))!!.isNeutral }
        assertFalse(sample.toList() == GbThumbs.render(GbThumbs.paramsFor(GbEntry(first.id, GbEntry.Kind.PRESET))!!).toList())
        // every Adjust tool → an icon the wheel really draws
        val view = src("java/com/ghostsensei/drive/ghostball/GhostBallView.kt").readText()
        for (t in AdjustTool.values()) {
            val icon = GbThumbs.toolIcon(t)
            assertTrue("$t → $icon drawn", view.contains("\"$icon\" ->"))
        }
        // every item on the wheel's Adjust ring has an icon, every filter ring item a preview
        for (en in GhostBallLogic.ring(GbLevel.AdjustTools)) if (en.kind == GbEntry.Kind.TOOL) assertTrue(en.tool != null)
        assertFalse(view.contains("GbEntry.Kind.PRESET -> drawGlyph("))
    }

    // ---------- Kanha 5:07 PM: no colour sheet / haze, ever ----------
    @Test fun copyNotRunningDrawsNothingNoTintEver() {
        for (neutral in listOf(true, false)) for (sup in listOf(true, false)) {
            val m = GhostBallLogic.layerMode(neutral, sup, copyRunning = false)
            assertTrue(m == GbLayerMode.NONE || m == GbLayerMode.WAIT)
        }
        assertEquals(listOf("NONE", "COPY", "WAIT"), GbLayerMode.values().map { it.name })   // no colour mode exists
        val svc = src("java/com/ghostsensei/drive/ghostball/GhostBallService.kt").readText()
        assertFalse(svc.contains("tintView")); assertFalse(svc.contains("showTint")); assertFalse(svc.contains("fitLayer("))
        assertTrue(svc.contains("GbLayerMode.WAIT -> GhostBallState.setLayer(GhostBallState.Layer.NONE)"))
    }

    @Test fun liveAndFirstFrameRules() {
        assertFalse(GhostBallLogic.isLive(0L, 10_000L))
        assertTrue(GhostBallLogic.isLive(9_000L, 10_000L))
        assertFalse(GhostBallLogic.isLive(1_000L, 10_000L))
        assertEquals(2_000L, GhostBallLogic.FIRST_FRAME_MS)
        val svc = src("java/com/ghostsensei/drive/ghostball/GhostBallService.kt").readText()
        assertTrue(svc.contains("main.postDelayed(noFrameCheck, GhostBallLogic.FIRST_FRAME_MS)"))
    }
}
