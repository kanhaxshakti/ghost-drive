package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import com.ghostsensei.drive.ui.v3.ThemeLibrary
import com.ghostsensei.drive.ui.v3.ThemeV3Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * v2.9.15 Themes screen end to end (free user, then Premium): built-in theme Download → Apply, Downloaded tab shows
 * only downloads, Favourites, Delete → back to Download, Premium theme locked for free users, Effects locked,
 * Fonts and Find bots screens. Shots for root QC only when -Dgd.shots=<dir> is set.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2915ThemeScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    @After fun clear() {
        val a = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { ThemeV3Prefs.setTheme(a, null) }; runCatching { Graph.prefs.setStoreTheme(null) }
        ThemeV3Prefs.resetForTest(); ThemeLibrary.resetForTest()
        com.ghostsensei.drive.ui.v3.sharedThemeTransitions = true
    }

    private fun shot(name: String) {
        val d = dir ?: return
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { e -> System.err.println("DRAW FAILED $name: $e\n" + e.stackTrace.take(14).joinToString("\n")); rule.onRoot().captureToImage().asAndroidBitmap() }
            val out = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            File(d, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    private fun idle() { rule.mainClock.advanceTimeBy(600); rule.waitForIdle() }
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun open(screen: @androidx.compose.runtime.Composable () -> Unit) {
        com.ghostsensei.drive.ui.v3.sharedThemeTransitions = dir == null   // software canvas can't draw shared layers
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface { screen() } } } }
        idle()
    }

    @Test fun detailBackRetainsOriginAndDialogBackDoesNotExitPicker() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        ThemeV3Prefs.resetForTest(); ThemeLibrary.resetForTest()
        var routeBack: (() -> Unit)? = null
        var exited = false
        ThemeV3Prefs.load(app)
        ThemeV3Prefs.setMotion(app,com.ghostsensei.drive.ui.v3.MotionV3.OFF)
        open { com.ghostsensei.drive.ui.v3.ThemePickerV3Screen(
            onBack = { exited = true }, registerDialogBack = { routeBack = it }) }
        rule.onNodeWithTag("theme_picker_v3").performScrollToNode(hasTestTag("theme_card_neon-rain"))
        val origin = rule.onNodeWithTag("theme_card_neon-rain").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("theme_card_neon-rain").performClick(); idle()
        assertTrue(has("theme_detail"))
        // DialogWindow's onDismissRequest must use the same inner route as Android Back.
        rule.runOnUiThread { requireNotNull(routeBack).invoke() }; idle()
        assertTrue(!exited && has("theme_picker_v3"))
        assertEquals(origin, rule.onNodeWithTag("theme_card_neon-rain").fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithTag("theme_card_neon-rain").performClick(); idle()
        rule.onNodeWithContentDescription("Back").performClick(); idle()
        assertTrue(!exited && has("theme_picker_v3"))
        assertEquals(origin, rule.onNodeWithTag("theme_card_neon-rain").fetchSemanticsNode().boundsInRoot)
        shot("theme_back_origin_retained.png")
        ThemeV3Prefs.setMotion(app,com.ghostsensei.drive.ui.v3.MotionV3.FULL)
    }

    @Test fun freeUserFlow() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        ThemeV3Prefs.resetForTest(); ThemeLibrary.resetForTest()
        // Reset hooks forget flows, not persisted preferences. Seed the state this scenario needs.
        ThemeV3Prefs.load(app)
        ThemeV3Prefs.setBuddy(app, true)
        com.ghostsensei.drive.ui.MotionSettings.load(app)
        com.ghostsensei.drive.ui.MotionSettings.set(app, speed = com.ghostsensei.drive.ui.AnimSpeed.OFF)
        open { com.ghostsensei.drive.ui.v3.ThemePickerV3Screen(onBack = {}) }
        shot("themes_all.png")
        assertNoPremium()
        // nothing downloaded yet: the Downloaded tab is empty (built-ins are NOT "Downloaded")
        rule.onNodeWithTag("filter_downloaded").performClick(); idle()
        assertTrue(has("themes_empty")); shot("themes_downloaded_empty.png")
        rule.onNodeWithTag("filter_all").performClick(); idle()
        // v2.9.16: effects are free for everyone — no lock, no dialog
        rule.onNodeWithTag("effects_card").performClick(); idle()
        shot("themes_effects_all_free.png")
        assertNoPremium()
        rule.onNodeWithTag("buddy_switch").assertIsOn().performClick(); idle()
        rule.onNodeWithTag("buddy_switch").assertIsOff()
        assertTrue(!has("premium_dialog")); assertEquals(false, ThemeV3Prefs.buddy.value)
        // Themes uses Appearance's shared speed/style controller, not the removed legacy CALM controls.
        rule.onNodeWithTag("anim_speed_SLOW").performClick(); idle()
        rule.onNodeWithTag("anim_speed_SLOW").assertIsSelected()
        assertEquals(com.ghostsensei.drive.ui.AnimSpeed.SLOW, com.ghostsensei.drive.ui.MotionSettings.now.speed)
        assertEquals(com.ghostsensei.drive.ui.v3.MotionV3.FULL, ThemeV3Prefs.motion.value)
        rule.onNodeWithTag("buddy_switch").performClick(); idle()
        assertTrue(ThemeV3Prefs.buddy.value)
        rule.onNodeWithTag("anim_speed_OFF").performClick(); idle()
        rule.onNodeWithTag("anim_speed_OFF").assertIsSelected()
        assertEquals(com.ghostsensei.drive.ui.AnimSpeed.OFF, com.ghostsensei.drive.ui.MotionSettings.now.speed)
        assertEquals(com.ghostsensei.drive.ui.v3.MotionV3.OFF, ThemeV3Prefs.motion.value)
        rule.onNodeWithTag("effects_card").performClick(); idle()
        // a free theme: Download → Apply → Applied
        rule.onNodeWithTag("theme_picker_v3").performScrollToNode(hasTestTag("theme_card_neon-rain"))
        rule.onNodeWithTag("theme_card_neon-rain").performClick(); idle()
        shot("detail_neon-rain.png")
        rule.onNodeWithTag("theme_carousel").performTouchInput { swipeLeft() }; idle()
        rule.onNodeWithTag("theme_carousel").performTouchInput { swipeLeft() }; idle()
        shot("detail_neon-rain_player.png")
        rule.onNodeWithTag("fav_btn").performClick(); idle()
        rule.onNodeWithTag("download_btn").performClick()
        rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
        if (has("downloading_btn")) shot("detail_downloading.png")
        rule.waitUntil(15_000) { has("apply_btn") }
        rule.onNodeWithTag("apply_btn").performClick(); idle()
        assertEquals("neon-rain", ThemeV3Prefs.themeId.value)
        assertTrue(has("applied_btn")); shot("detail_applied.png")
        // v2.9.16: a 3D theme (Premium in 2.9.15) is a normal free Download
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; idle()
        rule.onNodeWithTag("theme_picker_v3").performScrollToNode(hasTestTag("theme_card_3d-solar"))
        shot("themes_3d_no_crown.png"); assertNoPremium()
        rule.onNodeWithTag("theme_card_3d-solar").performClick(); idle()
        assertTrue(has("download_btn") && !has("premium_btn")); assertNoPremium(); shot("detail_3d-solar_free.png")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; idle()
        // a second free theme downloaded → Downloaded (2) shows exactly those two
        rule.onNodeWithTag("theme_picker_v3").performScrollToNode(hasTestTag("theme_card_ghost-candy"))
        rule.onNodeWithTag("theme_card_ghost-candy").performClick(); idle()
        rule.onNodeWithTag("download_btn").performClick(); rule.waitUntil(15_000) { has("apply_btn") }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; idle()
        assertEquals(setOf("neon-rain", "ghost-candy"), ThemeLibrary.installed.value)
        rule.onNodeWithTag("theme_picker_v3").performScrollToNode(hasTestTag("filter_downloaded"))
        rule.onNodeWithTag("filter_downloaded").performClick(); idle()
        assertTrue(has("theme_card_neon-rain") && has("theme_card_ghost-candy") && !has("theme_card_neon-synth") && !has("theme_card_original"))
        shot("themes_downloaded_2.png")
        rule.onNodeWithTag("filter_favourites").performClick(); idle()
        assertTrue(has("theme_card_neon-rain") && !has("theme_card_ghost-candy"))
        shot("themes_favourites.png")
        // Delete (not the applied one) → back to Download
        rule.onNodeWithTag("filter_downloaded").performClick(); idle()
        rule.onNodeWithTag("theme_card_ghost-candy").performClick(); idle()
        rule.onNodeWithTag("delete_btn").performClick(); idle()
        assertTrue(has("download_btn")); assertEquals(setOf("neon-rain"), ThemeLibrary.installed.value)
        assertTrue(ThemeLibrary.packFile(app, "neon-rain").isFile && !ThemeLibrary.packFile(app, "ghost-candy").exists())
    }

    @Test fun fontsAndFindScreens() {
        com.ghostsensei.drive.data.AppFonts.resetForTest()
        open { com.ghostsensei.drive.ui.v3.FontPickerScreen(onBack = {}) }
        assertNoPremium()
        shot("fonts.png")
        rule.onNodeWithTag("font_poppins").performClick()
        val online = runCatching { rule.waitUntil(20_000) { has("font_sample_hi") } }.isSuccess
        idle(); shot("fonts_poppins_preview.png")
        if (online) {
            rule.onNodeWithTag("font_download").performClick()
            rule.waitUntil(30_000) { has("font_apply") }
            rule.onNodeWithTag("font_apply").performClick(); idle()
            assertEquals("poppins", com.ghostsensei.drive.data.AppFonts.applied.value)
            assertTrue(com.ghostsensei.drive.data.AppFonts.family.value != null)
            shot("fonts_poppins_applied.png")
            com.ghostsensei.drive.data.AppFonts.setApplied(ApplicationProvider.getApplicationContext(), com.ghostsensei.drive.data.AppFonts.DEFAULT)
        } else System.err.println("font site not reachable: download part skipped")
        rule.onNodeWithTag("font_kalam").performClick(); idle()
        assertTrue(!has("font_premium")); assertNoPremium(); shot("fonts_kalam_free.png")
        com.ghostsensei.drive.data.AppFonts.resetForTest()
    }

    /** No "Premium" word and no crown anywhere on the screen (v2.9.16). */
    private fun assertNoPremium() {
        val p = rule.onAllNodes(androidx.compose.ui.test.hasText("Premium", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().size
        val c = rule.onAllNodes(androidx.compose.ui.test.hasText("👑", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("Premium text on screen: $p, crowns: $c", p == 0 && c == 0)
    }

    /** v2.9.16: the polished 2x animation (everyone) — three fixed frames of the sweep over a stand-in video picture. */
    @Test fun player2xAnimationFrames() {
        for ((i, phase) in listOf(0.05f, 0.38f, 0.71f).withIndex()) {
            open {
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF203A43), Color(0xFF0F2027), Color(0xFF2C5364)))
                    )
                ) {
                    androidx.compose.material3.Text("▶ video", color = Color(0x55FFFFFF), fontSize = androidx.compose.ui.unit.TextUnit(40f, androidx.compose.ui.unit.TextUnitType.Sp),
                        modifier = Modifier.align(Alignment.Center))
                    com.ghostsensei.drive.player.FastForwardHud(visible = true, previewPhase = phase)
                }
            }
            assertTrue(has("ff_hud") && has("ff_label")); assertNoPremium()
            shot("player_2x_anim_${i + 1}.png")
        }
    }
}
