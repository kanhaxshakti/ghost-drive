package com.ghostsensei.drive.debugtools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.AiAssistantSheet
import com.ghostsensei.drive.ui.DriveViewModel

/**
 * DEBUG ONLY (app/src/debug — not in release builds). Opens the real Ghost AI chat screen over a bright "Drive"
 * background without a Telegram login, so the chat can be checked with a real soft keyboard on an emulator:
 * the input bar must sit above the keyboard and nothing of the screen behind may show.
 */
class ChatKeyboardHarnessActivity : ComponentActivity() {
    private val vm: DriveViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Graph.init(this)
        runCatching { Graph.prefs.setPlainBool("ai_name_asked", true) }
        setContent {
            Box(Modifier.fillMaxSize().background(Color(0xFFFF00FF))) {
                Text("DRIVE BEHIND (must never show)")
                AiAssistantSheet(vm = vm, currentPlayingItem = null, onDismiss = { finish() }, onOpenItem = {})
            }
        }
    }
}
