package com.ghostsensei.drive.ui.settings
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
@Composable
fun AnimationEntry() {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(null) { NavRow(Icons.Filled.Animation,"Animation","Styles, speed and live preview") {open=true} }
    if(open)androidx.compose.ui.window.Dialog(onDismissRequest={open=false},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                TextButton(onClick={open=false}){Text("Back")}
                Text("Animation",style=MaterialTheme.typography.headlineSmall)
                AnimationGroup()
            }
        }
    }
}
