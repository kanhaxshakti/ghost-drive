package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.player.PlayerPrefs
import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.subs.SubPage
import com.ghostsensei.drive.player.subs.SubStyle
import com.ghostsensei.drive.player.subs.SubtitleClock
import com.ghostsensei.drive.player.subs.SubtitleController
import com.ghostsensei.drive.player.subs.SubtitleOverlay
import com.ghostsensei.drive.player.subs.SubtitlePanel
import com.ghostsensei.drive.player.subs.SubtitleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v2.9.10 subtitle panel at 360 dp: nothing cut (colour row wraps), pages work, dragging the line moves the real position. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitlePanelLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Optional preview PNGs (GD_SUBSHOTS=<dir>, or the CI shots dir GD_SHOTS); never fails the test. */
    private fun shot(name: String) {
        val dir = System.getenv("GD_SUBSHOTS")?.takeIf { it.isNotBlank() }
            ?: System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    @Test fun panelFitsAt360dpAndControlsAreLive() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        val c = SubtitleController(SubtitleStore.of(app), PlayerPrefs(app), SubtitleClock())
        c.loadFor(7L)
        c.style = c.style.copy(sizeSp = 27f) // the size Kanha saw the cut-off colour row at
        val cues = listOf(SubtitleCue(0, 5_000, "Kya haal hai bhai?"), SubtitleCue(6_000, 9_000, "Sab badhiya."))
        rule.setContent {
            // Match the production measured-panel inset, not a stale fixed 300 dp panel height.
            val panelInset = remember { mutableStateOf(0.dp) }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                SubtitleOverlay(
                    text = "Kya haal hai bhai?", style = c.style, pip = false, bottomInset = panelInset.value,
                    pictureRatio = 16f / 9f, pictureScale = 1f, draggable = true,
                    onMarginChange = { m -> c.update { it.copy(bottomMarginDp = m) } },
                )
                SubtitlePanel(
                    c = c, onDone = {}, onHeightChanged = { panelInset.value = it }, sources = emptyList(), externalName = "movie.srt",
                    externalCues = cues, onOpenDrive = {}, onOpenPhone = {}, onRemoveExternal = {}, positionMs = 1_000,
                    onSeek = {}, modifier = Modifier.align(Alignment.BottomCenter).testTag("test_subtitle_panel"),
                )
            }
        }
        rule.waitForIdle()
        shot("subs_main_360dp")
        // every colour swatch is inside the 360 dp screen (the row wraps instead of being cut)
        for (i in SubStyle.SWATCHES.indices) {
            val node = rule.onNodeWithTag("sub_swatch_$i", useUnmergedTree = true)
            node.performScrollTo()
            val b = node.getUnclippedBoundsInRoot()
            assertTrue("swatch $i right=${b.right}", b.right.value <= 360f)
        }
        // sync is live in the controller (+0.1 s)
        rule.onAllNodesWithText("+")[0].performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(100L, c.offsetMs)
        // dragging the subtitle line up raises the real position
        val before = c.style.bottomMarginDp
        val preview = rule.onNodeWithText("Kya haal hai bhai?", useUnmergedTree = true)
        val previewBounds = preview.getUnclippedBoundsInRoot()
        val panelBounds = rule.onNodeWithTag("test_subtitle_panel").getUnclippedBoundsInRoot()
        assertTrue("Subtitle preview must be above the actual panel before a drag", previewBounds.bottom <= panelBounds.top)
        assertTrue("Subtitle preview must remain on screen", previewBounds.top.value >= 0f)
        shot("subs_preview_unobscured_before_drag")
        preview.performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue("margin ${c.style.bottomMarginDp} > $before", c.style.bottomMarginDp > before)
        // Customization page renders at 360 dp
        rule.runOnIdle { c.page = SubPage.CUSTOMIZE }
        rule.waitForIdle()
        shot("subs_customize_360dp")
        rule.onNodeWithText("Bottom margin").performScrollTo()
        rule.onNodeWithText("Fit subtitles into video size").performClick(); rule.waitForIdle()
        assertEquals(false, c.style.fitToVideo)
        rule.runOnIdle { c.page = SubPage.LINES }
        rule.waitForIdle()
        rule.onNodeWithText("Sab badhiya.").performScrollTo()
        shot("subs_lines_360dp")
    }
}
