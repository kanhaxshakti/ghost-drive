package com.ghostsensei.drive

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import com.ghostsensei.drive.viewer.PdfDownloadPanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * v2.9.45: renders the real PDF full-download panel in its three states (determinate progress + minimize,
 * indeterminate, error + retry + explicit live fallback) and writes PNG shots when -Dgd.shots=<dir> is set.
 * Neutral fixtures only - no user file, no TDLib, no WorkManager. This proves the panel renders; it does
 * NOT prove anything about real playback or real downloads on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfDownloadPanelShotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    private fun shot(name: String) {
        val d = dir ?: return
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            val out = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            File(d, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    private fun show(failed: Boolean, error: String?, done: Long, total: Long) {
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(ThemeMode.DARK) { AppRootSurface {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101018)), contentAlignment = Alignment.Center) {
                        PdfDownloadPanel(
                            doneBytes = done, totalBytes = total,
                            failed = failed, error = error,
                            onRetry = {}, onReadLive = {}, onMinimize = {},
                        )
                    }
                } }
            }
        }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
    }

    @Test fun progressDeterminateShowsBarAndMinimize() {
        show(failed = false, error = null, done = 3L * 1024 * 1024, total = 12L * 1024 * 1024)
        rule.onNodeWithTag("pdf_dl_bar").assertIsDisplayed()
        rule.onNodeWithTag("pdf_dl_progress_text").assertIsDisplayed()
        rule.onNodeWithTag("pdf_dl_minimize").assertIsDisplayed()
        shot("pdf_download_progress.png")
    }

    @Test fun progressUnknownTotalShowsSpinnerAndMinimize() {
        show(failed = false, error = null, done = 0L, total = 0L)
        rule.onNodeWithTag("pdf_dl_spinner").assertIsDisplayed()
        rule.onNodeWithTag("pdf_dl_minimize").assertIsDisplayed()
        shot("pdf_download_unknown_size.png")
    }

    @Test fun failedShowsErrorRetryAndExplicitLiveFallback() {
        show(failed = true, error = "network", done = 0L, total = 0L)
        rule.onNodeWithTag("pdf_dl_error").assertIsDisplayed()
        rule.onNodeWithTag("pdf_dl_retry").assertIsDisplayed()
        rule.onNodeWithTag("pdf_dl_live").assertIsDisplayed()
        shot("pdf_download_failed.png")
    }
}
