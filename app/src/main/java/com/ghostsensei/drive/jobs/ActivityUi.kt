package com.ghostsensei.drive.jobs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes

/** The ⇅ top-bar button: count badge + a thin progress ring while anything runs. */
@Composable
fun ActivityTopIcon(rows: List<JobRow>, onClick: () -> Unit) {
    val count = ActivityLogic.badgeCount(rows)
    val ring = ActivityLogic.overallFraction(rows)
    IconButton(onClick = onClick) {
        BadgedBox(badge = { if (count > 0) Badge { Text("$count") } }) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(30.dp)) {
                if (count > 0) {
                    if (ring != null) CircularProgressIndicator(progress = { ring }, modifier = Modifier.size(30.dp), strokeWidth = 2.dp)
                    else CircularProgressIndicator(modifier = Modifier.size(30.dp), strokeWidth = 2.dp)
                }
                Icon(Icons.Filled.SwapVert, tr("Activity", "Activity", "गतिविधि"), modifier = Modifier.size(if (count > 0) 18.dp else 24.dp))
            }
        }
    }
}

/** The ⇅ sheet ("Activity"): AI & exports on top, then Uploads & downloads with live byte progress and Cancel Download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivitySheet(
    rows: List<JobRow>,
    onDismiss: () -> Unit,
    onCancel: (JobRow) -> Unit,
    onOpen: (JobRow) -> Unit,
    onClear: () -> Unit,
) {
    val (transfers, ai) = ActivityLogic.split(rows)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Activity", "Activity", "गतिविधि"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (rows.any { !it.status.active }) TextButton(onClick = onClear) { Text(tr("Clear finished", "Khatam wale hatao", "पूरे हुए हटाएँ")) }
        }
        if (rows.isEmpty()) {
            Text(tr("Nothing running right now.", "Abhi kuch nahi chal raha.", "अभी कुछ नहीं चल रहा।"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center)
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                if (ai.isNotEmpty()) {
                    item("h-ai") { SectionHead(tr("AI & exports", "AI & exports", "AI और एक्सपोर्ट")) }
                    items(ai, key = { "a-" + it.id }) { r -> JobRowView(r, onCancel, onOpen) }
                }
                if (transfers.isNotEmpty()) {
                    item("h-tr") { SectionHead(tr("Uploads & downloads", "Uploads & downloads", "अपलोड और डाउनलोड")) }
                    items(transfers, key = { "t-" + it.id }) { r -> JobRowView(r, onCancel, onOpen) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionHead(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp))
}

@Composable
private fun JobRowView(r: JobRow, onCancel: (JobRow) -> Unit, onOpen: (JobRow) -> Unit) {
    val icon = when {
        r.status == JobStatus.DONE -> Icons.Filled.CheckCircle
        r.status == JobStatus.FAILED -> Icons.Filled.ErrorOutline
        r.kind == JobKind.UPLOAD -> Icons.Filled.CloudUpload
        r.kind == JobKind.DOWNLOAD -> Icons.Filled.CloudDownload
        r.kind == JobKind.EXPORT -> Icons.Filled.Movie
        r.kind == JobKind.MODEL -> Icons.Filled.Psychology
        else -> Icons.Filled.AutoAwesome
    }
    val tint = when (r.status) {
        JobStatus.DONE -> Color(0xFF34C759)
        JobStatus.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = r.canOpen) { onOpen(r) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (r.kind == JobKind.DOWNLOAD && r.status == JobStatus.RUNNING) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                val frac = r.fraction
                if (frac != null) CircularProgressIndicator(progress = { frac }, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp, color = tint)
                else CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp, color = tint)
                Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            }
        } else {
            Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.outName ?: r.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = when {
                r.status == JobStatus.QUEUED && r.queuePos > 0 -> r.tool + " · " + tr("Waiting #${r.queuePos} in line", "Line mein #${r.queuePos}", "कतार में #${r.queuePos}")
                r.status == JobStatus.DONE && r.canOpen -> r.tool + " · " + tr("Done ✓ · tap to open", "Done ✓ · tap karke kholo", "पूरा ✓ · खोलने के लिए टैप करें")
                r.kind == JobKind.DOWNLOAD && r.status == JobStatus.RUNNING -> {
                    if (r.phase == "Verifying offline copy") tr("Verifying offline copy…", "Offline copy check ho rahi hai…", "ऑफ़लाइन कॉपी जाँची जा रही है…")
                    else OfflineProgress.formatDownloadingLine(r.done, r.total)
                }
                else -> ActivityLogic.statusLine(r) + if (r.status == JobStatus.RUNNING && r.total > 0 && r.kind == JobKind.UPLOAD)
                    " (${formatBytes(r.done)}/${formatBytes(r.total)})" else ""
            }
            Text(line, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (r.status == JobStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (r.status.active) {
                Spacer(Modifier.height(5.dp))
                val f = r.fraction
                if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (r.status.active) {
            if (r.kind == JobKind.DOWNLOAD) {
                TextButton(onClick = { onCancel(r) }) {
                    Text(tr("Cancel Download", "Download roko", "डाउनलोड रोकें"), color = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(onClick = { onCancel(r) }) { Icon(Icons.Filled.Close, tr("Cancel", "Cancel", "रद्द करें")) }
            }
        }
    }
}

/**
 * Full-area progress overlay for a long job with **Minimize** (job keeps running, shows in ⇅ Activity) and **Cancel**.
 * The caller maps the back gesture to [onMinimize].
 */
@Composable
fun JobProgressOverlay(title: String, row: JobRow?, onMinimize: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().clickable(enabled = true, onClick = {}).padding(0.dp), contentAlignment = Alignment.Center) {
        Surface(color = Color(0xEE15161D), shape = RoundedCornerShape(20.dp), modifier = Modifier.padding(28.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(22.dp)) {
                val f = row?.fraction
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                row?.let { Text(it.tool, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.height(14.dp))
                if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.width(230.dp))
                else LinearProgressIndicator(Modifier.width(230.dp))
                Spacer(Modifier.height(8.dp))
                val sub = when {
                    row == null -> tr("Starting…", "Shuru ho raha hai…", "शुरू हो रहा है…")
                    row.status == JobStatus.QUEUED -> tr("Waiting for the job before it…", "Pichhla kaam khatam hone ka wait…", "पिछले काम का इंतज़ार…")
                    f != null -> "${row.percent}%"
                    row.phase == "Saving offline" -> tr("Saving offline", "Offline save ho raha hai", "ऑफ़लाइन सेव हो रहा है")
                    else -> row.phase.ifBlank { tr("Working…", "Kaam chal raha hai…", "काम चल रहा है…") }
                }
                Text(sub, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onCancel) { Text(tr("Cancel", "Cancel", "रद्द करें"), color = Color.White) }
                    androidx.compose.material3.Button(onClick = onMinimize) { Text(tr("Minimize", "Minimize", "छोटा करें")) }
                }
                Spacer(Modifier.height(8.dp))
                Text(tr("Minimize keeps it running — see ⇅ Activity.", "Minimize karo, kaam chalta rahega — ⇅ Activity mein dikhega.", "छोटा करें, काम चलता रहेगा — ⇅ गतिविधि में दिखेगा।"),
                    color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}
