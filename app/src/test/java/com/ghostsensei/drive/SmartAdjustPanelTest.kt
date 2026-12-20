package com.ghostsensei.drive

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.player.adjust.AdjustTool
import com.ghostsensei.drive.player.adjust.SmartAdjustController
import com.ghostsensei.drive.player.adjust.SmartAdjustOverlay
import com.ghostsensei.drive.player.adjust.SmartAdjustPanel
import com.ghostsensei.drive.player.adjust.SmartAdjustStore
import com.ghostsensei.drive.player.adjust.rememberSmartAdjust
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** v2.9.9 Smart Adjust: the panel renders, tabs/tools/filters drive the controller, looks persist (no GPU here). */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmartAdjustPanelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun panelDrivesControllerAndPersists() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        lateinit var c: SmartAdjustController
        lateinit var player: ExoPlayer
        rule.setContent {
            player = remember { ExoPlayer.Builder(app).build() }
            c = rememberSmartAdjust(player) { null }
            Box(Modifier.fillMaxSize()) {
                SmartAdjustPanel(c, Modifier.align(Alignment.BottomCenter))
                SmartAdjustOverlay(c, Modifier.align(Alignment.TopEnd))
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { c.onItem(42L, 3840, 2160); c.open() }
        rule.waitForIdle()
        assertTrue(c.panelOpen)
        assertTrue(c.engine.installed)            // effects set on the player (4K → 1080p cap)

        // Filter tab: category jump + pick a look
        rule.onNodeWithTag("sa_strip").performScrollToNode(hasText("Dusk")); rule.waitForIdle()
        rule.onNodeWithText("Dusk").performClick(); rule.waitForIdle()
        assertEquals("dusk", c.state.filterId)
        rule.onNodeWithTag("sa_cats").performScrollToNode(hasText("Film")); rule.waitForIdle()
        rule.onNodeWithText("Film").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("sa_strip").performScrollToNode(hasText("B&W")); rule.waitForIdle()
        rule.onNodeWithText("B&W").performClick(); rule.waitForIdle()
        assertEquals("bw", c.state.filterId)
        assertEquals(-100f, c.state.effective().saturation * 100f / c.state.intensity, 0.5f)

        // Adjust tab: pick a tool, move its value; the dot model follows
        rule.onNodeWithText("Adjust").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Contrast").performClick(); rule.waitForIdle()
        assertEquals(AdjustTool.CONTRAST, c.tool)
        rule.runOnIdle { c.setToolValue(40f) }
        assertEquals(40f, c.state.manual.contrast, 0f)
        assertTrue(c.state.manual.isToolActive(AdjustTool.CONTRAST))

        // compare never changes the saved look
        rule.runOnIdle { c.setCompareHeld(true) }; assertTrue(c.compare)
        rule.runOnIdle { c.setCompareHeld(false) }; assertFalse(c.compare)

        // ✓ saves as the global default
        rule.runOnIdle { c.done() }
        rule.waitForIdle()
        assertFalse(c.panelOpen)
        val (saved, remembered) = SmartAdjustStore(app).load(999L)
        assertFalse(remembered)
        assertEquals("bw", saved.filterId); assertEquals(40f, saved.manual.contrast, 0f)

        // "This video" keeps a separate look for message 42 only
        rule.runOnIdle { c.toggleRememberForVideo(); c.reset(); c.flush() }
        val (v42, r42) = SmartAdjustStore(app).load(42L)
        assertTrue(r42); assertNull(v42.filterId)
        assertEquals("bw", SmartAdjustStore(app).load(7L).first.filterId)
        rule.runOnIdle { player.release() }
    }
}
