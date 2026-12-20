package com.ghostsensei.drive.ui.web

import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import com.ghostsensei.drive.ui.fadeUpIn
import com.ghostsensei.drive.ui.pressClick
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.ViewGroup
import android.widget.FrameLayout
import android.net.Uri
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ghost Web: full in-app browser (opened from the top of the side drawer).
 * Tabs, private tabs, bookmarks, history, downloads, find in page, desktop site, per-site Ghost Shield,
 * HTTPS upgrade, settings. Own code; no Brave code, name or logo. Not a system browser (no default-browser prompt).
 */
@Composable
fun WebBrowserScreen(onBack: () -> Unit, setBackHandler: (() -> Unit) -> Unit = {}) {
    val ctx = LocalContext.current
    val st = remember { BrowserState(ctx, WebStore(ctx)) }
    var screen by remember { mutableStateOf("browser") }
    LaunchedEffect(Unit) {
        WebLaunch.pending.collect { p ->
            if (p != null) { WebLaunch.pending.value = null; st.standalone = p.second; st.newTab(p.first, false) }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> st.onFileResult(r.resultCode, r.data) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res -> st.onPermResult(res) }
    st.launchFile = { fileLauncher.launch(it) }
    st.launchPerms = { permLauncher.launch(it) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            GhostShield.disabledLists = st.store.listOff.value.split(',').filter { it.isNotBlank() }.toSet()
            if (!GhostShield.ready) GhostShield.load(ctx)
            val age = System.currentTimeMillis() - st.store.filterUpdated.value
            if (age > 3L * 24 * 3600 * 1000) {
                val n = GhostShield.update(ctx)
                if (n > 0) { st.store.filterUpdated.value = System.currentTimeMillis(); st.store.saveSettings() }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { st.dispose() } }

    // Site video fullscreen: landscape, immersive bars, cutout used; everything is restored when it ends.
    val customActive = st.customView != null
    DisposableEffect(customActive) {
        var restore: (() -> Unit)? = null
        if (customActive) {
            var c: android.content.Context? = ctx
            while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
            val act = c as? android.app.Activity
            if (act != null) runCatching {
                val prevOri = act.requestedOrientation
                val lp = act.window.attributes
                val prevCut = if (android.os.Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode else 0
                val ctl = androidx.core.view.WindowCompat.getInsetsController(act.window, act.window.decorView)
                act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                if (android.os.Build.VERSION.SDK_INT >= 28) { lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES; act.window.attributes = lp }
                ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                restore = {
                    runCatching {
                        act.requestedOrientation = prevOri
                        ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                        if (android.os.Build.VERSION.SDK_INT >= 28) { val l2 = act.window.attributes; l2.layoutInDisplayCutoutMode = prevCut; act.window.attributes = l2 }
                    }
                }
            }
        }
        onDispose { restore?.invoke() }
    }

    val focus = LocalFocusManager.current
    val doBack: () -> Unit = {
        when {
            st.customView != null -> st.hideCustomView()
            screen == "settings" && st.settingsSub.isNotEmpty() -> st.settingsSub = ""
            screen != "browser" -> screen = "browser"
            st.findOpen -> st.closeFind()
            st.goBackSmart(st.tab) -> Unit
            !st.tab.ntp -> st.setHome(st.tab, "back, no history")
            st.tabs.size > 1 -> st.closeTab(st.cur)
            else -> { focus.clearFocus(); onBack() }
        }
    }
    androidx.compose.runtime.SideEffect { setBackHandler(doBack) }
    BackHandler { doBack() }

    ThemeWrap(st.store.theme.value) {
    Box(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding()) {
                when (screen) {
                    "tabs" -> PageEnter { TabsPage(st) { screen = "browser" } }
                    "bookmarks" -> PageEnter { BookmarksPage(st, { screen = "browser" }) }
                    "history" -> PageEnter { HistoryPage(st, { screen = "browser" }) }
                    "settings" -> PageEnter { SettingsScreen(st) { screen = "browser" } }
                    else -> BrowserMain(st, onBack) { screen = it }
                }
            }
        }
        st.customView?.let { v ->
            AndroidView(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                factory = { c -> FrameLayout(c).apply { setBackgroundColor(android.graphics.Color.BLACK); (v.parent as? ViewGroup)?.removeView(v); addView(v) } },
            )
        }
        st.permReq?.let { r ->
            val what = r.resources.joinToString(" and ") { if (it.contains("video")) "camera" else if (it.contains("audio")) "microphone" else "device access" }
            AlertDialog(onDismissRequest = { st.answerPerm(false) },
                title = { Text("Allow ${hostOf(r.origin.toString()) ?: "this site"}?") },
                text = { Text("This site wants to use your $what.") },
                confirmButton = { TextButton(onClick = { st.answerPerm(true) }) { Text("Allow") } },
                dismissButton = { TextButton(onClick = { st.answerPerm(false) }) { Text("Block") } })
        }
        st.geoReq?.let { g ->
            AlertDialog(onDismissRequest = { st.answerGeo(false) },
                title = { Text("Allow ${hostOf(g.first) ?: g.first}?") },
                text = { Text("This site wants to know your location.") },
                confirmButton = { TextButton(onClick = { st.answerGeo(true) }) { Text("Allow") } },
                dismissButton = { TextButton(onClick = { st.answerGeo(false) }) { Text("Block") } })
        }
        st.preview?.let { pt ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { st.closePreview() }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 48.dp).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { st.closePreview() }) { Icon(Icons.Filled.Close, "Close preview") }
                        Text(pt.title.ifBlank { displayOf(pt) }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { val u = pt.web?.url ?: pt.url; val p = pt.priv; st.closePreview(); st.newTab(u, p) }) { Text("Open in tab") }
                    }
                    LoadBar(pt.progress, pt.progress in 1..99)
                    androidx.compose.runtime.key(pt.id) {
                        AndroidView(modifier = Modifier.fillMaxSize(), factory = { _ -> val w = st.ensureWeb(pt); (w.parent as? ViewGroup)?.removeView(w); w })
                    }
                }
            }
        }
        st.linkMenu?.let { hit ->
            val url = hit.url
            val dl = when (st.mediaKind(url)) {
                "video" -> "Download video"
                "audio" -> "Download audio"
                "stream" -> "Download video (stream)"
                "image" -> "Download image"
                "pdf" -> "Download PDF"
                else -> "Download file"
            }
            val items = when {
                !hit.image -> listOf("Open in new tab", "Open in new private tab", "Open in background tab", "Preview page", dl, "Copy link", "Copy link text", "Share link", "Add this site")
                !hit.inLink -> listOf("Open image in new tab", "Open image in background tab", "Download image", "Copy image address", "Share image", "Add this site")
                else -> listOf("Open in new tab", "Open image in new tab", "Download image", dl, "Copy link", "Copy image address", "Share link", "Add this site")
            }
            AlertDialog(onDismissRequest = { st.linkMenu = null },
                title = { Text(url, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        for (it in items) Text(it, Modifier.fillMaxWidth().pressClick {
                            st.linkMenu = null
                            when (it) {
                                "Open in new tab", "Open image in new tab" -> st.newTab(url, st.tab.priv)
                                "Open in new private tab" -> st.newTab(url, true)
                                "Open in background tab" -> st.openBackground(url, st.tab.priv)
                                "Open image in background tab" -> st.openBackground(url, st.tab.priv)
                                "Preview page" -> st.openPreview(url, st.tab.priv)
                                "Download image" -> st.download(url, null, null, null)
                                "Download file", "Download video", "Download audio", "Download video (stream)", "Download PDF" -> st.downloadSmart(url)
                                "Copy link", "Copy image address" -> st.copy(url)
                                "Copy link text" -> st.copyLinkText(url)
                                "Share link", "Share image" -> st.shareUrl(url)
                                "Add this site" -> st.addThisSite(st.tab.title, st.tab.url)
                            }
                        }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                },
                confirmButton = { TextButton(onClick = { st.linkMenu = null }) { Text("Cancel") } })
        }
    }
        PrivateGuards(st)
    }
}

private fun displayOf(t: BTab): String {
    if (t.ntp) return ""
    val h = hostOf(t.url) ?: return t.url
    return h.removePrefix("www.")
}

@Composable
private fun BrowserMain(st: BrowserState, onExit: () -> Unit, go: (String) -> Unit) {
    val exitToDrive = onExit
    val ctx0 = LocalContext.current
    val tab = st.tab
    var editing by remember { mutableStateOf(false) }
    var tfv by remember { mutableStateOf(TextFieldValue("")) }
    var menu by remember { mutableStateOf(false) }
    var shieldDlg by remember { mutableStateOf(false) }
    LaunchedEffect(st.pickManage) { if (st.pickManage > 0) shieldDlg = true }
    var licDlg by remember { mutableStateOf(false) }
    var scDlg by remember { mutableStateOf(false) }
    var scTitle by remember { mutableStateOf("") }
    if (scDlg) AlertDialog(onDismissRequest = { scDlg = false }, title = { Text("Install & create shortcut") },
        text = { Column {
            androidx.compose.material3.OutlinedTextField(value = scTitle, onValueChange = { scTitle = it }, singleLine = true, label = { Text("Name") })
            Spacer(Modifier.height(8.dp))
            Text("Adds this site to your home screen as its own app window, without the address bar. Shields stay on.", fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { scDlg = false; st.pinShortcut(tab, scTitle, true) }) { Text("Install") } },
        dismissButton = { TextButton(onClick = { scDlg = false }) { Text("Cancel") } })
    val kb = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val store = st.store
    val fr = remember { FocusRequester() }

    if (licDlg) AlertDialog(onDismissRequest = { licDlg = false }, title = { Text("Licenses & credits") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Ghost Shield uses free community filter lists. Each list belongs to its authors and is used under its own license:", fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Text("EasyList, EasyPrivacy, EasyList Cookie/Annoyances, IndianList: easylist.to / Adblock Plus community (GPLv3+ and CC BY-SA 3.0).\n\nuBlock Origin filter lists (uAssets): Raymond Hill and contributors (GPLv3).\n\nAdGuard Base filter: AdGuard (GPLv3).\n\nBrave adblock-lists: Brave Software (MPL 2.0).\n\nPeter Lowe's ad server list: pgl.yoyo.org.\n\nThe lists are not modified by Ghost Web; the full lists are available at the sources above.", fontSize = 12.sp)
        } }, confirmButton = { TextButton(onClick = { licDlg = false }) { Text("Close") } })

    LaunchedEffect(tab.id, tab.url, editing) { if (!editing) tfv = TextFieldValue(displayOf(tab)) }

    fun submit(raw: String) {
        kb?.hide(); focus.clearFocus(); editing = false
        st.navigate(tab, raw)
    }

    Column(Modifier.fillMaxSize()) {
        // top address bar
        if (!st.standalone) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 6.dp, vertical = 4.dp).zIndex(2f), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(36.dp).pressClick { shieldDlg = true }, contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Shield, "Ghost Shield", Modifier.size(20.dp),
                        tint = if (store.shieldsFor(tab.pageHost)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                }
                if (!tab.ntp) Box(Modifier.size(36.dp).pressClick { focus.clearFocus(); st.setHome(tab, "home icon beside shield") }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Home, "Home", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (tab.priv) Icon(Icons.Filled.VisibilityOff, "Private", Modifier.size(16.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!tab.ntp && tab.url.startsWith("https://") && !editing) Icon(Icons.Filled.Lock, null, Modifier.size(14.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                    if (tfv.text.isEmpty() && !editing) Text("Search or type URL", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                    BasicTextField(
                        value = tfv, onValueChange = { tfv = it },
                        singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit(tfv.text) }),
                        modifier = Modifier.fillMaxWidth().focusRequester(fr).onFocusChanged {
                            if (it.isFocused && !editing) { editing = true; val full = if (tab.ntp) "" else tab.url; tfv = TextFieldValue(full, TextRange(0, full.length)) }
                            else if (!it.isFocused && editing) editing = false
                        },
                    )
                }
                if (editing && tfv.text.isNotEmpty()) IconButton(onClick = { tfv = TextFieldValue("") }, Modifier.size(36.dp)) { Icon(Icons.Filled.Close, "Clear", Modifier.size(18.dp)) }
                else if (!tab.ntp && tab.progress in 1..99) IconButton(onClick = { tab.web?.stopLoading() }, Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, "Stop", Modifier.size(18.dp))
                }
            }
            Box(Modifier.padding(start = 6.dp).size(36.dp).pressClick { exitToDrive() }, contentAlignment = Alignment.Center) {
                    val appIcon = remember { runCatching { run { val d = ctx0.packageManager.getApplicationIcon(ctx0.packageName); val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); d.setBounds(0, 0, 96, 96); d.draw(c); b.asImageBitmap() } }.getOrNull() }
                    if (appIcon != null) Image(appIcon, "Open Ghost Drive", Modifier.size(30.dp).clip(CircleShape))
                    else Icon(painterResource(com.ghostsensei.drive.R.drawable.ic_web_ghost), "Open Ghost Drive", Modifier.size(22.dp))
                }
        }
        if (st.findOpen) FindBar(st)
        LoadBar(tab.progress, tab.progress in 1..99 && !tab.ntp)
        WebDownloadRows()
        val slowLoad by produceState(false, tab.id, tab.url, tab.progress in 1..99) {
            value = false
            if (tab.progress in 1..99) { delay(12000); value = tab.progress in 1..99 }
        }
        var offerDismissed by remember(tab.id, tab.url) { mutableStateOf(false) }
        val offerHost = tab.pageHost
        if (!tab.ntp && !offerDismissed && offerHost != null && st.store.shieldsFor(offerHost) && (tab.failed || slowLoad)) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (tab.failed) "This page did not load." else "This page is slow or incomplete.", Modifier.weight(1f), fontSize = 13.sp)
                TextButton(onClick = { st.store.setShieldsFor(offerHost, false); st.applyAll(); tab.failed = false; tab.web?.reload() }) { Text("Reload with Shields down") }
                IconButton(onClick = { offerDismissed = true }, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Close, "Dismiss", Modifier.size(18.dp)) }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            var refreshing by remember { mutableStateOf(false) }
            LaunchedEffect(tab.progress, tab.id) { if (tab.progress >= 100 || tab.progress == 0) refreshing = false }
            androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { if (!tab.ntp) { refreshing = true; tab.web?.reload() } },
                modifier = Modifier.fillMaxSize(),
            ) {
                androidx.compose.runtime.key(tab.id) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { _ -> val w = st.ensureWeb(tab); (w.parent as? ViewGroup)?.removeView(w); w },
                        onRelease = { },
                    )
                }
            }
            if (tab.ntp) NewTabPage(st, tab, onSearch = { runCatching { fr.requestFocus() } }) { u -> st.navigate(tab, u) }
            if (editing) Suggestions(st, tfv.text, onPick = { submit(it) })
        }

        // bottom bar
        if (!st.standalone) Row(Modifier.fillMaxWidth().height(52.dp).background(MaterialTheme.colorScheme.surface), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (st.goBackSmart(tab)) Unit
                else if (!tab.ntp) st.setHome(tab, "back button, no history")
                else if (st.tabs.size > 1) st.closeTab(st.cur)
                else { focus.clearFocus(); exitToDrive() }
            }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            IconButton(onClick = { focus.clearFocus(); st.setHome(tab, "home button") }) { Icon(Icons.Filled.Home, "Home") }
            IconButton(onClick = { go("bookmarks") }) { Icon(Icons.Filled.Bookmark, "Bookmarks") }
            IconButton(onClick = { runCatching { fr.requestFocus() } }) { Icon(Icons.Filled.Search, "Search") }
            IconButton(onClick = { st.captureThumb(tab); go("tabs") }) {
                Box(Modifier.size(24.dp).border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    Text("${st.tabs.size}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val bm = store.isBookmarked(tab.url)
                    val mi = remember { intArrayOf(0) }
                    @Composable fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean = true, onClick: () -> Unit) =
                        DropdownMenuItem(modifier = Modifier.fadeUpIn(mi[0]++), text = { Text(label) }, leadingIcon = { Icon(icon, null) }, enabled = enabled, onClick = { menu = false; onClick() })
                    item("Forward", Icons.AutoMirrored.Filled.ArrowForward, tab.canFwd || (tab.ntp && tab.ntpFwd)) {
                        if (tab.ntp && tab.ntpFwd) { tab.homeHold = false; tab.url = tab.web?.url ?: ""; tab.ntpFwd = false } else tab.web?.goForward()
                    }
                    item("New tab", Icons.Filled.Add) { st.openBlankTab(false) }
                    item("New private tab", Icons.Filled.VisibilityOff) { st.openBlankTab(true) }
                    item(if (bm) "Remove bookmark" else "Add bookmark", if (bm) Icons.Filled.Star else Icons.Filled.StarBorder, !tab.ntp) { store.toggleBookmark(tab.url, tab.title); st.toast(if (bm) "Bookmark removed" else "Bookmarked") }
                    item("Bookmarks", Icons.Filled.Bookmark) { go("bookmarks") }
                    item("History", Icons.Filled.History) { go("history") }
                    item("Downloads", Icons.Filled.Download) { st.openDownloads() }
                    item("Download video on this page", Icons.Filled.Download, !tab.ntp) { st.downloadVideoOnPage() }
                    item("Licenses & credits", Icons.Filled.Bookmark) { licDlg = true }
                    item("Share", Icons.Filled.Share, !tab.ntp) { st.shareUrl(tab.url) }
                    item("Copy link", Icons.Filled.ContentCopy, !tab.ntp) { st.copy(tab.url) }
                    item("Find in page", Icons.Filled.Search, !tab.ntp) { st.findOpen = true }
                    item("Install & create shortcut", Icons.Filled.Add, tab.url.startsWith("http")) { scTitle = tab.title.trim().ifEmpty { (hostOf(tab.url) ?: "").removePrefix("www.") }; scDlg = true }
                    item("Add this site", Icons.Filled.Add, tab.url.startsWith("http")) { st.addThisSite(tab.title, tab.url) }
                    item(if (st.isDesk(tab)) "Mobile site" else "Desktop site", Icons.Filled.Refresh, !tab.ntp) { st.toggleDesktop(tab) }
                    item("Settings", Icons.Filled.Settings) { go("settings") }
                    item("Close Ghost Web", Icons.Filled.Close) { onExit() }
                }
            }
        }
    }

    if (shieldDlg) ShieldDialog(st, tab) { shieldDlg = false }
}

@Composable
private fun FindBar(st: BrowserState) {
    var q by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = q, onValueChange = { q = it; st.find(it) }, singleLine = true, modifier = Modifier.weight(1f),
            placeholder = { Text("Find in page") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { st.findNext(true) }),
        )
        Text(if (q.isEmpty()) "" else "${if (st.findTotal == 0) 0 else st.findIdx + 1}/${st.findTotal}", Modifier.padding(horizontal = 6.dp), fontSize = 13.sp)
        IconButton(onClick = { st.findNext(false) }) { Icon(Icons.Filled.KeyboardArrowUp, "Previous") }
        IconButton(onClick = { st.findNext(true) }) { Icon(Icons.Filled.KeyboardArrowDown, "Next") }
        IconButton(onClick = { st.closeFind() }) { Icon(Icons.Filled.Close, "Close") }
    }
}

@Composable
private fun Suggestions(st: BrowserState, q: String, onPick: (String) -> Unit) {
    val store = st.store
    val query = q.trim()
    val rows = remember(query, store.history.size, store.bookmarks.size) {
        if (query.isEmpty()) emptyList<Pair<String, String>>() else {
            val ql = query.lowercase()
            val out = ArrayList<Pair<String, String>>()
            for (b in store.bookmarks) if (b.url.lowercase().contains(ql) || b.title.lowercase().contains(ql)) out.add(b.title to b.url)
            for (h in store.history) { if (out.size >= 7) break; if ((h.url.lowercase().contains(ql) || h.title.lowercase().contains(ql)) && out.none { it.second == h.url }) out.add(h.title to h.url) }
            out.take(7)
        }
    }
    var online by remember { mutableStateOf(emptyList<String>()) }
    androidx.compose.runtime.LaunchedEffect(query) {
        if (query.length < 1 || query.contains("://")) { online = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(150)
        online = withContext(Dispatchers.IO) {
            runCatching {
                val base = store.searchBase
                val url = if (base.contains("duckduckgo")) "https://duckduckgo.com/ac/?type=list&q=" + Uri.encode(query)
                    else if (base.contains("bing.com")) "https://api.bing.com/osjson.aspx?query=" + Uri.encode(query)
                    else "https://suggestqueries.google.com/complete/search?client=firefox&q=" + Uri.encode(query)
                val c = okhttp3.OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(4)).build()
                c.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                    val a = org.json.JSONArray(r.body?.string() ?: "[]").getJSONArray(1)
                    (0 until a.length()).map { a.get(it).let { x -> if (x is org.json.JSONObject) x.optString("phrase") else x.toString() } }.filter { it.isNotBlank() }.take(8)
                }
            }.getOrDefault(emptyList())
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(online) { sug ->
                Row(Modifier.fillMaxWidth().pressClick { onPick(sug) }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.size(12.dp))
                    Text(sug, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (query.isNotEmpty() && online.isEmpty()) item {
                Row(Modifier.fillMaxWidth().pressClick { onPick(query) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null, Modifier.size(20.dp)); Spacer(Modifier.size(12.dp))
                    Text("Search \"$query\"", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(rows) { (title, url) ->
                Column(Modifier.fillMaxWidth().pressClick { onPick(url) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(title.ifBlank { url }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(url, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NewTabPage(st: BrowserState, tab: BTab, onSearch: () -> Unit, open: (String) -> Unit) {
    val store = st.store
    val total = store.totalBlocked.value
    val kb = total * 28L
    val sites = remember(store.pinnedSites.size, store.bookmarks.size, store.history.size) {
        val out = ArrayList<Pair<String, String>>()
        for (p in store.pinnedSites) if (out.size < 8) out.add(p.title to p.url)
        for (b in store.bookmarks) if (out.size < 8 && out.none { hostOf(it.second) == hostOf(b.url) }) out.add(b.title to b.url)
        val freq = store.history.groupBy { hostOf(it.url) ?: "" }.filterKeys { it.isNotEmpty() }.entries.sortedByDescending { it.value.size }
        for (e in freq) if (out.size < 8 && out.none { hostOf(it.second) == e.key }) out.add((e.value.first().title.ifBlank { e.key }) to e.value.first().url)
        for ((n, u) in listOf("Google" to "https://www.google.com/", "YouTube" to "https://m.youtube.com/", "Facebook" to "https://m.facebook.com/", "Instagram" to "https://www.instagram.com/", "Wikipedia" to "https://www.wikipedia.org/", "Amazon" to "https://www.amazon.in/", "Flipkart" to "https://www.flipkart.com/", "Cricbuzz" to "https://www.cricbuzz.com/")) if (out.size < 8 && out.none { hostOf(it.second) == hostOf(u) }) out.add(n to u)
        out
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            Image(painterResource(com.ghostsensei.drive.R.drawable.ic_ghost_big), null, Modifier.size(84.dp))
            Text(if (tab.priv) "Private tab" else "Ghost Web", fontSize = 26.sp, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(27.dp)).background(MaterialTheme.colorScheme.surfaceVariant).pressClick { onSearch() }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, Modifier.size(22.dp)); Spacer(Modifier.size(12.dp))
                Text("Search or type a URL", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (tab.priv) Text("History and site data of private tabs are not saved.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            var engDlg by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp)).background(MaterialTheme.colorScheme.surfaceVariant).pressClick { engDlg = true }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null, Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text("Search engines", fontSize = 14.sp, maxLines = 1)
                }
                Row(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp)).background(MaterialTheme.colorScheme.surfaceVariant).pressClick { st.openBlankTab(true) }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VisibilityOff, null, Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text("Incognito", fontSize = 14.sp, maxLines = 1)
                }
            }
            if (engDlg) AlertDialog(onDismissRequest = { engDlg = false }, title = { Text("Search engine") },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    SEARCH_ENGINES.forEachIndexed { i, e ->
                        Row(Modifier.fillMaxWidth().fadeUpIn(i).pressClick { store.engine.value = i; store.saveSettings(); engDlg = false }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = store.engine.value == i, onClick = { store.engine.value = i; store.saveSettings(); engDlg = false })
                            EngineIcon(e.first, e.second)
                            Text(e.first, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                    if (store.customEngineUrl.value.contains("%s")) {
                        val ci = SEARCH_ENGINES.size
                        Row(Modifier.fillMaxWidth().pressClick { store.engine.value = ci; store.saveSettings(); engDlg = false }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = store.engine.value >= ci, onClick = { store.engine.value = ci; store.saveSettings(); engDlg = false })
                            EngineIcon(store.customEngineName.value.ifBlank { "Custom" }, null)
                            Text(store.customEngineName.value.ifBlank { "Custom engine" }, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                } }, confirmButton = { TextButton(onClick = { engDlg = false }) { Text("Close") } })
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBox("$total", "Ads & trackers blocked", Modifier.weight(1f))
                StatBox(if (kb > 1024) "${kb / 1024} MB" else "$kb KB", "Data saved (est.)", Modifier.weight(1f))
                StatBox("${total / 20}s", "Time saved (est.)", Modifier.weight(1f))
            }
            Spacer(Modifier.height(20.dp))
            if (sites.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                val rowsOf = sites.chunked(4)
                for (r in rowsOf) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for ((title, url) in r) Column(Modifier.weight(1f).pressClick(onLongClick = { if (store.isPinned(url)) { store.removePinned(url); st.toast("Removed from home") } }, onClick = { open(url) }), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                            Text((hostOf(url) ?: title).removePrefix("www.").take(1).uppercase(), fontSize = 20.sp)
                        }
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp))
                    }
                    for (k in r.size until 4) Spacer(Modifier.weight(1f))
                }
            } else {
                Text("Search or type a URL above. Your bookmarks and most visited sites appear here.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WebDownloadRows() {
    val rows = WebDownloads.rows
    if (rows.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)) {
        for (r in rows) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                    val frac = if (r.total > 0) (r.done.toFloat() / r.total).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height(3.dp).padding(top = 3.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outlineVariant)) {
                        Box(Modifier.fillMaxWidth(if (frac <= 0f) 0.001f else frac).height(3.dp).background(MaterialTheme.colorScheme.primary))
                    }
                    Text(
                        if (r.error != null) r.error else r.phase + (if (r.total > 0) "  ${r.done * 100 / r.total}%" else ""),
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { WebDownloads.cancel(r.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.Close, "Cancel download", Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ShieldDialog(st: BrowserState, tab: BTab, close: () -> Unit) {
    val store = st.store
    val host = tab.pageHost
    var view by remember { mutableStateOf("main") }   // main | list
    var advanced by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val topPx = with(density) { 64.dp.roundToPx() }
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopCenter,
        offset = androidx.compose.ui.unit.IntOffset(0, topPx),
        onDismissRequest = close,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        PopIn(0f) { androidx.compose.material3.Surface(
            shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp, shadowElevation = 12.dp,
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 360.dp).fillMaxWidth(),
        ) {
            val maxH = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp - 140).dp
            val onSurfVar = MaterialTheme.colorScheme.onSurfaceVariant
            val shownHost = host?.removePrefix("www.")
            Column(Modifier.padding(16.dp).heightIn(max = maxH).verticalScroll(rememberScrollState())) {
                // header: favicon, domain, master switch
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val fav = remember(host, tab.title) { tab.web?.favicon }
                    Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        if (fav != null && fav.width > 0) Image(fav.asImageBitmap(), null, Modifier.size(28.dp).clip(CircleShape))
                        else Text((shownHost?.firstOrNull() ?: 'G').uppercaseChar().toString(), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(shownHost ?: "No site", fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (host != null && store.shieldsFor(host)) "Shields UP" else "Shields DOWN", fontSize = 12.sp, color = onSurfVar)
                    }
                    if (host != null) Switch(checked = store.shieldsFor(host), onCheckedChange = { on -> store.setShieldsFor(host, on); tab.web?.reload() })
                }
                if (!store.shieldsOn.value) Text("Shields are turned off for all sites in Settings.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(10.dp))
                if (view == "list") {
                    Row(Modifier.fillMaxWidth().pressClick { view = "main" }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                        Text("Blocked requests (last 30 this session)", fontSize = 14.sp)
                    }
                    if (st.blockLog.isEmpty()) Text("Nothing blocked yet", fontSize = 12.sp, color = onSurfVar, modifier = Modifier.padding(top = 6.dp))
                    st.blockLog.forEach { Text(it, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = onSurfVar, modifier = Modifier.padding(vertical = 2.dp)) }
                } else if (host != null && store.shieldsFor(host) && view != "main") {
                    var cfg by remember(host) { mutableStateOf(store.cfgFor(host)) }
                    fun save(c: WebStore.SiteCfg) { store.setCfg(host, c); cfg = c; tab.web?.let { st.applySettings(it, tab); it.reload() } }
                    val title = when (view) { "trackers" -> "Block trackers & ads"; "cookies" -> "Block cookies"; else -> "Shred site's data" }
                    Row(Modifier.fillMaxWidth().pressClick { view = "main" }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                        Text(title, fontSize = 15.sp)
                    }
                    val opts = when (view) {
                        "trackers" -> listOf(0 to "Aggressive", 1 to "Standard (third-party only)", 2 to "Allow all")
                        "cookies" -> listOf(0 to "Block all cross-site cookies", 1 to "Block cross-site tracker cookies", 2 to "Allow all cookies")
                        else -> listOf(0 to "Never", 1 to "When site closes", 2 to "When app closes")
                    }
                    val cur = when (view) { "trackers" -> cfg.level; "cookies" -> cfg.cookies; else -> cfg.shred }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp)) {
                        opts.forEach { (v, label) ->
                            val pick = { save(when (view) { "trackers" -> cfg.copy(level = v); "cookies" -> cfg.copy(cookies = v); else -> cfg.copy(shred = v) }) }
                            Row(Modifier.fillMaxWidth().pressClick { pick() }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.RadioButton(selected = cur == v, onClick = { pick() })
                                Text(label, fontSize = 14.sp)
                            }
                        }
                    }
                    if (view == "shred") TextButton(onClick = { st.shred(host); tab.web?.reload(); close() }) { Text("Shred now") }
                } else {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).pressClick { view = "list" }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${tab.blocked} ads & trackers blocked" + (if (tab.hiddenNow > 0) ", ${tab.hiddenNow} elements hidden" else ""), fontSize = 14.sp)
                            Text("${store.totalBlocked.value} in total, ${GhostShield.ruleCount} rules loaded", fontSize = 11.sp, color = onSurfVar)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                    if (host != null && store.shieldsFor(host)) {
                        var cfg by remember(host) { mutableStateOf(store.cfgFor(host)) }
                        fun save(c: WebStore.SiteCfg) { store.setCfg(host, c); cfg = c; tab.web?.let { st.applySettings(it, tab); it.reload() } }
                        Spacer(Modifier.height(10.dp))
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            @Composable fun switchRow(label: String, on: Boolean, set: (Boolean) -> Unit) =
                                Row(Modifier.fillMaxWidth().pressClick { set(!on) }.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(label, Modifier.weight(1f), fontSize = 15.sp); Switch(checked = on, onCheckedChange = { set(it) })
                                }
                            @Composable fun navRow(label: String, value: String, to: String) =
                                Row(Modifier.fillMaxWidth().pressClick { view = to }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { Text(label, fontSize = 15.sp); Text(value, fontSize = 12.sp, color = onSurfVar) }
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                                }
                            switchRow("Block scripts", cfg.scripts) { save(cfg.copy(scripts = it)) }
                            navRow("Shred site's data", when (cfg.shred) { 0 -> "Never"; 1 -> "When site closes"; else -> "When app closes" }, "shred")
                            navRow("Block trackers & ads", when (cfg.level) { 0 -> "Aggressive"; 1 -> "Standard"; else -> "Allow all" }, "trackers")
                            navRow("Block cookies", when (cfg.cookies) { 0 -> "All cross-site"; 1 -> "Cross-site trackers"; else -> "Allow all" }, "cookies")
                            switchRow("Block fingerprinting", cfg.fp) { save(cfg.copy(fp = it)) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            Text("Block element", Modifier.fillMaxWidth().pressClick { close(); st.startPicker(tab) }.padding(horizontal = 14.dp, vertical = 14.dp), fontSize = 15.sp)
                            if (st.hiddenTick >= 0 && store.hiddenFor(host).isNotEmpty()) Text("Clear ${store.hiddenFor(host).size} blocked element(s)", Modifier.fillMaxWidth().pressClick { store.clearHidden(host); st.hiddenTick++; tab.web?.reload() }.padding(horizontal = 14.dp, vertical = 14.dp), fontSize = 15.sp)
                            Text("Reset this site to Shields defaults", Modifier.fillMaxWidth().pressClick { store.resetCfg(host); tab.web?.reload(); close() }.padding(horizontal = 14.dp, vertical = 14.dp), fontSize = 15.sp)
                        }
                    }
                    Text("Changes apply to this site and reload the page.", fontSize = 11.sp, color = onSurfVar, modifier = Modifier.padding(top = 8.dp))
                }
            }
        } }
    }
}

@Composable
internal fun PageHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text(title, Modifier.weight(1f), fontSize = 20.sp)
        actions()
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TabsPage(st: BrowserState, back: () -> Unit) {
    var privMode by remember { mutableStateOf(st.tab.priv) }
    var query by remember { mutableStateOf("") }
    var groupFilter by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<BTab?>(null) }
    var groupFor by remember { mutableStateOf<BTab?>(null) }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<Int>() }
    val selMode = selected.isNotEmpty()
    val q = query.trim().lowercase()
    val base = st.tabs.filter { it.priv == privMode }
    val groups = base.map { it.group }.filter { it.isNotBlank() }.distinct()
    if (groupFilter.isNotEmpty() && groupFilter !in groups) groupFilter = ""
    val shown = base.filter { (groupFilter.isEmpty() || it.group == groupFilter) && (q.isEmpty() || it.title.lowercase().contains(q) || it.url.lowercase().contains(q)) }
        .sortedByDescending { it.pinned }
    val nNormal = st.tabs.count { !it.priv }
    val nPriv = st.tabs.count { it.priv }
    Column(Modifier.fillMaxSize().background(if (privMode) Color(0xFF14101F) else Color.Transparent)) {
        if (selMode) {
            PageHeader("${selected.size} selected", { selected.clear() }) {
                IconButton(onClick = {
                    val ids = selected.toList(); selected.clear()
                    for (id in ids) { val ix = st.tabs.indexOfFirst { it.id == id }; if (ix >= 0) st.closeTab(ix) }
                    if (st.tabs.none { !it.priv } || st.tabs.size <= 1) back()
                }) { Icon(Icons.Filled.Delete, "Close selected tabs") }
            }
        } else PageHeader(if (privMode) "Private tabs ($nPriv)" else "Tabs ($nNormal)", back) {
            IconButton(onClick = { st.openBlankTab(privMode); back() }) { Icon(Icons.Filled.Add, if (privMode) "New private tab" else "New tab") }
            IconButton(onClick = { st.closeGroup(privMode); if (!privMode && st.tabs.none { it.pinned }) back() }) { Icon(Icons.Filled.Delete, if (privMode) "Close all private tabs" else "Close all unpinned tabs") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((isPriv, label) in listOf(false to "Tabs ($nNormal)", true to "Private ($nPriv)")) {
                val on = privMode == isPriv
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                        .pressClick { privMode = isPriv; groupFilter = ""; selected.clear() }.padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isPriv) Icon(Icons.Filled.VisibilityOff, null, Modifier.size(16.dp).padding(end = 4.dp))
                        Text(label, fontSize = 14.sp, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        androidx.compose.material3.OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search your tabs") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) Icon(Icons.Filled.Close, "Clear", Modifier.pressClick { query = "" }) },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        )
        if (groups.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (g in listOf("") + groups) {
                    val on = groupFilter == g
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant).pressClick { groupFilter = g }.padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text(if (g.isEmpty()) "All" else g, fontSize = 13.sp, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (shown.isEmpty()) Text(if (q.isNotEmpty() || groupFilter.isNotEmpty()) "No matching tabs." else if (privMode) "No private tabs. Tap + to open one. Private tabs keep no history and use separate cookies and site data." else "No tabs open.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            gridItemsIndexed(shown, key = { _, it -> it.id }) { idx, t ->
                val isCur = t === st.tab
                val isSel = t.id in selected
                Box {
                Column(
                    Modifier.animateItem().fadeUpIn(idx).clip(RoundedCornerShape(14.dp)).background(if (t.priv) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                        .border(if (isCur || isSel) 2.dp else 0.dp, if (isSel) MaterialTheme.colorScheme.tertiary else if (isCur) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(14.dp))
                        .combinedClickable(
                            onClick = { if (selMode) { if (isSel) selected.remove(t.id) else selected.add(t.id) } else { st.selectTab(st.tabs.indexOf(t)); back() } },
                            onLongClick = { if (!selMode) menuFor = t },
                        ).padding(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (t.priv) Icon(Icons.Filled.VisibilityOff, null, Modifier.size(14.dp).padding(end = 2.dp))
                        if (t.pinned) Text("\uD83D\uDCCC ", fontSize = 12.sp)
                        Text(if (t.ntp) (if (t.priv) "Private tab" else "New tab") else t.title.ifBlank { displayOf(t) }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                        if (isSel) Text("\u2713", fontSize = 16.sp, color = MaterialTheme.colorScheme.tertiary)
                        else Icon(Icons.Filled.Close, "Close tab", Modifier.size(22.dp).pressClick { st.closeTab(st.tabs.indexOf(t)); if (st.tabs.size <= 1 && t.ntp) back() })
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1B1530)), contentAlignment = Alignment.Center) {
                        val th = t.thumb
                        if (th != null) Image(th, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.TopCenter)
                        else if (t.priv) Icon(Icons.Filled.VisibilityOff, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        else Text(if (t.ntp) "New tab" else displayOf(t).take(1).uppercase(), fontSize = 28.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text((if (t.group.isNotBlank()) t.group + "  \u00B7  " else "") + displayOf(t), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.DropdownMenu(expanded = menuFor === t, onDismissRequest = { menuFor = null }) {
                    val web = t.url.startsWith("http")
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Add tab to group") }, onClick = { menuFor = null; groupFor = t })
                    if (t.group.isNotBlank()) androidx.compose.material3.DropdownMenuItem(text = { Text("Remove from group") }, onClick = { menuFor = null; t.group = ""; st.saveSession() })
                    if (web) androidx.compose.material3.DropdownMenuItem(text = { Text(if (st.store.bookmarks.any { it.url == t.url }) "Remove bookmark" else "Add to bookmarks") }, onClick = { menuFor = null; st.store.toggleBookmark(t.url, t.title); st.toast("Bookmark updated") })
                    if (web) androidx.compose.material3.DropdownMenuItem(text = { Text("Share") }, onClick = { menuFor = null; st.shareUrl(t.url) })
                    if (!t.priv) androidx.compose.material3.DropdownMenuItem(text = { Text(if (t.pinned) "Unpin tab" else "Pin tab") }, onClick = { menuFor = null; t.pinned = !t.pinned; st.saveSession() })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Select tab") }, onClick = { menuFor = null; selected.add(t.id) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Close tab") }, onClick = { menuFor = null; st.closeTab(st.tabs.indexOf(t)); if (st.tabs.size <= 1 && t.ntp) back() })
                }
                }
            }
        }
    }
    groupFor?.let { gt ->
        var newName by remember(gt) { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { groupFor = null },
            title = { Text("Add tab to group") },
            text = {
                Column {
                    for (g in st.tabs.filter { !it.priv }.map { it.group }.filter { it.isNotBlank() }.distinct()) {
                        Text(g, Modifier.fillMaxWidth().pressClick { gt.group = g; st.saveSession(); groupFor = null }.padding(vertical = 10.dp))
                    }
                    androidx.compose.material3.OutlinedTextField(value = newName, onValueChange = { newName = it.take(24) }, singleLine = true, label = { Text("New group name") })
                }
            },
            confirmButton = { TextButton(onClick = { val n = newName.trim(); if (n.isNotEmpty()) { gt.group = n; st.saveSession() }; groupFor = null }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { groupFor = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BookmarksPage(st: BrowserState, back: () -> Unit) {
    val store = st.store
    Column(Modifier.fillMaxSize()) {
        PageHeader("Bookmarks", back)
        if (store.bookmarks.isEmpty()) Text("No bookmarks yet. Open a page and use menu > Add bookmark.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(store.bookmarks.toList()) { idx, b ->
                Row(Modifier.fillMaxWidth().fadeUpIn(idx).pressClick { st.navigate(st.tab, b.url); back() }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.title.ifBlank { b.url }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(b.url, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { st.newTab(b.url, false); back() }) { Icon(Icons.Filled.Add, "Open in new tab") }
                    IconButton(onClick = { store.removeBookmark(b) }) { Icon(Icons.Filled.Delete, "Delete") }
                }
            }
        }
    }
}

@Composable
private fun HistoryPage(st: BrowserState, back: () -> Unit) {
    val store = st.store
    var q by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val fmt = remember { java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()) }
    Column(Modifier.fillMaxSize()) {
        PageHeader("History", back) { IconButton(onClick = { confirm = true }) { Icon(Icons.Filled.Delete, "Clear history") } }
        OutlinedTextField(value = q, onValueChange = { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), placeholder = { Text("Search history") })
        val list = store.history.filter { q.isBlank() || it.url.contains(q, true) || it.title.contains(q, true) }.take(400)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(list) { idx, h ->
                Row(Modifier.fillMaxWidth().fadeUpIn(idx).pressClick { st.navigate(st.tab, h.url); back() }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(h.title.ifBlank { h.url }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(h.url, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(fmt.format(java.util.Date(h.time)), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { store.removeHistory(h) }) { Icon(Icons.Filled.Close, "Remove") }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Clear history?") }, text = { Text("All browsing history will be deleted.") },
        confirmButton = { TextButton(onClick = { store.clearHistory(); confirm = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}

@Composable
internal fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (sub != null) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun SectionTitle(s: String) {
    Text(s, Modifier.padding(top = 18.dp, bottom = 4.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
}

