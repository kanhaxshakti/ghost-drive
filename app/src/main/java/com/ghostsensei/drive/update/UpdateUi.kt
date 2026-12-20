package com.ghostsensei.drive.update

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.ghostsensei.drive.BuildConfig
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import kotlinx.coroutines.delay

internal fun mb(bytes: Long): String = if (bytes <= 0) "?" else String.format(java.util.Locale.US, "%.1f MB", bytes / 1_000_000.0)

private fun langKey(): String = runCatching { UpdateRules.langKey(Graph.prefs.lang.value.name) }.getOrDefault("en")

/**
 * Kanha 7:38 PM: the small "new update" popup. Place it once over the main (logged-in) screen. It appears only after a
 * cold start found a newer version, closes itself after ~4 s, and never comes back in the same process.
 * [onOpen] = open Settings → About (or [UpdateScreen]).
 */
@Composable
fun UpdatePopupHost(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val info by UpdateManager.popup.collectAsState()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(info) {
        if (info != null) {
            visible = true
            delay(UpdateRules.POPUP_MS)
            visible = false
            delay(300)
            UpdateManager.consumePopup()
        }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible && info != null,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            val v = info?.version ?: ""
            Surface(
                shape = RoundedCornerShape(16.dp),
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)
                    .clickable { visible = false; UpdateManager.consumePopup(); onOpen() },
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(tr("New update available (v$v)", "Naya update aaya hai (v$v)", "नया अपडेट आया है (v$v)"),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(tr("Settings → About → Update", "Settings → About → Update", "सेटिंग्स → About → Update"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** "this APK fits your phone" line: 64-bit = arm64, 32-bit = armeabi-v7a. */
private fun abiHint(info: UpdateInfo): String {
    val abis = android.os.Build.SUPPORTED_ABIS.toList()
    val key = UpdateAbi.forPhone(abis)
    val size = UpdateAbi.hintFor(info.apks, abis)?.size?.takeIf { it > 0 }?.let { " · " + mb(it) } ?: ""
    return when (key) {
        UpdateAbi.ARM64 -> tr("For this phone: the 64-bit (arm64) APK", "Is phone ke liye: 64-bit (arm64) APK", "इस फ़ोन के लिए: 64-bit (arm64) APK")
        UpdateAbi.ARM32 -> tr("For this phone: the 32-bit (armeabi-v7a) APK", "Is phone ke liye: 32-bit (armeabi-v7a) APK", "इस फ़ोन के लिए: 32-bit (armeabi-v7a) APK")
        else -> tr("For this phone: the universal APK", "Is phone ke liye: universal APK", "इस फ़ोन के लिए: universal APK")
    } + size
}

/**
 * Settings → About row: "Up to date (vX)" + Check, or "Update available vX" + what's new + the phone's APK hint +
 * "Website se download" / "Telegram se download". Self-contained: put it inside the About SettingsGroup.
 */
@Composable
fun UpdateSettingsRow(showNotes: Boolean = true) {
    if (!BuildConfig.LEGACY_UPDATE_CHANNEL) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("${BuildConfig.APP_LABEL} v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
            Text(tr("Separate app. Original Ghost Drive updates do not apply here.",
                "Alag app hai. Purane Ghost Drive ke updates iske liye nahi hain.",
                "अलग ऐप है। पुराने Ghost Drive के अपडेट इसके लिए नहीं हैं।"), style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    val ctx = LocalContext.current
    val state by UpdateManager.state.collectAsState()
    LaunchedEffect(Unit) { if (UpdateManager.state.value is UpdateState.Idle) UpdateManager.refresh() }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (val s = state) {
            UpdateState.Idle, UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(tr("Checking for updates…", "Update check ho raha hai…", "अपडेट देखा जा रहा है…"), style = MaterialTheme.typography.bodyLarge)
            }
            is UpdateState.UpToDate -> Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("App update", "App update", "ऐप अपडेट"), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (s.checkFailed) tr("Couldn't check (no internet?)", "Check nahi ho paya (internet?)", "जाँच नहीं हो पाई (इंटरनेट?)")
                        else tr("You're on the latest version (v${BuildConfig.VERSION_NAME})", "Latest version hai (v${BuildConfig.VERSION_NAME})", "नया वर्ज़न ही है (v${BuildConfig.VERSION_NAME})"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { UpdateManager.refresh() }) { Text(tr("Check", "Check karo", "जाँचें")) }
            }
            is UpdateState.Available -> {
                val info = s.info
                Text(tr("Update available: v${info.version}", "Update available: v${info.version}", "अपडेट उपलब्ध: v${info.version}"),
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text("v${BuildConfig.VERSION_NAME} → v${info.version}" + (info.published?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (showNotes) Notes(info)
                Text(abiHint(info), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Button(onClick = { UpdateManager.openWebsite(ctx, info) }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Download from website", "Website se download", "वेबसाइट से डाउनलोड"))
                }
                OutlinedButton(onClick = { UpdateManager.openTelegram(ctx, info) }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Download from Telegram", "Telegram se download", "Telegram से डाउनलोड"))
                }
            }
        }
    }
}

@Composable
private fun Notes(info: UpdateInfo) {
    val lines = info.notesFor(langKey())
    if (lines.isEmpty()) return
    Text(tr("What's new", "Naya kya hai", "नया क्या है"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    lines.take(15).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
}

/** Full-screen update page (what the popup can open directly): the same row with all notes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(tr("App update", "App update", "ऐप अपडेट"), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            UpdateSettingsRow(showNotes = true)
            Spacer(Modifier.height(24.dp))
        }
    }
}
