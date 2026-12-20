package com.ghostsensei.drive.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LocalVideoReportCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    val localPicker = remember { object : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: android.content.Context, input: Array<String>): android.content.Intent =
            super.createIntent(context, input).putExtra(android.content.Intent.EXTRA_LOCAL_ONLY, true)
    } }
    val picker = rememberLauncherForActivityResult(localPicker) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try { report = withContext(Dispatchers.IO) { com.ghostsensei.drive.player.LocalVideoReport.read(context, uri) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { report = "Could not read a local container report. Select a file already in this phone's Downloads. Cloud files, pipes and unsupported containers are not supported here." }
            finally { busy = false }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surface) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Local video technical report", style = MaterialTheme.typography.titleMedium)
        Text("Choose a downloaded file. Reads container headers only. No playback, frames, audio, upload or file changes.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { picker.launch(arrayOf("video/*", "application/octet-stream")) }, enabled = !busy) {
            Text(if (busy) "Reading local headers..." else "Choose local video")
        }
    }
    }
    report?.let { text -> LocalVideoReportDialog(text) { report = null } }
}

@Composable
fun LocalVideoReportDialog(report: String, dismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(onDismissRequest = dismiss, title = { Text("Local technical report") },
        text = { Text(report, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
        confirmButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(report)) }) { Text("Copy text") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Close") } })
}
