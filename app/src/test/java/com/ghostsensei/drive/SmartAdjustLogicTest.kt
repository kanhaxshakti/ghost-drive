package com.ghostsensei.drive

import com.ghostsensei.drive.player.adjust.AdjustJson
import com.ghostsensei.drive.player.adjust.AdjustMath
import com.ghostsensei.drive.player.adjust.AdjustParams
import com.ghostsensei.drive.player.adjust.AdjustState
import com.ghostsensei.drive.player.adjust.AdjustTool
import com.ghostsensei.drive.player.adjust.AutoAdjust
import com.ghostsensei.drive.player.adjust.PresetMath
import com.ghostsensei.drive.player.adjust.Presets
import com.ghostsensei.drive.player.adjust.SubChannel
import com.ghostsensei.drive.player.adjust.ToolValues
import com.ghostsensei.drive.player.adjust.VideoCap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.9 Smart Adjust: parameter model, presets, auto, JSON — pure logic (the GPU part needs a phone). */
class SmartAdjustLogicTest {

    @Test fun presetsAreComplete() {
        assertTrue(Presets.ALL.size >= 48)   // v2.9.10: 16 categories × 3–6 looks
        assertEquals(Presets.ALL.size, Presets.ALL.map { it.id }.toSet().size)
        Presets.CATEGORIES.forEach { assertTrue("empty $it", Presets.inCategory(it).isNotEmpty()) }
        assertTrue(Presets.ALL.all { it.category in Presets.CATEGORIES })
        listOf("vivid", "cinematic", "warm", "cool", "bw", "vintage", "night", "anime").forEach { assertNotNull(it, Presets.byId(it)) }
    }

    @Test fun intensityInterpolatesFromNeutral() {
        val vivid = Presets.byId("vivid")!!.params
        assertEquals(AdjustParams.NEUTRAL, PresetMath.combine(vivid, 0, AdjustParams.NEUTRAL))
        val half = PresetMath.combine(vivid, 50, AdjustParams.NEUTRAL)
        assertEquals(vivid.saturation / 2f, half.saturation, 0.001f)
        assertEquals(vivid.contrast, PresetMath.combine(vivid, 100, AdjustParams.NEUTRAL).contrast, 0.001f)
    }

    @Test fun manualAddsOnTopAndClamps() {
        val bw = Presets.byId("bw")!!.params
        val s = AdjustState("bw", 100, AdjustParams(saturation = -50f, contrast = 100f))
        val e = s.effective()
        assertEquals(-100f, e.saturation, 0f)              // clamped
        assertEquals(100f, e.contrast, 0f)                 // 18 + 100 → 100
        assertTrue(bw.saturation == -100f)
    }

    @Test fun neutralState() {
        assertTrue(AdjustState.NEUTRAL.isNeutral)
        assertTrue(AdjustState("vivid", 0).isNeutral)
        assertFalse(AdjustState("vivid", 10).isNeutral)
        assertFalse(AdjustState(manual = AdjustParams(fade = 1f)).isNeutral)
    }

    @Test fun neutralMathIsIdentity() {
        val c = AdjustMath.coeffs(AdjustParams.NEUTRAL)
        for (v in listOf(0f, 0.2f, 0.5f, 0.8f, 1f)) {
            val px = AdjustMath.apply(floatArrayOf(v, v * 0.5f, 1f - v), c, 0.1f, 0.9f)
            assertEquals(v, px[0], 1e-4f); assertEquals(v * 0.5f, px[1], 1e-4f); assertEquals(1f - v, px[2], 1e-4f)
        }
    }

    @Test fun toolsMoveColoursTheRightWay() {
        fun run(p: AdjustParams, rgb: FloatArray) = AdjustMath.apply(rgb.copyOf(), AdjustMath.coeffs(p))
        assertTrue(run(AdjustParams(brightness = 50f), floatArrayOf(.4f, .4f, .4f))[0] > 0.4f)
        val warm = run(AdjustParams(temperature = 60f), floatArrayOf(.5f, .5f, .5f)); assertTrue(warm[0] > warm[2])
        val bw = run(AdjustParams(saturation = -100f), floatArrayOf(.9f, .2f, .1f)); assertEquals(bw[0], bw[1], 1e-4f); assertEquals(bw[1], bw[2], 1e-4f)
        val hi = run(AdjustParams(contrast = 80f), floatArrayOf(.8f, .8f, .8f)); assertTrue(hi[0] > 0.8f)
        val lo = run(AdjustParams(contrast = 80f), floatArrayOf(.2f, .2f, .2f)); assertTrue(lo[0] < 0.2f)
        val faded = run(AdjustParams(fade = 100f), floatArrayOf(0f, 0f, 0f)); assertTrue(faded[0] > 0.1f)
        val vig = AdjustMath.apply(floatArrayOf(.6f, .6f, .6f), AdjustMath.coeffs(AdjustParams(vignette = 100f)), 0f, 0f); assertTrue(vig[0] < 0.3f)
        val center = AdjustMath.apply(floatArrayOf(.6f, .6f, .6f), AdjustMath.coeffs(AdjustParams(vignette = 100f)), .5f, .5f); assertEquals(0.6f, center[0], 1e-4f)
        // HSL: boost red-band saturation, leave a pure blue alone
        val red = run(AdjustParams(hslSat = listOf(100f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)), floatArrayOf(.7f, .4f, .4f)); assertTrue(red[1] < 0.4f)
        val blue = run(AdjustParams(hslSat = listOf(100f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)), floatArrayOf(.2f, .2f, .8f)); assertEquals(0.2f, blue[0], 0.01f)
    }

    @Test fun toolValuesRoundTripAndActiveDots() {
        var p = AdjustParams.NEUTRAL
        p = ToolValues.set(p, AdjustTool.COLOR, 30f, SubChannel.TINT)
        p = ToolValues.set(p, AdjustTool.HSL, -40f, SubChannel.H, band = 4)
        p = ToolValues.set(p, AdjustTool.FADE, -20f)               // one-sided → clamped to 0
        p = ToolValues.set(p, AdjustTool.SHARPEN, 250f)            // → 100
        assertEquals(30f, ToolValues.get(p, AdjustTool.COLOR, SubChannel.TINT), 0f)
        assertEquals(0f, ToolValues.get(p, AdjustTool.COLOR, SubChannel.TEMP), 0f)
        assertEquals(-40f, ToolValues.get(p, AdjustTool.HSL, SubChannel.H, 4), 0f)
        assertEquals(0f, p.fade, 0f); assertEquals(100f, p.sharpen, 0f)
        assertTrue(p.isToolActive(AdjustTool.COLOR)); assertTrue(p.isToolActive(AdjustTool.HSL)); assertTrue(p.isToolActive(AdjustTool.SHARPEN))
        assertFalse(p.isToolActive(AdjustTool.BRIGHTNESS)); assertFalse(p.isToolActive(AdjustTool.AUTO))
    }

    private fun hist(vararg ranges: Pair<IntRange, Int>): IntArray {
        val h = IntArray(256); ranges.forEach { (r, n) -> r.forEach { h[it] += n } }; return h
    }

    @Test fun autoBrightensDarkFrames() {
        val a = AutoAdjust.fromHistogram(hist(5..90 to 100))
        assertTrue("brightness ${a.brightness}", a.brightness > 10f)
        assertTrue(a.shadows >= 0f)
    }

    @Test fun autoAddsContrastToFlatFrames() {
        val a = AutoAdjust.fromHistogram(hist(100..160 to 100))
        assertTrue("contrast ${a.contrast}", a.contrast > 30f)
        assertTrue(a.saturation in 0f..15f)
        assertEquals(0f, a.brightness, 8f)
    }

    @Test fun autoLeavesGoodAndBlackFramesAlone() {
        val good = AutoAdjust.fromHistogram(hist(8..247 to 100))
        assertEquals(0f, good.brightness, 3f); assertEquals(0f, good.contrast, 5f)
        assertEquals(AdjustParams.NEUTRAL, AutoAdjust.fromHistogram(hist(0..6 to 1000)))
        assertEquals(AdjustParams.NEUTRAL, AutoAdjust.fromHistogram(IntArray(256)))
    }

    @Test fun histogramFromPixels() {
        val px = IntArray(10) { 0xFF000000.toInt() } + IntArray(5) { 0xFFFFFFFF.toInt() }
        val h = AutoAdjust.histogram(px)
        assertEquals(10, h[0]); assertEquals(5, h[255])
    }

    @Test fun jsonRoundTrip() {
        val s = AdjustState("cinematic", 65, AdjustParams(brightness = 12.5f, tint = -7f, sharpen = 30f, hslLum = listOf(0f, 0f, 10f, 0f, 0f, -20f, 0f, 0f)))
        assertEquals(s, AdjustJson.decode(AdjustJson.encode(s)))
        assertEquals(AdjustState.NEUTRAL, AdjustJson.decode(AdjustJson.encode(AdjustState.NEUTRAL)))
    }

    @Test fun jsonIsTolerant() {
        assertNull(AdjustJson.decode(null)); assertNull(AdjustJson.decode("")); assertNull(AdjustJson.decode("not json")); assertNull(AdjustJson.decode("[1,2]"))
        val s = AdjustJson.decode("""{"filter":"gone_filter","intensity":500,"brightness":900,"future":{"x":1},"hslSat":[1,"a"]}""")!!
        assertNull(s.filterId)                  // unknown preset dropped
        assertEquals(100, s.intensity)          // clamped
        assertEquals(100f, s.manual.brightness, 0f)
        assertEquals(listOf(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), s.manual.hslSat)
    }

    @Test fun videoCapTo1080p() {
        assertNull(VideoCap.capSize(1920, 1080)); assertNull(VideoCap.capSize(1280, 720)); assertNull(VideoCap.capSize(0, 0))
        assertEquals(1920 to 1080, VideoCap.capSize(3840, 2160))
        assertEquals(1080 to 1920, VideoCap.capSize(2160, 3840))
        val (w, h) = VideoCap.capSize(2560, 1440)!!; assertEquals(1080, h); assertEquals(0, w % 2)
    }

    @Test fun thumbnailCpuPathKeepsSizeAndAlpha() {
        val src = IntArray(4 * 3) { 0x80336699.toInt() }
        val out = AdjustMath.applyArgb(src, 4, 3, Presets.byId("warm")!!.params)
        assertEquals(12, out.size)
        assertTrue(out.all { (it ushr 24) == 0x80 })
        assertTrue(((out[5] shr 16) and 0xFF) > 0x33)    // warmer → more red
    }
}
