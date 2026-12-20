package com.ghostsensei.drive.player.subs

import com.ghostsensei.drive.player.SubBgStyle
import com.ghostsensei.drive.player.SubtitleCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleLiveTest {
    private val cues = listOf(
        SubtitleCue(1_000, 2_000, "one"),
        SubtitleCue(3_000, 4_000, "two"),
        SubtitleCue(10_000, 12_000, "three"),
    )

    @Test fun offsetShiftsBothWays() {
        assertEquals("one", SubTiming.activeText(cues, 1_500, 0))
        // +2 s: "one" now shows from 3.0 to 4.0
        assertEquals("", SubTiming.activeText(cues, 1_500, 2_000))
        assertEquals("one", SubTiming.activeText(cues, 3_500, 2_000))
        // −1 s: "two" shows from 2.0
        assertEquals("two", SubTiming.activeText(cues, 2_500, -1_000))
    }

    @Test fun speedScalesFileTime() {
        // speed 1.1: file time = video × 1.1, so "three" (10 s) shows at ≈9.09 s
        assertEquals("three", SubTiming.activeText(cues, 9_200, 0, 1.1f))
        assertEquals("", SubTiming.activeText(cues, 8_900, 0, 1.1f))
        assertEquals(9_091L, SubTiming.videoTimeMs(10_000, 0, 1.1f))
        // round trip
        val v = SubTiming.videoTimeMs(10_000, 500, 0.95f)
        assertEquals(10_000L, SubTiming.fileTimeMs(v, 500, 0.95f))
    }

    @Test fun speedIsClampedAndStepped() {
        assertEquals(1.1f, SubTiming.clampSpeed(5f), 0f)
        assertEquals(0.9f, SubTiming.clampSpeed(0.1f), 0f)
        assertEquals(1.005f, SubTiming.stepSpeed(1f, 1), 0.0001f)
        assertEquals("1.000x", SubTiming.speedLabel(1f))
    }

    @Test fun seekTargetAndCueIndex() {
        assertEquals(5_000L, SubTiming.seekTargetMs(cues[1], 2_000))
        assertEquals(1, SubTiming.cueIndexAt(cues, 5_500, 2_000))
        assertEquals(-1, SubTiming.cueIndexAt(cues, 500, 0))
    }

    @Test fun embeddedRendererPosition() {
        // +offset → renderer sees an earlier time → line shows later
        assertEquals(8_000_000L, SubTiming.rendererPositionUs(10_000_000L, 2_000_000L))
        assertEquals(11_000_000L, SubTiming.rendererPositionUs(10_000_000L, -1_000_000L))
    }

    @Test fun shiftedCopy() {
        val s = SubTiming.shifted(cues, -1_500)
        assertEquals(0L, s[0].startMs) // clamped at 0
        assertEquals(1_500L, s[1].startMs)
    }

    @Test fun styleMapping() {
        val st = SubStyle()
        assertEquals(SubBgStyle.BOX, st.withPreset(SubBgStyle.BOX).preset())
        assertEquals(SubBgStyle.SHADOW, st.withPreset(SubBgStyle.SHADOW).preset())
        assertEquals(SubBgStyle.NONE, st.withPreset(SubBgStyle.NONE).preset())
        assertEquals(SubBgStyle.OUTLINE, st.withPreset(SubBgStyle.OUTLINE).preset())
        assertNull(st.copy(bgOn = true, borderOn = true).preset())
        assertEquals(30f, st.copy(sizeSp = 20f, scalePct = 150).effectiveSizeSp(), 0.001f)
        assertEquals(9f, st.copy(sizeSp = 12f, scalePct = 50).effectiveSizeSp(pip = true), 0.001f)
        val legacy = SubStyle.fromLegacy(27f, 0xFFFFEB3B.toInt(), "BOX", 400f)
        assertTrue(legacy.bgOn); assertEquals(27f, legacy.sizeSp, 0f); assertEquals(SubStyle.MARGIN_MAX, legacy.bottomMarginDp, 0f)
    }

    @Test fun styleCodecRoundTrip() {
        val st = SubStyle(align = SubAlign.LEFT, bottomMarginDp = 42.5f, fitToVideo = false, font = SubFont.SERIF, sizeSp = 27f,
            scalePct = 130, color = 0xFF00E5FF.toInt(), bold = true, bgOn = true, bgColor = 0x80112233.toInt(), borderOn = false,
            borderColor = 0xFF223344.toInt(), borderWidth = 3.5f, shadowOn = true, shadowColor = 0xFF010203.toInt(),
            letterSpacing = 0.1f, lineSpacing = 1.4f, opacity = 0.8f)
        assertEquals(st, SubStyle.decode(st.encode()))
        assertNull(SubStyle.decode("garbage"))
        assertEquals(SubStyle.SIZE_MAX, SubStyle.decode("v=1;sz=999")!!.sizeSp, 0f)
    }

    private class MapKv : SubKv {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value }
    }

    @Test fun storeRoundTripPerVideoAndGlobal() {
        val kv = MapKv()
        val store = SubtitleStore(kv) { SubStyle(sizeSp = 33f) }
        assertEquals(33f, store.defaultStyle.sizeSp, 0f) // legacy carried over until something is saved
        store.defaultStyle = SubStyle(sizeSp = 25f, color = 0xFFFFEB3B.toInt())
        assertEquals(25f, SubtitleStore(kv).defaultStyle.sizeSp, 0f)
        store.saveVideo(42L, VideoSubState(offsetMs = -1_300, speed = 1.04f, enabled = false))
        val back = SubtitleStore(kv).video(42L)
        assertEquals(-1_300L, back.offsetMs); assertEquals(1.04f, back.speed, 0.0001f)
        assertEquals(false, back.enabled)
        // v2.9.15: an old saved AI-subtitle path (";a=…") is ignored and never comes back
        assertEquals(VideoSubState(offsetMs = 500), VideoSubState.decode("o=500;s=1.0;e=1;a=/data/subs/auto_1_x.srt"))
        assertEquals(false, VideoSubState.decode("o=500;s=1.0;e=1;a=/x.srt")!!.encode().contains("a="))
        assertEquals(VideoSubState(), store.video(7L))
        // a default state removes the entry
        store.saveVideo(42L, VideoSubState())
        assertNull(kv.m["v.42"])
    }

    @Test fun storeKeepsAtMostMaxVideos() {
        val kv = MapKv()
        val store = SubtitleStore(kv)
        for (i in 1..(SubtitleStore.MAX_VIDEOS + 5)) store.saveVideo(i.toLong(), VideoSubState(offsetMs = 100))
        assertNull(kv.m["v.1"])
        assertEquals(100L, store.video((SubtitleStore.MAX_VIDEOS + 5).toLong()).offsetMs)
    }

    @Test fun layoutAt360dp() {
        // 360 × 640 dp portrait area (density 1), 16:9 video: picture 360 × 202.5, gap below = 218.75
        assertEquals(218.75f, SubLayout.pictureBottomGapPx(360f, 640f, 16f / 9f), 0.01f)
        assertEquals(0f, SubLayout.pictureSideGapPx(360f, 640f, 16f / 9f), 0.01f)
        // landscape 640 × 360 with a 4:3 video: side bars of 80
        assertEquals(80f, SubLayout.pictureSideGapPx(640f, 360f, 4f / 3f), 0.01f)
        assertEquals(0f, SubLayout.pictureBottomGapPx(640f, 360f, 4f / 3f), 0.01f)
        // drag up 30 px at density 3 = +10 dp, clamped to 0..150
        assertEquals(34f, SubLayout.dragMargin(24f, -30f, 3f), 0.001f)
        assertEquals(SubStyle.MARGIN_MAX, SubLayout.dragMargin(140f, -300f, 1f), 0f)
        assertEquals(0f, SubLayout.dragMargin(5f, 300f, 1f), 0f)
    }
}
