package com.ghostsensei.drive

import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ghostball.GbEntry
import com.ghostsensei.drive.ghostball.GbFeedbackProbe
import com.ghostsensei.drive.ghostball.GbLayer
import com.ghostsensei.drive.ghostball.GbLevel
import com.ghostsensei.drive.ghostball.GbOffGate
import com.ghostsensei.drive.ghostball.GbSettings
import com.ghostsensei.drive.ghostball.GbSide
import com.ghostsensei.drive.ghostball.GbValue
import com.ghostsensei.drive.ghostball.GhostBallLogic
import com.ghostsensei.drive.ghostball.GhostBallPrefs
import com.ghostsensei.drive.ghostball.GhostBallShaders
import com.ghostsensei.drive.player.adjust.AdjustParams
import com.ghostsensei.drive.player.adjust.AdjustState
import com.ghostsensei.drive.player.adjust.AdjustTool
import com.ghostsensei.drive.player.adjust.AiMode
import com.ghostsensei.drive.player.adjust.Presets
import com.ghostsensei.drive.player.adjust.SubChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v2.9.19 Ghost Ball: the pure state logic behind the edge line, the wheel, the sliders, the Off hold and the layers. */
class GhostBallV2919Test {

    @Test fun defaultsAreOffAndNeutral() {
        val s = GbSettings()
        assertFalse(s.enabled)
        assertEquals(GbSide.RIGHT, s.side)
        assertTrue(s.effect.isNeutral)
        assertTrue(GhostBallLogic.isNeutral(s.effect))
    }

    @Test fun ringsAreGhostPlayersOwnLists() {
        assertEquals(listOf("filter", "adjust", "share"), GhostBallLogic.ring(GbLevel.Top).map { it.id })   // v2.9.21: + Share
        val cats = GhostBallLogic.ring(GbLevel.FilterCategories)
        assertEquals(GbEntry.Kind.ORIGINAL, cats.first().kind)
        assertEquals(Presets.CATEGORIES, cats.drop(1).map { it.id })
        for (c in Presets.CATEGORIES) {
            assertEquals(Presets.inCategory(c).map { it.id }, GhostBallLogic.ring(GbLevel.FilterPresets(c)).map { it.id })
        }
        assertEquals(Presets.ALL.size, Presets.CATEGORIES.sumOf { GhostBallLogic.ring(GbLevel.FilterPresets(it)).size })
        assertEquals(AdjustTool.ROW, GhostBallLogic.ring(GbLevel.AdjustTools).map { it.tool })
        // no "Off" item on any normal ring (Off only after the 3 s hold)
        val all = listOf(GbLevel.Top, GbLevel.FilterCategories, GbLevel.AdjustTools).flatMap { GhostBallLogic.ring(it) }
        assertFalse(all.any { it.id.equals("off", true) })
    }

    @Test fun levelsGoBackToParent() {
        assertEquals(null, GbLevel.Top.parent)
        assertEquals(GbLevel.Top, GbLevel.FilterCategories.parent)
        assertEquals(GbLevel.Top, GbLevel.AdjustTools.parent)
        assertEquals(GbLevel.FilterCategories, GbLevel.FilterPresets("Moody").parent)
    }

    @Test fun wheelAngleSnapsToNearestItem() {
        val n = 8
        assertEquals(0, GhostBallLogic.selectedIndex(0.4f, n))
        assertEquals(1, GhostBallLogic.selectedIndex(0.6f, n))
        assertEquals(7, GhostBallLogic.selectedIndex(-0.6f, n))
        assertEquals(0, GhostBallLogic.selectedIndex(8f, n))
        assertEquals(0f, GhostBallLogic.itemAngle(3, 3f, n), 1e-4f)
        assertEquals(36f, GhostBallLogic.itemAngle(4, 3f, n), 1e-4f)
        assertEquals(-36f, GhostBallLogic.itemAngle(2, 3f, n), 1e-4f)
        // wraps around: item 0 seen from rotation 7 is one step below
        assertEquals(36f, GhostBallLogic.itemAngle(0, 7f, n), 1e-4f)
        assertEquals(1f, GhostBallLogic.proximity(0f), 1e-4f)
        assertEquals(0f, GhostBallLogic.proximity(36f), 1e-4f)
        assertEquals(1f, GhostBallLogic.visibility(30f), 1e-4f)
        assertEquals(0f, GhostBallLogic.visibility(150f), 1e-4f)
    }

    @Test fun flingAndDragRotation() {
        assertEquals(2f, GhostBallLogic.snapTarget(1.6f), 0f)
        assertEquals(1f, GhostBallLogic.snapTarget(1.4f), 0f)
        assertEquals(4f, GhostBallLogic.snapTarget(1.0f, 20f), 0f)      // capped at 3 items
        assertEquals(-2f, GhostBallLogic.snapTarget(1.0f, -20f), 0f)
        assertTrue(GhostBallLogic.dragToRotation(100f, 300f) < 0f)       // finger down → items move down
        assertEquals(0f, GhostBallLogic.dragToRotation(100f, 0f), 0f)
        // shortest way round
        assertEquals(9f, GhostBallLogic.rotationFor(1, 7f, 8), 1e-4f)
        assertEquals(6f, GhostBallLogic.rotationFor(6, 7f, 8), 1e-4f)
    }

    @Test fun startIndexShowsWhatIsApplied() {
        val e = AdjustState(filterId = "moody01")
        val cats = GhostBallLogic.ring(GbLevel.FilterCategories)
        assertEquals("Moody", cats[GhostBallLogic.startIndex(GbLevel.FilterCategories, e)].id)
        val looks = GhostBallLogic.ring(GbLevel.FilterPresets("Moody"))
        assertEquals("moody01", looks[GhostBallLogic.startIndex(GbLevel.FilterPresets("Moody"), e)].id)
        assertEquals(0, GhostBallLogic.startIndex(GbLevel.FilterCategories, AdjustState.NEUTRAL))
    }

    @Test fun sliderStepAndHoldRamp() {
        val light = GbValue.Tool(AdjustTool.BRIGHTNESS)
        assertEquals(-100..100, GhostBallLogic.range(light))
        assertEquals(0..100, GhostBallLogic.range(GbValue.FilterStrength))
        assertEquals(10, GhostBallLogic.step(0, light, true))
        assertEquals(100, GhostBallLogic.step(95, light, true))
        assertEquals(-100, GhostBallLogic.step(-95, light, false))
        assertEquals(20, GhostBallLogic.holdRamp(20, 0, light))
        assertEquals(100, GhostBallLogic.holdRamp(20, GhostBallLogic.BOOST_HOLD_MS, light))
        assertEquals(100, GhostBallLogic.holdRamp(20, 10_000, light))
        var prev = -1000
        for (t in 0..3000 step 250) { val v = GhostBallLogic.holdRamp(-40, t.toLong(), light); assertTrue(v >= prev); prev = v }
        assertEquals(0f, GhostBallLogic.fraction(light, -100), 1e-4f)
        assertEquals(0.5f, GhostBallLogic.fraction(light, 0), 1e-4f)
        assertEquals(100, GhostBallLogic.valueAt(light, 1f))
        assertEquals(1f, GhostBallLogic.holdProgress(5000, 3000), 0f)
    }

    @Test fun valuesWriteGhostPlayersState() {
        var e = AdjustState.NEUTRAL
        e = GhostBallLogic.set(e, GbValue.Tool(AdjustTool.WARMTH), 35, SubChannel.S, 0)
        assertEquals(35f, e.manual.temperature, 0f)
        e = GhostBallLogic.set(e, GbValue.Tool(AdjustTool.HSL), -20, SubChannel.H, 3)
        assertEquals(-20f, e.manual.hslHue[3], 0f)
        assertEquals(-20, GhostBallLogic.get(e, GbValue.Tool(AdjustTool.HSL), SubChannel.H, 3))
        e = GhostBallLogic.set(e, GbValue.FilterStrength, 150, SubChannel.S, 0)
        assertEquals(100, e.intensity)
        e = GhostBallLogic.set(e, GbValue.Tool(AdjustTool.AI), 40, SubChannel.S, 0)
        assertEquals(40, e.aiIntensity)
        e = GhostBallLogic.pickFilter(e, "vivid"); assertEquals("vivid", e.filterId)
        e = GhostBallLogic.pickFilter(e, null); assertEquals(null, e.filterId)
        val a = GhostBallLogic.auto(AdjustState.NEUTRAL, 60)
        assertEquals(AiMode.SAME, a.aiMode); assertEquals(60, a.aiIntensity)
        assertTrue(GhostBallLogic.needsFrames(a))
        val t = GhostBallLogic.setToneHue(AdjustState.NEUTRAL, highlights = true, hue = 50f)
        assertEquals(50f, t.manual.splitHighlightHue, 0f); assertEquals(30f, t.manual.splitAmount, 0f)
    }

    @Test fun colourLayerFallback() {
        assertEquals(GbLayer.NONE, GhostBallLogic.fitLayer(AdjustParams.NEUTRAL))
        val warm = GhostBallLogic.fitLayer(AdjustParams(temperature = 80f))
        assertTrue(warm.visible)
        assertTrue((warm.rgb shr 16 and 0xFF) > (warm.rgb and 0xFF))     // warmer: more red than blue
        val dark = GhostBallLogic.fitLayer(AdjustParams(brightness = -80f))
        assertTrue(dark.visible)
        assertTrue((dark.rgb shr 16 and 0xFF) < 80 && (dark.rgb and 0xFF) < 80)
        for (p in Presets.ALL) {
            val l = GhostBallLogic.fitLayer(p.params)
            assertTrue(p.id, l.alpha in 0f..GhostBallLogic.MAX_LAYER_ALPHA)
        }
        assertTrue(GhostBallLogic.MAX_LAYER_ALPHA <= GhostBallLogic.MAX_OVERLAY_ALPHA)
        assertTrue(GhostBallLogic.MAX_OVERLAY_ALPHA <= 0.8f)
    }

    @Test fun offShowsOnlyAfterFullHoldAndHidesAgain() {
        val g = GbOffGate()
        // short hold: nothing
        g.pressGhost(0); assertFalse(g.tick(2900)); g.release(2900)
        assertFalse(g.shown)
        // quick tap counts as a tap, no Off
        g.pressGhost(10_000); assertTrue(g.release(10_100)); assertFalse(g.shown)
        // tapping where Off would be while hidden does nothing
        assertFalse(g.tapOff())
        // full 3 s hold: Off appears exactly once
        g.pressGhost(20_000)
        assertEquals(0.5f, g.progress(21_500), 1e-3f)
        assertTrue(g.tick(23_000)); assertFalse(g.tick(23_100))
        assertTrue(g.shown)
        g.release(23_200); assertTrue(g.shown)
        // ignored / dismissed → hidden, and stays hidden until another full hold
        g.dismiss(); assertFalse(g.shown)
        g.pressGhost(30_000); g.release(31_000); assertFalse(g.shown)
        // moving the finger away cancels the hold
        g.pressGhost(40_000); g.cancelHold(); assertFalse(g.tick(44_000)); assertFalse(g.shown)
        // release exactly at 3 s still counts
        g.pressGhost(50_000); g.release(53_000); assertTrue(g.shown)
        // tapping Off: true once, then hidden
        assertTrue(g.tapOff()); assertFalse(g.shown); assertFalse(g.tapOff())
    }

    @Test fun feedbackProbeDetectsEntireScreenCapture() {
        val loop = GbFeedbackProbe()
        var guard = 0
        while (!loop.decided && guard++ < 50) {
            val m = loop.marker()
            // the capture shows our marker back (blended at 80 % over a grey app)
            loop.observe(((m shr 16 and 0xFF) * 0.8 + 25).toInt(), ((m shr 8 and 0xFF) * 0.8 + 25).toInt(), ((m and 0xFF) * 0.8 + 25).toInt())
        }
        assertTrue(loop.decided); assertTrue(loop.feedback)

        val single = GbFeedbackProbe()
        guard = 0
        while (!single.decided && guard++ < 50) single.observe(120, 130, 140)   // the app's own pixels
        assertTrue(single.decided); assertFalse(single.feedback)

        val still = GbFeedbackProbe(timeoutMs = 1500)
        still.start(0)
        assertFalse(still.checkTimeout(1000))
        assertTrue(still.checkTimeout(1600)); assertFalse(still.feedback)
    }

    @Test fun edgeSnapAndPosition() {
        assertEquals(GbSide.LEFT, GhostBallLogic.snapSide(100f, 1080f))
        assertEquals(GbSide.RIGHT, GhostBallLogic.snapSide(700f, 1080f))
        assertEquals(0.08f, GhostBallLogic.clampY(-1f), 0f)
        assertEquals(0.92f, GhostBallLogic.clampY(2f), 0f)
        assertEquals(0.5f, GhostBallLogic.yFraction(1000f, 2000f), 1e-4f)
        assertEquals(0.42f, GhostBallLogic.yFraction(10f, 0f), 0f)
    }

    @Test fun copyLayerUsesGhostPlayersShadersVerbatim() {
        fun src(path: String): String {
            val f = listOf(File("src/main/java/com/ghostsensei/drive/player/adjust/$path"), File("app/src/main/java/com/ghostsensei/drive/player/adjust/$path")).first { it.isFile }
            return f.readText()
        }
        fun grab(text: String, name: String): String {
            val start = text.indexOf("private const val $name = \"\"\"")
            assertTrue(name, start >= 0)
            val from = text.indexOf("\"\"\"", start) + 3
            return text.substring(from, text.indexOf("\"\"\"", from))
        }
        val sa = src("SmartAdjustGlEffect.kt"); val gp = src("GradePrepEffect.kt")
        assertEquals(grab(sa, "VERTEX"), GhostBallShaders.ADJUST_VERTEX)
        assertEquals(grab(sa, "FRAGMENT"), GhostBallShaders.ADJUST_FRAGMENT)
        assertEquals(grab(gp, "FRAGMENT"), GhostBallShaders.PREP_FRAGMENT)
        assertEquals(grab(gp, "COPY_VERTEX"), GhostBallShaders.COPY_VERTEX)
        assertEquals(grab(gp, "COPY_FRAGMENT"), GhostBallShaders.COPY_FRAGMENT)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GhostBallPrefsV2919Test {
    @Test fun prefsDefaultOffAndRoundTrip() {
        val p = GhostBallPrefs(ApplicationProvider.getApplicationContext())
        val d = p.load()
        assertFalse(d.enabled)
        assertFalse(p.enabled)
        assertTrue(d.effect.isNeutral)
        val s = GbSettings(enabled = true, side = GbSide.LEFT, yFraction = 0.3f,
            effect = AdjustState(filterId = "anime", intensity = 55, manual = AdjustParams(temperature = 20f), aiMode = AiMode.PER_SCENE))
        p.save(s)
        val back = p.load()
        assertNotNull(back)
        assertEquals(s.enabled, back.enabled); assertEquals(s.side, back.side); assertEquals(0.3f, back.yFraction, 1e-4f)
        assertEquals("anime", back.effect.filterId); assertEquals(55, back.effect.intensity)
        assertEquals(20f, back.effect.manual.temperature, 0f); assertEquals(AiMode.PER_SCENE, back.effect.aiMode)
    }
}
