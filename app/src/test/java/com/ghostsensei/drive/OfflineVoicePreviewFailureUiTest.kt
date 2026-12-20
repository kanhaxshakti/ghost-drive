package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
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

/** Neutral isolated-storage negative-path UI check. No model, network, or real user media. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OfflineVoicePreviewFailureUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun failedPreviewShowsFixedErrorWithoutClosingVoiceDialogOrChangingSelection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("offline_reading_voice", Context.MODE_PRIVATE).edit().clear().commit()
        OfflineVoicePack.initialize(context)
        rule.waitUntil(5000) { !OfflineVoicePack.state.value.busy }
        OfflineVoicePack.agree(context)
        OfflineVoicePack.model(context).deleteRecursively()
        @Suppress("UNCHECKED_CAST")
        val mutable = OfflineVoicePack::class.java.getDeclaredField("mutable").apply { isAccessible = true }
            .get(null) as MutableStateFlow<OfflineVoicePack.State>
        mutable.value = OfflineVoicePack.State(ready = true, stage = "Installed · offline")
        OfflineVoicePack.select(context, -1)
        var dismissed = 0
        rule.setContent { MaterialTheme { OfflineVoiceDialog(onDismiss = { dismissed++ }) } }
        rule.onNodeWithTag("voice_preview_F1").performScrollTo().performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithTag("voice_error").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("voice_error").assertIsDisplayed()
            .assertTextContains("incomplete", substring = true)
        rule.onNodeWithTag("voice_dialog").assertIsDisplayed()
        rule.onAllNodesWithTag("voice_preview_status").assertCountEquals(0)
        assertEquals(0, dismissed)
        assertEquals(-1, OfflineVoicePack.choice.value.sid)
        assertFalse(OfflineVoicePack.state.value.ready)
        assertTrue(OfflineVoicePack.state.value.needsRepair)
        rule.onNodeWithTag("voice_pack_status").assertTextEquals("Needs repair")
        rule.onAllNodesWithTag("voice_preview_F1").assertCountEquals(0)
        rule.onAllNodesWithText("Installed · offline").assertCountEquals(0)
        val path = System.getProperty("gd.shots").orEmpty()
        if (path.isNotBlank()) {
            rule.runOnUiThread {
                val view = requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window).decorView
                val image = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(image))
                java.io.File(path, "voices_preview_error_fixed_360.png").outputStream().use {
                    assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                image.recycle()
            }
        }
    }
}
