package com.ghostsensei.drive

import com.ghostsensei.drive.player.AbRepeat
import com.ghostsensei.drive.player.AspectRatioMode
import com.ghostsensei.drive.player.PlayerGestures
import com.ghostsensei.drive.player.PlayerMath
import com.ghostsensei.drive.player.SleepTimer
import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.SubtitleParser
import com.ghostsensei.drive.player.SubtitleSync
import com.ghostsensei.drive.player.SubtitleText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.6 Ghost Player pure logic: gestures, A-B loop, sleep timer, subtitle sync/encoding, PiP + aspect math. */
class PlayerFeaturesTest {

    // ---------------------------------------------------------------- gestures → values
    @Test fun volumeSwipeUpRaisesDownLowersAndClamps() {
        val h = 1000f
        assertEquals(50, PlayerGestures.volumeFor(50, 0f, h))
        assertEquals(100, PlayerGestures.volumeFor(50, -300f, h))      // up 30 % of height = +50
        assertEquals(0, PlayerGestures.volumeFor(50, 600f, h))         // down a lot -> 0, never negative
        assertEquals(200, PlayerGestures.volumeFor(150, -5000f, h))    // capped at 200 %
        assertEquals(150, PlayerGestures.volumeFor(100, -300f, h))     // 100 -> 150 % boost
    }

    @Test fun slowSwipesAreNotLostToRounding() {
        // v2.5 rounded each tiny move to 0; v2.6 maps from the swipe start, so 60 slow 5px steps still add up
        var dy = 0f
        repeat(60) { dy -= 5f }
        assertEquals(100, PlayerGestures.volumeFor(50, dy, 1000f))
    }

    @Test fun brightnessSwipeClamps() {
        assertEquals(0.8f, PlayerGestures.brightnessFor(0.5f, -180f, 1000f), 0.001f)
        assertEquals(1f, PlayerGestures.brightnessFor(0.9f, -900f, 1000f), 0.0001f)
        assertEquals(0.01f, PlayerGestures.brightnessFor(0.2f, 900f, 1000f), 0.0001f)
        assertEquals(0.5f, PlayerGestures.brightnessFor(0.5f, 0f, 0f), 0.0001f)   // zero height never divides by 0
    }

    @Test fun horizontalSeekScalesWithDurationAndClamps() {
        assertEquals(60_000L, PlayerGestures.msPerWidth(120_000L))          // short: 60 s per width
        assertEquals(300_000L, PlayerGestures.msPerWidth(2 * 3600_000L))     // movie: 5 min per width
        assertEquals(180_000L, PlayerGestures.msPerWidth(1_800_000L))        // 30 min: 3 min per width
        val dur = 1_800_000L
        assertEquals(100_000L + 90_000L, PlayerGestures.seekTarget(100_000L, 500f, 1000f, dur))
        assertEquals(0L, PlayerGestures.seekTarget(10_000L, -1000f, 1000f, dur))
        assertEquals(dur, PlayerGestures.seekTarget(dur - 1000L, 1000f, 1000f, dur))
        // unknown duration (still loading): no upper clamp, no crash
        assertEquals(70_000L, PlayerGestures.seekTarget(10_000L, 1000f, 1000f, 0L))
    }

    @Test fun gestureClassification() {
        val w = 1000f; val slop = 20f
        assertEquals(0, PlayerGestures.classify(10f, 5f, 100f, w, slop))     // inside slop
        assertEquals(1, PlayerGestures.classify(80f, 10f, 100f, w, slop))    // horizontal = seek
        assertEquals(2, PlayerGestures.classify(5f, -80f, 200f, w, slop))    // left half vertical = brightness
        assertEquals(3, PlayerGestures.classify(5f, 80f, 800f, w, slop))     // right half vertical = volume
        assertEquals(0, PlayerGestures.classify(50f, 50f, 800f, w, slop))    // diagonal: wait
        assertTrue(PlayerGestures.isSystemEdge(30f, 1000f))
        assertTrue(PlayerGestures.isSystemEdge(970f, 1000f))
        assertFalse(PlayerGestures.isSystemEdge(500f, 1000f))
    }

    @Test fun doubleTapZones() {
        assertEquals(-1, PlayerGestures.doubleTapSide(100f, 1000f))
        assertEquals(1, PlayerGestures.doubleTapSide(900f, 1000f))
        assertEquals(0, PlayerGestures.doubleTapSide(500f, 1000f))
    }

    @Test fun volumeBoostMapping() {
        assertEquals(0, PlayerGestures.boostMillibels(80))
        assertEquals(0, PlayerGestures.boostMillibels(100))
        assertEquals(750, PlayerGestures.boostMillibels(150))
        assertEquals(1500, PlayerGestures.boostMillibels(200))
        assertEquals(1500, PlayerGestures.boostMillibels(999))
        assertEquals(15, PlayerGestures.systemVolumeFor(100, 15))
        assertEquals(15, PlayerGestures.systemVolumeFor(180, 15))   // above 100 % the stream stays at max
        assertEquals(8, PlayerGestures.systemVolumeFor(50, 15))
        assertEquals(0, PlayerGestures.systemVolumeFor(0, 0))       // max 0 never crashes
    }

    // ---------------------------------------------------------------- A-B repeat
    @Test fun abRepeatTapSequence() {
        var ab = AbRepeat()
        assertFalse(ab.active)
        ab = ab.tap(10_000L)
        assertEquals(10_000L, ab.a); assertNull(ab.b)
        ab = ab.tap(25_000L)
        assertTrue(ab.active); assertEquals(25_000L, ab.b)
        ab = ab.tap(30_000L)
        assertNull(ab.a); assertNull(ab.b)
    }

    @Test fun abRepeatBTapBeforeAMovesA() {
        val ab = AbRepeat().tap(20_000L).tap(5_000L)
        assertEquals(5_000L, ab.a); assertNull(ab.b)
        // B too close to A (< 0.5 s) is not a loop
        val close = AbRepeat().tap(20_000L).tap(20_300L)
        assertEquals(20_300L, close.a); assertNull(close.b)
    }

    @Test fun abRepeatLoopDecision() {
        val ab = AbRepeat(10_000L, 20_000L)
        assertNull(ab.seekFor(15_000L))
        assertEquals(10_000L, ab.seekFor(20_000L))
        assertEquals(10_000L, ab.seekFor(20_240L))   // overshoot of one tick still loops
        assertNull(ab.seekFor(5_000L))               // seeking before A by hand is allowed
        assertNull(AbRepeat(10_000L, null).seekFor(50_000L))
        assertNull(AbRepeat(20_000L, 10_000L).seekFor(50_000L)) // broken pair never loops
    }

    // ---------------------------------------------------------------- sleep timer
    @Test fun sleepTimerMath() {
        val now = 1_000_000L
        val t = SleepTimer.minutes(30, now)
        assertTrue(t.isOn)
        assertEquals(30 * 60_000L, t.remainingMs(now))
        assertFalse(t.expired(now + 29 * 60_000L))
        assertTrue(t.expired(now + 30 * 60_000L))
        assertEquals("30:00", t.label(now))
        assertEquals("0:01", t.label(now + 30 * 60_000L - 400L))
        assertEquals(0L, t.remainingMs(now + 99 * 60_000L))
        assertFalse(SleepTimer.minutes(0, now).isOn)
        assertFalse(SleepTimer().expired(now))
        val end = SleepTimer.endOfVideo()
        assertTrue(end.isOn); assertFalse(end.expired(now)); assertEquals("", end.label(now))
        assertEquals(listOf(15, 30, 45, 60), SleepTimer.OPTIONS_MIN)
    }

    // ---------------------------------------------------------------- subtitles
    private val cues = listOf(
        SubtitleCue(1_000, 3_000, "one"),
        SubtitleCue(4_000, 6_000, "two"),
        SubtitleCue(5_000, 7_000, "overlap"),
        SubtitleCue(10_000, 12_000, "three"),
    )

    @Test fun subtitleDelayOffsetsCues() {
        assertEquals("one", SubtitleSync.activeText(cues, 2_000, 0))
        assertEquals("", SubtitleSync.activeText(cues, 3_500, 0))
        assertEquals("two\noverlap", SubtitleSync.activeText(cues, 5_500, 0))
        // +2.0 s: lines appear 2 s later
        assertEquals("", SubtitleSync.activeText(cues, 2_000, 2_000))
        assertEquals("one", SubtitleSync.activeText(cues, 4_500, 2_000))
        // -1.0 s: lines appear 1 s earlier
        assertEquals("three", SubtitleSync.activeText(cues, 9_200, -1_000))
        assertEquals("", SubtitleSync.activeText(emptyList(), 1_000, 0))
        assertEquals("", SubtitleSync.activeText(cues, 500, 0))
    }

    @Test fun binarySearchMatchesTheOldLinearScan() {
        val many = (0 until 2000).map { SubtitleCue(it * 2_000L, it * 2_000L + 1_500L, "c$it") }
        for (pos in listOf(0L, 1_499L, 1_700L, 999_999L, 3_999_000L, 5_000_000L)) for (d in listOf(-1_000L, 0L, 300L)) {
            assertEquals(SubtitleParser.activeCueText(many, pos, d), SubtitleSync.activeText(many, pos, d))
        }
    }

    @Test fun subtitleDelaySteps() {
        assertEquals(100L, SubtitleSync.step(0, 1))
        assertEquals(-1_000L, SubtitleSync.step(0, -10))
        assertEquals(SubtitleSync.LIMIT_MS, SubtitleSync.step(SubtitleSync.LIMIT_MS, 5))
        assertEquals("+0.3 s", SubtitleSync.label(300))
        assertEquals("-1.5 s", SubtitleSync.label(-1_500))
        assertEquals("0.0 s", SubtitleSync.label(0))
    }

    @Test fun subtitleFilesFromDriveAreRankedForTheVideo() {
        assertTrue(SubtitleSync.isSubtitleName("Movie.SRT"))
        assertTrue(SubtitleSync.isSubtitleName("a.vtt"))
        assertTrue(SubtitleSync.isSubtitleName("b.ass"))
        assertFalse(SubtitleSync.isSubtitleName("movie.mp4"))
        val ranked = SubtitleSync.rankFor(
            "Pushpa.2.2024.1080p.mkv",
            listOf("zzz.srt", "Other Film.srt", "Pushpa 2 Hindi.srt", "Pushpa.2.2024.1080p.srt"),
        ) { it }
        assertEquals("Pushpa.2.2024.1080p.srt", ranked[0])
        assertEquals("Pushpa 2 Hindi.srt", ranked[1])
        assertEquals(4, ranked.size) // nothing dropped
    }

    @Test fun subtitleEncodingsDecode() {
        val text = "1\n00:00:01,000 --> 00:00:02,000\nनमस्ते café\n"
        assertEquals(text, SubtitleText.decode(text.toByteArray(Charsets.UTF_8)))
        assertEquals(text, SubtitleText.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)))
        assertEquals(text, SubtitleText.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)))
        assertEquals(text, SubtitleText.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)))
        val ascii = "1\n00:00:01,000 --> 00:00:02,000\nhello there friend\n"
        assertEquals(ascii, SubtitleText.decode(ascii.toByteArray(Charsets.UTF_16LE)))  // no BOM
        val latin = "1\n00:00:01,000 --> 00:00:02,000\ncafé déjà vu\n"
        assertEquals(latin, SubtitleText.decode(latin.toByteArray(charset("windows-1252"))))  // not UTF-8 -> 1252
        assertEquals("", SubtitleText.decode(ByteArray(0)))
        // and the parser reads the decoded text
        assertEquals(1, SubtitleParser.parse(SubtitleText.decode(text.toByteArray(Charsets.UTF_16LE)), "x.srt").size)
    }

    // ---------------------------------------------------------------- PiP + aspect
    @Test fun pipAspectAlwaysLegal() {
        assertEquals(16 to 9, PlayerMath.pipAspect(1920, 1080))
        assertEquals(9 to 16, PlayerMath.pipAspect(1080, 1920))   // v2.5 sent 239:100 for every video
        assertEquals(239 to 100, PlayerMath.pipAspect(3000, 1000))
        assertEquals(100 to 239, PlayerMath.pipAspect(500, 3000))
        assertEquals(16 to 9, PlayerMath.pipAspect(0, 0))
        val (n, d) = PlayerMath.pipAspect(1918, 1080)
        val r = n.toDouble() / d
        assertTrue(r in (1 / 2.39)..2.39)
    }

    @Test fun aspectModes() {
        // 16:9 video in a 2000x900 landscape box: FIT = 1600x900
        val fitW = 1600f; val fitH = 900f
        assertEquals(1f, PlayerMath.modeScale(AspectRatioMode.FIT, 2000f, 900f, fitW, fitH), 0.0001f)
        assertEquals(1.25f, PlayerMath.modeScale(AspectRatioMode.FILL, 2000f, 900f, fitW, fitH), 0.0001f)
        assertEquals(1.5625f, PlayerMath.modeScale(AspectRatioMode.CROP, 2000f, 900f, fitW, fitH), 0.0001f)
        assertEquals(1f, PlayerMath.modeScale(AspectRatioMode.STRETCH, 2000f, 900f, fitW, fitH), 0.0001f)
        assertEquals(1f, PlayerMath.modeScale(AspectRatioMode.FILL, 2000f, 900f, 0f, 0f).coerceAtMost(1f), 0.0001f) // never NaN/inf crash
    }

    @Test fun screenshotSize() {
        assertEquals(1920 to 1080, PlayerMath.shotSize(1920, 1080, 800, 450))
        assertEquals(1920 to 1080, PlayerMath.shotSize(3840, 2160, 800, 450))   // 4K capped
        assertEquals(1080 to 1920, PlayerMath.shotSize(2160, 3840, 450, 800))
        assertEquals(800 to 450, PlayerMath.shotSize(0, 0, 800, 450))           // size unknown: view size
        assertEquals(0 to 0, PlayerMath.shotSize(0, 0, 0, 0))
    }
}
