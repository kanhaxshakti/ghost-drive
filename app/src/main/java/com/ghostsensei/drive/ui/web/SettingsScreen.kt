package com.ghostsensei.drive.ui.web

import com.ghostsensei.drive.ui.pressClick
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Entry(val route: String, val title: String, val sub: String, val icon: ImageVector, val keys: String)

private fun filterName(id: String): String = when (id) {
    "easylist.txt" -> "EasyList"; "easyprivacy.txt" -> "EasyPrivacy"; "ubo-filters.txt" -> "uBlock filters"; "ubo-privacy.txt" -> "uBlock privacy"
    "brave-unbreak.txt" -> "Site fixes"; "brave-specific.txt" -> "Extra ad rules"; "ubo-badware.txt" -> "Badware risks"; "ubo-resource-abuse.txt" -> "Resource abuse"
    "ubo-unbreak.txt" -> "Unbreak filters"; "indianlist.txt" -> "Indian regional list"; "easylist-annoyances.txt" -> "EasyList annoyances"
    "ubo-annoyances.txt" -> "uBlock annoyances"; "ubo-cookies.txt" -> "Cookie notices"; "ubo-quick-fixes.txt" -> "Quick fixes"; "ubo-lan.txt" -> "LAN protection"
    "adguard-base.txt" -> "AdGuard base"; "easylist-cookie.txt" -> "EasyList cookie notices"; "peter-lowe.txt" -> "Ad server hosts"
    else -> id.removeSuffix(".txt")
}

@Composable
fun SettingsScreen(st: BrowserState, back: () -> Unit) {
    val store = st.store
    var query by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { st.settingsSub = "" } }
    val entries = remember {
        listOf(
            Entry("engine", "Search engine", "Default engine and custom engine", Icons.Filled.Search, "search google duckduckgo bing custom url"),
            Entry("shields", "Shields & Privacy", "Ad blocking, trackers, cookies, fingerprinting", Icons.Filled.Shield, "shield block ads tracker cookies fingerprint https webrtc scripts"),
            Entry("filtering", "Content filtering", "Filter lists and rule counts", Icons.Filled.Shield, "filter lists easylist rules update"),
            Entry("elements", "Blocked elements", "Elements you hid on sites", Icons.Filled.Delete, "blocked elements hide picker"),
            Entry("toolbar", "Toolbar & Tabs", "Tabs behaviour", Icons.Filled.Tab, "tabs toolbar close exit"),
            Entry("startup", "Homepage & Startup", "Homepage address", Icons.Filled.Home, "homepage home startup new tab"),
            Entry("privacy", "Privacy & Security", "History, data, private tabs", Icons.Filled.Lock, "privacy history clear data private lock screenshot dnt"),
            Entry("appearance", "Appearance", "Theme, dark pages, text size", Icons.Filled.Palette, "theme dark amoled light desktop text size zoom"),
            Entry("sites", "Site settings", "Per-site Shields and exceptions", Icons.Filled.Public, "site settings exceptions shields down"),
            Entry("downloads", "Downloads", "Where downloads go", Icons.Filled.Download, "downloads folder"),
            Entry("bookmarks", "Bookmarks backup", "Export and import bookmarks", Icons.Filled.Star, "bookmarks backup export import"),
            Entry("reset", "Reset settings", "Back to defaults", Icons.Filled.RestartAlt, "reset defaults"),
            Entry("about", "About", "Version and licenses", Icons.Filled.Info, "about version webview licenses"),
        )
    }
    val sub = st.settingsSub
    Column(Modifier.fillMaxSize()) {
        PageHeader(when (sub) { "" -> "Settings"; else -> entries.firstOrNull { it.route == sub }?.title ?: if (sub == "licenses") "Licenses" else "Settings" }, { if (sub.isNotEmpty()) st.settingsSub = "" else back() })
        AnimatedContent(sub, transitionSpec = {
            (if (targetState.isNotEmpty()) slideInHorizontally { it / 4 } + fadeIn() else slideInHorizontally { -it / 4 } + fadeIn()) togetherWith
                (if (targetState.isNotEmpty()) slideOutHorizontally { -it / 4 } + fadeOut() else slideOutHorizontally { it / 4 } + fadeOut())
        }, label = "settings") { route ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 28.dp)) {
                when (route) {
                    "" -> {
                        OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), placeholder = { Text("Search settings") },
                            leadingIcon = { Icon(Icons.Filled.Search, null) }, trailingIcon = { if (query.isNotEmpty()) Icon(Icons.Filled.Close, "Clear", Modifier.pressClick { query = "" }) })
                        val q = query.trim().lowercase()
                        if (q.isNotEmpty()) {
                            val hits = entries.filter { (it.title + " " + it.sub + " " + it.keys).lowercase().contains(q) }
                            if (hits.isEmpty()) Text("No settings match \"$query\"", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Card { hits.forEach { Nav(it) { st.settingsSub = it.route } } }
                        } else {
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                                .pressClick { st.settingsSub = "shields" }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Badge(Icons.Filled.Shield, true)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(if (store.shieldsOn.value) "Shields are up" else "Shields are down", fontSize = 16.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text("${GhostShield.ruleCount} rules, ${store.totalBlocked.value} blocked so far", fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Group("Browsing") { Nav(entries[0], store.engineName) { st.settingsSub = "engine" }; Nav(entries[4]) { st.settingsSub = "toolbar" }; Nav(entries[5]) { st.settingsSub = "startup" } }
                            Group("Protection") { Nav(entries[1]) { st.settingsSub = "shields" }; Nav(entries[6]) { st.settingsSub = "privacy" }; Nav(entries[8]) { st.settingsSub = "sites" } }
                            Group("Look and files") { Nav(entries[7]) { st.settingsSub = "appearance" }; Nav(entries[9]) { st.settingsSub = "downloads" }; Nav(entries[10]) { st.settingsSub = "bookmarks" } }
                            Group("More") { Nav(entries[11]) { st.settingsSub = "reset" }; Nav(entries[12]) { st.settingsSub = "about" } }
                        }
                    }
                    "engine" -> EnginePage(st)
                    "shields" -> ShieldsPage(st)
                    "filtering" -> FilteringPage(st)
                    "elements" -> ElementsPage(st)
                    "toolbar" -> ToolbarPage(st)
                    "startup" -> StartupPage(st)
                    "privacy" -> PrivacyPage(st)
                    "appearance" -> AppearancePage(st)
                    "sites" -> SitesPage(st)
                    "downloads" -> DownloadsPage()
                    "bookmarks" -> BookmarksBackupPage(st)
                    "reset" -> ResetPage(st)
                    "about" -> AboutPage(st)
                    "licenses" -> LicensesPage()
                }
            }
        }
    }
}

@Composable private fun Badge(icon: ImageVector, onContainer: Boolean = false) {
    Box(Modifier.size(38.dp).clip(CircleShape).background(if (onContainer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (onContainer) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
    }
}
@Composable private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) { content() }
}
@Composable private fun Group(title: String, content: @Composable () -> Unit) { SectionTitle(title); Card(content) }
@Composable private fun Nav(e: Entry, value: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressClick { onClick() }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(e.icon)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(e.title, fontSize = 15.sp)
            Text(value ?: e.sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun Toggle(title: String, sub: String?, v: Boolean, on: (Boolean) -> Unit) {
    Box(Modifier.padding(horizontal = 14.dp)) { SwitchRow(title, sub, v, on) }
}
@Composable private fun Radio(label: String, selected: Boolean, icon: (@Composable () -> Unit)? = null, on: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressClick { on() }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(selected, { on() }); if (icon != null) { icon(); Spacer(Modifier.width(12.dp)) }; Text(label, fontSize = 15.sp) }
}
@Composable private fun Note(t: String) { Text(t, Modifier.padding(horizontal = 6.dp, vertical = 6.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable private fun EnginePage(st: BrowserState) {
    val store = st.store
    Card {
        SEARCH_ENGINES.forEachIndexed { i, (name, eu) -> Radio(name, store.engine.value == i, { EngineIcon(name, eu) }) { store.engine.value = i; st.applyAll() } }
        Radio(store.customEngineName.value.ifBlank { "Custom engine" }, store.engine.value >= SEARCH_ENGINES.size, { EngineIcon(store.customEngineName.value.ifBlank { "Custom" }, null) }) {
            if (store.customEngineUrl.value.contains("%s")) { store.engine.value = SEARCH_ENGINES.size; st.applyAll() }
        }
    }
    SectionTitle("Custom engine")
    var name by remember { mutableStateOf(store.customEngineName.value) }
    var url by remember { mutableStateOf(store.customEngineUrl.value) }
    var err by remember { mutableStateOf("") }
    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(url, { url = it; err = "" }, label = { Text("Search URL, use %s for the query") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = err.isNotEmpty(), supportingText = { if (err.isNotEmpty()) Text(err) })
    TextButton(onClick = {
        val u = url.trim()
        if (!(u.startsWith("https://") || u.startsWith("http://")) || !u.contains("%s")) err = "Start with https:// and include %s"
        else { store.customEngineName.value = name.trim().ifBlank { "Custom" }; store.customEngineUrl.value = u; store.engine.value = SEARCH_ENGINES.size; st.applyAll(); st.toast("Saved") }
    }) { Text("Save and use") }
}

@Composable private fun ShieldsPage(st: BrowserState) {
    val store = st.store
    Card {
        Toggle("Block ads & trackers", "Master switch for Ghost Shield", store.shieldsOn.value) { store.shieldsOn.value = it; st.applyAll(); st.tab.web?.reload() }
        Nav(Entry("filtering", "Content filtering", "${GhostShield.ruleCount} rules in lists", Icons.Filled.Shield, ""), null) { st.settingsSub = "filtering" }
        Toggle("Hide ad slots on pages", "Cosmetic filtering", store.cosmetic.value) { store.cosmetic.value = it; st.applyAll() }
        Toggle("Upgrade to HTTPS", "Opens http sites over https when possible", store.httpsUpgrade.value) { store.httpsUpgrade.value = it; st.applyAll() }
        Toggle("Strip tracking parameters", "Removes utm_*, fbclid, gclid and similar from links", store.stripParams.value) { store.stripParams.value = it; st.applyAll() }
        Toggle("Block scripts", "Strict. Many sites will break", store.blockScripts.value) { store.blockScripts.value = it; st.applyAll(); st.tab.web?.reload() }
        Toggle("Block cross-site tracker cookies", "Video and player hosts are never touched", store.blockThirdCookies.value) { store.blockThirdCookies.value = it; st.applyAll() }
        Toggle("Block fingerprinting", "Default for sites without their own setting", store.fpDefault.value) { store.fpDefault.value = it; st.applyAll() }
        Toggle("Normalise language", "Sites see English (US) only", store.langNorm.value) { store.langNorm.value = it; st.applyAll() }
        Toggle("Block social media embeds", "Facebook, X, LinkedIn, Pinterest widgets", store.socialBlock.value) { store.socialBlock.value = it; st.applyAll() }
        Toggle("Send Global Privacy Control", null, store.gpc.value) { store.gpc.value = it; st.applyAll() }
        Toggle("Send Do Not Track", "Off by default", store.dnt.value) { store.dnt.value = it; st.applyAll() }
        Toggle("Open links in other apps", "Lets sites open installed apps", store.appLinks.value) { store.appLinks.value = it; st.applyAll() }
        Toggle("Block elements in private tabs", "Apply your hidden elements in private tabs too", store.elemPriv.value) { store.elemPriv.value = it; st.applyAll() }
    }
    SectionTitle("WebRTC IP handling")
    Card {
        Radio("Default", store.webrtc.value == 0) { store.webrtc.value = 0; st.applyAll() }
        Radio("Do not leak local IP (relay only)", store.webrtc.value == 1) { store.webrtc.value = 1; st.applyAll() }
        Radio("Disable WebRTC", store.webrtc.value == 2) { store.webrtc.value = 2; st.applyAll() }
    }
    Note("WebRTC changes apply to pages you open after the change.")
    Card { Nav(Entry("elements", "Blocked elements", "${store.hiddenCount()} hidden on ${store.hiddenAll().size} sites", Icons.Filled.Delete, ""), null) { st.settingsSub = "elements" } }
}

@Composable private fun FilteringPage(st: BrowserState) {
    val store = st.store
    val ctx = LocalContext.current
    var updating by remember { mutableStateOf(false) }
    var reloading by remember { mutableStateOf(0) }
    var msg by remember { mutableStateOf("") }
    LaunchedEffect(updating) {
        if (updating) {
            val n = withContext(Dispatchers.IO) { GhostShield.update(ctx) }
            if (n > 0) { store.filterUpdated.value = System.currentTimeMillis(); store.saveSettings(); withContext(Dispatchers.IO) { GhostShield.load(ctx) }; reloading++ }
            msg = if (n > 0) "Updated $n lists" else "Could not download lists (no internet?)"
            updating = false
        }
    }
    val off = store.listOff.value.split(',').filter { it.isNotBlank() }.toSet()
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${GhostShield.ruleCount} rules loaded", fontSize = 15.sp)
            Text(if (msg.isNotEmpty()) msg else if (store.filterUpdated.value == 0L) "Using bundled lists" else "Updated " + java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(store.filterUpdated.value)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { msg = ""; updating = true }, enabled = !updating) { Text(if (updating) "Updating..." else "Update lists") }
    }
    Card {
        GhostShield.LISTS.forEach { (id, _) ->
            val on = id !in off
            val count = GhostShield.listCounts[id]
            Toggle(filterName(id), if (!on) "Off" else if (count != null) "$count rules" else "Loading...", on) { v ->
                val next = if (v) off - id else off + id
                store.listOff.value = next.joinToString(","); store.saveSettings()
                GhostShield.disabledLists = next
                st.toast("Reloading filters")
                Thread { GhostShield.load(ctx); android.os.Handler(android.os.Looper.getMainLooper()).post { reloading++; st.toast("${GhostShield.ruleCount} rules") } }.start()
            }
        }
    }
    Note("Turning a list off or on rebuilds the engine. Open pages keep their old rules until reloaded.")
    if (reloading < 0) Spacer(Modifier.height(1.dp))
}

@Composable private fun ElementsPage(st: BrowserState) {
    val store = st.store
    var tick by remember { mutableStateOf(0) }
    val all = remember(tick) { store.hiddenAll() }
    if (all.isEmpty()) Note("Nothing blocked yet. Open Shields on a page and choose Block element.")
    all.forEach { (host, sels) ->
        SectionTitle(host)
        Card {
            sels.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s, Modifier.weight(1f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Filled.Delete, "Remove", Modifier.pressClick { store.removeHidden(host, s); tick++ })
                }
            }
        }
    }
    if (all.isNotEmpty()) TextButton(onClick = { store.clearAllHidden(); tick++ }) { Text("Clear all blocked elements") }
}

@Composable private fun ToolbarPage(st: BrowserState) {
    val store = st.store
    Card {
        Toggle("Close tabs on exit", "Start fresh next time you open the browser", store.closeTabsOnExit.value) { store.closeTabsOnExit.value = it; st.applyAll() }
    }
    Card {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
            TextButton(onClick = { st.openBlankTab(false); st.toast("New tab opened") }) { Text("New tab") }
            TextButton(onClick = { st.openBlankTab(true); st.toast("New private tab opened") }) { Text("New private tab") }
            TextButton(onClick = { st.closeAll(); st.toast("Tabs closed") }) { Text("Close all (${st.tabs.size})") }
        }
    }
    Note("Open tabs are restored next time unless Close tabs on exit is on. Private tabs are never restored.")
}

@Composable private fun StartupPage(st: BrowserState) {
    val store = st.store
    var home by remember { mutableStateOf(store.homepage.value) }
    OutlinedTextField(home, { home = it; store.homepage.value = it.trim(); store.saveSettings() }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        label = { Text("Homepage (empty = new tab page)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
    Row {
        TextButton(onClick = { val u = st.tab.url; if (u.startsWith("http")) { home = u; store.homepage.value = u; store.saveSettings(); st.toast("Homepage set") } else st.toast("Open a page first") }) { Text("Use current page") }
        TextButton(onClick = { home = ""; store.homepage.value = ""; store.saveSettings() }) { Text("Use new tab page") }
    }
}

@Composable private fun PrivacyPage(st: BrowserState) {
    val store = st.store
    var dlg by remember { mutableStateOf(false) }
    var cHist by remember { mutableStateOf(true) }
    var cCook by remember { mutableStateOf(true) }
    var cCache by remember { mutableStateOf(true) }
    Card {
        Stat("Ads & trackers blocked", "${store.totalBlocked.value}")
        Stat("Pages in history", "${store.history.size}")
        Stat("Sites with Shields down", "${store.shieldOff.size}")
        Stat("Elements you blocked", "${store.hiddenCount()}")
        Stat("Bookmarks", "${store.bookmarks.size}")
    }
    SectionTitle("Data")
    Card {
        Toggle("Save browsing history", null, store.saveHistory.value) { store.saveHistory.value = it; st.applyAll() }
        Toggle("Clear data on exit", "History, cookies and cache when the browser closes", store.clearOnExit.value) { store.clearOnExit.value = it; st.applyAll() }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) { TextButton(onClick = { dlg = true }) { Text("Delete browsing data...") } }
    }
    SectionTitle("Private tabs")
    Card {
        Toggle("Allow screenshots in private tabs", "Off: private tabs are hidden from screenshots and recents", store.privShots.value) { store.privShots.value = it; st.applyAll() }
        Toggle("Lock private tabs", "Ask for fingerprint or screen lock after leaving the app", store.lockPrivate.value) { store.lockPrivate.value = it; st.applyAll() }
    }
    if (dlg) AlertDialog(onDismissRequest = { dlg = false }, title = { Text("Delete browsing data") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(cHist, { cHist = it }); Text("Browsing history (${store.history.size})") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(cCook, { cCook = it }); Text("Cookies and site data") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(cCache, { cCache = it }); Text("Cached images and files") }
            }
        },
        confirmButton = { TextButton(onClick = { st.clearData(cHist, cCook, cCache); dlg = false; st.toast("Deleted") }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { dlg = false }) { Text("Cancel") } })
}
@Composable private fun Stat(label: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) { Text(label, Modifier.weight(1f), fontSize = 15.sp); Text(v, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary) }
}

@Composable private fun AppearancePage(st: BrowserState) {
    val store = st.store
    SectionTitle("Theme")
    Card { listOf("System", "Dark", "AMOLED black", "Light").forEachIndexed { i, n -> Radio(n, store.theme.value == i) { store.theme.value = i; store.saveSettings() } } }
    Spacer(Modifier.height(8.dp))
    Card {
        Toggle("Desktop site by default", null, store.desktop.value) { store.desktop.value = it; st.tabs.forEach { t -> t.deskOv = null }; st.applyAll(); st.tab.web?.reload() }
        Toggle("Force dark pages", "Darkens pages that have no dark mode", store.forceDark.value) { store.forceDark.value = it; st.applyAll() }
    }
    Text("Text size: ${store.textZoom.value}%", Modifier.padding(start = 6.dp, top = 12.dp))
    Slider(value = store.textZoom.value.toFloat(), onValueChange = { store.textZoom.value = ((it / 10).toInt() * 10).coerceIn(50, 200) }, onValueChangeFinished = { st.applyAll() }, valueRange = 50f..200f)
}

@Composable private fun SitesPage(st: BrowserState) {
    val store = st.store
    var tick by remember { mutableStateOf(0) }
    val hosts = remember(tick, store.shieldOff.size) { store.siteHosts() }
    if (hosts.isEmpty()) Note("No site has its own settings yet. Change Shields on a page to add one.")
    Card {
        hosts.forEach { h ->
            val c = store.cfgFor(h)
            val down = store.shieldOff.contains(h)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(h, fontSize = 15.sp)
                    val bits = ArrayList<String>()
                    bits.add(if (down) "Shields down" else "Shields up")
                    bits.add(when (c.level) { 1 -> "Standard"; 2 -> "Allow all"; else -> "Aggressive" })
                    if (c.scripts) bits.add("scripts blocked")
                    if (c.shred != 0) bits.add(if (c.shred == 1) "shred when site closes" else "shred when app closes")
                    if (store.hiddenFor(h).isNotEmpty()) bits.add("${store.hiddenFor(h).size} hidden")
                    Text(bits.joinToString(", "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { store.setShieldsFor(h, down); tick++ }) { Text(if (down) "Shields up" else "Shields down") }
                Icon(Icons.Filled.Delete, "Reset site", Modifier.pressClick { store.forgetSite(h); tick++ })
            }
        }
    }
}

@Composable private fun DownloadsPage() {
    val ctx = LocalContext.current
    Card {
        Stat("Saved to", "Downloads folder")
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            TextButton(onClick = { runCatching { ctx.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text("Open downloads") }
        }
    }
    Note("Downloads use the system download manager, with the page's cookies, so they appear in the notification shade and the Downloads app.")
}

@Composable private fun BookmarksBackupPage(st: BrowserState) {
    val store = st.store
    val ctx = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) runCatching { ctx.contentResolver.openOutputStream(u)?.use { it.write(store.bookmarksJson().toByteArray()) }; st.toast("Exported ${store.bookmarks.size} bookmarks") }.onFailure { st.toast("Export failed") }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            val txt = runCatching { ctx.contentResolver.openInputStream(u)?.use { String(it.readBytes()) } }.getOrNull()
            val n = if (txt == null) -1 else store.importBookmarks(txt)
            st.toast(if (n < 0) "That file is not a bookmarks backup" else "Imported $n new bookmarks")
        }
    }
    Stat("Bookmarks now", "${store.bookmarks.size}")
    Row {
        TextButton(onClick = { export.launch("ghost-web-bookmarks.json") }) { Text("Export to file") }
        TextButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Import from file") }
    }
}

@Composable private fun ResetPage(st: BrowserState) {
    var confirm by remember { mutableStateOf(false) }
    Note("Resets search engine, Shields, privacy, theme and site settings to their defaults. Bookmarks and history are kept.")
    TextButton(onClick = { confirm = true }) { Text("Reset all settings...") }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Reset settings?") }, text = { Text("This cannot be undone.") },
        confirmButton = { TextButton(onClick = { st.store.resetSettings(); GhostShield.disabledLists = st.store.listOff.value.split(',').filter { it.isNotBlank() }.toSet(); st.applyAll(); confirm = false; st.settingsSub = ""; st.toast("Settings reset") }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}

@Composable private fun AboutPage(st: BrowserState) {
    val ctx = LocalContext.current
    val wv = remember { runCatching { WebView.getCurrentWebViewPackage()?.let { it.packageName + " " + it.versionName } }.getOrNull() ?: "Unknown" }
    Card {
        Stat("Browser", "Ghost Web")
        Stat("Web engine", wv)
        Stat("Filter rules", "${GhostShield.ruleCount}")
    }
    Card { Nav(Entry("licenses", "Licenses", "Open source components and filter lists", Icons.Filled.Security, ""), null) { st.settingsSub = "licenses" } }
    Note("Tabs, private tabs, bookmarks, history and Ghost Shield ad blocking are built on the system WebView.")
    if (ctx == null) Spacer(Modifier.height(1.dp))
}

@Composable private fun LicensesPage() {
    val items = listOf(
        "adblock-rust" to "Network and cosmetic filter engine. Mozilla Public License 2.0. Source: github.com/brave/adblock-rust",
        "EasyList and EasyPrivacy" to "Filter lists by the EasyList authors. Dual licensed GPLv3 and CC BY-SA 3.0. Used unmodified as data. easylist.to",
        "uBlock Origin filter lists" to "Filter lists from uAssets. GPLv3. Used unmodified as data. github.com/uBlockOrigin/uAssets",
        "Site-fix and extra ad lists" to "Lists from github.com/brave/adblock-lists. Mozilla Public License 2.0. Used unmodified as data.",
        "AdGuard base filter" to "AdGuard filter list. GPLv3. Used unmodified as data. adguard.com",
        "Indian regional list" to "Maintained by the ABP community. easylist-downloads.adblockplus.org",
        "Ad server hosts" to "Peter Lowe's ad server list. pgl.yoyo.org/adservers",
    )
    items.forEach { (n, d) ->
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text(n, fontSize = 15.sp); Text(d, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
