package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.voice.ReadingVoiceEntry
import com.ghostsensei.drive.ai.voice.OfflineVoicePack
import com.ghostsensei.drive.ui.SettingsSearchVoiceContent
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], application=Application::class, qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadingVoiceSettingsUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun shot(name: String, dialog: Boolean = false) {
        val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } } ?: return
        rule.runOnIdle {
            val showing = org.robolectric.shadows.ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window?.decorView
            val view = if (dialog) requireNotNull(showing) else rule.activity.findViewById<android.view.View>(android.R.id.content)
            check(view.width > 0 && view.height > 0)
            val image = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(image))
            File(dir,name).outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
            image.recycle()
        }
    }
    @Test fun typedTtsSearchTapOpensActualVoiceDialogAndDonePreservesSearch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        OfflineVoicePack.initialize(context)
        rule.waitUntil(5000) { !OfflineVoicePack.state.value.busy }
        var pageNavigated = false
        rule.setContent {
            MaterialTheme {
                Column {
                    var query by remember { mutableStateOf("") }
                    OutlinedTextField(query, { query = it }, modifier = Modifier.testTag("test_query"))
                    SettingsSearchVoiceContent(query, onPage = { pageNavigated = true },
                        label = { it.en }, summary = { it.page.name })
                }
            }
        }
        rule.onNodeWithTag("test_query").performTextInput("Tts")
        rule.onNodeWithTag("settings_result_reading_voices").assertExists()
        rule.onNodeWithText("Reading voices").performClick()
        rule.onNodeWithTag("voice_dialog").assertIsDisplayed()
        assertFalse("Direct hit must not navigate to generic AI page",pageNavigated)
        shot("settings_tts_direct_voices_360.png", dialog = true)
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithTag("voice_dialog").assertDoesNotExist()
        rule.onNodeWithTag("test_query").assertTextContains("Tts")
        rule.onNodeWithTag("settings_result_reading_voices").assertExists()
    }
    @Test fun polishedVoiceEntryIsVisibleClickableAndNotAPaidTier() {
        var opened = false
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            ReadingVoiceEntry("Reading voices", "Phone TTS · get 10 offline voices") { opened = true }
        } }
        rule.onNodeWithTag("ghost_reading_voices").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithText("Reading voices").assertIsDisplayed()
        rule.onNodeWithText("Premium").assertDoesNotExist()
        shot("ghost_ai_voice_entry_dark_360.png")
        rule.onNodeWithTag("ghost_reading_voices").performClick()
        assertTrue(opened)
    }
}
