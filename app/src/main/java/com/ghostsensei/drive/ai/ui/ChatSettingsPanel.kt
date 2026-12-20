package com.ghostsensei.drive.ai.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ghostsensei.drive.ui.settings.AiPage

/** Reuses the actual settings controls. No key is sent or provider enabled on opening. */
@Composable
internal fun ChatSettingsPanel(onBack: () -> Unit, onReadingVoices: () -> Unit) {
    Dialog(onDismissRequest=onBack, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        BackHandler(onBack=onBack)
        Surface(Modifier.fillMaxSize().testTag("chat_settings_panel"), color=MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth()) {
                    IconButton(onClick=onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"Back to chat") }
                    Text("Ghost AI settings",style=MaterialTheme.typography.titleLarge,modifier=Modifier.padding(vertical=12.dp))
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    AiPage(onReadingVoices=onReadingVoices)
                }
            }
        }
    }
}
