package com.ghostsensei.drive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.core.DeleteProgress

@Composable
fun BulkDeleteProgressDialog(state: DeleteProgress, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!state.running) close() },
        title = { Text(if (state.running) "Deleting files" else "Deletion status") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(state.phase)
            if (state.total == 0 && state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
            Text("${state.completed} / ${state.total} files acknowledged by Telegram")
            if (state.uncertain > 0) Text("${state.uncertain} unconfirmed. Check Telegram before trying again.")
            if (!state.running && state.pending > 0) Text("${state.pending} not completed")
            if (state.cleanupWarnings > 0) Text("Local cleanup needs checking for ${state.cleanupWarnings} files.")
            if (state.running) Text("Keep Ghost Drive open. Closing the app cannot undo a request already sent.", style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { if (!state.running) TextButton(onClick = close) { Text("Close") } },
    )
}
