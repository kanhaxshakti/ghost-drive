package com.ghostsensei.drive

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.legacyhud.LegacyFastForwardHud
import com.ghostsensei.drive.player.FastForwardHud
import com.ghostsensei.drive.player.external.ExternalPlayerActivity
import com.ghostsensei.drive.ui.theme.GhostTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private fun shotsDir(): File? = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

private fun save(bmp: Bitmap, name: String) {
    val d = shotsDir() ?: return
    File(d, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

/** v2.9.17: the 2x hold indicator floats over the video with NO dark pill behind it (animation unchanged). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2917FastForwardHudTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun render(bg: Color, legacy: Boolean): Bitmap {
        rule.mainClock.autoAdvance = false // the HUD animates forever; step the clock by hand
        rule.setContent {
            GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                Box(Modifier.fillMaxSize().background(bg)) {
                    if (legacy) LegacyFastForwardHud(visible = true, previewPhase = 0.4f)
                    else FastForwardHud(visible = true, previewPhase = 0.4f)
                }
            }
        }
        rule.mainClock.advanceTimeBy(600)
        var out: Bitmap? = null
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            out = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        return out!!
    }

    /** A spot inside where the old pill was, left of the "2x" text: pill colour before, video colour now. */
    private fun pillSpot(b: Bitmap): Int {
        val d = b.width / 411f // px per dp
        val x = (b.width / 2f - 70 * d).toInt()   // 5 dp inside the old pill's left end
        val y = (94 * d).toInt()                  // vertical middle of the old pill (56 + 15 + 23 dp)
        return b.getPixel(x, y)
    }
    private fun lum(c: Int) = (android.graphics.Color.red(c) * 0.3 + android.graphics.Color.green(c) * 0.59 + android.graphics.Color.blue(c) * 0.11)

    @Test fun afterOnBrightVideo_noBox() {
        val b = render(Color(0xFFF2F2F2), legacy = false); save(b, "hud_after_bright.png")
        assertTrue(rule.onAllNodes(hasTestTag("ff_label")).fetchSemanticsNodes().isNotEmpty())
        assertTrue("no dark pill behind 2x (lum ${lum(pillSpot(b))})", lum(pillSpot(b)) > 200)
    }

    @Test fun beforeOnBrightVideo_hadTheDarkPill() {
        val b = render(Color(0xFFF2F2F2), legacy = true); save(b, "hud_before_bright.png")
        assertTrue("2.9.16 drew a dark pill there (lum ${lum(pillSpot(b))})", lum(pillSpot(b)) < 80)
    }

    @Test fun afterOnDarkVideo() { save(render(Color(0xFF101418), legacy = false), "hud_after_dark.png") }
    @Test fun beforeOnDarkVideo() { save(render(Color(0xFF101418), legacy = true), "hud_before_dark.png") }
}

/**
 * v2.9.17 (Kanha 10:04 AM): gallery / file manager "Open with" → Ghost Player and → Ghost Pop-up must open the SAME full
 * player as inside Drive. Launches ExternalPlayerActivity with a real ACTION_VIEW intent for a video content:// Uri and checks
 * the full Ghost Player UI is there (top bar: Smart Adjust, Audio, Subtitles, PiP, More; More sheet: speed, A-B, bookmarks,
 * screenshot, sleep timer, aspect, display …) — PlayerScreen itself, not the old cut-down screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2917ExternalFullPlayerTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun hasAny(vararg s: String) = s.any { rule.onAllNodes(hasText(it, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun launch(component: String): ActivityScenario<ExternalPlayerActivity> {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        val uri = Uri.parse("content://com.android.providers.media.documents/document/video%3A1042")
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
            .setComponent(ComponentName(app.packageName, component))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return ActivityScenario.launch(i)
    }

    private fun shot(sc: ActivityScenario<ExternalPlayerActivity>, name: String) {
        if (shotsDir() == null) return
        sc.onActivity { a ->
            runCatching {
                val v = a.window.decorView
                val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
                save(Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true), name)
            }.onFailure { System.err.println("SHOT FAILED $name: $it") }
        }
    }

    private fun assertFullPlayer(sc: ActivityScenario<ExternalPlayerActivity>, prefix: String) {
        rule.waitForIdle()
        // the full player's top bar (same composable + tags as inside Drive)
        for (t in listOf("player_back", "player_title", "player_action_adjust", "player_action_subs", "player_action_more"))
            assertTrue("$prefix: missing $t", has(t))
        assertFalse("$prefix: Ghost AI is Drive-only", has("player_action_ai"))
        shot(sc, "${prefix}_player.png")
        rule.onAllNodes(hasTestTag("player_action_more"), useUnmergedTree = true)[0].performClick()
        rule.waitForIdle()
        assertTrue(hasAny("Speed", "स्पीड"))
        // on a portrait phone Audio + PiP sit in ⋮ More (same as inside Drive)
        assertTrue(hasAny("Audio track", "ऑडियो ट्रैक"))
        assertTrue(hasAny("Pop-up (PiP)", "Chhoti window (PiP)", "छोटी विंडो (PiP)"))
        assertTrue(hasAny("Bookmarks", "Bookmark", "बुकमार्क"))
        assertTrue(hasAny("Screenshot", "स्क्रीनशॉट"))
        assertTrue(hasAny("Sleep timer", "स्लीप टाइमर"))
        assertTrue(hasAny("Aspect ratio", "आस्पेक्ट रेशियो"))
        assertTrue(hasAny("Display", "डिस्प्ले"))
        assertTrue(hasAny("Gestures help", "Gestures kaise", "जेस्चर मदद"))
        assertTrue("save to Drive offered", hasAny("Save to Ghost Drive", "Ghost Drive mein save", "Ghost Drive में सेव"))
        assertFalse(hasAny("Add to playlist", "Playlist mein daalo"))
        shot(sc, "${prefix}_more_menu.png")
    }

    @Test fun openWithGhostPlayer_isTheFullPlayer() {
        val sc = launch("com.ghostsensei.drive.player.external.ExternalPlayerActivity")
        assertFullPlayer(sc, "external_fullscreen")
        sc.close()
    }

    @Test fun openWithGhostPopup_isTheFullPlayerToo() {
        val sc = launch("com.ghostsensei.drive.player.external.GhostPopupAlias")
        var popup = false
        sc.onActivity { popup = it.popupPending.value }
        assertTrue("Ghost Pop-up entry asks for the small window", popup)
        assertFullPlayer(sc, "external_popup")
        sc.close()
    }
}
