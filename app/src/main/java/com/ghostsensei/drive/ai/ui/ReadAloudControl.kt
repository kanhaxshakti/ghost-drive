package com.ghostsensei.drive.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Visible, truthful read/stop control. There is no pause state in the current voice engine. */
@Composable
internal fun ReadAloudControl(speaking: Boolean, preparing: Boolean, label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.heightIn(min = 56.dp).testTag("read_aloud"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        if (preparing) CircularProgressIndicator(Modifier.size(24.dp).testTag("read_aloud_preparing"), strokeWidth = 2.dp)
        else Icon(if (speaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
