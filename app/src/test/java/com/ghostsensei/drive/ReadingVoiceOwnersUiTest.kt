package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.SettingsScreen
import com.ghostsensei.drive.ai.AiAssistantSheet
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Actual SettingsScreen and Ghost AI owners, not reconstructed search/card seams. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], application=Application::class, qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadingVoiceOwnersUiTest {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private lateinit var vm: DriveViewModel
    @Before fun setUp() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        Graph.init(app)
        Graph.prefs.setLang(AppLang.ENGLISH)
        // Returning-user voice UI fixture, not first-launch name onboarding.
        Graph.prefs.setUserName("Neutral tester")
        Graph.prefs.setPlainBool("ai_name_asked", true)
        vm=DriveViewModel(app)
    }
    private fun shot(name: String, dialog: Boolean=false) {
        val path=System.getProperty("gd.shots")?.takeIf { it.isNotBlank() } ?: return
        rule.runOnIdle {
            val showing=org.robolectric.shadows.ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window?.decorView
            val v=if(dialog)requireNotNull(showing) else rule.activity.window.decorView
            val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(b))
            File(path).mkdirs()
            File(path,name).outputStream().use { assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,it)) };b.recycle()
        }
    }
    @Test fun actualSettingsTypedTtsOpensDialogAndSystemBackKeepsSearchOwner() {
        var left=0
        rule.setContent { MaterialTheme { SettingsScreen(vm) { left++ } } }
        rule.onNodeWithTag("settings_search").performTextInput("Tts")
        rule.onNodeWithTag("settings_result_reading_voices").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithTag("voice_dialog").assertIsDisplayed()
        shot("actual-settings-tts-dialog-360.png",true)
        rule.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag("voice_dialog").assertDoesNotExist()
        rule.onNodeWithTag("settings_search").assertTextContains("Tts")
        rule.onNodeWithTag("settings_result_reading_voices").assertIsDisplayed()
        assertEquals(0,left)
        shot("actual-settings-search-after-back-360.png")
    }
    @Test fun actualSettingsHomeVoiceRowAndAiPageOpenSameDialog() {
        rule.setContent { MaterialTheme { SettingsScreen(vm) {} } }
        rule.onNodeWithText("Reading voices").performScrollTo().performClick()
        rule.onNodeWithTag("voice_dialog").assertIsDisplayed()
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithText("Ghost AI",substring=true).performScrollTo().performClick()
        rule.onNodeWithText("Voice").performScrollTo().performClick()
        rule.onNodeWithTag("voice_dialog").assertIsDisplayed()
        shot("actual-settings-ai-voice-dialog-360.png",true)
    }
    @Test fun actualGhostAiSidebarSettingsVoiceAndChildBackKeepsSettingsOwner() {
        var left=0
        rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) {
            AiAssistantSheet(vm,currentPlayingItem=null,onDismiss={left++},onOpenItem={})
        } }
        rule.onNodeWithTag("ghost_reading_voices").assertDoesNotExist()
        rule.onNodeWithTag("ghost_ai_composer").assertIsDisplayed()
        rule.onNodeWithTag("ghost_ai_input").assertIsDisplayed()
        rule.onNodeWithContentDescription("Chats").performClick()
        rule.onNodeWithTag("chat_sidebar_settings").assertIsDisplayed().performClick()
        rule.onNodeWithTag("chat_settings_panel").assertIsDisplayed()
        rule.onNodeWithText("Voice").performScrollTo().performClick()
        rule.onNodeWithTag("voice_dialog").assertIsDisplayed()
        shot("actual-ghost-ai-sidebar-voice-360.png",true)
        rule.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag("voice_dialog").assertDoesNotExist()
        rule.onNodeWithTag("chat_settings_panel").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back to chat").performClick()
        rule.onNodeWithTag("ghost_ai_composer").assertIsDisplayed()
        rule.onNodeWithTag("ghost_ai_input").assertIsDisplayed()
        assertEquals(0,left)
        shot("actual-ghost-ai-after-child-back-360.png")
    }
}
