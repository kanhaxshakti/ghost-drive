package com.ghostsensei.drive

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.voice.OfflineVoiceDialog
import com.ghostsensei.drive.ai.voice.OfflineVoicePack
import com.ghostsensei.drive.ai.voice.VoiceDialogStyle
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders every Reading voices design-review candidate at the user's phone size (360x800)
 *  so the user can pick one. Candidates only: no style is final until chosen. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OfflineVoiceDialogVariantsUiTest {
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

    @Test fun everyCandidateRendersWithReadableSelectionAtPhoneSize() {
        ready(); state(OfflineVoicePack.State(ready = true, stage = "Installed · offline"))
        OfflineVoicePack.agree(context)
        var current by androidx.compose.runtime.mutableStateOf(VoiceDialogStyle.values().first())
        rule.setContent { MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) { OfflineVoiceDialog(onDismiss = {}, style = current) } }
        VoiceDialogStyle.values().forEach { style ->
            rule.runOnIdle { current = style }
            OfflineVoicePack.select(context, 0) // Asha selected in every candidate capture

            rule.waitForIdle()
            rule.onNodeWithTag("voice_row_F1").performScrollTo().assertIsSelected()
            rule.onNodeWithTag("voice_F1").assertIsSelected()
            rule.onNodeWithTag("voice_details").assertExists()
            shot("voice_style_${style.name.lowercase()}_360.png")
        }
        // Row taps still select in the grid candidate too.
        rule.onNodeWithTag("voice_row_M1").performScrollTo().performClick()
        assertEquals(5, OfflineVoicePack.choice.value.sid)
    }

    @Test fun candidateDetailsOverlayRendersAtPhoneSize() {
        ready(); state(OfflineVoicePack.State(ready = true, stage = "Installed · offline"))
        OfflineVoicePack.agree(context)
        rule.setContent { MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) { OfflineVoiceDialog(onDismiss = {}) } }
        rule.waitForIdle()
        rule.onNodeWithTag("voice_details").performClick()
        rule.onNodeWithTag("voice_details_dialog").assertIsDisplayed()
        shot("voice_details_overlay_360.png")
    }
}
