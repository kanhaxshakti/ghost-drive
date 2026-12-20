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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import java.io.File
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** English category/model UI keeps photo input available, without obsolete photo-index UI. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnglishSettingsShotTest {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(dir: File?, name: String) {
        if (dir == null) return
        runCatching {
            val v = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
                ?: rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
            File(dir, name).outputStream().use { Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    @After fun restoreLang() {
        Graph.prefs.setLang(AppLang.HINGLISH)
    }

    @Test fun aiPageIsRealEnglishInEnglishMode() {
        val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", android.content.Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        Graph.prefs.setLang(AppLang.ENGLISH)
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(ThemeMode.DARK) {
                    AppRootSurface {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            com.ghostsensei.drive.ui.settings.AiPage()
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        // Model controls moved into categories. Preserve actual photo-understanding support,
        // without restoring removed photo-editing or the unrelated old index toggle.
        rule.onNodeWithText("Chatbot").performClick()
        rule.onNodeWithText("Gemma 3n E2B. Photo input supported.",substring=true).performScrollTo().assertExists()
        rule.onNodeWithText("Photo samjho", substring = true).assertDoesNotExist()
        rule.onNodeWithText("AI ✦").assertDoesNotExist()
        shot(dir, "settings_ai_english.png")
    }
}
