package com.ghostsensei.drive

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.voice.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import android.graphics.Bitmap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OfflineVoiceUiTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun ready() {
        context.getSharedPreferences("offline_reading_voice", Context.MODE_PRIVATE).edit().clear().commit()
        OfflineVoicePack.initialize(context)
        rule.waitUntil(5000) { !OfflineVoicePack.state.value.busy }
    }
    @Suppress("UNCHECKED_CAST")
    private fun state(value: OfflineVoicePack.State) {
        val field = OfflineVoicePack::class.java.getDeclaredField("mutable").apply { isAccessible = true }
        (field.get(null) as MutableStateFlow<OfflineVoicePack.State>).value = value
    }
    private fun show() { rule.setContent { MaterialTheme { OfflineVoiceDialog(onDismiss = {}) } }; rule.waitForIdle() }
    private fun shot(name: String) {
        val path = System.getProperty("gd.shots").orEmpty().takeIf { it.isNotBlank() } ?: return
        val dir = File(path).apply { mkdirs() }
        val view = requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window).decorView
        rule.runOnUiThread {
            check(view.width > 0 && view.height > 0)
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(image))
            File(dir, name).outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
    @Test fun installationIsOptInAndPhoneVoiceRemainsDefault() {
        ready(); state(OfflineVoicePack.State()); OfflineVoicePack.select(context, -1)
        show()
        rule.onNodeWithTag("voice_phone").assertIsSelected()
        rule.onNodeWithTag("voice_install").performScrollTo().assertIsNotEnabled()
        shot("voices_install_opt_in.png")
        rule.onNodeWithTag("voice_consent").performScrollTo().performClick()
        rule.onNodeWithTag("voice_install").assertIsEnabled()
        // No download is triggered by this UI test. Acceptance stays false until the install button.
        assertFalse(OfflineVoicePack.agreed(context))
        assertEquals(-1, OfflineVoicePack.choice.value.sid)
    }
    @Test fun installedPackShowsNamesGenderLanguageAndPhoneFallback() {
        ready(); state(OfflineVoicePack.State(ready = true, stage = "Installed · offline"))
        // Explicit test-only acceptance in isolated Robolectric storage, never user/device storage.
        OfflineVoicePack.agree(context)
        show()
        rule.onNodeWithTag("voice_language").performScrollTo().assertExists()
        rule.onNodeWithTag("voice_F1").performScrollTo().assertExists()
        shot("voices_installed_female.png")
        rule.onNodeWithTag("voice_M1").performScrollTo().performClick()
        assertEquals(5, OfflineVoicePack.choice.value.sid)
        rule.onNodeWithTag("voice_M1").assertIsSelected()
        rule.onNodeWithTag("voice_M5").performScrollTo().assertExists()
        rule.onNodeWithText("Veer · M5").assertExists()
        shot("voices_installed_male.png")
        rule.onNodeWithTag("voice_phone").performScrollTo().performClick()
        assertEquals(-1, OfflineVoicePack.choice.value.sid)
    }
    @Test fun removeDeletesModelFolderClearsMarkerAndBumpsRevision() {
        ready()
        val prefs = context.getSharedPreferences("offline_reading_voice", Context.MODE_PRIVATE)
        val key = "verified_fp_" + VoiceCatalog.VERSION
        prefs.edit().putString(key, "fp").commit()
        val dir = OfflineVoicePack.model(context).apply { mkdirs() }
        File(dir, "tts.json").writeText("fake")
        val before = OfflineVoicePack.revision
        OfflineVoicePack.remove(context)
        rule.waitUntil(5000) { !OfflineVoicePack.state.value.busy }
        assertFalse(dir.exists())
        assertNull(prefs.getString(key, null))
        assertEquals("Not installed", OfflineVoicePack.state.value.stage)
        assertEquals(-1, OfflineVoicePack.choice.value.sid)
        assertTrue(OfflineVoicePack.revision > before)
    }
    @Test fun removeCalledTwiceDuringActiveRemovalStillSettles() {
        ready()
        val dir = OfflineVoicePack.model(context).apply { mkdirs() }
        File(dir, "tts.json").writeText("fake")
        OfflineVoicePack.remove(context)
        // Second remove while the first deletion coroutine may still run: it cancels + joins the first
        // instead of racing it, and must still settle into a non-busy final state.
        OfflineVoicePack.remove(context)
        rule.waitUntil(5000) { !OfflineVoicePack.state.value.busy }
        assertFalse(dir.exists())
        assertEquals("Not installed", OfflineVoicePack.state.value.stage)
    }
    @Test fun failedDownloadExplainsRetryWithoutAutoSwitch() {
        ready(); state(OfflineVoicePack.State(bytes = 12000000, stage = "Not installed", error = "Download integrity check failed. Retry for a fresh copy."))
        OfflineVoicePack.select(context, -1); show()
        rule.onNodeWithText("Download integrity check failed. Retry for a fresh copy.").performScrollTo().assertExists()
        rule.onNodeWithTag("voice_install").performScrollTo().assertIsNotEnabled()
        shot("voices_failed_retry.png")
        assertEquals(-1, OfflineVoicePack.choice.value.sid)
    }
}
