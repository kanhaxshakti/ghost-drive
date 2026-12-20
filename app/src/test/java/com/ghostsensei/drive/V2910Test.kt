package com.ghostsensei.drive

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.player.PlayerTopBar
import com.ghostsensei.drive.player.ResumeChip
import com.ghostsensei.drive.player.TopBarAction
import com.ghostsensei.drive.player.TopBarLayout
import com.ghostsensei.drive.player.adjust.PausedRedraw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** v2.9.10: paused Smart Adjust redraw, player top bar on narrow screens, "Resumed from" chip. */
class V2910LogicTest {

    @Test fun pausedRedrawIsAlwaysARealSeekToTheSamePicture() {
        val r = PausedRedraw()
        // paused at 10 010 ms: first redraw must NOT be the same millisecond (Media3 ignores that seek)
        val t1 = r.nextTarget(isPlaying = false, ready = true, installed = true, positionMs = 10_010, durationMs = 60_000)!!
        assertNotEquals(10_010L, t1)
        // after that seek the player sits at t1; the next redraw goes back to the anchor — again a different ms
        val t2 = r.nextTarget(false, true, true, t1, 60_000)!!
        assertEquals(10_010L, t2)
        assertNotEquals(t1, t2)
        // many slider moves: never drifts away from the anchor (±1 ms)
        var pos = t2
        repeat(50) { pos = r.nextTarget(false, true, true, pos, 60_000)!!; assertTrue(pos in 10_009L..10_011L) }
    }

    @Test fun pausedRedrawOnlyWhenItCanAndShould() {
        val r = PausedRedraw()
        assertNull(r.nextTarget(isPlaying = true, ready = true, installed = true, positionMs = 5_000, durationMs = 60_000))
        assertNull(r.nextTarget(false, ready = false, installed = true, positionMs = 5_000, durationMs = 60_000))
        assertNull(r.nextTarget(false, true, installed = false, positionMs = 5_000, durationMs = 60_000))
        assertNull(r.nextTarget(false, true, true, positionMs = -1, durationMs = 60_000))
    }

    @Test fun pausedRedrawTakesFreshAnchorAfterSeekOrPlay() {
        val r = PausedRedraw()
        r.nextTarget(false, true, true, 1_000, 60_000)
        // user seeks to 30 s while paused → new anchor there
        val t = r.nextTarget(false, true, true, 30_000, 60_000)!!
        assertTrue(t in 29_999L..30_001L)
        // playing resets; the next pause anchors at the new spot
        assertNull(r.nextTarget(true, true, true, 31_000, 60_000))
        val u = r.nextTarget(false, true, true, 40_000, 60_000)!!
        assertTrue(u in 39_999L..40_001L)
    }

    @Test fun pausedRedrawAtTheVeryEndStaysInside() {
        val r = PausedRedraw()
        val t = r.nextTarget(false, true, true, 59_999, 60_000)!!
        assertTrue(t < 60_000L)
        assertNotEquals(59_999L, t)
        val z = PausedRedraw().nextTarget(false, true, true, 0, 0)!!   // unknown duration, position 0
        assertEquals(1L, z)
    }

    @Test fun topBarLayoutKeepsRoomForTheTitle() {
        val all = listOf("ai", "adjust", "audio", "subs", "pip", "more")
        // 360 dp phone (content 344 dp): Audio + PiP go to ⋮ More, the title keeps real width + the info line
        val w = 344
        assertTrue(TopBarLayout.compact(w))
        val shown = TopBarLayout.visibleIds(all, w)
        assertEquals(listOf("ai", "adjust", "subs", "more"), shown)
        assertTrue(TopBarLayout.titleWidthDp(w, shown.size) >= 100)
        assertTrue(TopBarLayout.showSubInfo(w, shown.size))
        // landscape (e.g. 780 dp): everything stays in the bar
        assertFalse(TopBarLayout.compact(780))
        assertEquals(all, TopBarLayout.visibleIds(all, 780))
        assertTrue(TopBarLayout.titleWidthDp(780, all.size) >= 300)
        // absurdly narrow: never negative, the second line is dropped
        assertEquals(0, TopBarLayout.titleWidthDp(120, 4))
        assertFalse(TopBarLayout.showSubInfo(120, 4))
    }

    @Test fun resumeChipRules() {
        assertEquals(5_000L, ResumeChip.AUTO_HIDE_MS)
        assertTrue(ResumeChip.TOP_OFFSET_DP >= 76)   // below the ~60 dp top bar with a gap
        assertTrue(ResumeChip.visible(false, 120_000, 120_500))
        assertFalse(ResumeChip.visible(true, 120_000, 120_500))   // PiP
        assertFalse(ResumeChip.visible(false, 0, 0))              // dismissed / nothing resumed
        assertFalse(ResumeChip.visible(false, 120_000, 127_000))  // played on past it
    }
}

/** v2.9.10: the player top bar lays out on a 360 dp portrait phone and in landscape — title one line, no overlap. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2910TopBarLayoutTest {
    @get:Rule val rule = createComposeRule()

    private fun actions() = listOf(
        TopBarAction("ai", Icons.Filled.AutoAwesome, "Ghost AI") {},
        TopBarAction("adjust", Icons.Filled.AutoFixHigh, "Smart Adjust") {},
        TopBarAction("audio", Icons.Filled.AudioFile, "Audio Track") {},
        TopBarAction("subs", Icons.Filled.Subtitles, "Subtitles") {},
        TopBarAction("pip", Icons.Filled.PictureInPictureAlt, "PiP") {},
        TopBarAction("more", Icons.Filled.MoreVert, "More") {},
    )

    private fun check(expectCompact: Boolean) {
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                PlayerTopBar(
                    title = "[Some Group] A very long video file name that would never fit on one line 1080p x265.mkv",
                    subInfo = "1920×1080 · 1.5x · CC: subtitle_file_name.srt",
                    onBack = {},
                    actions = actions(),
                )
            }
        }
        rule.waitForIdle()
        val title = rule.onNodeWithTag("player_title")
        title.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        title.fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        assertEquals("title must be ONE line", 1, layouts.first().lineCount)
        val tb = rule.onNodeWithTag("player_title_block").getBoundsInRoot()
        assertTrue("title has real width", (tb.right - tb.left) >= 90.dp)
        val icons = rule.onAllNodesWithTag("player_action_more").fetchSemanticsNodes() +
            listOf("ai", "adjust", "subs").flatMap { rule.onAllNodesWithTag("player_action_$it").fetchSemanticsNodes() }
        assertEquals(4, icons.size)
        val titleRect = title.fetchSemanticsNode().boundsInRoot
        icons.forEach { n -> assertFalse("title overlaps an icon", titleRect.overlaps(n.boundsInRoot)) }
        val audioShown = rule.onAllNodesWithTag("player_action_audio").fetchSemanticsNodes().isNotEmpty()
        val pipShown = rule.onAllNodesWithTag("player_action_pip").fetchSemanticsNodes().isNotEmpty()
        assertEquals(!expectCompact, audioShown)
        assertEquals(!expectCompact, pipShown)
    }

    @Test @Config(sdk = [34], qualifiers = "w360dp-h740dp-port-xxhdpi")
    fun portrait360() = check(expectCompact = true)

    @Test @Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xxhdpi")
    fun landscape() = check(expectCompact = false)

    private fun Rect.overlaps(o: Rect) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}
