package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import com.ghostsensei.drive.ai.ui.ChatColors
import com.ghostsensei.drive.ai.ui.InputPill
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w320dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatComposerLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        val path = System.getProperty("gd.composer.shots")?.takeIf { it.isNotBlank() } ?: return
        val dir = File(path).apply { mkdirs() }
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            check(view.width > 0 && view.height > 0) { "Composer window has no rendered size" }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun firstCharacterDoesNotResizeOrShiftTextField() {
        rule.setContent {
            MaterialTheme {
                var text by remember { mutableStateOf("") }
                Box(Modifier.fillMaxSize().background(ChatColors.background), contentAlignment = Alignment.BottomCenter) {
                    InputPill(
                        value = text, onValueChange = { text = it }, hint = "Ask Ghost AI...",
                        attachCount = 0, writing = false, listening = false, micLevel = 0f,
                        onPlus = {}, onCamera = {}, onMic = {}, onSend = {}, onStop = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        val empty = rule.onNodeWithTag("ghost_ai_input").fetchSemanticsNode().boundsInRoot
        shot("composer_320_empty.png")
        rule.onNodeWithTag("ghost_ai_input").performTextInput("Hello")
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val typed = rule.onNodeWithTag("ghost_ai_input").fetchSemanticsNode().boundsInRoot
        assertEquals(empty.left, typed.left, 1f)
        assertEquals(empty.width, typed.width, 1f)
        assertEquals(empty.top, typed.top, 1f)
        shot("composer_320_typed.png")
        rule.onNodeWithTag("ghost_ai_input").performTextInput("\nA second line")
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        shot("composer_320_multiline.png")
    }
}
