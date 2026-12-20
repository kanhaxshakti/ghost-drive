package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.core.TermsInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v2.9.7: Terms & Conditions + Privacy Policy agreement before login. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TermsV297Test {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun pureRules() {
        assertFalse(TermsInfo.isAccepted(null))
        assertFalse(TermsInfo.isAccepted(""))
        assertFalse(TermsInfo.isAccepted("1.0|123"))           // older terms version → ask again
        assertTrue(TermsInfo.isAccepted(TermsInfo.record(42L)))
        assertFalse(TermsInfo.canContinue(checked = false))
        assertTrue(TermsInfo.canContinue(checked = true))
        assertFalse(TermsInfo.canContinue(checked = true, busy = true))
        assertEquals("https://ghostdrive.sites.tab.bot/terms", TermsInfo.TERMS_URL)
        assertEquals("https://ghostdrive.sites.tab.bot/privacy", TermsInfo.PRIVACY_URL)
    }

    private fun shot(name: String) {
        val dir = File(System.getProperty("gd.shots")?.takeIf { it.isNotBlank() } ?: return).apply { mkdirs() }
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    @Test fun firstOpenShowsTermsAndLoginStaysDisabledUntilTicked() {
        rule.waitForIdle()
        rule.runOnUiThread { Graph.prefs.chooseLanguage(com.ghostsensei.drive.data.UiLocale.ENGLISH); Graph.prefs.resetTerms() }   // Graph is a process singleton shared by test classes; v2.9.8 language picked first
        // MainActivity shows the splash until Telegram reports "enter phone" (never happens without TDLib here),
        // so render the real LoginScreen directly, exactly as MainActivity does for a logged-out phone.
        rule.runOnUiThread {
            rule.activity.setContent {
                com.ghostsensei.drive.ui.theme.GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                    androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        com.ghostsensei.drive.ui.LoginScreen()
                    }
                }
            }
        }
        rule.waitForIdle()
        assertFalse(Graph.prefs.termsAccepted.value)
        rule.onNodeWithTag("terms_card").assertExists()
        rule.onNodeWithText("I agree to the Terms & Conditions and Privacy Policy", substring = true).assertExists()
        rule.onNodeWithText("Version ${TermsInfo.VERSION}", substring = true).assertExists()
        rule.onNodeWithTag("terms_continue").assertIsNotEnabled()
        shot("terms_1_unchecked_top.png")
        // tapping the disabled button does nothing
        rule.onNodeWithTag("terms_continue").performScrollTo().performClick()
        rule.waitForIdle()
        assertFalse(Graph.prefs.termsAccepted.value)
        shot("terms_2_unchecked_bottom.png")
        rule.onNodeWithTag("terms_checkbox_row").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("terms_continue").assertIsEnabled()
        shot("terms_3_checked.png")
        rule.onNodeWithTag("terms_continue").performClick()
        rule.waitForIdle()
        assertTrue(Graph.prefs.termsAccepted.value)
        rule.onNodeWithTag("terms_card").assertDoesNotExist()
        shot("terms_4_after_agree.png")
    }

    @Test fun savedEncryptedAndResetOnLogout() {
        rule.waitForIdle()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val a = com.ghostsensei.drive.data.Prefs(ctx)
        a.resetTerms()
        assertFalse(a.termsAccepted.value)
        a.acceptTerms()
        assertTrue(a.termsAccepted.value)
        // not stored in the plain prefs file
        val plain = ctx.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE)
        assertFalse(plain.all.keys.any { it.contains("terms") })
        // a new Prefs instance (= next app open) still remembers it - after the explicit secure-state
        // load the startup gate performs (v2.9.45: secure state no longer loads in the constructor)
        val reopened = com.ghostsensei.drive.data.Prefs(ctx)
        reopened.loadSecureStateBlocking()
        assertTrue(reopened.termsAccepted.value)
        a.clearSession()   // what logout runs
        assertFalse(a.termsAccepted.value)
        val afterLogout = com.ghostsensei.drive.data.Prefs(ctx)
        afterLogout.loadSecureStateBlocking()
        assertFalse(afterLogout.termsAccepted.value)
    }

    @Test fun loggedInPhoneSeesGateOnce() {
        rule.waitForIdle()
        rule.runOnUiThread { Graph.prefs.resetTerms() }
        var accepted = false
        rule.runOnUiThread {
            rule.activity.setContent {
                com.ghostsensei.drive.ui.theme.GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                    com.ghostsensei.drive.ui.TermsGateScreen(onAccept = { accepted = true; Graph.prefs.acceptTerms() }, onLogout = {})
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("terms_continue").assertIsNotEnabled()
        shot("terms_5_update_gate.png")
        rule.onNodeWithTag("terms_checkbox_row").performScrollTo().performClick()
        rule.onNodeWithTag("terms_continue").performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
        assertTrue(accepted)
        assertTrue(Graph.prefs.termsAccepted.value)
    }
}
