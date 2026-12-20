package com.ghostsensei.drive.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.BuildConfig
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.Accents
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.ui.settings.AboutPage
import com.ghostsensei.drive.ui.settings.AccountPage
import com.ghostsensei.drive.ui.settings.AiPage
import com.ghostsensei.drive.ui.settings.AppearancePage
import com.ghostsensei.drive.ui.settings.EditingPage
import com.ghostsensei.drive.ui.settings.LanguagePage
import com.ghostsensei.drive.ui.settings.LicencesPage
import com.ghostsensei.drive.ui.settings.NavRow
import com.ghostsensei.drive.ui.settings.NotificationsPage
import com.ghostsensei.drive.ui.settings.PlayerPage
import com.ghostsensei.drive.ui.settings.PrivacyPage
import com.ghostsensei.drive.ui.settings.RowDivider
import com.ghostsensei.drive.ui.settings.SettingsGroup
import com.ghostsensei.drive.ui.settings.SettingsIndex
import com.ghostsensei.drive.ui.settings.SettingsPage
import com.ghostsensei.drive.ui.settings.StoragePage
import com.ghostsensei.drive.ui.settings.UploadsPage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: DriveViewModel, onBack: () -> Unit) {
    val savedSettingsMode by vm.theme.collectAsState()
    val settingsMotion = motionCfg()
    var pageName by rememberSaveable { mutableStateOf<String?>(null) }
    com.ghostsensei.drive.ui.settings.SettingsFamilySurface(savedSettingsMode,enabled=pageName!=null) {
    var licences by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var readingVoices by rememberSaveable { mutableStateOf(false) }
    var searchVoicesOpen by rememberSaveable { mutableStateOf(false) }
    val pageStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val page = pageName?.let { n -> SettingsPage.entries.firstOrNull { it.name == n } }

    BackHandler(enabled = !readingVoices && !searchVoicesOpen) {
        when {
            licences -> licences = false
            page != null -> pageName = null
            query.isNotEmpty() -> query = ""
            else -> onBack()
        }
    }

    val title = when {
        licences -> tr("Licences", "Licences", "लाइसेंस")
        page != null -> pageTitle(page)
        else -> stringResource(R.string.settings_title)
    }
    Scaffold(topBar = {
        TopAppBar(
            title = {
                AnimatedContent(targetState = title,
                    transitionSpec = { settingsPageTransition(true, settingsMotion.copy(style = AnimStyle.FADE)).using(null) },
                    label = "settings_title") { shownTitle ->
                    Text(shownTitle, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            navigationIcon = {
                IconButton(onClick = {
                    when {
                        licences -> licences = false
                        page != null -> pageName = null
                        else -> onBack()
                    }
                }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            },
        )
    }) { pad ->
        AnimatedContent(targetState = Triple(page, licences, page == null), transitionSpec = {
            val forward = settingsPageDepth(targetState.first?.name, targetState.second) >=
                settingsPageDepth(initialState.first?.name, initialState.second)
            settingsPageTransition(forward, settingsMotion).using(null)
        }, label = "settings") { (pg, lic, _) ->
            val route = settingsRootRoute(lic, pg?.name)
            com.ghostsensei.drive.ui.RememberRoute(pageStates, route) {
                val scrollState = rememberRestorableScrollState("settings_$route")
                Column(
                    Modifier.padding(pad).fillMaxSize().verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when {
                        lic -> LicencesPage()
                        pg == null -> SettingsHome(vm, query, { query = it }, { p -> pageName = p.name }, openReadingVoices = { readingVoices = true }, onSearchVoices = { searchVoicesOpen = it })
                        else -> when (pg) {
                            SettingsPage.ACCOUNT -> AccountPage(vm) { confirmLogout = true }
                            SettingsPage.APPEARANCE -> AppearancePage(vm)
                            SettingsPage.LANGUAGE -> LanguagePage()
                            SettingsPage.AI -> AiPage(onReadingVoices = { readingVoices = true })
                            SettingsPage.PLAYER -> PlayerPage()
                            SettingsPage.EDITING -> EditingPage()
                            SettingsPage.UPLOADS -> UploadsPage(vm)
                            SettingsPage.STORAGE -> StoragePage(vm)
                            SettingsPage.NOTIFICATIONS -> NotificationsPage()
                            SettingsPage.PRIVACY -> PrivacyPage(onTerms = { about = true })
                            SettingsPage.ABOUT -> AboutPage(onTerms = { about = true }, onLicences = { licences = true })
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
    if (about) AboutScreen { about = false }
    if (readingVoices) com.ghostsensei.drive.ai.voice.OfflineVoiceDialog(onDismiss = { readingVoices = false })
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text(tr("Log out?", "Log out?", "लॉग आउट करें?")) },
        text = { Text(tr("The Telegram session is removed from this phone. Your files stay in Telegram.", "Is phone se Telegram session hat jayega. Tera data Telegram mein safe rahega.", "इस फ़ोन से Telegram सेशन हट जाएगा। आपकी फ़ाइलें Telegram में सुरक्षित रहेंगी।")) },
        confirmButton = { TextButton(onClick = { confirmLogout = false; vm.logout(onBack) }) { Text(tr("Log out", "Log out", "लॉग आउट करें")) } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}
}

@Composable
private fun pageTitle(p: SettingsPage): String = when (p) {
    SettingsPage.ACCOUNT -> stringResource(R.string.set_sec_account)
    SettingsPage.APPEARANCE -> stringResource(R.string.set_sec_appearance)
    SettingsPage.LANGUAGE -> stringResource(R.string.set_sec_language)
    SettingsPage.AI -> stringResource(R.string.set_sec_ai)
    SettingsPage.PLAYER -> stringResource(R.string.set_sec_player)
    SettingsPage.EDITING -> stringResource(R.string.set_sec_editing)
    SettingsPage.UPLOADS -> stringResource(R.string.set_sec_uploads)
    SettingsPage.STORAGE -> stringResource(R.string.set_sec_storage)
    SettingsPage.NOTIFICATIONS -> stringResource(R.string.set_sec_notifications)
    SettingsPage.PRIVACY -> stringResource(R.string.set_sec_privacy)
    SettingsPage.ABOUT -> stringResource(R.string.set_sec_about)
}

private fun pageIcon(p: SettingsPage): ImageVector = when (p) {
    SettingsPage.ACCOUNT -> Icons.Filled.AccountCircle
    SettingsPage.APPEARANCE -> Icons.Filled.Palette
    SettingsPage.LANGUAGE -> Icons.Filled.Language
    SettingsPage.AI -> Icons.Filled.AutoAwesome
    SettingsPage.PLAYER -> Icons.Filled.PlayCircle
    SettingsPage.EDITING -> Icons.Filled.Edit
    SettingsPage.UPLOADS -> Icons.Filled.CloudUpload
    SettingsPage.STORAGE -> Icons.Filled.Storage
    SettingsPage.NOTIFICATIONS -> Icons.Filled.Notifications
    SettingsPage.PRIVACY -> Icons.Filled.Lock
    SettingsPage.ABOUT -> Icons.Filled.Info
}

@Composable
private fun SettingsHome(vm: DriveViewModel, query: String, onQuery: (String) -> Unit, open: (SettingsPage) -> Unit, openReadingVoices: () -> Unit = {}, onSearchVoices: (Boolean) -> Unit = {}) {
    val me by vm.me.collectAsState()
    val theme by vm.theme.collectAsState()
    val uiLocale by Graph.prefs.uiLocale.collectAsState()
    val aiModel by Graph.prefs.aiModel.collectAsState()
    val accent by Graph.prefs.accent.collectAsState()
    val cacheBytes by vm.cacheBytes.collectAsState()
    val userName by Graph.prefs.userName.collectAsState()

    com.ghostsensei.drive.ghostball.GhostBallSettingsCard()

    OutlinedTextField(
        value = query, onValueChange = onQuery, singleLine = true,
        placeholder = { Text(stringResource(R.string.settings_search)) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, "Clear") } },
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().testTag("settings_search"),
    )

    if (query.isNotBlank()) {
        SettingsSearchVoiceContent(query, onPage = open, onShowing = onSearchVoices)
        return
    }

    // Account header
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().clickable { open(SettingsPage.ACCOUNT) }) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar((userName.ifBlank { me?.firstName ?: "G" }).take(1).ifBlank { "G" }, Modifier.size(52.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(userName.ifBlank { listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").ifBlank { tr("Telegram account", "Telegram account", "Telegram खाता") } },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(me?.phoneNumber?.let { "+$it" } ?: "Telegram", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    val themeLabel = when (theme) {
        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
        ThemeMode.DARK -> stringResource(R.string.theme_dark)
        ThemeMode.AMOLED -> "AMOLED"
    }
    SettingsGroup(null) {
        NavRow(pageIcon(SettingsPage.APPEARANCE), pageTitle(SettingsPage.APPEARANCE), themeLabel + " · " + Accents.NAMES.getOrElse(accent) { "" }, leading = { ApprovedSettingsIcon("appearance", theme) }) { open(SettingsPage.APPEARANCE) }
        RowDivider()
        NavRow(pageIcon(SettingsPage.LANGUAGE), pageTitle(SettingsPage.LANGUAGE), uiLocale.nativeName, leading = { ApprovedSettingsIcon("language", theme) }) { open(SettingsPage.LANGUAGE) }
    }
    // Export Quality and Watermark moved out of the main Settings list into the Editor / watermark template flow
    SettingsGroup(null) {
        NavRow(pageIcon(SettingsPage.AI), pageTitle(SettingsPage.AI),
            tr("Models", "Models", "मॉडल") + ": " + aiModel.label.substringBefore(" ·") + " · " + tr("Chat and voices", "Chat aur awaaz", "चैट और आवाज़ें"), leading = { ApprovedSettingsIcon("ghost_ai", theme) }) { open(SettingsPage.AI) }
        RowDivider()
        NavRow(Icons.Filled.AutoAwesome, tr("Reading voices", "Reading voices (awaaz)", "पढ़ने की आवाज़ें"),
            tr("Preview and choose a voice", "Awaaz suno aur chuno", "आवाज़ सुनें और चुनें"), leading = { ApprovedSettingsIcon("reading_voices", theme) }, onClick = openReadingVoices)
        RowDivider()
        NavRow(pageIcon(SettingsPage.PLAYER), pageTitle(SettingsPage.PLAYER), null, leading = { ApprovedSettingsIcon("ghost_player", theme) }) { open(SettingsPage.PLAYER) }
    }
    SettingsGroup(null) {
        NavRow(pageIcon(SettingsPage.UPLOADS), pageTitle(SettingsPage.UPLOADS), null, leading = { ApprovedSettingsIcon("uploads", theme) }) { open(SettingsPage.UPLOADS) }
        RowDivider()
        NavRow(pageIcon(SettingsPage.STORAGE), pageTitle(SettingsPage.STORAGE), tr("Cache", "Cache", "कैश") + ": " + formatBytes(cacheBytes), leading = { ApprovedSettingsIcon("streaming_cache", theme) }) { open(SettingsPage.STORAGE) }
        RowDivider()
        NavRow(pageIcon(SettingsPage.NOTIFICATIONS), pageTitle(SettingsPage.NOTIFICATIONS), null, leading = { ApprovedSettingsIcon("notifications", theme) }) { open(SettingsPage.NOTIFICATIONS) }
        RowDivider()
        NavRow(pageIcon(SettingsPage.PRIVACY), pageTitle(SettingsPage.PRIVACY),
            if (Graph.prefs.appLockOn) tr("App lock on", "App lock on", "ऐप लॉक चालू") else tr("App lock, hide in recents", "App lock, recents mein chhupao", "ऐप लॉक, हाल के ऐप्स में छुपाएँ"), leading = { ApprovedSettingsIcon("privacy", theme) }) { open(SettingsPage.PRIVACY) }
    }
    SettingsGroup(null) {
        NavRow(pageIcon(SettingsPage.ABOUT), pageTitle(SettingsPage.ABOUT), "Ghost Drive " + BuildConfig.VERSION_NAME + " · " + tr("help, licences", "help, licences", "मदद, लाइसेंस"), leading = { ApprovedSettingsIcon("about", theme) }) { open(SettingsPage.ABOUT) }
    }
}

/**
 * The search-results list (internal for tests). [label] defaults to the production trilingual
 * resolver; tests inject a plain one so no Graph/locale state is needed. [open] receives the
 * tapped Entry so the caller routes direct actions (e.g. the Reading voices dialog) vs pages.
 * Each row carries testTag settings_result_<action|page_NAME> so tests don't depend on locale.
 */
@Composable
internal fun SettingsSearchResults(
    query: String,
    label: (SettingsIndex.Entry) -> String = { tr(it.en, it.hing, it.hing) },
    summary: @Composable (SettingsIndex.Entry) -> String = { pageTitle(it.page) },
    open: (SettingsIndex.Entry) -> Unit,
) {
    val hits = SettingsIndex.search(query)
    SettingsGroup(null) {
        if (hits.isEmpty()) Text(stringResource(R.string.set_no_results), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        hits.forEachIndexed { i, e ->
            if (i > 0) RowDivider()
            Box(Modifier.testTag("settings_result_" + (e.action ?: ("page_" + e.page.name)))) {
                NavRow(pageIcon(e.page), label(e), summary(e)) { open(e) }
            }
        }
    }
}

/** Same direct-action owner used by production search and UI tests. */
@Composable
internal fun SettingsSearchVoiceContent(
    query: String, onPage: (SettingsPage) -> Unit, onShowing: (Boolean) -> Unit = {},
    label: (SettingsIndex.Entry) -> String = { tr(it.en, it.hing, it.hing) },
    summary: @Composable (SettingsIndex.Entry) -> String = { pageTitle(it.page) },
) {
    var voices by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(voices) { onShowing(voices) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onShowing(false) } }
    SettingsSearchResults(query, label = label, summary = summary) { entry ->
        if (entry.action == SettingsIndex.ACTION_READING_VOICES) { voices = true; onShowing(true) } else onPage(entry.page)
    }
    if (voices) com.ghostsensei.drive.ai.voice.OfflineVoiceDialog(onDismiss = { voices = false; onShowing(false) })
}
