package com.ghostsensei.drive

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.player.adjust.AdjustJson
import com.ghostsensei.drive.player.adjust.AdjustMath
import com.ghostsensei.drive.player.adjust.AdjustParams
import com.ghostsensei.drive.player.adjust.AdjustState
import com.ghostsensei.drive.player.adjust.AdjustTool
import com.ghostsensei.drive.player.adjust.AiEnhance
import com.ghostsensei.drive.player.adjust.AiMode
import com.ghostsensei.drive.player.adjust.CategoryPrefs
import com.ghostsensei.drive.player.adjust.HslBands
import com.ghostsensei.drive.player.adjust.Presets
import com.ghostsensei.drive.player.adjust.SceneDetector
import com.ghostsensei.drive.player.adjust.SmartAdjustController
import com.ghostsensei.drive.player.adjust.SmartAdjustPanel
import com.ghostsensei.drive.player.adjust.SubChannel
import com.ghostsensei.drive.player.adjust.ToolValues
import com.ghostsensei.drive.player.adjust.rememberSmartAdjust
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** v2.9.10 Smart Adjust redesign: 16 categories, 8-band HSL, curve, colour toning, Filter Manage, AI Enhance. */
class V2910AdjustLogicTest {
    @Test fun sixteenCategoriesWithThreeToSixLooksAndOldIdsKept() {
        assertEquals(listOf("Feature", "Lunar", "Skin", "Moss", "Barn", "Moody", "Cream", "Amber", "Duo", "Fresh", "Film", "Plum", "Spot", "Cosy", "Neon", "Cinema"), Presets.CATEGORIES)
        Presets.CATEGORIES.forEach { assertTrue("$it has ${Presets.inCategory(it).size}", Presets.inCategory(it).size in 3..6) }
        assertEquals(Presets.ALL.size, Presets.ALL.map { it.id }.toSet().size)
        val old24 = listOf("moody", "dusk", "cool", "cream", "latte", "soft", "amber", "warm", "golden", "cinematic", "duo", "neon", "fresh", "vivid",
            "anime", "night", "film", "vintage", "bw", "noir", "plum", "lavender", "skin", "rosy")
        old24.forEach { assertNotNull("old look $it still loads", Presets.byId(it)) }
        assertTrue(Presets.CATEGORIES.all { Presets.CATEGORY_COLORS.containsKey(it) })
        Presets.ALL.forEach { p -> listOf(p.params.hslHue, p.params.hslSat, p.params.hslLum).forEach { assertEquals(p.id, 8, it.size) } }
    }

    @Test fun hslBandsArePartitionOfUnityAndPeakAtTheirCentre() {
        for (h in 0 until 360) {
            val sum = (0 until 8).sumOf { HslBands.weight(it, h.toFloat()).toDouble() }
            assertEquals("hue $h", 1.0, sum, 1e-4)
        }
        HslBands.CENTERS.forEachIndexed { i, c -> assertEquals(1f, HslBands.weight(i, c), 1e-5f) }
        assertEquals(0.5f, HslBands.weight(0, 15f), 1e-4f); assertEquals(0.5f, HslBands.weight(1, 15f), 1e-4f)   // red|orange
        assertEquals(0.5f, HslBands.weight(7, 340f), 1e-4f); assertEquals(0.5f, HslBands.weight(0, 340f), 1e-4f) // magenta|red wrap
    }

    @Test fun orangeBandTouchesOrangeNotBlue() {
        fun run(p: AdjustParams, rgb: FloatArray) = AdjustMath.apply(rgb.copyOf(), AdjustMath.coeffs(p))
        val p = AdjustParams(hslLum = listOf(0f, 100f, 0f, 0f, 0f, 0f, 0f, 0f))
        val orange = floatArrayOf(.9f, .5f, .1f); val blue = floatArrayOf(.1f, .2f, .9f)
        assertTrue(run(p, orange).sum() > orange.sum() + 0.05f)
        val b2 = run(p, blue); for (i in 0..2) assertEquals(blue[i], b2[i], 0.002f)
        val purple = AdjustParams(hslSat = listOf(0f, 0f, 0f, 0f, 0f, 0f, -100f, 0f))
        val pr = run(purple, floatArrayOf(.6f, .2f, .9f)); assertTrue(abs(pr[0] - pr[2]) < 0.2f)   // purple desaturated
    }

    @Test fun curveIsSCurveAndNeutralAtZero() {
        assertEquals(0.3f, AdjustMath.curveOf(0.3f, 0f), 0f)
        assertTrue(AdjustMath.curveOf(0.25f, 0.8f) < 0.25f); assertTrue(AdjustMath.curveOf(0.75f, 0.8f) > 0.75f)
        assertEquals(0.5f, AdjustMath.curveOf(0.5f, 0.8f), 1e-5f)
        assertTrue(AdjustMath.curveOf(0.25f, -0.8f) > 0.25f)
    }

    @Test fun newToolsMapToParamsAndDots() {
        var p = AdjustParams.NEUTRAL
        p = ToolValues.set(p, AdjustTool.WARMTH, 30f); p = ToolValues.set(p, AdjustTool.TINT, -12f); p = ToolValues.set(p, AdjustTool.CURVE, 40f)
        p = ToolValues.set(p, AdjustTool.TONE, 50f, SubChannel.TONE_SH)
        p = ToolValues.set(p, AdjustTool.HSL, 25f, SubChannel.S, band = 6)
        assertEquals(30f, p.temperature, 0f); assertEquals(-12f, p.tint, 0f); assertEquals(40f, p.curve, 0f); assertEquals(50f, p.splitAmount, 0f)
        assertTrue(p.splitShadowHue != 0f || p.splitHighlightHue != 0f)     // toning gets default colours
        assertEquals(25f, p.hslSat[6], 0f); assertEquals(8, p.hslSat.size)
        listOf(AdjustTool.WARMTH, AdjustTool.TINT, AdjustTool.CURVE, AdjustTool.TONE, AdjustTool.HSL).forEach { assertTrue(it.name, p.isToolActive(it)) }
        assertFalse(p.isToolActive(AdjustTool.VIGNETTE))
        assertEquals(AdjustTool.AI, AdjustTool.ROW.first())
        assertEquals(listOf("AI", "AUTO", "BRIGHTNESS", "CONTRAST", "WARMTH", "TINT", "SATURATION", "CURVE", "HSL", "FADE", "HIGHLIGHT", "SHADOW", "TONE", "HUE", "VIGNETTE", "SHARPEN", "GRAIN", "FILM_GRAIN"), AdjustTool.ROW.map { it.name })
    }

    @Test fun jsonMigratesSixBandLooksAndRoundTripsNewFields() {
        val old = AdjustJson.decode("""{"v":1,"hslSat":[10,20,30,40,50,60],"hslHue":[1,2,3,4,5,6]}""")!!
        assertEquals(listOf(10f, 0f, 20f, 30f, 40f, 50f, 0f, 60f), old.manual.hslSat)     // red, yellow, green, cyan, blue, magenta kept
        assertEquals(listOf(1f, 0f, 2f, 3f, 4f, 5f, 0f, 6f), old.manual.hslHue)
        val s = AdjustState("moss02", 55, AdjustParams(curve = 30f, clarity = 20f, hslLum = listOf(0f, 1f, 2f, 3f, 4f, 5f, 6f, 7f)), AiMode.SAME, 40, AdjustParams(brightness = 9f, sharpen = 8f))
        assertEquals(s, AdjustJson.decode(AdjustJson.encode(s)))
        val ps = AdjustState(null, 80, AdjustParams.NEUTRAL, AiMode.PER_SCENE, 70, AdjustParams(brightness = 5f))
        val back = AdjustJson.decode(AdjustJson.encode(ps))!!
        assertEquals(AiMode.PER_SCENE, back.aiMode); assertTrue(back.ai.isNeutral)          // per-scene layer is live only
    }

    @Test fun categoryPrefsParseSafely() {
        assertEquals(Presets.CATEGORIES, CategoryPrefs.order(null))
        val o = CategoryPrefs.order("Neon,Film,Bogus,Neon")
        assertEquals(listOf("Neon", "Film"), o.take(2)); assertEquals(16, o.size); assertEquals(16, o.toSet().size)
        assertEquals(setOf("Moss"), CategoryPrefs.hidden("Moss,Nope"))
        assertTrue(CategoryPrefs.hidden(Presets.CATEGORIES.joinToString(",")).isEmpty())   // never hide everything
    }

    private fun frame(w: Int, h: Int, f: (Int, Int) -> Int) = IntArray(w * h) { f(it % w, it / w) }
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test fun sceneDetectorFindsCutsNotNoise() {
        val dark = AiEnhance.analyze(frame(64, 36) { x, y -> rgb(20 + (x + y) % 6, 22, 30) }, 64, 36)
        val dark2 = AiEnhance.analyze(frame(64, 36) { x, y -> rgb(21 + (x * y) % 5, 23, 31) }, 64, 36)
        val bright = AiEnhance.analyze(frame(64, 36) { x, _ -> rgb(200, 180 + x % 20, 120) }, 64, 36)
        val d = SceneDetector(minGapMs = 1000)
        assertTrue(d.feed(dark.signature, 0))                // first frame = a scene
        assertFalse(d.feed(dark2.signature, 600))            // same scene, small noise
        assertTrue(d.feed(bright.signature, 1800))           // cut
        assertFalse(d.feed(dark.signature, 2200))            // too soon after the last cut (flash)
        assertTrue(SceneDetector.distance(dark.signature, bright.signature) > 0.5f)
        assertTrue(SceneDetector.distance(dark.signature, dark2.signature) < 0.2f)
        d.ignoreFor(5000, 1000); assertFalse(d.feed(bright.signature, 5500))   // our own value change is not a cut
    }

    @Test fun tuningFixesDarkBlueFrameAndLeavesGoodFrameAlone() {
        val darkBlue = AiEnhance.analyze(frame(80, 45) { x, y -> val v = 20 + (x + y) % 60; rgb(v, v + 5, v + 40) }, 80, 45)
        val t = AiEnhance.tune(darkBlue, AiMode.SAME)
        assertTrue("brighter $t", t.brightness > 0f || t.shadows > 0f); assertTrue("warmer $t", t.temperature > 0f)
        val good = AiEnhance.analyze(frame(80, 45) { x, y -> val v = (x * 255 / 79); rgb(v, ((v + y * 3) % 256), (255 - v)) }, 80, 45)
        val c = AiEnhance.correction(good)
        assertEquals("good $c", 0f, c.brightness, 6f); assertTrue("good $c", abs(c.temperature) <= 10f)
        // per-scene loop converges (no drift) when the shown frame is already fine
        val goodPx = frame(80, 45) { x, y -> val v = (x * 255 / 79); rgb(v, ((v + y * 3) % 256), (255 - v)) }
        var p = AiEnhance.boost(good, AiMode.PER_SCENE)
        repeat(AiEnhance.RETUNE_TICKS * 3) { p = AiEnhance.step(p, AiEnhance.analyze(AdjustMath.applyArgb(goodPx, 80, 45, p), 80, 45)) }   // shown frame follows the values
        assertTrue("loop stays bounded $p", abs(p.brightness) <= 15f && p.contrast <= 30f && p.saturation >= -20f && abs(p.temperature) <= 10f)
        assertTrue(p.clarity > 0f && p.sharpen > 0f)          // HD Boost detail
        // easing: halfway is between, ends exact
        val a = AdjustParams(brightness = 0f); val b = AdjustParams(brightness = 20f)
        assertEquals(10f, AiEnhance.ease(a, b, 0.5f).brightness, 0.01f); assertEquals(20f, AiEnhance.ease(a, b, 1f).brightness, 0f)
        assertEquals(0f, AiEnhance.ease(a, b, 0f).brightness, 0f)
        assertEquals(10f, AiEnhance.scale(AdjustParams(brightness = 20f), 50).brightness, 0.01f)
        assertFalse(AiEnhance.perSceneAllowed(lowRam = true, totalMemMb = 8000, cores = 8))
        assertFalse(AiEnhance.perSceneAllowed(lowRam = false, totalMemMb = 2000, cores = 8))
        assertTrue(AiEnhance.perSceneAllowed(lowRam = false, totalMemMb = 4000, cores = 8))
    }

    @Test fun aiLayerAddsToManualInEffective() {
        val s = AdjustState(null, 80, AdjustParams(brightness = 10f), AiMode.SAME, 70, AdjustParams(brightness = 15f, sharpen = 10f))
        assertEquals(25f, s.effective().brightness, 0f); assertEquals(10f, s.effective().sharpen, 0f)
        assertFalse(s.isNeutral)
    }
}

/** The new panel at 360 dp: tabs, category chips, ORIGINAL, ⚙ Filter Manage, AI chips, HSL with 8 vertical bars. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2910AdjustPanelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun referenceLayoutWorksAt360dp() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        app.getSharedPreferences("smart_adjust", Context.MODE_PRIVATE).edit().clear().commit()
        lateinit var c: SmartAdjustController
        lateinit var player: ExoPlayer
        rule.setContent {
            player = remember { ExoPlayer.Builder(app).build() }
            c = rememberSmartAdjust(player) { null }
            Box(Modifier.fillMaxSize()) { SmartAdjustPanel(c, Modifier.align(Alignment.BottomCenter)) }
        }
        rule.runOnIdle { c.onItem(7L, 1920, 1080); c.open() }
        rule.waitForIdle()
        rule.onNodeWithTag("sa_tab_filter").assertIsDisplayed(); rule.onNodeWithTag("sa_tab_adjust").assertIsDisplayed()
        rule.onNodeWithTag("sa_original").assertIsDisplayed()
        // category chip jumps the strip; a new numbered look applies
        rule.onNodeWithTag("sa_cats").performScrollToNode(hasTestTag("sa_cat_Moss"))
        rule.onNodeWithTag("sa_cat_Moss").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("sa_preset_moss01").performClick(); rule.waitForIdle()
        assertEquals("moss01", c.state.filterId)
        rule.onNodeWithTag("sa_original").performClick(); rule.waitForIdle()
        assertEquals(null, c.state.filterId)
        // ⚙ at the end of the strip → Filter Manage: hide Moss, move Neon up
        rule.onNodeWithTag("sa_strip").performScrollToNode(hasTestTag("sa_manage"))
        rule.onNodeWithTag("sa_manage").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("sa_manage_dialog").assertIsDisplayed()
        rule.onNodeWithTag("sa_eye_Moss").performClick(); rule.waitForIdle()
        assertTrue("Moss" in c.hiddenCategories); assertFalse("Moss" in c.visibleCategories)
        rule.runOnIdle { c.moveCategory("Neon", -20) }
        assertEquals("Neon", c.categoryOrder.first())
        assertEquals("Neon", com.ghostsensei.drive.player.adjust.SmartAdjustStore(app).categoryOrder().first())
        rule.runOnIdle { c.resetCategories() }
        // Adjust tab: AI first, chips present; HSL shows 8 bars, each inside the screen width
        rule.runOnIdle { c.tab = 1 }; rule.waitForIdle()
        rule.onNodeWithTag("sa_tool_AI").performClick(); rule.waitForIdle()
        assertEquals(AdjustTool.AI, c.tool)
        rule.onNodeWithTag("sa_ai_OFF").assertIsDisplayed(); rule.onNodeWithTag("sa_ai_SAME").assertIsDisplayed(); rule.onNodeWithTag("sa_ai_PER_SCENE").assertIsDisplayed()
        rule.onNodeWithTag("sa_tools").performScrollToNode(hasTestTag("sa_tool_HSL"))
        rule.onNodeWithTag("sa_tool_HSL").performClick(); rule.waitForIdle()
        for (i in 0 until 8) {
            val b = rule.onNodeWithTag("sa_hsl_bar_$i").assertIsDisplayed().getBoundsInRoot()
            assertTrue("bar $i inside 360dp", b.right <= 360.dp && b.left >= 0.dp)
        }
        rule.onNodeWithTag("sa_hsl_S").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("sa_hsl_bar_1").performTouchInput { swipeUp() }; rule.waitForIdle()
        assertTrue("orange saturation raised", c.state.manual.hslSat[1] > 0f)
        assertTrue(c.toolChanged(AdjustTool.HSL))
        rule.runOnIdle { player.release() }
    }
}
