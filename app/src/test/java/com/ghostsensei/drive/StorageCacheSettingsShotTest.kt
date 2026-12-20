package com.ghostsensei.drive

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v2.9.46 (main's review): the REAL Storage settings page with the cache-clear section - presets, the
 * "Custom..." entry, a saved custom value shown on the row, and the custom seconds/minutes dialog itself.
 * Saves shots when -Dgd.shots=<dir> is set (CI uploads them as the ui-shots artifact).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StorageCacheSettingsShotTest {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(dir: File?, name: String) {
        if (dir == null) return
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
            File(dir, name).outputStream().use { Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    private fun page(vm: DriveViewModel) {
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                    AppRootSurface {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            com.ghostsensei.drive.ui.settings.StoragePage(vm)
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test fun storageCacheClearSectionShowsCustomEntryAndDialog() {
        val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", android.content.Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        val vm = DriveViewModel(app)
        // A saved custom value (90 s) must be visible on the row, proving arbitrary durations survive.
        Graph.prefs.setCacheClearAfterSec(90)
        page(vm)
        rule.onNodeWithText("Clear watched-video cache after", substring = true).assertExists()
        rule.onNodeWithText("Custom: 1 min 30 sec", substring = true).assertExists()
        shot(dir, "settings_storage_cache_custom_value.png")
        // Open the row: presets + the "Custom..." entry.
        rule.onNodeWithText("Clear watched-video cache after", substring = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Custom...", substring = true).assertExists()
        shot(dir, "settings_storage_cache_choices.png")
        // The custom seconds/minutes dialog itself: rendered DIRECTLY, because a dialog holding a text field
        // never goes idle under Robolectric (Espresso would hang - QaSweepTest skips those dialogs the same way).
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                    AppRootSurface { com.ghostsensei.drive.ui.settings.CacheClearCustomDialog(90, onDismiss = {}, onSave = {}) }
                }
            }
        }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(500)
        shot(dir, "settings_storage_cache_custom_dialog.png")
        Graph.prefs.setCacheClearAfterSec(60)   // leave the default behind for the next test class
    }
}
