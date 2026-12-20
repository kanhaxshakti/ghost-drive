package com.ghostsensei.drive.ai.voice

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ghostsensei.drive.ai.ui.VoiceOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Independent from player/editor. All ten presets share one pack; installation never selects a voice.
 *  `style` is a design-review candidate (see VoiceDialogStyle); production keeps the default until the
 *  user picks one. Presentation only: behavior, tags and install flow are identical in every style. */
@Composable
fun OfflineVoiceDialog(onDismiss: () -> Unit, onVoiceChange: () -> Unit = {},
                       style: VoiceDialogStyle = VoiceDialogStyle.AvatarRing) {
    val context = LocalContext.current
    val pack by OfflineVoicePack.state.collectAsState()
    val choice by OfflineVoicePack.choice.collectAsState()
    val diagnostics by OfflineSpeech.diagnostics.collectAsState()
    val output = remember { VoiceOutput(context) }
    DisposableEffect(Unit) { onDispose { output.shutdown() } }
    LaunchedEffect(Unit) { OfflineVoicePack.initialize(context) }
    var terms by remember { mutableStateOf(false) }
    var runtimeNotices by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var languageMenu by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf<Int?>(null) }
    var previewStarted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf(false) }
    fun stop() { output.stop(); previewing = null; onVoiceChange() }

    // One voice row, used for both phone TTS and the named presets. The WHOLE row is the tap target
    // and the selected state is a full-row highlight in every candidate style, not only the small
    // radio: the radio alone was not readable as "this voice is chosen" on a phone.
    @Composable
    fun voiceRow(selected: Boolean, rowTag: String, radioTag: String, title: String, subtitle: String,
                 onSelect: () -> Unit, avatarRes: Int? = null, trailing: (@Composable () -> Unit)? = null) =
        voiceDialogRow(style, selected, rowTag, radioTag, title, subtitle, onSelect, trailing, avatarRes)

    // Outside taps must NOT dismiss: with usePlatformDefaultWidth=false the card sits inside a
    // full-screen window, and a stray tap on the narrow margin used to silently close the dialog
    // mid-preview (reported on a real phone as "apne aap back ho jata hai"). Back still works
    // and stops the preview; Done closes explicitly.
    Dialog(onDismissRequest = { stop(); onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = true)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp).widthIn(max = 560.dp).heightIn(max = 720.dp).testTag("voice_dialog"),
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Reading voices", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    // Circled info entry: the long explanations (machine audio, preset aliases,
                    // languages, licenses, removal) live behind this instead of a wall of text.
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.testTag("voice_details")) {
                        IconButton(onClick = { details = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Info, contentDescription = "Voice details",
                                modifier = Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    TextButton(onClick = { stop(); onDismiss() }) { Text("Done") }
                }
                // Fixed, always-visible slot for near-action status and errors: preview errors used to
                // render at the bottom of a long scrollable list, offscreen, so failures looked like
                // "no sound, no message".
                if (previewing != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (previewStarted) "Playing preview…" else "Preparing voice… first use loads the voice model",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).testTag("voice_preview_status"),
                        )
                        TextButton(onClick = { stop() }, modifier = Modifier.testTag("voice_stop_preview")) { Text("Stop") }
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("voice_error"))
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pack.stage, style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("voice_pack_status"))
                    if (pack.ready) {
                        Text("10 voices · 31 languages · on this phone", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // In the Tiles candidate the phone row stays a full-width list row; a centered
                    // tile made the default option unreadable.
                    voiceDialogRow(if (style.grid) VoiceDialogStyle.TonalBorder else style,
                        selected = choice.sid == -1, rowTag = "voice_row_phone", radioTag = "voice_phone",
                        title = "Phone text-to-speech", subtitle = "Default · uses your phone's voice settings",
                        onSelect = { stop(); OfflineVoicePack.select(context, -1) })
                    if (pack.busy) {
                        if (pack.stageTotal > 0) {
                            LinearProgressIndicator(progress = { (pack.stageBytes.toFloat() / pack.stageTotal).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${"%.1f".format(pack.stageBytes / 1_000_000.0)} / ${"%.1f".format(pack.stageTotal / 1_000_000.0)} MB · ${pack.checkedFiles}/7 files checked", style = MaterialTheme.typography.bodySmall)
                        } else if (pack.stage == "Downloading" || pack.stage == "Starting download") {
                            LinearProgressIndicator(progress = { (pack.bytes.toFloat() / VoiceCatalog.BYTES).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${"%.1f".format(pack.bytes / 1_000_000.0)} / 128.8 MB downloaded", style = MaterialTheme.typography.bodySmall)
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        if (pack.detail.isNotBlank()) Text(pack.detail, style = MaterialTheme.typography.bodySmall)
                        Text("Keep Ghost Drive open. Pause keeps the download for Resume; Cancel deletes it.", style = MaterialTheme.typography.bodySmall)
                        if (pack.stage != "Checking installed voices" && pack.stage != "Removing voices") Row {
                            TextButton(onClick = { OfflineVoicePack.pause() }) { Text("Pause") }
                            TextButton(onClick = { OfflineVoicePack.cancel(context) }) { Text("Cancel & delete download") }
                        }
                    }
                    pack.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (!pack.ready && !pack.busy) {
                        // Just-in-time facts at the decision point: size and license restrictions stay
                        // here; the full texts stay behind the license buttons and the info icon.
                        Text("Download: 128.8 MB using your internet connection. Installed files: about 145.4 MB. Keep at least 310 MB free during installation. Your chat text is never sent for this speech.", style = MaterialTheme.typography.bodyMedium)
                        Text("The model uses OpenRAIL-M, not MIT. Its use restrictions apply, including no impersonation without consent, harmful uses, or medical advice. Generated audio must be identified as machine generated. Read all terms before installing.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { terms = true }) { Text("Read full license & notices") }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = consent, onCheckedChange = { consent = it }, modifier = Modifier.testTag("voice_consent"))
                            Text("I agree to the model license and its use restrictions.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        }
                        Button(enabled = consent, modifier = Modifier.fillMaxWidth().testTag("voice_install"), onClick = {
                            OfflineVoicePack.agree(context); OfflineVoicePack.install(context)
                        }) { Text(if (pack.needsRepair) "Agree & repair download 128.8 MB" else if (pack.bytes > 0) "Agree & resume download" else "Agree & download 128.8 MB") }
                        if (pack.bytes > 0) TextButton(onClick = { OfflineVoicePack.cancel(context) }) { Text("Delete partial download") }
                    }
                    if (pack.ready) {
                        Box {
                            OutlinedButton(onClick = { languageMenu = true }, modifier = Modifier.fillMaxWidth().testTag("voice_language")) {
                                Text("Language: " + (VoiceCatalog.languages[choice.language] ?: "Follow chat language"))
                            }
                            DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                                DropdownMenuItem(text = { Text("Follow chat language") }, onClick = { stop(); OfflineVoicePack.language(context, "auto"); languageMenu = false })
                                VoiceCatalog.languages.forEach { (tag, label) -> DropdownMenuItem(text = { Text(label) }, onClick = {
                                    stop(); OfflineVoicePack.language(context, tag); languageMenu = false
                                }) }
                            }
                        }
                        @Composable
                        fun presetRow(preset: VoiceCatalog.Preset) =
                            voiceRow(selected = choice.sid == preset.id, rowTag = "voice_row_${preset.code}", radioTag = "voice_${preset.code}",
                                title = "${preset.name} · ${preset.code}", subtitle = "${preset.gender} · multilingual",
                                onSelect = { stop(); OfflineVoicePack.select(context, preset.id) },
                                avatarRes = voiceAvatarRes(preset.code)) {
                                TextButton(onClick = {
                                    stop()
                                    previewing = preset.id; previewStarted = false; error = null
                                    val lang = if (choice.language == "hi") "hi" else "en"
                                    output.preview(VoiceCatalog.preview(lang), lang, preset.id,
                                        onError = { previewing = null; error = it },
                                        done = { previewing = null },
                                        onStarted = { previewStarted = true })
                                }, modifier = Modifier.testTag("voice_preview_${preset.code}")) { Text(if (previewing == preset.id) "Restart" else "Preview") }
                            }
                        if (style.grid) {
                            VoiceCatalog.presets.chunked(2).forEach { pair ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { preset -> Box(Modifier.weight(1f)) { presetRow(preset) } }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        } else {
                            VoiceCatalog.presets.forEach { preset -> presetRow(preset) }
                        }
                    }
                }
            }
        }
    }
    if (details) {
        AlertDialog(onDismissRequest = { details = false },
            modifier = Modifier.testTag("voice_details_dialog"),
            title = { Text("About offline voices") },
            text = {
                Column {
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Free, offline speech · Supertonic 3", style = MaterialTheme.typography.titleSmall)
                        if (diagnostics.playedChunks > 0) Text("Last read on this phone: first audio ${diagnostics.firstAudioMs ?: 0} ms · generation/audio ratio ${"%.2f".format(diagnostics.realTimeFactor ?: 0.0)} · ${diagnostics.playedChunks} chunks played · ${diagnostics.betweenChunkWaits} waits over 100 ms. Ratio above 1 means generation is slower than audio. No text or audio is uploaded.", style = MaterialTheme.typography.bodySmall)
                        Text("10 named presets, five female and five male. One shared download for all voices and 31 languages, including Hindi and English. These names are preset aliases, not real people.", style = MaterialTheme.typography.bodySmall)
                        Text("Machine-generated audio. Pronunciation can be wrong, especially Romanized Hindi / Hinglish. Phone speed and memory use vary.", style = MaterialTheme.typography.bodySmall)
                        if (pack.ready) Text("Installed. Switching presets needs no extra download. Choose a voice explicitly, or keep phone TTS.", style = MaterialTheme.typography.bodySmall)
                        Text("Each preset supports the same 31 languages. Languages not in this list need phone TTS. Preview uses a short Hindi or English sample.", style = MaterialTheme.typography.bodySmall)
                    }
                    // Actions never scroll away: the Remove action was clipped at the viewport edge.
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    TextButton(onClick = { VoiceOutput.openTtsSettings(context) }, modifier = Modifier.fillMaxWidth()) { Text("Phone TTS settings") }
                    TextButton(onClick = { details = false; terms = true }, modifier = Modifier.fillMaxWidth()) { Text("License & model notices") }
                    TextButton(onClick = { details = false; runtimeNotices = true }, modifier = Modifier.fillMaxWidth()) { Text("Runtime licenses & notices") }
                    if (pack.ready) TextButton(onClick = { details = false; stop(); remove = true }, modifier = Modifier.fillMaxWidth()) { Text("Remove downloaded voices") }
                }
            },
            confirmButton = { TextButton(onClick = { details = false }) { Text("Close") } })
    }
    if (terms) {
        val license by produceState("Loading license") {
            value = withContext(Dispatchers.IO) { context.assets.open("legal/supertonic3-LICENSE.txt").bufferedReader().use { it.readText() } }
        }
        AlertDialog(onDismissRequest = { terms = false }, title = { Text("Supertonic 3 · OpenRAIL-M") },
            text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("Model: Copyright (c) 2026 Supertone Inc.\nInt8 conversion: sherpa-onnx release 2026-05-11. Model weights and voice presets are unmodified. Runtime: sherpa-onnx 2.0.2, Apache-2.0; ONNX Runtime, MIT.\n\n")
                Text(license, style = MaterialTheme.typography.bodySmall)
            } }, confirmButton = { TextButton(onClick = { terms = false }) { Text("Close") } })
    }
    if (runtimeNotices) {
        val notices by produceState("Loading notices") {
            value = withContext(Dispatchers.IO) {
                listOf("sherpa-onnx-LICENSE.txt", "onnxruntime-LICENSE.txt", "onnxruntime-NOTICES.txt", "voice-archive-NOTICES.txt")
                    .joinToString("\n\n") { name -> name + "\n" + context.assets.open("legal/$name").bufferedReader().use { it.readText() } }
            }
        }
        AlertDialog(onDismissRequest = { runtimeNotices = false }, title = { Text("Runtime licenses & notices") },
            text = { LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(notices.chunked(8000)) { section -> Text(section, style = MaterialTheme.typography.bodySmall) }
            } },
            confirmButton = { TextButton(onClick = { runtimeNotices = false }) { Text("Close") } })
    }
    if (remove) AlertDialog(onDismissRequest = { remove = false }, title = { Text("Remove offline voices?") },
        text = { Text("All ten shared voices will be removed from this phone. Reading returns to phone TTS. Chat messages are not deleted.") },
        confirmButton = { TextButton(onClick = { stop(); OfflineVoicePack.remove(context); remove = false }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { remove = false }) { Text("Keep") } })
}
