package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * v2.9.16 chat pieces (the full chat sheet does not idle under Robolectric — see QaSweepTest): the real input bar and
 * the real answer action row, Online (round voice button + 🔊 read aloud) vs offline (neither).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2916ChatSpeakTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun shot(name: String) {
        val d = dir ?: return
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            val out = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            File(d, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    private fun show(online: Boolean) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface {
                    Column(Modifier.fillMaxSize().background(com.ghostsensei.drive.ai.ui.ChatColors.background).padding(top = 40.dp)) {
                        Text(if (online) "Ghost AI Online" else "Ghost AI Light", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(16.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text("Haan! Tumhari drive mein 6 videos hain — sabse badi \"Avengers Endgame.mkv\" (4.2 GB).",
                                color = com.ghostsensei.drive.ai.ui.ChatColors.Text, fontSize = 16.sp)
                            com.ghostsensei.drive.ai.ui.AnswerActions(
                                reported = false, canRegenerate = true, labels = listOf("Copy", "Share", "Report", "Regenerate"),
                                onCopy = {}, onShare = {}, onReport = {}, onRegenerate = {},
                                onSpeak = if (online) ({}) else null, speakLabel = "Read aloud",
                            )
                        }
                        com.ghostsensei.drive.ai.ui.InputPill(
                            value = "", onValueChange = {}, hint = "Ask Ghost AI…", attachCount = 0, writing = false, listening = false, micLevel = 0f,
                            onPlus = {}, onCamera = {}, onMic = {}, onSend = {}, onStop = {},
                            voiceMode = if (online) false else null, onVoiceMode = {},
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                } }
            }
        }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
    }

    @Test fun onlineShowsVoiceAndReadAloud() {
        show(online = true)
        assertTrue(has("voice_mode_btn") && has("read_aloud")); shot("chat_online_speak.png")
    }

    @Test fun offlineHidesBoth() {
        show(online = false)
        assertFalse(has("voice_mode_btn") || has("read_aloud")); shot("chat_offline_no_speak.png")
    }
}
