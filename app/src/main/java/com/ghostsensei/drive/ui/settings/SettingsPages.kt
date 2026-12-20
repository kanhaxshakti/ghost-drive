package com.ghostsensei.drive.ui.settings

import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.Palette

import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.asImageBitmap
import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.BuildConfig
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.MainActivity
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.AiModel
import com.ghostsensei.drive.ai.GhostAiEngine
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.Accents
import com.ghostsensei.drive.data.FontSize
import com.ghostsensei.drive.data.LauncherIdentity
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.data.UiLocale
import com.ghostsensei.drive.player.AspectRatioMode
import com.ghostsensei.drive.player.PlayerPrefs
import com.ghostsensei.drive.player.title
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.NameSetting
import com.ghostsensei.drive.ui.OnlineAiSetting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------------------------------------------------------------- Appearance
@Composable
fun AppearancePage(vm: DriveViewModel) {
    val theme by vm.theme.collectAsState()
    val accent by Graph.prefs.accent.collectAsState()
    val font by Graph.prefs.fontSize.collectAsState()
    val grid by vm.grid.collectAsState()
    AnimationEntry()
    // Themes v3 (2.9.10): live animated themes + Classic / Premium UI
    run {
        val ctx3 = androidx.compose.ui.platform.LocalContext.current
        val id3 by com.ghostsensei.drive.ui.v3.ThemeV3Prefs.themeId.collectAsState()
        var picker3 by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var themeBackAction by remember { mutableStateOf<(() -> Unit)?>(null) }
        SettingsGroup(tr("Look", "Look", "लुक")) {
            // v2.9.13: ONE app style (Kanha: "dono ko mila do") — every theme shows its full look; the Classic/Premium choice is gone
            Row(Modifier.fillMaxWidth().clickable { picker3 = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CleanAppearanceIcon("themes", theme); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Themes", "Themes", "थीम"), style = MaterialTheme.typography.bodyLarge)
                    val storeOn by Graph.prefs.storeTheme.collectAsState()
                    Text(com.ghostsensei.drive.ui.v3.ThemeCatalogV3.get(id3)?.name ?: storeOn?.let { s -> s.replace('-', ' ').replaceFirstChar { it.uppercase() } } ?: tr("Original Ghost · ${com.ghostsensei.drive.ui.v3.ThemeCatalogV3.ALL.size} animated themes", "Original Ghost · ${com.ghostsensei.drive.ui.v3.ThemeCatalogV3.ALL.size} animated themes", "ओरिजिनल · ${com.ghostsensei.drive.ui.v3.ThemeCatalogV3.ALL.size} एनिमेटेड थीम"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Icon(Icons.Filled.ChevronRight, null)
            }
        }
        if (picker3) androidx.compose.ui.window.Dialog(
            onDismissRequest = { themeBackAction?.invoke() ?: run { picker3 = false } },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Box(Modifier.fillMaxSize().background(com.ghostsensei.drive.ui.v3.solidBackground())) {
                com.ghostsensei.drive.ui.v3.ThemePickerV3Screen(onBack = { picker3 = false }, registerDialogBack = { themeBackAction = it })
            }
        }
    }
    // v2.9.13: Themes (above) is the one main choice. These plain looks + accent only matter when no theme is on.
    val id3now by com.ghostsensei.drive.ui.v3.ThemeV3Prefs.themeId.collectAsState()
    val storeNow by Graph.prefs.storeTheme.collectAsState()
    if (id3now == null && storeNow == null) SettingsGroup(tr("Plain look (no theme)", "Plain look (bina theme)", "सादा लुक (बिना थीम)")) {
        ChoiceRow(
            tr("Mode", "Mode", "मोड"),
            listOf(
                ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                ThemeMode.LIGHT to stringResource(R.string.theme_light),
                ThemeMode.DARK to stringResource(R.string.theme_dark),
                ThemeMode.AMOLED to tr("AMOLED black", "AMOLED black (pura kaala)", "AMOLED काला"),
            ),
            theme, icon=Icons.Filled.Brightness6,
        ) { vm.setTheme(it) }
        RowDivider()
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                SettingsIcon(Icons.Filled.Palette);Spacer(Modifier.width(12.dp))
                Text(tr("Accent colour", "Accent colour", "एक्सेंट रंग"),style=MaterialTheme.typography.bodyLarge)
            }
            Text(Accents.NAMES.getOrElse(accent) { "" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Accents.ARGB.forEachIndexed { i, argb ->
                    val sel = i == accent
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(argb))
                            .border(if (sel) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            .selectable(selected = sel, role = Role.RadioButton) { Graph.prefs.setAccent(i) },
                        contentAlignment = Alignment.Center,
                    ) { if (sel) Icon(Icons.Filled.Check, Accents.NAMES[i], tint = Color.White, modifier = Modifier.size(18.dp)) }
                }
            }
            // v2.9.8: custom accent (#RRGGBB) + downloadable themes
            val custom by Graph.prefs.customAccent.collectAsState()
            var showCustom by remember { mutableStateOf(false) }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showCustom = true }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CleanAppearanceIcon("custom_colour", theme)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Custom", "Custom", "कस्टम"), style = MaterialTheme.typography.bodyLarge)
                    Text(custom?.let { com.ghostsensei.drive.data.ThemeColorsUtil.toHex(it) } ?: tr("Type a #code or pick", "#code daalo ya chuno", "#कोड डालें या चुनें"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (showCustom) CustomAccentDialog(custom, onDismiss = { showCustom = false }) { argb -> Graph.prefs.setCustomAccent(argb); showCustom = false }
        }
    }
    var fontsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    SettingsGroup("Fonts") {
        val appliedFont by com.ghostsensei.drive.data.AppFonts.applied.collectAsState()
        Row(Modifier.fillMaxWidth().clickable {fontsOpen=true}.padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            CleanAppearanceIcon("font_family", theme); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Font family",style=MaterialTheme.typography.bodyLarge)
                Text(com.ghostsensei.drive.data.AppFonts.BY_ID[appliedFont]?.name ?: "Default",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
            }
            Icon(Icons.Filled.ChevronRight,null)
        }
    }
    if(fontsOpen)androidx.compose.ui.window.Dialog(onDismissRequest={fontsOpen=false},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize()) { com.ghostsensei.drive.ui.v3.FontPickerScreen(onBack={fontsOpen=false}) }
    }
    SettingsGroup(tr("Display", "Display", "डिस्प्ले")) {
        ChoiceRow(
            tr("Text size", "Text size", "टेक्स्ट का आकार"),
            listOf(
                FontSize.SMALL to tr("Small", "Chhota", "छोटा"),
                FontSize.NORMAL to tr("Normal", "Normal", "सामान्य"),
                FontSize.LARGE to tr("Large", "Bada", "बड़ा"),
                FontSize.HUGE to tr("Extra large", "Aur bada", "बहुत बड़ा"),
            ),
            font, icon=Icons.Filled.TextFields,
        ) { Graph.prefs.setFontSize(it) }
        RowDivider()
        ChoiceRow(
            tr("Default view", "Default view", "डिफ़ॉल्ट व्यू"),
            listOf(false to tr("List", "List", "सूची"), true to tr("Grid", "Grid", "ग्रिड")),
            grid, icon=Icons.Filled.ViewModule,
        ) { vm.setGrid(it) }
    }
}

// ---------------------------------------------------------------- Language
@Composable
fun LanguagePage() {
    val cur by Graph.prefs.uiLocale.collectAsState()
    // v2.9.17: Hinglish/English/Hindi + Indian languages first, then the International group
    SettingsGroup(stringResource(R.string.set_app_language)) { LanguageRows(UiLocale.indian, cur) }
    SettingsGroup("🌍 " + stringResource(R.string.set_lang_international)) { LanguageRows(UiLocale.world, cur) }
    SettingsGroup("Ghost AI") {
        InfoRow(
            tr("Ghost AI reply language: Auto", "Ghost AI reply language: Auto", "Ghost AI जवाब की भाषा: ऑटो"),
            tr("It replies in the app language or in the language you write in (type 'reply in English' in the chat to change it).",
                "Jis bhasha mein aap likhte ho, usi mein jawab (chat mein 'Hindi main bolo' likh ke badlo).",
                "जिस भाषा में आप लिखते हैं, उसी में जवाब (बदलने के लिए चैट में 'Hindi main bolo' लिखें)।"),
        icon = Icons.Filled.Language)
    }
}

@Composable
private fun LanguageRows(list: List<UiLocale>, cur: UiLocale) {
    list.forEachIndexed { i, l ->
        if (i > 0) RowDivider()
        Row(
            Modifier.fillMaxWidth().testTag("lang_" + l.tag).selectable(selected = l == cur, role = Role.RadioButton) { Graph.prefs.setUiLocale(l) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIcon(Icons.Filled.Language); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(l.nativeName, style = MaterialTheme.typography.bodyLarge, fontWeight = if (l == cur) FontWeight.SemiBold else FontWeight.Normal)
                if (l.nativeName != l.englishName) Text(l.englishName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RadioButton(selected = l == cur, onClick = null)
        }
    }
}

// ---------------------------------------------------------------- Ghost AI (models as plugins)
private fun chatModelDir(ctx: Context): File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "ai_model")
private fun chatModelInstalled(ctx: Context, m: AiModel): Boolean = File(chatModelDir(ctx), m.fileName).let { it.exists() && it.length() == m.approxBytes }

@Composable
private fun PluginCard(
    title: String, about: String, size: String, status: String, badge: String?,
    progress: Float?, fit: com.ghostsensei.drive.ai.models.ModelRating? = null, buttons: @Composable () -> Unit,
) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsIcon(Icons.Filled.AutoAwesome); Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (badge != null) Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
                }
            }
            if(fit!=null) { Spacer(Modifier.height(8.dp));com.ghostsensei.drive.ai.models.ModelFitBadge(fit) }
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text("$size · $status", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (progress != null) { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth()) }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        }
    }
}

@Composable
private fun AiCategoryContent(visible:Boolean,content:@Composable ()->Unit) {
    Column(if(visible)Modifier.fillMaxWidth() else Modifier.fillMaxWidth().layout{measurable,constraints->val p=measurable.measure(constraints);layout(p.width,0){}}.clipToBounds().clearAndSetSemantics{}){content()}
}

@Composable
fun AiPage(onReadingVoices: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val chosen by Graph.prefs.aiModel.collectAsState()
    val states by GhostAiEngine.modelStates.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    var category by remember {mutableStateOf<String?>(null)}
    var advanced by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(chosen) { runCatching { GhostAiEngine.checkModel(ctx) } }

    if(category==null)com.ghostsensei.drive.ai.models.AiCategoryLanding {id->if(id=="voice")onReadingVoices() else category=id}
    else TextButton(onClick={category=null}){Icon(Icons.Filled.ArrowBack,null);Text("AI categories")}
    AiCategoryContent(category=="voice") {
    SettingsGroup(tr("Reading voices", "Reading voices (awaaz)", "पढ़ने की आवाज़ें")) {
        NavRow(Icons.Filled.RecordVoiceOver, tr("Preview and choose a voice", "Awaaz suno aur chuno", "आवाज़ सुनें और चुनें"),
            tr("Offline pack, language and phone TTS", "Offline pack, bhasha aur phone TTS", "ऑफ़लाइन पैक, भाषा और फ़ोन TTS"), onClick = onReadingVoices)
    }

    }
    AiCategoryContent(category=="chat") {
    SettingsGroup(tr("Ghost AI models", "Ghost AI models", "Ghost AI मॉडल")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val memory = com.ghostsensei.drive.ai.models.rememberDeviceBudget()
            val profiles = com.ghostsensei.drive.ai.models.ModelCatalog.profiles
            AiModel.entries.filter{it!=AiModel.SMALL}.sortedBy { m -> memory?.let { d -> profiles.firstOrNull { it.id == "chat:${m.name}" }?.let { com.ghostsensei.drive.ai.models.ModelFit.order(com.ghostsensei.drive.ai.models.ModelFit.evaluate(it,d,m.contextTokens,chatModelInstalled(ctx,m)).fit) } } ?: 2 }.forEach { m ->
                val fit = memory?.let { d -> profiles.firstOrNull{it.id=="chat:${m.name}"}?.let { p -> com.ghostsensei.drive.ai.models.ModelFit.evaluate(p,d,m.contextTokens,chatModelInstalled(ctx,m)) } }
                @Suppress("UNUSED_EXPRESSION") tick
                val state=states[m] ?: com.ghostsensei.drive.ai.AiModelState(modelId=m,totalBytes=m.approxBytes)
                val isChosen = m == chosen
                val installed = chatModelInstalled(ctx, m)
                val downloading = state.downloading
                val about = when (m) {
                    AiModel.SMALL -> "Qwen2.5 0.5B Instruct. Text only, CPU, 1280-token context. Smaller download and simpler answers. Published Android benchmark is from another phone; this phone still needs a real run."
                    AiModel.SMART -> tr("Gemma 3n E2B. Photo input supported. Memory fit is not qualified on this phone; see the compatibility check.",
                        "Gemma 3n E2B. Photo input supported. Is phone par memory fit abhi qualify nahi hua; compatibility check dekho.",
                        "Gemma 3n E2B। फ़ोटो इनपुट समर्थित। इस फ़ोन पर मेमोरी की ज़रूरत जाँची नहीं गई; संगतता जाँच देखें।")
                    AiModel.LIGHT -> tr("Qwen2.5 1.5B Instruct. Smaller download, text input. Download size does not establish runtime memory fit.",
                        "Qwen2.5 1.5B Instruct. Chhota download, text input. Download size se RAM fit pata nahi chalta.",
                        "Qwen2.5 1.5B Instruct। छोटा डाउनलोड, टेक्स्ट इनपुट। डाउनलोड आकार से RAM की ज़रूरत तय नहीं होती।")
                }
                val status = when {
                    downloading -> tr("Downloading", "Download ho raha hai", "डाउनलोड हो रहा है") + " " + formatBytes(state.downloadedBytes) + " / " + formatBytes(state.totalBytes)
                    installed -> tr("Installed", "Installed", "इंस्टॉल है")
                    isChosen && state.error != null -> tr("Download failed", "Download fail hua", "डाउनलोड फ़ेल") + ": " + state.error
                    else -> tr("Not installed", "Install nahi hai", "इंस्टॉल नहीं")
                }
                val badge = when {
                    isChosen -> if (GhostAiEngine.loadedModel == m) "In use" else "Selected"
                    else -> null
                }
                PluginCard(
                    title = m.label.substringBefore(" ·"),
                    about = about, size = formatBytes(m.approxBytes), status = status, badge = badge,fit=null,
                    progress = if (downloading && state.totalBytes > 0) state.downloadedBytes.toFloat() / state.totalBytes else null,
                ) {
                    when {
                        downloading -> OutlinedButton(onClick = { GhostAiEngine.pauseDownload(m); tick++ }) { Text(tr("Pause", "Rok do", "रोकें")) }
                        !installed && fit?.fit==com.ghostsensei.drive.ai.models.Fit.NOT_COMPATIBLE -> Text(fit.reason,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
                        !installed && !GhostAiEngine.onDeviceSupported -> Text(GhostAiEngine.UNSUPPORTED_MSG, color = Color(0xFFFFD54F), fontSize = 12.sp)
                        !installed && !GhostAiEngine.OFFLINE_DOWNLOAD_ENABLED -> Text(tr("Offline models are off (app stays under 300 MB). Use Online mode.", "Offline model band (app 300 MB se kam rahe). Online mode use karo.", "ऑफ़लाइन मॉडल बंद (ऐप 300 MB से कम)। ऑनलाइन मोड चलाएँ।"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        !installed -> Button(onClick = {
                            scope.launch {runCatching { GhostAiEngine.checkModel(ctx); GhostAiEngine.startOrResumeDownload(ctx, "",m) }.onFailure{Toast.makeText(ctx,it.message ?: "Download could not start",Toast.LENGTH_LONG).show()} }
                            tick++
                        }) { Text(tr("Install", "Install karo", "इंस्टॉल करें")) }
                        !isChosen -> Button(onClick = { scope.launch { GhostAiEngine.switchModel(m); runCatching { GhostAiEngine.checkModel(ctx) }; tick++ } }) { Text(tr("Use", "Use karo", "इस्तेमाल करें")) }
                    }
                    if (installed && !downloading) OutlinedButton(onClick = {
                        scope.launch {val result=runCatching { GhostAiEngine.deleteModel(ctx,m) };tick++
                        Toast.makeText(ctx,if(result.isSuccess)"Removed" else (result.exceptionOrNull()?.message ?: "Could not remove model"),Toast.LENGTH_LONG).show()}
                    }) { Text(tr("Remove", "Hatao", "हटाएँ")) }
                }
            }
        }
    }

    }
    AiCategoryContent(category=="chat") {
    SettingsGroup(tr("Ghost AI Online", "Ghost AI Online", "Ghost AI ऑनलाइन")) {
        Column(Modifier.padding(16.dp)) { OnlineAiSetting() }
    }

    }
    AiCategoryContent(category=="chat") {
    SettingsGroup(tr("Chats", "Chats", "चैट")) {
        ActionRow(tr("Clear chat history", "Chat history saaf karo", "चैट इतिहास साफ़ करें"),
            tr("Deletes all Ghost AI chats on this phone", "Is phone ki saari Ghost AI chats hat jayengi", "इस फ़ोन की सारी Ghost AI चैट हट जाएँगी"), danger = true, icon = Icons.Filled.DeleteSweep) { confirmClear = true }
    }



    }
    AiCategoryContent(category=="chat") {
      SettingsGroup(null){ActionRow("Advanced: custom model links",if(advanced)"Tap to hide" else "Only if you know what you're doing",icon=Icons.Filled.Link){advanced=!advanced};AnimatedVisibility(advanced){AdvancedModelUrls()}}
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(tr("Clear chat history?", "Chat history saaf karein?", "चैट इतिहास साफ़ करें?")) },
        text = { Text(tr("All Ghost AI chats on this phone will be deleted. Your Drive files are not touched.", "Saari Ghost AI chats hat jayengi. Drive ki files ko kuch nahi hoga.", "सारी Ghost AI चैट हट जाएँगी। Drive की फ़ाइलें सुरक्षित हैं।")) },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val dao = com.ghostsensei.drive.ai.AiDb.get(Graph.app).dao()
                            dao.sessions().first().forEach { s -> dao.deleteMessagesOf(s.id); dao.deleteSession(s.id) }
                        }.isSuccess
                    }
                    Toast.makeText(ctx, if (ok) tr("Chats cleared", "Chats saaf", "चैट साफ़") else tr("Could not clear", "Saaf nahi hua", "साफ़ नहीं हुआ"), Toast.LENGTH_SHORT).show()
                }
            }) { Text(tr("Clear", "Saaf karo", "साफ़ करें"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

@Composable
private fun AdvancedModelUrls() {
    val fastUrl by Graph.prefs.aiModelUrlFast.collectAsState()
    val smartUrl by Graph.prefs.aiModelUrl.collectAsState()
    var fastDraft by remember(fastUrl) { mutableStateOf(fastUrl) }
    var smartDraft by remember(smartUrl) { mutableStateOf(smartUrl) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Leave blank to use the built-in verified links.", "Khaali chhodo toh app ke apne verified links use honge.", "खाली छोड़ें तो ऐप के अपने लिंक इस्तेमाल होंगे।"), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(fastDraft, { fastDraft = it }, label = { Text(stringResource(R.string.settings_ai_fast_url)) }, leadingIcon={Icon(Icons.Filled.Link,null)}, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (fastDraft != fastUrl) OutlinedButton(onClick = { Graph.prefs.setAiModelUrlFast(fastDraft) }) { Text(tr("Save", "Save", "सेव")) }
        OutlinedTextField(smartDraft, { smartDraft = it }, label = { Text(stringResource(R.string.settings_ai_better_url)) }, leadingIcon={Icon(Icons.Filled.Link,null)}, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (smartDraft != smartUrl) OutlinedButton(onClick = { Graph.prefs.setAiModelUrl(smartDraft) }) { Text(tr("Save", "Save", "सेव")) }
    }
}

// ---------------------------------------------------------------- Player
@Composable
fun PlayerPage() {
    val ctx = LocalContext.current
    val pp = remember { PlayerPrefs(ctx) }
    val p = Graph.prefs
    var speed by remember { mutableStateOf(p.playerDefaultSpeed) }
    var gestures by remember { mutableStateOf(p.playerSwipeGestures) }
    var resume by remember { mutableStateOf(p.playerResume) }
    var bg by remember { mutableStateOf(pp.backgroundPlay) }
    var pip by remember { mutableStateOf(pp.autoPip) }
    var sub by remember { mutableStateOf(pp.subSizeSp) }
    var aspect by remember { mutableStateOf(p.playerDefaultAspect) }
    var step by remember { mutableIntStateOf(p.playerSeekStepSec) }
    var cap by remember { mutableIntStateOf(p.playerBoostCap) }
    var hide by remember { mutableIntStateOf(pp.controlsTimeoutSec) }
    SettingsGroup(tr("Playback", "Playback", "प्लेबैक")) {
        // v2.9.16: every speed is free
        ChoiceRow(tr("Default speed", "Default speed", "डिफ़ॉल्ट स्पीड"), listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).map { it to "${it}x" }, speed, icon = Icons.Filled.Speed) {
            speed = it; p.setPlayerDefaultSpeed(it)
        }
        RowDivider()
        SwitchRow(tr("Resume where you left", "Wahin se shuru karo", "जहाँ छोड़ा वहीं से"), null, resume, icon = Icons.Filled.History) { resume = it; p.setPlayerResume(it) }
        RowDivider()
        SwitchRow(tr("Background play", "Background play", "बैकग्राउंड प्ले"), tr("Keeps playing when you leave the app", "App band karne pe bhi chalta rahega", "ऐप छोड़ने पर भी चलता रहेगा"), bg, icon = Icons.Filled.Headphones) { bg = it; pp.backgroundPlay = it }
        RowDivider()
        SwitchRow(tr("Auto picture-in-picture", "Auto chhoti window (PiP)", "ऑटो PiP"), tr("Goes to a small window when you press Home", "Home dabane pe chhoti window", "होम दबाने पर छोटी विंडो"), pip, icon = Icons.Filled.PictureInPictureAlt) { pip = it; pp.autoPip = it }
        RowDivider()
        ChoiceRow(tr("Default aspect ratio", "Default aspect ratio", "डिफ़ॉल्ट आस्पेक्ट रेशियो"), AspectRatioMode.entries.map { it.name to it.title() }, aspect, icon = Icons.Filled.AspectRatio) { aspect = it; p.setPlayerDefaultAspect(it) }
    }
    SettingsGroup(tr("Gestures & controls", "Gestures aur controls", "जेस्चर और कंट्रोल")) {
        SwitchRow(tr("Swipe gestures", "Swipe gestures", "स्वाइप जेस्चर"), tr("Swipe for volume, brightness and seeking", "Swipe se volume, brightness aur aage-peeche", "स्वाइप से वॉल्यूम, ब्राइटनेस और सीक"), gestures, icon = Icons.Filled.TouchApp) { gestures = it; p.setPlayerSwipeGestures(it) }
        RowDivider()
        ChoiceRow(tr("Seek step (double-tap & buttons)", "Seek step (double-tap aur buttons)", "सीक स्टेप"), com.ghostsensei.drive.data.Prefs.SEEK_STEPS.map { it to "$it s" }, step, icon = Icons.Filled.Forward10) { step = it; p.setPlayerSeekStepSec(it) }
        RowDivider()
        ChoiceRow(tr("Volume boost limit", "Volume boost limit", "वॉल्यूम बूस्ट सीमा"), listOf(100, 125, 150, 175, 200).map { it to "$it%" }, cap, icon = Icons.Filled.VolumeUp) { cap = it; p.setPlayerBoostCap(it) }
        RowDivider()
        ChoiceRow(tr("Controls auto-hide", "Controls auto-hide", "कंट्रोल अपने-आप छुपें"), listOf(2, 3, 4, 6, 8).map { it to "$it s" }, hide, icon = Icons.Filled.Timer) { hide = it; pp.controlsTimeoutSec = it }
    }
    SettingsGroup(tr("Subtitles", "Subtitles", "सबटाइटल")) {
        ChoiceRow(tr("Subtitle size", "Subtitle size", "सबटाइटल आकार"),
            listOf(15f to tr("Small", "Chhota", "छोटा"), 20f to tr("Normal", "Normal", "सामान्य"), 28f to tr("Big", "Bada", "बड़ा"), 36f to tr("Huge", "Bahut bada", "बहुत बड़ा")),
            listOf(15f, 20f, 28f, 36f).minByOrNull { kotlin.math.abs(it - sub) } ?: 20f, icon = Icons.Filled.Subtitles) { sub = it; pp.subSizeSp = it }
    }
}

// ---------------------------------------------------------------- Editing
@Composable
fun EditingPage() {
    val p = Graph.prefs
    var q by remember { mutableStateOf(p.plainString("edit_export_quality", "high").ifBlank { "high" }) }
    var wm by remember { mutableStateOf(p.plainString("edit_watermark_text", "")) }
    SettingsGroup(tr("Export", "Export", "एक्सपोर्ट")) {
        ChoiceRow(tr("Export quality", "Export quality", "एक्सपोर्ट क्वालिटी"),
            listOf("high" to tr("High (best)", "High (best)", "हाई (सबसे अच्छी)"), "medium" to tr("Medium (smaller file)", "Medium (chhoti file)", "मीडियम (छोटी फ़ाइल)"), "low" to tr("Low (smallest)", "Low (sabse chhoti)", "लो (सबसे छोटी)")),
            q, icon = Icons.Filled.HighQuality) { q = it; p.setPlainString("edit_export_quality", it) }
    }
    SettingsGroup(tr("Watermark", "Watermark", "वॉटरमार्क")) {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(wm, { v -> wm = v.take(40); p.setPlainString("edit_watermark_text", wm.trim()) },
                label = { Text(tr("Watermark text", "Watermark text", "वॉटरमार्क टेक्स्ट")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
    }
}

// ---------------------------------------------------------------- Uploads & downloads
@Composable
fun UploadsPage(vm: DriveViewModel) {
    var auto by remember { mutableStateOf(vm.prefs.autoBackup) }
    var wifi by remember { mutableStateOf(vm.prefs.autoBackupWifiOnly) }
    val mediaPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val ok = res.values.any { it }
        auto = ok
        vm.setAutoBackup(ok)
    }
    SettingsGroup(stringResource(R.string.settings_auto_backup)) {
        SwitchRow(stringResource(R.string.settings_auto_backup_title), stringResource(R.string.settings_auto_backup_sub), auto, icon = Icons.Filled.Backup) { on ->
            if (on) {
                val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
                else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                runCatching { mediaPerm.launch(perms) }
            } else { auto = false; vm.setAutoBackup(false) }
        }
        RowDivider()
        SwitchRow(stringResource(R.string.settings_wifi_only), null, wifi, icon = Icons.Filled.Wifi) { wifi = it; vm.setAutoBackupWifi(it) }
    }
}

// ---------------------------------------------------------------- Storage
@Composable
fun StoragePage(vm: DriveViewModel) {
    val cacheBytes by vm.cacheBytes.collectAsState()
    val cap by vm.streamCacheCapMb.collectAsState()
    val clearAfterSec by vm.cacheClearAfterSec.collectAsState()
    val videoMb by vm.videoCacheMb.collectAsState()
    val used by vm.used.collectAsState()
    val count by vm.count.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { Graph.repo.refreshCacheSize() } } }
    SettingsGroup(tr("Drive", "Drive", "ड्राइव")) {
        InfoRow(stringResource(R.string.storage_used_unlimited, formatBytes(used)), stringResource(R.string.storage_files_sub, count), icon = Icons.Filled.Storage)
        RowDivider()
        ActionRow(tr("Sync now", "Abhi sync karo", "अभी सिंक करें"), icon = Icons.Filled.Sync) { vm.refresh() }
    }
    SettingsGroup(stringResource(R.string.settings_stream_cache)) {
        run {
            val vc = com.ghostsensei.drive.core.VideoCacheSetting
            var customMbOpen by remember { mutableStateOf(false) }
            var mbText by remember { mutableStateOf(if (videoMb > 0) videoMb.toString() else "500") }
            val vopts = listOf(vc.DEFAULT_MB to "500 MB", vc.FULL to tr("Full video", "Poora video", "पूरा वीडियो")) +
                (if (videoMb != vc.DEFAULT_MB && videoMb != vc.FULL) listOf(videoMb to "Custom: $videoMb MB") else emptyList()) +
                listOf(-1 to tr("Custom MB...", "Apna MB...", "अपना MB..."))
            ChoiceRow(tr("Cache per video", "Cache per video", "प्रति वीडियो कैश"), vopts, videoMb, icon = Icons.Filled.Storage) { sel -> if (sel == -1) customMbOpen = true else vm.setVideoCacheMb(sel) }
            if (customMbOpen) AlertDialog(
                onDismissRequest = { customMbOpen = false },
                title = { Text(tr("Cache per video (MB)", "Cache per video (MB)", "प्रति वीडियो कैश (MB)")) },
                text = { OutlinedTextField(value = mbText, onValueChange = { v -> mbText = v.filter { it.isDigit() }.take(5) }, singleLine = true, label = { Text("MB (${vc.MIN_MB} - ${vc.MAX_MB})") }) },
                confirmButton = { TextButton(onClick = { mbText.toIntOrNull()?.let { vm.setVideoCacheMb(it) }; customMbOpen = false }) { Text(tr("Save", "Save", "सेव")) } },
                dismissButton = { TextButton(onClick = { customMbOpen = false }) { Text(tr("Cancel", "Cancel", "रद्द")) } },
            )
            InfoRow(tr("How the cache works", "Cache kaise kaam karta hai", "कैश कैसे काम करता है"), tr("While a video is open the whole video keeps downloading. Older played parts are dropped past this size; the start and end (index) stay. Full video keeps everything while it is open.", "Video khula hai to poora video download hota rehta hai. Is size ke baad purane dekhe hue hisse hat jaate hain; shuru aur end (index) bane rehte hain. Full video mein khula rehne tak kuch nahi hatta.", "वीडियो खुला रहने तक पूरा वीडियो डाउनलोड होता रहता है।"), icon = Icons.Filled.Info)
            RowDivider()
        }
        ChoiceRow(tr("Streaming cache limit", "Streaming cache limit", "स्ट्रीमिंग कैश सीमा"), com.ghostsensei.drive.core.CacheTrim.CAP_CHOICES_MB.map { it to "$it MB" }, cap, icon = Icons.Filled.Storage) { vm.setStreamCacheCapMb(it) }
        // v2.9.46 (Shakti): kitni der baad band video ka cache apne aap clear ho - default 1 minute.
        // Presets + apna custom time (seconds ya minutes mein). Sirf phone ka temporary cache;
        // Telegram/Drive ki asli file kabhi delete nahin hoti.
        run {
            val cc = com.ghostsensei.drive.core.CacheClearSetting
            var customOpen by remember { mutableStateOf(false) }
            val options = cc.PRESETS_SEC.map { it to cc.label(it) } +
                (if (clearAfterSec !in cc.PRESETS_SEC) listOf(clearAfterSec to tr("Custom: ${cc.label(clearAfterSec)}", "Custom: ${cc.label(clearAfterSec)}", "कस्टम: ${cc.label(clearAfterSec)}")) else emptyList()) +
                listOf(-1 to tr("Custom...", "Apna time...", "अपना समय..."))
            ChoiceRow(
                tr("Clear watched-video cache after", "Video band hone ke baad cache kab saaf ho", "वीडियो बंद होने के बाद कैश कब साफ़ हो"),
                options,
                clearAfterSec,
            icon = Icons.Filled.Schedule) { sel -> if (sel == -1) customOpen = true else vm.setCacheClearAfterSec(sel) }
            if (customOpen) CacheClearCustomDialog(clearAfterSec, onDismiss = { customOpen = false }) { sec -> vm.setCacheClearAfterSec(sec); customOpen = false }
        }
        RowDivider()
        ActionRow(tr("Clear cache", "Cache saaf karo", "कैश साफ़ करें"), stringResource(R.string.settings_cache_status, formatBytes(cacheBytes)), icon = Icons.Filled.CleaningServices) { vm.clearCache() }
        RowDivider()
        // v2.9.8: offline AI model files from 2.9.7 (GBs) — offer to delete them
        val ctxS = androidx.compose.ui.platform.LocalContext.current
        var modelBytes by remember { mutableStateOf(0L) }
        LaunchedEffect(Unit) { modelBytes = withContext(Dispatchers.IO) { GhostAiEngine.leftoverModelBytes(ctxS) } }
        if (modelBytes > 0) {
            RowDivider()
            ActionRow(tr("Delete offline AI model", "Offline AI model delete karo", "ऑफ़लाइन AI मॉडल हटाएँ"),
                tr("${formatBytes(modelBytes)} on this phone · Ghost AI now runs online", "Phone pe ${formatBytes(modelBytes)} · Ghost AI ab online chalta hai", "फ़ोन पर ${formatBytes(modelBytes)} · Ghost AI अब ऑनलाइन"), icon = Icons.Filled.Delete) {
                Graph.scope.launch {val result=runCatching{GhostAiEngine.deleteAllModels(ctxS)};modelBytes=withContext(Dispatchers.IO){GhostAiEngine.leftoverModelBytes(ctxS)};runCatching{Graph.repo.refreshCacheSize()};if(result.isFailure)Toast.makeText(ctxS,result.exceptionOrNull()?.message ?: "Could not remove models",Toast.LENGTH_LONG).show()}
            }
        }
        // v2.9.8 (Kanha): the whole app stays under 300 MB on the phone — your files live in Telegram
        val appBytes by Graph.repo.appBytes.collectAsState()
        InfoRow(
            tr("App size: ${if (appBytes > 0) formatBytes(appBytes) else "…"} / ${com.ghostsensei.drive.core.CacheTrim.APP_BUDGET_MB} MB",
               "App size: ${if (appBytes > 0) formatBytes(appBytes) else "…"} / ${com.ghostsensei.drive.core.CacheTrim.APP_BUDGET_MB} MB",
               "ऐप का साइज़: ${if (appBytes > 0) formatBytes(appBytes) else "…"} / ${com.ghostsensei.drive.core.CacheTrim.APP_BUDGET_MB} MB"),
            tr("APK + data + cache. Your files stay in your Telegram.", "APK + data + cache. Tumhari files Telegram mein hi rehti hain.", "APK + डेटा + कैश। आपकी फ़ाइलें Telegram में ही रहती हैं।"),
        icon = Icons.Filled.Storage)
    }
}

/**
 * v2.9.46: custom watched-video cache-clear time - a number in seconds or minutes, validated by
 * [com.ghostsensei.drive.core.CacheClearSetting]. Default stays 60 s; only the phone's temporary cache
 * is affected, Telegram/Drive originals are never deleted.
 */
@Composable
internal fun CacheClearCustomDialog(currentSec: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var minutes by remember { mutableStateOf(currentSec >= 60 && currentSec % 60 == 0) }
    var text by remember { mutableStateOf(if (currentSec >= 60 && currentSec % 60 == 0) (currentSec / 60).toString() else currentSec.toString()) }
    val parsed = com.ghostsensei.drive.core.CacheClearSetting.parseCustom(text, minutes)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Custom cache-clear time", "Apna cache-clear time", "अपना कैश-क्लियर समय")) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(5) },
                    singleLine = true,
                    isError = text.isNotEmpty() && parsed == null,
                    label = { Text(if (minutes) tr("Minutes", "Minute", "मिनट") else tr("Seconds", "Second", "सेकंड")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.clip(RoundedCornerShape(12.dp)).selectable(selected = !minutes, role = Role.RadioButton) { minutes = false }.padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = !minutes, onClick = null)
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Seconds", "Second", "सेकंड"))
                    }
                    Spacer(Modifier.width(16.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(12.dp)).selectable(selected = minutes, role = Role.RadioButton) { minutes = true }.padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = minutes, onClick = null)
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Minutes", "Minute", "मिनट"))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "10 sec to 24 hours. Only this phone's temporary cache clears; your Telegram/Drive files are never deleted.",
                        "10 second se 24 ghante tak. Sirf phone ka temporary cache saaf hoga; Telegram/Drive ki file kabhi delete nahi hogi.",
                        "10 सेकंड से 24 घंटे तक। केवल फ़ोन का अस्थायी कैश साफ़ होगा; Telegram/Drive फ़ाइलें कभी नहीं मिटेंगी।",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(enabled = parsed != null, onClick = { parsed?.let(onSave) }) { Text(tr("Save", "Save karo", "सेव करें")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

// ---------------------------------------------------------------- Notifications
@Composable
fun NotificationsPage() { InlineNotificationSettings() }

// ---------------------------------------------------------------- Privacy & security
@Composable
fun PrivacyPage(onTerms: () -> Unit) {
    val ctx = LocalContext.current
    val p = Graph.prefs
    var lockOn by remember { mutableStateOf(p.appLockOn) }
    var bio by remember { mutableStateOf(p.appLockBiometric) }
    var secure by remember { mutableStateOf(p.hideInRecents) }
    var setPin by remember { mutableStateOf(false) }
    SettingsGroup(tr("App lock", "App lock", "ऐप लॉक")) {
        SwitchRow(tr("Lock with PIN", "PIN se lock", "PIN से लॉक"), tr("Asks for the PIN when you open the app", "App kholne pe PIN maangega", "ऐप खोलने पर PIN माँगेगा"), lockOn, icon = Icons.Filled.Lock) { on ->
            if (on) setPin = true else { p.setAppLock(null); lockOn = false }
        }
        if (lockOn) {
            RowDivider()
            SwitchRow(tr("Fingerprint unlock", "Fingerprint se kholo", "फ़िंगरप्रिंट से खोलें"),
                if (AppLock.biometricAvailable()) tr("PIN still works as a backup", "PIN bhi chalega", "PIN भी चलेगा") else tr("Needs Android 10+", "Android 10+ chahiye", "Android 10+ चाहिए"),
                bio && AppLock.biometricAvailable(), enabled = AppLock.biometricAvailable(), icon = Icons.Filled.Fingerprint) { bio = it; p.setAppLockBiometric(it) }
            RowDivider()
            ActionRow(tr("Change PIN", "PIN badlo", "PIN बदलें"), icon = Icons.Filled.Password) { setPin = true }
        }
    }
    SettingsGroup(tr("Privacy", "Privacy", "प्राइवेसी")) {
        SwitchRow(tr("Hide content in recents", "Recents mein chhupao", "रीसेंट में छुपाएँ"),
            tr("Blank preview in recent apps; screenshots are blocked", "Recent apps mein khaali dikhega; screenshot band", "रीसेंट ऐप में खाली दिखेगा; स्क्रीनशॉट बंद"), secure, icon = Icons.Filled.VisibilityOff) {
            secure = it; p.setHideInRecents(it); AppLock.applySecureFlag(ctx.findActivity())
        }
        RowDivider()
        com.ghostsensei.drive.ui.bots.BotsAdultSettingRow() // v2.9.9: Bots 18+ answer (change any time)
        RowDivider()
        NavRow(Icons.Filled.Policy, tr("Terms and Privacy policy", "Terms aur Privacy policy", "शर्तें और गोपनीयता नीति"), null, onTerms)
    }
    if (com.ghostsensei.drive.td.PrivateLinks.enabled) {
        var showLinks by remember { mutableStateOf(false) }
        SettingsGroup(tr("Share links", "Share links", "शेयर लिंक")) {
            NavRow(Icons.Filled.Share, tr("My share links", "Mere share links", "मेरे शेयर लिंक"),
                tr("Only files you share with ⋮ → Share link reach the share bot. Nothing else in your drive does. A PIN is stored only as a salted hash. Browser links (≤20 MB) pass through the bot server only while downloading; nothing is stored.",
                   "Sirf wahi files share bot tak jaati hain jo tum ⋮ → Link share se share karte ho. Drive ki baaki koi cheez nahi. PIN save nahi hota, sirf uska hash. Browser link (20 MB tak) ki file download ke waqt hi bot server se guzarti hai, save nahi hoti.",
                   "सिर्फ़ वही फ़ाइलें शेयर बॉट तक जाती हैं जो आप ⋮ → लिंक शेयर से शेयर करते हैं। ड्राइव की बाकी कोई चीज़ नहीं। PIN सेव नहीं होता, सिर्फ़ उसका hash। ब्राउज़र लिंक (20 MB तक) की फ़ाइल डाउनलोड के समय ही बॉट सर्वर से गुज़रती है, सेव नहीं होती।")) { showLinks = true }
            // v2.9.1: read-only count of share bots (new links are spread over them; added on the server, no app update)
            // v2.9.8: LIVE — real health check on open, then every 30 s while this screen is visible; tap for the list
            RowDivider()
            ShareBotsLiveRow()
        }
        if (showLinks) com.ghostsensei.drive.ui.privatelink.PrivateLinksListSheet(onDismiss = { showLinks = false })
    }
    if (setPin) SetPinDialog { pin ->
        setPin = false
        if (pin != null) { p.setAppLock(pin); lockOn = true; Toast.makeText(ctx, tr("App lock on", "App lock on", "ऐप लॉक चालू"), Toast.LENGTH_SHORT).show() }
    }
}

// ---------------------------------------------------------------- About
@Composable
fun AboutPage(onTerms: () -> Unit, onLicences: () -> Unit) {
    SettingsGroup(null) {
        InfoRow("Ghost Drive by Cloud Ghost", tr("Version", "Version", "संस्करण") + " " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", icon = Icons.Filled.Info)
        RowDivider()
        com.ghostsensei.drive.update.UpdateSettingsRow()
        RowDivider()
        NavRow(Icons.Filled.Policy, tr("Terms, Privacy and reported replies", "Terms, Privacy aur report kiye jawab", "शर्तें, गोपनीयता और रिपोर्ट"), null, onTerms)
        RowDivider()
        NavRow(Icons.Filled.Description, tr("Licences", "Licences", "लाइसेंस"), null, onLicences)
    }
    SettingsGroup("Local diagnostics") { LocalVideoReportCard() }
    SettingsGroup(stringResource(R.string.settings_how_it_works)) {
        Text(stringResource(R.string.settings_how_it_works_body), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
    }
    Text(
        "Ghost Drive " + BuildConfig.VERSION_NAME + " · by Cloud Ghost · " + tr("No ads · No tracking · AI on your phone", "No ads · No tracking · AI tere phone pe", "कोई विज्ञापन नहीं · कोई ट्रैकिंग नहीं · AI आपके फ़ोन पर"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
    )
    com.ghostsensei.drive.ui.CreditFooter(Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
}

@Composable
fun LicencesPage() {
    SettingsGroup(tr("Libraries", "Libraries", "लाइब्रेरी")) {
        Licences.LIBRARIES.forEachIndexed { i, (name, lic) -> if (i > 0) RowDivider(); InfoRow(name, lic, icon = Icons.Filled.Description) }
    }
    SettingsGroup(tr("AI models (downloaded on first use)", "AI models (pehli baar use pe download)", "AI मॉडल (पहली बार डाउनलोड)")) {
        Licences.MODELS.forEachIndexed { i, (name, lic) -> if (i > 0) RowDivider(); InfoRow(name, lic, icon = Icons.Filled.Description) }
    }
}

// ---------------------------------------------------------------- Account
@Composable
fun AccountPage(vm: DriveViewModel, onLogout: () -> Unit) {
    val me by vm.me.collectAsState()
    SettingsGroup(tr("Ghost AI", "Ghost AI", "Ghost AI")) {
        Column(Modifier.padding(16.dp)) { NameSetting() }
    }
    SettingsGroup("Telegram") {
        InfoRow(listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").ifBlank { "Telegram account" }, me?.phoneNumber?.let { "+$it" } ?: "", icon = Icons.Filled.AccountCircle)
        RowDivider()
        ActionRow(stringResource(R.string.settings_logout), null, danger = true, icon = Icons.Filled.Logout, onClick = onLogout)
    }
    // v2.9.46 multi-login (Shakti): saare accounts yahan; ek baar mein ek hi active. Switch pe app us account
    // ke saath dobara khulta hai - har account ka apna login, cache aur downloads alag.
    val accountRows = remember { vm.accounts() }
    SettingsGroup(tr("Accounts on this phone", "Is phone ke accounts", "इस फ़ोन के अकाउंट")) {
        accountRows.forEachIndexed { i, (acc, isActive) ->
            if (i > 0) RowDivider()
            ActionRow(
                vm.accountLabel(acc, i),
                if (isActive) tr("Active now", "Abhi active hai", "अभी सक्रिय") else tr("Restarts app", "App restart hoga", "ऐप रीस्टार्ट होगा"),
            icon = Icons.Filled.AccountCircle) { if (!isActive) vm.switchAccount(acc.id) }
        }
        if (accountRows.isNotEmpty()) RowDivider()
        ActionRow(
            tr("Add another account", "Doosra account add karo", "दूसरा अकाउंट जोड़ें"),
            null,
        icon = Icons.Filled.PersonAdd) { vm.addAccount() }
    }
    LauncherIdentitySection()
    OwnApiIdAdvanced()
}

// ---------------------------------------------------------------- v2.9.49: launcher identity
// Shakti: "ghost drive ka naam aur image change kar sakte hain, andar Ghost Drive hi rahega" - two ways:
// a PRESET identity swaps the real app entry (drawer + home) via manifest activity-aliases; a CUSTOM pinned
// shortcut puts any name + gallery photo on the home screen while the drawer stays Ghost Drive.
@Composable
private fun LauncherIdentitySection() {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    SettingsGroup(tr("App icon & name", "App icon aur naam", "ऐप आइकन और नाम")) {
        ActionRow(
            tr("Change front icon & name", "Aage ka icon aur naam badlo", "सामने का आइकन और नाम बदलें"),
            null,
        icon = Icons.Filled.Edit) { open = true }
    }
    if (open) LauncherIdentityDialog { open = false }
}

private fun currentPreset(ctx: Context): LauncherIdentity.Preset? {
    val pm = ctx.packageManager
    return LauncherIdentity.presets.firstOrNull {
        pm.getComponentEnabledSetting(ComponentName(ctx.packageName, LauncherIdentity.aliasComponent(ctx.packageName, it))) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }
}

private fun applyLauncherIdentity(ctx: Context, chosen: LauncherIdentity.Preset?) {
    val pm = ctx.packageManager
    LauncherIdentity.enabledPlan(ctx.packageName, chosen).forEach { (cls, enable) ->
        runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(ctx.packageName, cls),
                if (enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
    runCatching {
        val sm = ctx.getSystemService(ShortcutManager::class.java)
        if (sm?.pinnedShortcuts?.any { it.id == LauncherIdentity.CUSTOM_SHORTCUT_ID } == true) {
            sm.updateShortcuts(listOf(ShortcutInfo.Builder(ctx, LauncherIdentity.CUSTOM_SHORTCUT_ID)
                .setIntent(shortcutLaunchIntent(ctx)).build()))
        }
    }
}

private fun shortcutLaunchIntent(ctx: Context): Intent {
    val preset = currentPreset(ctx)
    val component = if (preset == null) LauncherIdentity.defaultComponent(ctx.packageName)
        else LauncherIdentity.aliasComponent(ctx.packageName, preset)
    return Intent(Intent.ACTION_VIEW).setComponent(ComponentName(ctx.packageName, component))
}

internal fun decodeSquareIcon(ctx: Context, uri: Uri): Bitmap? = decodeIconSource(ctx, uri)?.let {
    renderIconCrop(it, com.ghostsensei.drive.data.IconCrop.Selection())
}

class ShortcutPinnedReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "${context.packageName}.SHORTCUT_PINNED") {
            Toast.makeText(context, "Home shortcut added. Your app drawer identity is unchanged.", Toast.LENGTH_LONG).show()
        }
    }
}

internal fun pinCustomShortcut(ctx: Context, rawName: String, bitmap: Bitmap?): String {
    val sm = ctx.getSystemService(ShortcutManager::class.java)
    if (sm == null || !sm.isRequestPinShortcutSupported) return "This launcher does not support home shortcuts. Try your phone's default launcher."
    return try {
        val b = ShortcutInfo.Builder(ctx, LauncherIdentity.CUSTOM_SHORTCUT_ID)
            .setShortLabel(LauncherIdentity.shortcutLabel(rawName, ctx.getString(R.string.app_name)))
            .setIcon(if (bitmap != null) android.graphics.drawable.Icon.createWithBitmap(bitmap)
                else android.graphics.drawable.Icon.createWithResource(ctx, R.mipmap.ic_launcher))
            .setIntent(shortcutLaunchIntent(ctx))
        val callback = android.app.PendingIntent.getBroadcast(ctx, 581,
            Intent(ctx, ShortcutPinnedReceiver::class.java).setAction("${ctx.packageName}.SHORTCUT_PINNED"),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        if (sm.requestPinShortcut(b.build(), callback.intentSender))
            "Request sent to your launcher. Confirm Add there. If no prompt appears, check your home screen; the launcher may already have this shortcut."
        else "Your launcher did not accept the request. No shortcut was confirmed."
    } catch (_: Exception) { "The launcher could not create this shortcut. Try a shorter name or another photo." }
}

@Composable
internal fun LauncherIdentityDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(currentPreset(ctx)) }
    var customName by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<Uri?>(null) }
    var photoRequest by remember { mutableStateOf(0) }
    var iconBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var chosenSource by remember { mutableStateOf<Bitmap?>(null) }
    var editingSource by remember { mutableStateOf<Bitmap?>(null) }
    var chosenCrop by remember { mutableStateOf(com.ghostsensei.drive.data.IconCrop.Selection()) }
    var cropInitial by remember { mutableStateOf(com.ghostsensei.drive.data.IconCrop.Selection()) }
    var photoLoading by remember { mutableStateOf(false) }
    var shortcutStatus by remember { mutableStateOf("") }
    LaunchedEffect(photoRequest) {
        if (photo != null) {
            photoLoading = true
            val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decodeIconSource(ctx, photo!!) }
            photoLoading = false
            cropInitial = com.ghostsensei.drive.data.IconCrop.Selection()
            editingSource = decoded
            shortcutStatus = if (decoded == null) "Couldn't read that photo. Choose another image." else ""
        }
    }
    editingSource?.let { source -> IconCropDialog(source, cropInitial,
        onCancel = { editingSource = null }, onApply = { bitmap, crop ->
            iconBitmap = bitmap; chosenSource = source; chosenCrop = crop; editingSource = null
            shortcutStatus = "Photo ready"
        }) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) { photo = it; photoRequest++ }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("App icon & name", "App icon aur naam", "ऐप आइकन और नाम")) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Whole app (drawer + home)", "Poore app ka (drawer + home)", "पूरे ऐप का (ड्रॉवर + होम)"), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().clickable { chosen = null; applyLauncherIdentity(ctx, null) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = chosen == null, onClick = null); Text("Ghost Drive (" + tr("default", "default", "डिफ़ॉल्ट") + ")")
                }
                LauncherIdentity.presets.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { chosen = p; applyLauncherIdentity(ctx, p) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = chosen == p, onClick = null); Text(p.label)
                    }
                }
                RowDivider()
                Text(tr("Custom home shortcut (app drawer unchanged)", "Apna home shortcut (app drawer nahi badlega)", "अपना होम शॉर्टकट (ऐप ड्रॉवर नहीं बदलेगा)"), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = customName, onValueChange = { customName = it.take(24); shortcutStatus = "" }, singleLine = true,
                    placeholder = { Text("e.g. My Drive") },
                    supportingText = { Text("24 characters max. Blank: Ghost Drive.") },
                    label = { Text(tr("Shortcut name", "Shortcut ka naam", "शॉर्टकट का नाम")) }, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { pickPhoto.launch("image/*") }) { Text(tr("Choose photo", "Photo chuno", "फ़ोटो चुनें")) }
                    if (photoLoading) CircularProgressIndicator(Modifier.size(24.dp))
                    iconBitmap?.let { androidx.compose.foundation.Image(it.asImageBitmap(), "Selected shortcut photo", Modifier.size(56.dp)) }
                }
                chosenSource?.let { source ->
                    TextButton(onClick = { cropInitial = chosenCrop; editingSource = source }) { Text("Crop / fit photo") }
                }
                Button(
                    onClick = { shortcutStatus = pinCustomShortcut(ctx, customName, iconBitmap) },
                    enabled = !photoLoading && (customName.isNotBlank() || iconBitmap != null),
                ) { Text(tr("Pin on home screen", "Home screen par lagao", "होम स्क्रीन पर लगाएं")) }
                Text(if (photoLoading) "Preparing photo…" else if (customName.isBlank() && iconBitmap == null) "Add a name or photo to continue."
                    else "Home preview: " + LauncherIdentity.shortcutLabel(customName, "Ghost Drive"), style=MaterialTheme.typography.labelSmall)
                if (shortcutStatus.isNotEmpty()) Text(shortcutStatus, style=MaterialTheme.typography.bodySmall, modifier=Modifier.testTag("shortcut_status"))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Done", "Ho gaya", "हो गया")) } },
    )
}

// ---------------------------------------------------------------- Advanced: "Use your own API ID" (v2.7)
@Composable
private fun OwnApiIdAdvanced() {
    val ctx = LocalContext.current
    val p = Graph.prefs
    val hasBuiltIn = remember { p.hasBuiltInApi }
    var own by remember { mutableStateOf(p.apiOverride) }
    var open by remember { mutableStateOf(false) }
    SettingsGroup(tr("Advanced", "Advanced", "एडवांस्ड")) {
        ActionRow(
            tr("Use your own API ID", "Apna API ID use karo", "अपना API ID इस्तेमाल करें"),
            when {
                own != null -> tr("On: your own api_id ", "On: tumhara api_id ", "चालू: आपका api_id ") + own!!.apiId
                hasBuiltIn -> tr("Off: the app's built-in API ID is used", "Off: app ka built-in API ID chal raha hai", "बंद: ऐप का बिल्ट-इन API ID चल रहा है")
                else -> tr("The api_id you entered at login is used", "Login pe daala api_id chal raha hai", "लॉगिन पर डाला api_id चल रहा है")
            },
        icon = Icons.Filled.RestartAlt) { open = true }
    }
    if (open) {
        var id by remember { mutableStateOf(own?.apiId?.toString() ?: "") }
        var hash by remember { mutableStateOf(own?.apiHash ?: "") }
        val valid = (id.toIntOrNull() ?: 0) > 0 && hash.length >= 16
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(tr("Use your own API ID", "Apna API ID use karo", "अपना API ID इस्तेमाल करें")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("From my.telegram.org > API development tools. Changing it logs you out; log in again with your number. Files stay in Telegram.",
                            "my.telegram.org > API development tools se. Badalne pe logout hoga, number se dobara login karna padega. Files Telegram mein safe rahengi.",
                            "my.telegram.org > API development tools से। बदलने पर लॉगआउट होगा, नंबर से दोबारा लॉगिन करना होगा। फ़ाइलें Telegram में सुरक्षित रहेंगी।"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(id, { s -> id = s.filter { it.isDigit() }.take(12) }, label = { Text("api_id") }, leadingIcon={Icon(Icons.Filled.Key,null)}, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(hash, { s -> hash = s.trim().filter { it.isLetterOrDigit() }.take(64) }, label = { Text("api_hash") }, leadingIcon={Icon(Icons.Filled.Password,null)}, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    open = false
                    val c = com.ghostsensei.drive.data.ApiCredentials(id.toInt(), hash)
                    if (c != p.api.value) runCatching { Graph.changeCredentials(c) }
                    own = p.apiOverride ?: c.takeIf { it != p.builtInApi() }
                    Toast.makeText(ctx, tr("Saved. Log in again.", "Save ho gaya. Dobara login karo.", "सेव हो गया। दोबारा लॉगिन करें।"), Toast.LENGTH_SHORT).show()
                }) { Text(tr("Save", "Save", "सेव")) }
            },
            dismissButton = {
                Row {
                    if (own != null && hasBuiltIn) TextButton(onClick = {
                        open = false
                        p.builtInApi()?.let { b -> runCatching { Graph.changeCredentials(b) } }
                        own = null
                        Toast.makeText(ctx, tr("Back to the built-in API ID. Log in again.", "Built-in API ID pe wapas. Dobara login karo.", "बिल्ट-इन API ID पर वापस। दोबारा लॉगिन करें।"), Toast.LENGTH_SHORT).show()
                    }) { Text(tr("Use built-in", "Built-in use karo", "बिल्ट-इन")) }
                    TextButton(onClick = { open = false }) { Text(tr("Cancel", "Cancel", "रद्द करें")) }
                }
            },
        )
    }
}


// ---------------------------------------------------------------- v2.9.8 Share bots (live)
@Composable
private fun ShareBotsLiveRow() {
    val PL = com.ghostsensei.drive.td.PrivateLinks
    val live by PL.live.collectAsState()
    var open by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // runs only while the screen is shown (the effect is cancelled when it leaves)
    LaunchedEffect(Unit) {
        while (true) {
            refreshing = true; runCatching { PL.refreshLive() }; refreshing = false
            repeat(30) { kotlinx.coroutines.delay(1_000); tick++ }
        }
    }
    val ago = remember(live.fetchedAtMs, tick) { PL.agoText(live.fetchedAtMs) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingsIcon(Icons.Filled.SmartToy); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Share bots", "Share bots", "शेयर बॉट"), style = MaterialTheme.typography.bodyLarge)
            Text(
                if (live.bots.isEmpty()) (if (refreshing) tr("Checking…", "Check ho raha hai…", "जाँच हो रही है…") else ago)
                else tr("${live.online} active · $ago", "${live.online} active · $ago", "${live.online} सक्रिय · $ago") +
                    (if (live.online < live.bots.size) tr(" · ${live.bots.size - live.online} offline", " · ${live.bots.size - live.online} offline", " · ${live.bots.size - live.online} ऑफ़लाइन") else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else Box(Modifier.size(10.dp).clip(CircleShape).background(if (live.bots.isNotEmpty() && live.online == live.bots.size) Color(0xFF00C853) else if (live.online > 0) Color(0xFFFFC400) else Color(0xFFFF1744)))
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(tr("Share bots", "Share bots", "शेयर बॉट")) },
        text = {
            Column {
                Text(ago + if (live.fromCache && live.bots.isNotEmpty()) tr(" (offline: last result)", " (offline: pichla result)", " (ऑफ़लाइन: पिछला नतीजा)") else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (live.bots.isEmpty()) Text(tr("No answer from the share server yet.", "Share server se abhi jawab nahi aaya.", "शेयर सर्वर से अभी जवाब नहीं आया।"))
                live.bots.forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(if (b.online) Color(0xFF00C853) else Color(0xFFFF1744)))
                        Spacer(Modifier.width(10.dp))
                        Text("@" + b.username, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(if (b.online) "${b.latencyMs} ms" else tr("offline", "offline", "ऑफ़लाइन"), style = MaterialTheme.typography.bodySmall,
                            color = if (b.online) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(tr("New share links skip offline bots.", "Naye share link offline bot ko skip karte hain.", "नए शेयर लिंक ऑफ़लाइन बॉट को छोड़ देते हैं।"), style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = { TextButton(enabled = !refreshing, onClick = { scope.launch { refreshing = true; runCatching { PL.refreshLive() }; refreshing = false } }) { Text(tr("Refresh", "Refresh", "रीफ़्रेश")) } },
        dismissButton = { TextButton(onClick = { open = false }) { Text(tr("Close", "Band karo", "बंद करें")) } },
    )
}
