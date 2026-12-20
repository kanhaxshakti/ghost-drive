package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.voice.OfflineVoiceDialog
import com.ghostsensei.drive.ai.voice.OfflineVoicePack
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Premium voice dialog redesign: full-row selection highlight and info-icon details overlay. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OfflineVoiceDialogDetailsUiTest {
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
    private fun show() { rule.setContent { MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) { OfflineVoiceDialog(onDismiss = {}) } }; rule.waitForIdle() }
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

    @Test fun wholeSelectedRowReadsAsSelectedNotOnlyTheRadio() {
        ready(); state(OfflineVoicePack.State(ready = true, stage = "Installed · offline"))
        OfflineVoicePack.agree(context)
        show()
        // Default: phone TTS row carries the selected state on the whole row.
        rule.onNodeWithTag("voice_row_phone").performScrollTo().assertIsSelected()
        // Tapping anywhere on a voice row selects it; row and radio both read selected.
        rule.onNodeWithTag("voice_row_M2").performScrollTo().performClick()
        assertEquals(6, OfflineVoicePack.choice.value.sid)
        rule.onNodeWithTag("voice_row_M2").assertIsSelected()
        rule.onNodeWithTag("voice_M2").assertIsSelected()
        rule.onNodeWithTag("voice_row_phone").assertIsNotSelected()
        shot("voices_row_highlight_selected.png")
    }

    @Test fun longExplanationsLiveBehindTheInfoIcon() {
        ready(); state(OfflineVoicePack.State(ready = true, stage = "Installed · offline"))
        OfflineVoicePack.agree(context)
        show()
        // Main screen stays minimal: no machine-audio or per-preset-language paragraphs inline.
        rule.onNodeWithText("Machine-generated audio. Pronunciation can be wrong, especially Romanized Hindi / Hinglish. Phone speed and memory use vary.").assertDoesNotExist()
        rule.onNodeWithText("Each preset supports the same 31 languages. Languages not in this list need phone TTS. Preview uses a short Hindi or English sample.").assertDoesNotExist()
        rule.onNodeWithTag("voice_details").performClick()
        rule.onNodeWithTag("voice_details_dialog").assertIsDisplayed()
        rule.onNodeWithText("Machine-generated audio. Pronunciation can be wrong, especially Romanized Hindi / Hinglish. Phone speed and memory use vary.").assertExists()
        rule.onNodeWithText("Phone TTS settings").assertExists()
        rule.onNodeWithText("Remove downloaded voices").assertExists()
        shot("voices_details_overlay.png")
        rule.onNodeWithText("Close").performClick()
        rule.onNodeWithTag("voice_details_dialog").assertDoesNotExist()
        // Status and controls remain on the main screen.
        rule.onNodeWithTag("voice_pack_status").assertExists()
        rule.onNodeWithTag("voice_language").assertExists()
    }
}
