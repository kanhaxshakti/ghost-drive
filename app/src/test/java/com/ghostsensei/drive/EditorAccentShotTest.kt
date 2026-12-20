package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.edit.photo.FilterPanel
import com.ghostsensei.drive.edit.photo.PhotoEditState
import com.ghostsensei.drive.edit.photo.PhotoFilter
import com.ghostsensei.drive.ui.theme.GhostTheme
import com.ghostsensei.drive.ui.theme.ThemeColors
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * v2.9.50 visual evidence (Shakti, Nov 20): the photo editor's selected accents (filter name, selected
 * tile border, chips) follow the user's chosen theme accent instead of the hardcoded violet. The panel is
 * rendered under accent 0 (Ghost violet) and accent 1 (Electric blue); the check counts pixels that match
 * the EXPECTED primary of each scheme (derived from ThemeColors.scheme itself), so a render that stays
 * violet under accent 1 fails instead of passing on a blind "something changed" diff.
 * Shots only when GD_SHOTS=<dir> is set; never fails on capture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorAccentShotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        val dir = System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val v = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
                ?: rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    private fun renderPanel() {
        val thumb = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF806040.toInt()) }
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(ThemeMode.DARK, animatedBackdrop = false) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101018))) {
                        FilterPanel(
                            st = PhotoEditState(filter = PhotoFilter.VIVID),
                            thumb = thumb,
                            onLive = {},
                            onCommit = {},
                            onDone = {},
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        Thread.sleep(800); rule.waitForIdle()
    }

    private fun rootPixels(): IntArray {
        // captureToImage() hangs in this project's Robolectric setup (ComposeTimeoutException);
        // the proven path here is drawing the decorView, same as shot().
        val v = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
            ?: rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return px
    }

    /** Count of pixels within [tol] per channel of [argb]. */
    private fun countNear(px: IntArray, argb: Int, tol: Int): Int {
        val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        var n = 0
        for (c in px) {
            if (kotlin.math.abs(((c shr 16) and 0xFF) - r) <= tol &&
                kotlin.math.abs(((c shr 8) and 0xFF) - g) <= tol &&
                kotlin.math.abs((c and 0xFF) - b) <= tol) n++
        }
        return n
    }

    @Test fun filterPanelFollowsChosenAccent() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        Graph.init(app)
        // Expected rendered primaries straight from the same function the theme uses (dark scheme).
        val primary0 = ThemeColors.scheme(true, false, 0, null, null, false).primary.toArgb()
        val primary1 = ThemeColors.scheme(true, false, 1, null, null, false).primary.toArgb()
        assertTrue("accent 0 and 1 primaries must differ for this test to mean anything", primary0 != primary1)

        Graph.prefs.setAccent(0)
        renderPanel()
        val violet = rootPixels()
        shot("editor_accent0_violet")

        Graph.prefs.setAccent(1)
        renderPanel()
        val blue = rootPixels()
        shot("editor_accent1_blue")

        val violetHits0 = countNear(violet, primary0, 24)
        val blueHits0 = countNear(violet, primary1, 24)
        val violetHits1 = countNear(blue, primary0, 24)
        val blueHits1 = countNear(blue, primary1, 24)
        // The accented bits (selected-tile border, selected label, chips) are a small part of the frame;
        // a few hundred matching pixels is well below their real footprint but far above render noise.
        assertTrue("accent 0 render must show the Ghost-violet primary (found $violetHits0 px)", violetHits0 > 300)
        assertTrue("accent 1 render must show the Electric-blue primary (found $blueHits1 px)", blueHits1 > 300)
        assertTrue(
            "accent 1 render must NOT keep the violet accent (violet $violetHits1 px vs blue $blueHits1 px)",
            violetHits1 < blueHits1 / 2,
        )
        assertTrue(
            "accent 0 render must NOT show the blue accent (blue $blueHits0 px vs violet $violetHits0 px)",
            blueHits0 < violetHits0 / 2,
        )
    }
}
