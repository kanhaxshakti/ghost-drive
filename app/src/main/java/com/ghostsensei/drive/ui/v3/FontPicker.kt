package com.ghostsensei.drive.ui.v3

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.data.AppFont
import com.ghostsensei.drive.data.AppFonts
import kotlinx.coroutines.launch

/** Sample lines every font is shown with (Hinglish + Hindi + English). */
val FONT_SAMPLE = listOf("Namaste! Aaj kya dekhna hai? 👻", "नमस्ते! आज क्या देखना है?", "Ghost Drive 0123456789")

/**
 * v2.9.15 Themes → Fonts: tap a font → its live preview (Hinglish + Hindi) → Download → Apply → Applied ✓.
 * The app's own font is "Default" (always there). v2.9.16: every font is free.
 */
@Composable
fun FontPickerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext ?: ctx
    remember(ctx) { AppFonts.load(app); 0 }
    val installed by AppFonts.installed.collectAsState()
    val applied by AppFonts.applied.collectAsState()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val previews = remember { mutableStateMapOf<String, FontFamily>() }
    val progress = remember { mutableStateMapOf<String, Float>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(open, installed) {
        val id = open ?: return@LaunchedEffect
        if (id == AppFonts.DEFAULT || previews.containsKey(id)) return@LaunchedEffect
        runCatching { AppFonts.previewFamily(app, id) }.onSuccess { f -> if (f != null) previews[id] = f }
            .onFailure { errors[id] = com.ghostsensei.drive.data.ThemeStore.errorText(it) }
    }
    LazyColumn(
        Modifier.fillMaxSize().background(cs.background).statusBarsPadding().testTag("font_picker"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tx("Back", "Wapas", "वापस")) }
                Column(Modifier.weight(1f)) {
                    Text(tx("Fonts", "Fonts", "फ़ॉन्ट"), style = MaterialTheme.typography.headlineSmall)
                    Text(tx("Hindi + English fonts. Tap one to see it, Download, then Apply.", "Hindi + English fonts. Tap karke dekho, Download, phir Lagao.", "हिंदी + अंग्रेज़ी फ़ॉन्ट। टैप करें, डाउनलोड, फिर लगाएँ।"),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
        items(listOf<AppFont?>(null) + AppFonts.ALL, key = { it?.id ?: AppFonts.DEFAULT }) { f ->
            val id = f?.id ?: AppFonts.DEFAULT
            val isOpen = open == id
            val st = AppFonts.state(f, installed, applied, progress.containsKey(id))
            val fam: FontFamily? = when {
                f == null -> null
                id in installed -> remember(id, installed) { AppFonts.familyOf(app, id) }
                else -> previews[id]
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceVariant.copy(alpha = 0.5f))
                    .border(if (st == AppFonts.S.APPLIED) 2.dp else 0.dp, if (st == AppFonts.S.APPLIED) cs.primary else Color.Transparent, RoundedCornerShape(18.dp))
                    .clickable { open = if (isOpen) null else id }.animateContentSize().padding(14.dp).testTag("font_$id"),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f?.name ?: tx("Default", "Default", "डिफ़ॉल्ट"),
                            fontFamily = fam, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(f?.style ?: tx("The app's own font", "App ka apna font", "ऐप का अपना फ़ॉन्ट"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Text(when (st) {
                        AppFonts.S.APPLIED -> tx("Applied ✓", "Laga hai ✓", "लगा है ✓")
                        AppFonts.S.APPLY -> if (f == null) "" else tx("Downloaded ✓", "Downloaded ✓", "डाउनलोड ✓")
                        AppFonts.S.DOWNLOADING -> "${((progress[id] ?: 0f) * 100).toInt()}%"
                        AppFonts.S.DOWNLOAD -> "⬇ " + com.ghostsensei.drive.core.formatBytes(f?.bytes ?: 0)
                    }, style = MaterialTheme.typography.labelMedium, color = if (st == AppFonts.S.APPLIED) cs.primary else cs.onSurfaceVariant)
                }
                if (isOpen) {
                    Spacer(Modifier.height(10.dp))
                    if (f != null && fam == null && errors[id] == null) Text(tx("Loading preview…", "Preview load ho raha…", "प्रीव्यू लोड हो रहा…"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    errors[id]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.error) }
                    if (f == null || fam != null) FONT_SAMPLE.forEachIndexed { i, line ->
                        Text(line, fontFamily = fam, fontSize = if (i == 0) 20.sp else 17.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(vertical = 2.dp).testTag(if (i == 1) "font_sample_hi" else "font_sample_$i"))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val mod = Modifier.weight(1f).height(48.dp)
                        when (st) {
                            AppFonts.S.APPLIED -> Button(onClick = {}, enabled = false, modifier = mod) { Text(tx("Applied ✓", "Laga hai ✓", "लगा है ✓")) }
                            AppFonts.S.APPLY -> Button(onClick = { AppFonts.setApplied(app, id) }, modifier = mod.testTag("font_apply")) { Text(tx("Apply", "Lagao", "लगाएँ"), fontWeight = FontWeight.Bold) }
                            AppFonts.S.DOWNLOAD -> Button(onClick = {
                                if (progress.containsKey(id)) return@Button
                                errors.remove(id); progress[id] = 0f
                                scope.launch {
                                    runCatching { AppFonts.download(app, id) { p -> scope.launch { if (progress.containsKey(id)) progress[id] = p } } }
                                        .onFailure { errors[id] = com.ghostsensei.drive.data.ThemeStore.errorText(it) }
                                    progress.remove(id)
                                }
                            }, modifier = mod.testTag("font_download")) { Text("⬇ " + tx("Download", "Download", "डाउनलोड") + " · " + com.ghostsensei.drive.core.formatBytes(f?.bytes ?: 0), fontWeight = FontWeight.Bold) }
                            AppFonts.S.DOWNLOADING -> Box(mod.clip(RoundedCornerShape(24.dp)).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
                                Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth((progress[id] ?: 0f).coerceIn(0.02f, 1f)).background(cs.primary.copy(alpha = 0.55f)))
                                Text(tx("Downloading", "Download ho raha", "डाउनलोड हो रहा") + " ${((progress[id] ?: 0f) * 100).toInt()}%")
                            }
                        }
                        if (f != null && id in installed && st != AppFonts.S.APPLIED) {
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { AppFonts.remove(app, id); previews.remove(id) }, modifier = Modifier.testTag("font_delete")) { Text(tx("Delete", "Hatao", "हटाएँ")) }
                        }
                    }
                }
            }
        }
        item(key = "note") {
            Text(tx("Fonts: SIL Open Font License 1.1 (see Licences).", "Fonts: SIL Open Font License 1.1 (Licences dekho).", "फ़ॉन्ट: SIL Open Font License 1.1।"),
                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
