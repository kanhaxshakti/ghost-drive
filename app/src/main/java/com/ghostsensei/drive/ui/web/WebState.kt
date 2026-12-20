package com.ghostsensei.drive.ui.web

import androidx.compose.ui.graphics.asImageBitmap
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.os.Build
import android.os.Environment
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

const val PRIV_PROFILE = "gw_private"
private const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

fun hostOf(u: String?): String? = if (u.isNullOrEmpty()) null else runCatching { Uri.parse(u).host }.getOrNull()

fun resolveWebInput(raw: String): String = resolveInput(raw, SEARCH_ENGINES[0].second, false)

fun resolveInput(raw: String, searchBase: String, upgrade: Boolean, suffix: String = ""): String {
    val t = raw.trim()
    if (t.isEmpty()) return ""
    if (t.startsWith("https://")) return t
    if (t.startsWith("http://")) return if (upgrade && !isLocalHost(hostOf(t))) "https://" + t.substring(7) else t
    val looksUrl = !t.contains(' ') && (t.contains('.') || t.startsWith("localhost")) && !t.startsWith("?") && !t.endsWith(".")
    if (looksUrl) return (if (isLocalHost(t.substringBefore('/').substringBefore(':'))) "http://" else "https://") + t
    return searchBase + Uri.encode(t) + suffix
}

fun isLocalHost(h: String?): Boolean {
    if (h == null) return false
    return h == "localhost" || h.endsWith(".local") || Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h)
}

class BTab(val id: Int, val priv: Boolean) {
    var web: WebView? = null
    var pendingUrl: String? = null
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var progress by mutableIntStateOf(0)
    var docStart = false
    var ntpFwd by mutableStateOf(false)
    var canBack by mutableStateOf(false)
    var canFwd by mutableStateOf(false)
    var blocked by mutableIntStateOf(0)
    var hiddenNow by mutableIntStateOf(0)
    var failed by mutableStateOf(false)
    var thumb by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    var desktop by mutableStateOf(false)
    var deskOv by mutableStateOf<Boolean?>(null)
    @Volatile var pageHost: String? = null
    val upgraded = HashSet<String>()
    val httpsFailed = HashSet<String>()
    val thirdHosts: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    val mediaHosts: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    val trackHosts: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    @Volatile var mainUrl: String = ""
    /** True after an explicit user action (Home, Back with no history). Page loads still running must not flip the tab back to Web. */
    @Volatile var homeHold = false
    @Volatile var backFrom = ""
    @Volatile var backAt = 0L
    var opening by mutableStateOf(false)
    var pinned by mutableStateOf(false)
    var group by mutableStateOf("")
    val ntp: Boolean get() = url.isEmpty() && !opening
}

class BrowserState(val ctx: Context, val store: WebStore, val ephemeral: Boolean = false) {
    val blockLog = mutableStateListOf<String>()
    var hiddenCount by mutableIntStateOf(0)
    private fun logBlock(url: String, type: String, eng: String = "") {
        android.util.Log.d("GhostShield", "blocked [" + type + "] by " + eng + " " + url.take(200))
        val e = (Uri.parse(url).host ?: "?") + "  " + type
        blockLog.add(0, e); while (blockLog.size > 30) blockLog.removeAt(blockLog.lastIndex)
    }
    val tabs = mutableStateListOf<BTab>()
    var cur by mutableIntStateOf(0)
    private var nextId = 1

    var customView by mutableStateOf<View?>(null)
    var standalone by mutableStateOf(false)
    var pickManage by mutableIntStateOf(0)
    private var customCb: WebChromeClient.CustomViewCallback? = null
    var permReq by mutableStateOf<PermissionRequest?>(null)
    var geoReq by mutableStateOf<Pair<String, GeolocationPermissions.Callback>?>(null)
    var preview by mutableStateOf<BTab?>(null)
    fun openPreview(url: String, priv: Boolean) { closePreview(); val t = BTab(nextId++, priv); t.url = url; t.pendingUrl = url; preview = t }
    fun closePreview() { preview?.let { t -> runCatching { t.web?.let { x -> (x.parent as? ViewGroup)?.removeView(x); x.destroy() } }; t.web = null }; preview = null }
    var linkMenu by mutableStateOf<LinkHit?>(null)
    var findOpen by mutableStateOf(false)
    var findTotal by mutableIntStateOf(0)
    var findIdx by mutableIntStateOf(0)
    var launchFile: ((Intent) -> Unit)? = null
    var launchPerms: ((Array<String>) -> Unit)? = null
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var pendingPerm: PermissionRequest? = null
    private var pendingGeo: Pair<String, GeolocationPermissions.Callback>? = null

    private val mobileUa: String by lazy { runCatching { WebSettings.getDefaultUserAgent(ctx).replace("; wv", "") }.getOrDefault("") }

    init {
        val (urls, c) = if (ephemeral) Pair(emptyList<String>(), 0) else store.savedTabs()
        val meta = if (ephemeral) emptyList() else store.savedTabMeta()
        for ((mi, u0) in urls.withIndex()) { val u = if (u0.startsWith("http://") || u0.startsWith("https://")) u0 else ""; val t = BTab(nextId++, false); meta.getOrNull(mi)?.let { t.pinned = it.first; t.group = it.second }; t.url = u; t.pendingUrl = u.ifEmpty { null }; tabs.add(t) }
        installServiceWorkerHook()
        if (tabs.isEmpty()) newTab(null, false)
        cur = c.coerceIn(0, tabs.lastIndex)
    }

    val tab: BTab get() = tabs[cur.coerceIn(0, tabs.lastIndex)]

    fun toast(s: String) { runCatching { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show() } }
    private fun headers(): Map<String, String> { val m = HashMap<String, String>(); if (store.gpc.value) m["Sec-GPC"] = "1"; if (store.dnt.value) m["DNT"] = "1"; return m }

    fun saveSession() { if (ephemeral) return; store.saveTabMeta(tabs.filter { !it.priv }.map { it.pinned to it.group }); store.saveTabs(tabs.filter { !it.priv }.map { if (it.url.startsWith("http")) it.url else "" }, tabs.filter { !it.priv }.indexOf(tab).coerceAtLeast(0)) }

    /** Shared by page requests and service worker requests. [mainUrl] is a plain per-tab field, never view.url. */
    /** Fails open: any error inside the filter allows the request. */
    fun filterRequest(r: WebResourceRequest, mainUrl: String?, ph: String?, t: BTab?, view: WebView?): WebResourceResponse? =
        runCatching { filterRequestInner(r, mainUrl, ph, t, view) }.getOrNull()

    private fun hv(h: Map<String, String>?, k: String): String? { if (h == null) return null; h[k]?.let { return it }; for ((a, b) in h) if (a.equals(k, true)) return b; return null }

    private fun filterRequestInner(r: WebResourceRequest, mainUrl: String?, ph: String?, t: BTab?, view: WebView?): WebResourceResponse? {
        val u = r.url ?: return null
        val host = u.host ?: return null
        val scheme = u.scheme ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (t != null && ph != null && GhostShield.isThirdParty(host, ph)) {
            t.thirdHosts.add(host)
            val d0 = hv(r.requestHeaders, "Sec-Fetch-Dest")?.lowercase()
            if (d0 == "video" || d0 == "audio" || GhostShield.isMediaDelivery(u.toString(), host)) t.mediaHosts.add(host)
        }
        if (!store.shieldsFor(ph)) return null
        val lvl = if (ph != null) store.cfgFor(ph).level else 0
        if (lvl == 2) return null
        val firstParty = lvl == 1 && !GhostShield.isThirdParty(host, ph)
        if (store.socialBlock.value && GhostShield.isThirdParty(host, ph) && SOCIAL_HOSTS.any { host == it || host.endsWith("." + it) }) {
            val tt0 = t; android.os.Handler(android.os.Looper.getMainLooper()).post { if (tt0 != null) tt0.blocked++; store.totalBlocked.value = store.totalBlocked.value + 1 }
            return GhostShield.surrogate(u.path ?: "", hv(r.requestHeaders, "Accept"), hv(r.requestHeaders, "Sec-Fetch-Dest")?.lowercase())
        }
        val hdr = r.requestHeaders
        val dest = hv(hdr, "Sec-Fetch-Dest")?.lowercase()
        if (dest == "serviceworker" || dest == "document" || dest == "font" || dest == "video" || dest == "audio" || dest == "manifest" || dest == "worker" || dest == "sharedworker") return null
        if (GhostShield.isMediaDelivery(u.toString(), host) || GhostShield.neverBlock(host, u.path ?: "")) return null
        if (PV_HOST.containsMatchIn(host) && (u.path ?: "").lowercase().contains("/cdp/getvideoads")) {
            val tp = t
            android.os.Handler(android.os.Looper.getMainLooper()).post { if (tp != null) tp.blocked++; store.totalBlocked.value = store.totalBlocked.value + 1; logBlock(u.toString(), "xmlhttprequest", "prime-ad-plan") }
            val org = hv(r.requestHeaders, "Origin")
            val resp = WebResourceResponse("application/json", "utf-8", java.io.ByteArrayInputStream("{}".toByteArray()))
            runCatching { resp.setStatusCodeAndReasonPhrase(200, "OK"); resp.responseHeaders = if (org != null) mapOf("Access-Control-Allow-Origin" to org, "Access-Control-Allow-Credentials" to "true", "Vary" to "Origin", "Cache-Control" to "no-store") else mapOf("Cache-Control" to "no-store") }
            return resp
        }
        run { val acc = hv(hdr, "Accept")?.lowercase() ?: ""; if ((hv(hdr, "Range") != null || acc.startsWith("video/") || acc.startsWith("audio/") || acc.contains("mpegurl") || acc.contains("dash+xml")) && !GhostShield.isAdHost(host)) return null }
        val src = mainUrl ?: hv(hdr, "Referer") ?: hv(hdr, "Origin") ?: ph?.let { "https://$it/" } ?: return null
        val xhr = hv(hdr, "X-Requested-With") != null
        val type = GhostShield.inferType(u.path ?: "", hv(hdr, "Accept"), xhr)
        val rtype = RustBlock.typeFor(dest, u.path ?: "", hv(hdr, "Accept"), xhr)
        if (firstParty && rtype != "script" && rtype != "xmlhttprequest" && rtype != "subdocument") return null
        if (lvl == 1 && (rtype == "font" || rtype == "stylesheet")) return null
        if (lvl == 1 && rtype == "image" && !GhostShield.hostBlocked(host)) return null
        // One decision engine when the native one is ready (it applies exception rules); the Kotlin matcher is only the fallback.
        var eng = ""
        val hit = if (RustBlock.ready) { if (RustBlock.block(u.toString(), src, rtype)) { eng = "rust-rule"; true } else if (!firstParty && GhostShield.hostBlocked(host) && GhostShield.isThirdParty(host, ph)) { eng = "host-list"; true } else false }
            else if (firstParty) false else { val b = GhostShield.shouldBlock(u.toString(), host, ph, type); if (b) eng = "kotlin-fallback"; b }
        if (hit) {
            val tt = t
            t?.trackHosts?.add(host)
            android.os.Handler(android.os.Looper.getMainLooper()).post { if (tt != null) tt.blocked++; store.totalBlocked.value = store.totalBlocked.value + 1; logBlock(u.toString(), rtype, eng) }
            return GhostShield.surrogate(u.path ?: "", hv(hdr, "Accept"), dest, u.encodedQuery ?: "")
        }
        return null
    }

    fun installServiceWorkerHook() {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) {
                androidx.webkit.ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : androidx.webkit.ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                        val h = request.requestHeaders
                        val ref = hv(h, "Referer") ?: hv(h, "Origin") ?: return null
                        val pg = runCatching { android.net.Uri.parse(ref).host }.getOrNull()?.lowercase() ?: return null
                        return filterRequest(request, null, pg, null, null)
                    }
                })
            }
        }
    }

    fun pinShortcut(t: BTab, rawTitle: String, standaloneMode: Boolean) {
        val url = t.web?.url ?: t.url
        if (!url.startsWith("http")) { toast("Open a page first"); return }
        val host = (Uri.parse(url).host ?: "site").removePrefix("www.")
        val title = rawTitle.trim().ifEmpty { host }.take(30)
        val sz = 192
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val hue = (Math.abs(host.hashCode()) % 360).toFloat()
        p.color = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.55f))
        c.drawRoundRect(android.graphics.RectF(0f, 0f, sz.toFloat(), sz.toFloat()), 40f, 40f, p)
        val fav = t.web?.favicon
        if (fav != null && fav.width > 0 && fav.height > 0) {
            p.color = android.graphics.Color.WHITE
            c.drawRoundRect(android.graphics.RectF(24f, 24f, 168f, 168f), 28f, 28f, p)
            c.drawBitmap(Bitmap.createScaledBitmap(fav, 112, 112, true), 40f, 40f, null)
        } else {
            p.color = android.graphics.Color.WHITE; p.textSize = 110f; p.textAlign = android.graphics.Paint.Align.CENTER
            c.drawText(host.take(1).uppercase(), sz / 2f, sz / 2f + 38f, p)
        }
        val intent = android.content.Intent(ctx, WebAppActivity::class.java)
            .setAction(android.content.Intent.ACTION_VIEW).setData(Uri.parse(url)).putExtra("gw_title", title)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_DOCUMENT or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        val id = "gw-" + (if (standaloneMode) "a-" else "t-") + Integer.toHexString(url.hashCode())
        val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, id).setShortLabel(title).setLongLabel(title)
            .setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(bmp)).setIntent(intent).build()
        if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) { toast("This launcher can't pin shortcuts"); return }
        val ok = androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
        toast(if (ok) "Tap Add in the system popup. If nothing appears, allow Home screen shortcuts for Ghost Drive in the phone's app permissions." else "Could not add the shortcut")
    }

    /** UI "new tab": reuse the selected tab when it is already an empty New tab of the same kind. */
    fun openBlankTab(priv: Boolean): BTab {
        val c = tabs.getOrNull(cur)
        if (c != null && c.priv == priv && c.url.isBlank() && c.pendingUrl.isNullOrBlank() && c.web?.url.isNullOrBlank()) return c
        return newTab(null, priv)
    }
    fun newTab(url: String?, priv: Boolean, select: Boolean = true): BTab {
        val t = BTab(nextId++, priv)
        if (url != null) { t.url = url; t.pendingUrl = url }
        tabs.add(t)
        if (select) cur = tabs.lastIndex
        saveSession()
        return t
    }

    /**
     * Back inside a tab: stop any load in flight, skip blank history entries, go to the nearest real page.
     * Returns false when there is no earlier real page (the caller then shows Home or closes the tab).
     */
    fun goBackSmart(t: BTab): Boolean {
        if (t.ntp) return false
        val w = t.web ?: return false
        val l = w.copyBackForwardList()
        var k = l.currentIndex - 1
        while (k >= 0) {
            val u = l.getItemAtIndex(k)?.url ?: ""
            if (u.startsWith("http://") || u.startsWith("https://")) break
            k--
        }
        if (k < 0) return false
        t.backFrom = w.url ?: ""; t.backAt = System.currentTimeMillis()
        Log.d("GhostNav", "tab " + t.id + " back " + (l.currentIndex - k) + " step(s)")
        w.stopLoading()
        w.goBackOrForward(k - l.currentIndex)
        return true
    }

    /** The single place that puts a tab into Home mode. */
    fun setHome(t: BTab, reason: String) {
        Log.d("GhostNav", "tab " + t.id + " -> HOME (" + reason + ")")
        t.homeHold = true
        t.ntpFwd = t.web?.url?.startsWith("http") == true
        t.web?.stopLoading()
        t.url = ""; t.title = ""; t.progress = 0
    }

    /** Snapshot of the live page for the tab switcher. Private tabs are never captured. */
    fun captureThumb(t: BTab) {
        if (t.priv) { t.thumb = null; return }
        val v = t.web ?: return
        if (t.ntp || v.width <= 0 || v.height <= 0) { t.thumb = null; return }
        runCatching {
            val sc = 360f / v.width
            val bw = 360; val bh = (v.height * sc).toInt().coerceAtLeast(1)
            val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.RGB_565)
            val c = android.graphics.Canvas(bmp)
            c.drawColor(android.graphics.Color.WHITE)
            c.scale(sc, sc)
            c.translate(-v.scrollX.toFloat(), -v.scrollY.toFloat())
            v.draw(c)
            t.thumb = bmp.asImageBitmap()
        }
    }

    fun selectTab(i: Int) { cur = i.coerceIn(0, tabs.lastIndex) }

    fun closeTab(i: Int) {
        if (i !in tabs.indices) return
        val t = tabs.removeAt(i)
        runCatching { t.web?.let { w -> (w.parent as? ViewGroup)?.removeView(w); w.destroy() } }
        t.web = null
        t.pageHost?.let { h -> if (store.cfgFor(h).shred == 1 && tabs.none { it.pageHost == h }) shred(h) }
        if (tabs.isEmpty()) { newTab(null, false); return }
        if (cur >= tabs.size) cur = tabs.lastIndex else if (i < cur) cur--
        if (t.priv && tabs.none { it.priv }) cleanPrivate()
        saveSession()
    }

    fun closeAll() {
        val old = tabs.toList(); tabs.clear()
        old.mapNotNull { it.pageHost }.distinct().forEach { h -> if (store.cfgFor(h).shred == 1) shred(h) }
        for (t in old) runCatching { t.web?.let { w -> (w.parent as? ViewGroup)?.removeView(w); w.destroy() } }
        newTab(null, false)
        cleanPrivate()
    }

    /** Closes every tab of one space (normal or private). The other space is untouched. */
    fun closeGroup(priv: Boolean) {
        for (i in tabs.indices.reversed()) if (i in tabs.indices && tabs[i].priv == priv && !tabs[i].pinned) closeTab(i)
        if (priv) cleanPrivate()
        if (!priv && tabs.none { !it.priv }) newTab(null, false)
        saveSession()
    }

    private fun cleanPrivate() {
        runCatching { if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) ProfileStore.getInstance().deleteProfile(PRIV_PROFILE); Unit }
    }

    fun navigate(t: BTab, raw: String) {
        val u = resolveInput(raw, store.searchBase, store.httpsUpgrade.value, store.searchSuffix)
        if (u.isEmpty()) return
        t.homeHold = false; t.url = u; t.ntpFwd = false
        ensureWeb(t).loadUrl(u, headers())
    }

    fun goHome(t: BTab) {
        val h = store.homepage.value.trim()
        if (h.isEmpty()) { setHome(t, "homepage empty"); t.canBack = t.web?.canGoBack() == true } else navigate(t, h)
    }

    @Suppress("DEPRECATION")
    fun applySettings(w: WebView, t: BTab) {
        runCatching {
            val s = w.settings
            s.javaScriptEnabled = !store.blockScripts.value && !(t.pageHost?.let { store.shieldsFor(it) && store.cfgFor(it).scripts } ?: false)
            s.domStorageEnabled = true
            s.databaseEnabled = true
            s.mediaPlaybackRequiresUserGesture = false
            s.setSupportZoom(true); s.builtInZoomControls = true; s.displayZoomControls = false
            s.setSupportMultipleWindows(true)
            s.javaScriptCanOpenWindowsAutomatically = false
            s.allowFileAccess = false; s.allowContentAccess = false
            s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            s.textZoom = store.textZoom.value
            val desk = t.deskOv ?: store.desktop.value
            if (desk) s.userAgentString = DESKTOP_UA else if (mobileUa.isNotEmpty()) s.userAgentString = mobileUa
            s.useWideViewPort = true
            s.loadWithOverviewMode = desk
            s.setGeolocationEnabled(true)
            s.safeBrowsingEnabled = true
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) w.settings.isAlgorithmicDarkeningAllowed = store.forceDark.value
            else if (Build.VERSION.SDK_INT >= 29) w.settings.forceDark = if (store.forceDark.value) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF
            Unit
        }
        runCatching {
            val cfgc = if (t.pageHost != null && store.shieldsFor(t.pageHost)) store.cfgFor(t.pageHost).cookies else (if (store.blockThirdCookies.value) 1 else 2)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        }
    }

    /** Cookie blocking without breaking players: cookies stay accepted, then cross-site cookies are removed after load. Media/CDN hosts that served the video are exempt. */
    fun purgeCookies(t: BTab) {
        runCatching {
            val ph = t.pageHost ?: return
            val mode = if (store.shieldsFor(ph)) store.cfgFor(ph).cookies else (if (store.blockThirdCookies.value) 1 else 2)
            if (mode >= 2) return
            val cm = CookieManager.getInstance()
            val mediaRoots = t.mediaHosts.map { GhostShield.psl(it) }.toSet()
            for (h in t.thirdHosts.toList()) {
                if (h in t.mediaHosts || GhostShield.psl(h) in mediaRoots) continue
                if (mode == 1 && h !in t.trackHosts && !RustBlock.block("https://$h/", "https://$ph/", "script")) continue
                val root = GhostShield.psl(h)
                for (sch in listOf("https://", "http://")) {
                    val c = cm.getCookie(sch + h) ?: continue
                    for (kv in c.split(";")) {
                        val n = kv.substringBefore("=").trim(); if (n.isEmpty()) continue
                        cm.setCookie(sch + h, "$n=; Max-Age=0; Path=/")
                        cm.setCookie(sch + h, "$n=; Max-Age=0; Path=/; Domain=.$root")
                        cm.setCookie(sch + h, "$n=; Max-Age=0; Path=/; Domain=$h")
                    }
                }
            }
            cm.flush()
        }
    }

    fun shred(host: String) {
        runCatching {
            val cm = CookieManager.getInstance()
            for (sch in listOf("https://", "http://")) {
                val c = cm.getCookie(sch + host) ?: continue
                for (kv in c.split(";")) { val n = kv.substringBefore("=").trim(); if (n.isNotEmpty()) cm.setCookie(sch + host, "$n=; Max-Age=0; Path=/") }
            }
            cm.flush()
            WebStorage.getInstance().deleteOrigin("https://$host"); WebStorage.getInstance().deleteOrigin("http://$host")
        }
    }

    inner class PickerBridge(val t: BTab) {
        @android.webkit.JavascriptInterface
        fun picked(sel: String) {
            val h = t.pageHost ?: return
            if (sel.isNotBlank()) { store.addHidden(h, sel); android.os.Handler(android.os.Looper.getMainLooper()).post { hiddenTick++ } }
        }
        @android.webkit.JavascriptInterface
        fun manage() { android.os.Handler(android.os.Looper.getMainLooper()).post { pickManage++ } }
        @android.webkit.JavascriptInterface
        fun undo(sel: String) {
            val h = t.pageHost ?: return
            store.removeHidden(h, sel); android.os.Handler(android.os.Looper.getMainLooper()).post { hiddenTick++ }
        }
    }
    fun shieldDocStart(host: String?, priv: Boolean = false): String {
        if (host == null || !store.shieldsFor(host)) return ""
        val sb = StringBuilder()
        runCatching {
            if (store.cfgFor(host).fp) sb.append(FP_JS).append("\n")
            if (store.langNorm.value) sb.append(LANG_JS).append("\n")
            if (store.webrtc.value == 1) sb.append(RTC_RELAY_JS).append("\n") else if (store.webrtc.value == 2) sb.append(RTC_OFF_JS).append("\n")
            if (store.cfgFor(host).level == 2) return@runCatching
            if (host == "youtube.com" || host.endsWith(".youtube.com")) sb.append(YT_JS).append("\n")
            if (PV_HOST.containsMatchIn(host)) sb.append(PV_JS).append("\n")
            if (store.cosmetic.value) sb.append(COSM_COUNT_JS).append("\n")
            val hid = if (priv && !store.elemPriv.value) emptyList() else store.hiddenFor(host)
            if (hid.isNotEmpty()) sb.append("(function(){var c=" + JSONObject.quote(hid.joinToString(",") + "{display:none!important}") + ";try{var sh=new CSSStyleSheet();sh.replaceSync(c);document.adoptedStyleSheets=document.adoptedStyleSheets.concat([sh])}catch(e){var s=document.createElement('style');s.textContent=c;(document.head||document.documentElement).appendChild(s)}})();\n")
            GhostShield.scriptletScript(host)?.let { sb.append(it).append("\n") }
            if (store.cosmetic.value) GhostShield.cosmeticScript(host)?.let { sb.append(it) }
            sb.append(RustBlock.cosmeticJs("https://$host/"))
        }
        return sb.toString()
    }
    fun startPicker(t: BTab) {
        val w = t.web ?: return
        w.evaluateJavascript(PICK_JS, null)
    }

    var settingsSub by mutableStateOf("")
    var hiddenTick by mutableIntStateOf(0)
    var privLocked by mutableStateOf(false)
    fun applyAll() { for (t in tabs) t.web?.let { applySettings(it, t) }; store.saveSettings() }

    fun isDesk(t: BTab) = t.deskOv ?: store.desktop.value
    fun toggleDesktop(t: BTab) { val v = !isDesk(t); store.desktop.value = v; store.saveSettings(); tabs.forEach { it.deskOv = null }; for (x in tabs) x.web?.let { w -> applySettings(w, x); if (x === t) w.reload() } }

    fun clearData(history: Boolean, cookies: Boolean, cache: Boolean) {
        if (history) store.clearHistory()
        if (cookies) runCatching {
            CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        }
        if (cache) for (t in tabs) runCatching { t.web?.clearCache(true) }
    }

    fun shareUrl(u: String) {
        runCatching {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u)
            val c = Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(c)
        }
    }
    fun copy(text: String) {
        runCatching { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", text)); toast("Copied") }
    }

    /** What kind of thing a URL points at, so the menu can say Download video / image / file honestly. */
    fun mediaKind(url: String): String {
        val p = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            Regex("\\.(mp4|webm|m4v|mov|mkv|avi|3gp|ts)$").containsMatchIn(p) -> "video"
            Regex("\\.(mp3|m4a|aac|ogg|opus|wav|flac)$").containsMatchIn(p) -> "audio"
            Regex("\\.(m3u8|mpd)$").containsMatchIn(p) -> "stream"
            Regex("\\.(jpe?g|png|gif|webp|bmp|avif|svg)$").containsMatchIn(p) -> "image"
            Regex("\\.pdf$").containsMatchIn(p) -> "pdf"
            else -> "file"
        }
    }

    /** Long-press download: refuse the cases that would only save a useless text file. */
    fun downloadSmart(url: String) {
        when {
            url.startsWith("blob:") -> toast("This video plays from memory (blob), it cannot be saved")
            url.startsWith("data:") -> toast("Inline data cannot be saved here")
            mediaKind(url) == "stream" -> toast("This is an HLS stream. Ghost Drive cannot save a stream yet")
            else -> download(url, null, null, null)
        }
    }

    fun openBackground(url: String, priv: Boolean) {
        if (!url.startsWith("http")) { toast("Only web links open in a tab"); return }
        newTab(url, priv, select = false)
        toast(if (priv) "Opened in a background private tab" else "Opened in a background tab")
    }

    /** Text of the link that was long-pressed, found by matching its href on the page. */
    fun copyLinkText(url: String) {
        val w = tab.web
        if (w == null) { toast("Open a page first"); return }
        val js = ANCHOR_TEXT_JS.replace("__URL__", org.json.JSONObject.quote(url))
        w.evaluateJavascript(js) { raw ->
            val t = jsString(raw)
            if (t.isEmpty()) toast("No link text on this page") else copy(t)
        }
    }

    /** Best video the page exposes (largest visible player), then the honest download path. */
    fun downloadVideoOnPage() {
        val w = tab.web
        if (w == null) { toast("Open a page first"); return }
        w.evaluateJavascript(VIDEO_SRC_JS) { raw ->
            val u = jsString(raw)
            when {
                u.isEmpty() -> toast("No video found on this page")
                u.startsWith("blob:") -> toast("This video plays from memory (blob), it cannot be saved")
                mediaKind(u) == "stream" -> toast("This video is an HLS stream. Ghost Drive cannot save a stream yet")
                else -> download(u, null, null, null)
            }
        }
    }

    /** "Add this site": the tile is the site's origin, never the page you happen to be on. */
    fun addThisSite(title: String, pageUrl: String) {
        val u = runCatching { Uri.parse(pageUrl) }.getOrNull()
        val scheme = u?.scheme?.lowercase() ?: ""
        val host = u?.host ?: ""
        if ((scheme != "http" && scheme != "https") || host.isEmpty()) { toast("Only web pages can be added"); return }
        val origin = "$scheme://$host/"
        val name = title.trim().ifEmpty { host.removePrefix("www.") }.take(40)
        if (store.isPinned(origin)) { toast("$name is already on your home"); return }
        store.addPinned(origin, name)
        toast("Added $name to home")
    }

    /** Every web download goes here: fetch in-app, stream to private storage, save into Ghost Drive. */
    fun download(url: String, ua: String?, cd: String?, mime: String?) {
        when {
            url.startsWith("blob:") -> { toast("This video plays from memory (blob), it cannot be saved"); return }
            url.startsWith("data:") -> { toast("Inline data cannot be saved here"); return }
            mediaKind(url) == "stream" -> { toast("This is an HLS stream. Ghost Drive cannot save a stream yet"); return }
        }
        WebDownloads.start(ctx, url, ua, cd, mime) { msg -> toast(msg) }
    }

    fun openDownloads() { runCatching { ctx.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    fun hideCustomView() { customView = null; runCatching { customCb?.onCustomViewHidden() }; customCb = null }

    fun onFileResult(code: Int, data: Intent?) {
        fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(code, data)); fileCb = null
    }

    fun answerPerm(allow: Boolean) {
        val r = permReq ?: return
        permReq = null
        if (!allow) { runCatching { r.deny() }; return }
        val need = ArrayList<String>()
        for (res in r.resources) {
            if (res == PermissionRequest.RESOURCE_VIDEO_CAPTURE) need.add(android.Manifest.permission.CAMERA)
            if (res == PermissionRequest.RESOURCE_AUDIO_CAPTURE) need.add(android.Manifest.permission.RECORD_AUDIO)
        }
        val missing = need.filter { ctx.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { runCatching { r.grant(r.resources) }; return }
        pendingPerm = r
        launchPerms?.invoke(missing.toTypedArray()) ?: runCatching { r.deny() }
    }
    fun answerGeo(allow: Boolean) {
        val g = geoReq ?: return
        geoReq = null
        if (!allow) { g.second.invoke(g.first, false, false); return }
        val perms = arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        if (perms.any { ctx.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) { g.second.invoke(g.first, true, false); return }
        pendingGeo = g
        launchPerms?.invoke(perms) ?: g.second.invoke(g.first, false, false)
    }
    fun onPermResult(res: Map<String, Boolean>) {
        pendingPerm?.let { r -> runCatching { if (res.values.all { it }) r.grant(r.resources) else r.deny() } }; pendingPerm = null
        pendingGeo?.let { g -> g.second.invoke(g.first, res.values.any { it }, false) }; pendingGeo = null
    }

    fun find(q: String) { tab.web?.let { if (q.isEmpty()) it.clearMatches() else it.findAllAsync(q) } }
    fun findNext(fwd: Boolean) { tab.web?.findNext(fwd) }
    fun closeFind() { findOpen = false; tab.web?.clearMatches() }

    @SuppressLint("SetJavaScriptEnabled")
    fun ensureWeb(t: BTab): WebView {
        t.web?.let { return it }
        val w = WebView(ctx)
        t.web = w
        if (t.priv) runCatching { if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) WebViewCompat.setProfile(w, PRIV_PROFILE); Unit }
        applySettings(w, t)
        runCatching { w.addJavascriptInterface(PickerBridge(t), "GhostPick") }
        if (!t.priv || true) runCatching {
            w.addJavascriptInterface(object { @android.webkit.JavascriptInterface fun pre(host: String?): String = shieldDocStart(host, t.priv)
                @android.webkit.JavascriptInterface fun gen(url: String?, classes: String?, ids: String?): String = if (store.cosmetic.value && url != null && url.startsWith("http") && store.shieldsFor(hostOf(url))) RustBlock.genericSelectors(url, classes ?: "", ids ?: "") else ""
                @android.webkit.JavascriptInterface fun vlog(s: String?) { Log.d("GhostShield", "[VIDEO] " + (s ?: "").take(700)) }
                @android.webkit.JavascriptInterface fun cosm(n: Int) { Log.d("GhostShield", "[COSMETIC] applied " + n + " hidden elements on " + t.pageHost); android.os.Handler(android.os.Looper.getMainLooper()).post { t.hiddenNow = n } } }, "GhostShieldBridge")
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(w, "try{var __s=GhostShieldBridge.pre(location.hostname);if(__s)(0,eval)(__s)}catch(e){}", setOf("*"))
                t.docStart = true
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, r: WebResourceRequest?): WebResourceResponse? {
                if (r == null) return null
                if (r.isForMainFrame) {
                    val mu = r.url
                    if (r.method == "GET" && !t.homeHold && (mu.scheme == "http" || mu.scheme == "https") && mu.host != null) { t.mainUrl = mu.toString(); t.pageHost = mu.host }
                    return null
                }
                return filterRequest(r, t.mainUrl.ifEmpty { null }, t.pageHost, t, view)
            }
            override fun shouldOverrideUrlLoading(view: WebView?, r: WebResourceRequest?): Boolean {
                val u = r?.url ?: return true
                // A redirect that fires right after Back and sends the tab straight back to the page it just left is cancelled.
                // Popup/redirect shield: a no-gesture, cross-site main-frame navigation after the page finished loading is cancelled only if an ad rule matches it.
                if (r.isForMainFrame && !r.hasGesture() && t.progress >= 100 && store.shieldsFor(t.pageHost) && (u.scheme == "http" || u.scheme == "https")) {
                    val nh = u.host ?: ""
                    if (nh.isNotEmpty() && GhostShield.isThirdParty(nh.lowercase(), t.pageHost) &&
                        (RustBlock.block(u.toString(), t.mainUrl.ifEmpty { "https://" + t.pageHost + "/" }, "document") || GhostShield.shouldBlock(u.toString(), nh, t.pageHost, 0))) {
                        Log.d("GhostShield", "popup/redirect blocked " + nh)
                        view?.post { toast("Popup blocked") }
                        return true
                    }
                }
                if (r.isForMainFrame && !r.hasGesture() && t.backFrom.isNotEmpty() && System.currentTimeMillis() - t.backAt < 2500 && u.toString() == t.backFrom) {
                    Log.d("GhostNav", "tab " + t.id + " cancelled redirect back to " + hostOf(u.toString()))
                    t.backFrom = ""
                    return true
                }
                val s = u.scheme ?: return true
                if (s == "http" || s == "https") {
                    val h = u.host
                    if (r.isForMainFrame && store.stripParams.value) {
                        val cl = stripTracking(u.toString())
                        if (cl != u.toString()) { view?.loadUrl(cl, headers()); return true }
                    }
                    if (s == "http" && r.isForMainFrame && store.httpsUpgrade.value && h != null && !isLocalHost(h) && h !in t.httpsFailed) {
                        t.upgraded.add(h)
                        view?.loadUrl(u.toString().replaceFirst("http://", "https://"), headers())
                        return true
                    }
                    return false
                }
                if (r.hasGesture() && (s == "tel" || s == "mailto" || s == "sms" || s == "geo" || (store.appLinks.value && s != "about" && s != "javascript" && s != "data" && s != "blob" && s != "file"))) {
                    runCatching {
                        val it2 = if (s == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME).apply { component = null; selector = null } else Intent(Intent.ACTION_VIEW, u)
                        ctx.startActivity(it2.addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                return true
            }
            override fun onReceivedError(view: WebView?, r: WebResourceRequest?, e: WebResourceError?) {
                if (r != null && r.isForMainFrame) t.failed = true
                if (r != null && r.isForMainFrame && r.url.scheme == "https") {
                    val h = r.url.host
                    if (h != null && t.upgraded.remove(h)) {
                        t.httpsFailed.add(h)
                        view?.loadUrl(r.url.toString().replaceFirst("https://", "http://"), headers())
                    }
                }
            }
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (url == null) return
                if (!url.startsWith("http")) return
                t.opening = false
                t.failed = false
                if (t.homeHold) return
                t.mainUrl = url
                t.url = url; t.pageHost = hostOf(url); t.blocked = 0
                if (url.startsWith("http")) applySettings(view ?: return, t)
                if (!t.docStart && url.startsWith("http") && store.shieldsFor(hostOf(url))) {
                    if (store.cfgFor(hostOf(url)).fp) view?.evaluateJavascript(FP_JS, null)
                    val hid = store.hiddenFor(hostOf(url))
                    if (hid.isNotEmpty()) view?.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent=" + JSONObject.quote(hid.joinToString(",") + "{display:none!important}") + ";(document.head||document.documentElement).appendChild(s)})();", null)
                    GhostShield.scriptletScript(hostOf(url))?.let { view?.evaluateJavascript(it, null) }
                    if (store.cosmetic.value) GhostShield.cosmeticScript(hostOf(url))?.let { view?.evaluateJavascript(it, null) }
                }
                t.canBack = view?.canGoBack() == true; t.canFwd = view?.canGoForward() == true
            }
            fun deskFit(v: WebView?) { if (v != null && (t.deskOv ?: store.desktop.value)) v.evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}m.setAttribute('content','width=1280,initial-scale=0.1,minimum-scale=0.1,maximum-scale=5,user-scalable=yes');})()", null) }
            override fun onPageCommitVisible(view: WebView?, url: String?) {
                deskFit(view)
                if (url != null && url.startsWith("http") && store.cosmetic.value && store.shieldsFor(hostOf(url))) {
                    val js = RustBlock.cosmeticJs(url); if (js.isNotEmpty()) { view?.evaluateJavascript(js, null); Log.d("GhostShield", "[COSMETIC] commit " + hostOf(url)) }
                }
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                deskFit(view)
                if (url != null && url.startsWith("http") && view != null) {
                    val hh = hostOf(url)
                    view.postDelayed({ runCatching { view.evaluateJavascript("(function(){try{var o=[];var vs=document.querySelectorAll('video');for(var i=0;i<vs.length&&i<4;i++){var v=vs[i],r=v.getBoundingClientRect(),h='';for(var e=v;e&&e!==document.documentElement;e=e.parentElement){if(getComputedStyle(e).display==='none'){h=(e.tagName+'.'+e.className).toString().slice(0,60);break}}o.push((v.currentSrc||v.src||'none').slice(0,80)+' rs='+v.readyState+' err='+(v.error?v.error.code:0)+' rect='+Math.round(r.width)+'x'+Math.round(r.height)+' hiddenBy='+h)}GhostShieldBridge.vlog(location.hostname+' videos='+vs.length+' '+o.join(' | '))}catch(e){}})()", null) } }, 4000)
                    view.postDelayed({ purgeCookies(t) }, 1500)
                    view.postDelayed({ purgeCookies(t) }, 6000)
                    view.postDelayed({ runCatching { view.evaluateJavascript("(function(){var b=document.body;if(!b)return 1;var t=(b.innerText||'').trim().length;var m=b.querySelectorAll('img,video,canvas,svg,iframe').length;return (t<30&&m<2)?1:0})()") { r -> if (r == "1" && t.pageHost == hh && !t.homeHold && store.shieldsFor(hh)) t.failed = true } } }, 3500)
                }
                t.opening = false
                t.canBack = view?.canGoBack() == true; t.canFwd = view?.canGoForward() == true
                if (url != null && url.startsWith("http") && !t.homeHold) {
                    t.url = url
                    if (!t.priv) store.addHistory(url, view?.title ?: "")
                    if (store.cosmetic.value && store.shieldsFor(hostOf(url))) GhostShield.cosmeticScript(hostOf(url))?.let { view?.evaluateJavascript(it, null) }
                }
                saveSession()
            }
            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (url != null && url.startsWith("http") && !t.homeHold) {
                    t.url = url; t.mainUrl = url
                    if (store.cosmetic.value && store.shieldsFor(hostOf(url))) { val js = RustBlock.cosmeticJs(url); if (js.isNotEmpty()) view?.evaluateJavascript(js, null) }
                }
                t.canBack = view?.canGoBack() == true; t.canFwd = view?.canGoForward() == true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, p: Int) { t.progress = p }
            override fun onReceivedTitle(view: WebView?, title: String?) {
                t.title = title ?: ""
                val u = view?.url
                if (!t.priv && u != null && u.startsWith("http") && !title.isNullOrBlank()) store.addHistory(u, title)
            }
            override fun onShowCustomView(view: View?, cb: CustomViewCallback?) {
                if (view == null) return
                customCb?.onCustomViewHidden()
                customCb = cb; customView = view
            }
            override fun onHideCustomView() { customView = null; customCb = null }
            override fun onShowFileChooser(view: WebView?, cb: ValueCallback<Array<Uri>>?, params: FileChooserParams?): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                return try { launchFile?.invoke(params!!.createIntent()); launchFile != null } catch (e: Exception) { fileCb = null; false }
            }
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val rs = request.resources
                if (rs.isNotEmpty() && rs.all { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }) { runCatching { request.grant(rs) }; return }
                permReq = request
            }
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                if (origin != null && callback != null) geoReq = origin to callback
            }
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                if (!isUserGesture || resultMsg == null) { Log.d("GhostShield", "window.open without gesture blocked"); toast("Popup blocked"); return false }
                val nt = newTab(null, t.priv)
                nt.opening = true
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val nw = ensureWeb(nt)
                transport.webView = nw
                resultMsg.sendToTarget()
                nw.postDelayed({ nt.opening = false }, 15000)
                return true
            }
            override fun onCloseWindow(window: WebView?) { val i = tabs.indexOfFirst { it.web === window }; if (i >= 0) closeTab(i) }
        }
        w.setDownloadListener { url, ua, cd, mime, _ -> download(url, ua, cd, mime) }
        w.setOnLongClickListener {
            val h = w.hitTestResult
            when (h.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> { h.extra?.let { e -> linkMenu = LinkHit(e, false, true) }; h.extra != null }
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> { h.extra?.let { e -> linkMenu = LinkHit(e, true, true) }; h.extra != null }
                WebView.HitTestResult.IMAGE_TYPE -> { h.extra?.let { e -> linkMenu = LinkHit(e, true, false) }; h.extra != null }
                else -> false
            }
        }
        w.setFindListener { active, total, _ -> findIdx = active; findTotal = total }
        val p = t.pendingUrl
        if (p != null) { t.pendingUrl = null; w.loadUrl(p, headers()) }
        return w
    }

    fun dispose() {
        if (!ephemeral) { if (store.closeTabsOnExit.value) store.saveTabs(emptyList(), 0) else saveSession() }
        store.flushHistory(); store.saveSettings()
        if (store.clearOnExit.value) clearData(true, true, true)
        for (t in tabs) runCatching { t.web?.let { w -> (w.parent as? ViewGroup)?.removeView(w); w.destroy() } }
        for (h in store.shredHosts(1) + store.shredHosts(2)) shred(h)
        cleanPrivate()
    }
}


/** What a long-press landed on: the URL, whether it is an image, and whether that image sits inside a link. */
data class LinkHit(val url: String, val image: Boolean, val inLink: Boolean)

/** Text of the anchor whose href matches __URL__, for "Copy link text". */
private const val ANCHOR_TEXT_JS = """(function(){try{var u=__URL__;var a=[].slice.call(document.querySelectorAll('a'));for(var i=0;i<a.length;i++){if(a[i].href===u){var t=(a[i].innerText||a[i].textContent||'').replace(/\s+/g,' ').trim();if(t)return t.slice(0,300)}}return ''}catch(e){return ''}})()"""

/** Largest visible video or audio element's current source, for "Download video on this page". */
private const val VIDEO_SRC_JS = """(function(){try{var v=[].slice.call(document.querySelectorAll('video,audio')).filter(function(x){return (x.currentSrc||x.src)&&(x.offsetWidth>60||x.offsetHeight>60)});if(!v.length)return '';v.sort(function(a,b){return (b.offsetWidth*b.offsetHeight)-(a.offsetWidth*a.offsetHeight)});var e=v[0];return e.currentSrc||e.src||''}catch(e){return ''}})()"""

/** evaluateJavascript returns JSON, so a plain string result arrives quoted. Decode just that case. */
fun jsString(raw: String?): String {
    var s = raw?.trim().orEmpty()
    if (s.isEmpty() || s == "null") return ""
    if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
        s = s.substring(1, s.length - 1)
        s = s.replace("\\\"", "\"").replace("\\n", " ").replace("\\r", " ").replace("\\t", " ")
        s = Regex("\\\\u([0-9a-fA-F]{4})").replace(s) { m -> m.groupValues[1].toInt(16).toChar().toString() }
        s = s.replace("\\\\", "\\")
    }
    return s
}

private const val FP_JS = """(function(){try{
var seed=(function(){var s=0,h=location.hostname;for(var i=0;i<h.length;i++)s=(s*31+h.charCodeAt(i))|0;return s})();
function rnd(i){var x=Math.sin(seed+i)*10000;return x-Math.floor(x)}
var cd=HTMLCanvasElement.prototype.toDataURL,gi=CanvasRenderingContext2D.prototype.getImageData;
CanvasRenderingContext2D.prototype.getImageData=function(){var d=gi.apply(this,arguments);try{for(var i=0;i<d.data.length;i+=4096){d.data[i]=(d.data[i]+(rnd(i)>0.5?1:0))&255}}catch(e){}return d};
HTMLCanvasElement.prototype.toDataURL=function(){try{var c=this.getContext('2d');if(c&&this.width>0&&this.height>0){var d=gi.call(c,0,0,1,1);d.data[0]=(d.data[0]+1)&255;c.putImageData(d,0,0)}}catch(e){}return cd.apply(this,arguments)};
try{Object.defineProperty(navigator,'hardwareConcurrency',{get:function(){return 4}})}catch(e){}
try{Object.defineProperty(navigator,'deviceMemory',{get:function(){return 4}})}catch(e){}
if(window.AudioBuffer){var gc=AudioBuffer.prototype.getChannelData;AudioBuffer.prototype.getChannelData=function(){var a=gc.apply(this,arguments);try{for(var i=0;i<a.length;i+=500)a[i]+=(rnd(i)-0.5)*1e-7}catch(e){}return a}}
}catch(e){}})();"""

private const val PICK_JS = """(function(){if(window.__gwp)return;window.__gwp=1;
var D=document,R=D.documentElement;
function uniq(q,e){try{var l=D.querySelectorAll(q);return l.length==1&&l[0]===e}catch(x){return false}}
function sel(e){
 if(e.id&&uniq('#'+CSS.escape(e.id),e))return '#'+CSS.escape(e.id);
 var p=[],n=e;
 while(n&&n.nodeType==1&&n!==D.body&&n!==R){
  var s=n.tagName.toLowerCase();
  if(n.id&&uniq('#'+CSS.escape(n.id),n)){p.unshift('#'+CSS.escape(n.id));break}
  var cl=[].slice.call(n.classList).filter(function(c){return c&&!/^[0-9]|\d{4,}/.test(c)}).slice(0,2);
  if(cl.length)s+='.'+cl.map(CSS.escape).join('.');
  var q=p.concat([s]).join('>');
  if(!uniq(q,n)){var i=1,b=n;while(b=b.previousElementSibling)i++;s=n.tagName.toLowerCase()+':nth-child('+i+')'}
  p.unshift(s);
  if(uniq(p.join('>'),e))break;
  n=n.parentElement}
 var out=p.join('>');
 return uniq(out,e)?out:''}
var o=D.createElement('div');o.style.cssText='position:fixed;z-index:2147483646;border:2px solid #7C5CFF;background:rgba(124,92,255,.25);pointer-events:none;display:none;border-radius:4px';R.appendChild(o);
var bar=D.createElement('div');bar.style.cssText='position:fixed;z-index:2147483647;left:8px;right:8px;bottom:12px;background:#14151B;color:#fff;padding:12px;border-radius:20px;font:14px sans-serif;display:flex;flex-direction:column;gap:10px;box-shadow:0 4px 20px rgba(0,0,0,.5)';R.appendChild(bar);
var msg=D.createElement('div');msg.style.cssText='background:#2A2B36;border-radius:14px;padding:12px;text-align:center;opacity:.95';bar.appendChild(msg);
function row(){var r=D.createElement('div');r.style.cssText='display:flex;gap:8px';bar.appendChild(r);return r}
function btn(r,t,f,main){var b=D.createElement('button');b.textContent=t;b.style.cssText='flex:1;border:0;border-radius:14px;padding:'+(main?'13px':'10px')+' 12px;font:'+(main?'600 15px':'14px')+' sans-serif;color:#fff;background:'+(main?'#7C5CFF':'#2A2B36');b.addEventListener('click',function(ev){ev.preventDefault();ev.stopPropagation();f()},true);r.appendChild(b);return b}
var cur=null,last=null,st=null;
function hl(e){var r=e.getBoundingClientRect();o.style.display='block';o.style.left=r.left+'px';o.style.top=r.top+'px';o.style.width=r.width+'px';o.style.height=r.height+'px'}
function say(t){msg.textContent=t}
function hide(s){try{var sh=new CSSStyleSheet();sh.insertRule(s+'{display:none!important}');D.adoptedStyleSheets=D.adoptedStyleSheets.concat([sh]);return{remove:function(){D.adoptedStyleSheets=D.adoptedStyleSheets.filter(function(x){return x!==sh})}}}catch(e){var tag=D.createElement('style');tag.textContent=s+'{display:none!important}';(D.head||R).appendChild(tag);return tag}}
function setCur(e){cur=e;if(!e){o.style.display='none';return}hl(e);var s=sel(e);say(s?(e.tagName.toLowerCase()+' selected. Use Parent or Child to adjust'):'Cannot make a safe selector for this element');bBlock.disabled=!s;bBlock.style.opacity=s?1:.4;bUp.disabled=!e.parentElement||e.parentElement===D.body;bDown.disabled=!e.firstElementChild}
var r1=row();
var bUp=btn(r1,'Parent',function(){if(cur&&cur.parentElement&&cur.parentElement!==D.body)setCur(cur.parentElement)});
var bDown=btn(r1,'Child',function(){if(cur&&cur.firstElementChild)setCur(cur.firstElementChild)});
var r2=row();
var bBlock=btn(r2,'Block Elements',function(){if(!cur)return;var s=sel(cur);if(!s)return;var tag=hide(s);last=s;st=tag;try{GhostPick.picked(s)}catch(e){say('Could not save this block. Reload and try again');return}setCur(null);r1.style.display='none';bBlock.style.display='none';bUndo.style.display='';say('Element blocked');setTimeout(function(){if(st===tag){finish()}},7000)},true);
var r3=row();
var bCancel=btn(r3,'Cancel',function(){finish()});
var bManage=btn(r3,'Manage filters',function(){try{GhostPick.manage()}catch(e){}finish()});
var bUndo=btn(r3,'Undo',function(){if(last){try{GhostPick.undo(last)}catch(e){}if(st)st.remove();last=null;st=null;r1.style.display='';bBlock.style.display='';bUndo.style.display='none';say('Undone. Tap another element')}});bUndo.style.display='none';
function finish(){o.remove();bar.remove();EV.forEach(function(n){D.removeEventListener(n,h,true)});window.__gwp=0}
var EV=['click','touchstart','touchmove','touchend','mousedown','mouseup','pointerdown','pointerup'];
function h(ev){
 if(bar.contains(ev.target))return;
 ev.preventDefault();ev.stopPropagation();ev.stopImmediatePropagation();
 if(ev.type!='pointerup'&&ev.type!='click')return;
 if(bUndo.style.display!='none')return;
 var e=ev.target;if(!e||e===o||e===R||e===D.body)return;setCur(e)}
EV.forEach(function(n){D.addEventListener(n,h,{capture:true,passive:false})});
say('Select element you want to block');bBlock.disabled=true;bBlock.style.opacity=.4;
})();"""

val SOCIAL_HOSTS = listOf("connect.facebook.net", "platform.twitter.com", "platform.linkedin.com", "assets.pinterest.com", "apis.google.com", "platform.instagram.com", "widgets.pinterest.com", "static.addtoany.com", "s7.addthis.com")
private val TRACK_PARAMS = Regex("^(utm_.*|fbclid|gclid|dclid|gbraid|wbraid|msclkid|mc_eid|mc_cid|igshid|yclid|_hsenc|_hsmi|mkt_tok|vero_id|oly_enc_id|oly_anon_id|s_cid|ref_src|ref_url|twclid|ttclid|li_fat_id)$", RegexOption.IGNORE_CASE)
fun stripTracking(url: String): String {
    val i = url.indexOf('?'); if (i < 0) return url
    val frag = url.indexOf('#').let { if (it >= 0) url.substring(it) else "" }
    val q = url.substring(i + 1, if (frag.isNotEmpty()) url.indexOf('#') else url.length)
    val keep = q.split('&').filter { it.isNotEmpty() && !TRACK_PARAMS.matches(it.substringBefore('=')) }
    if (keep.size == q.split('&').filter { it.isNotEmpty() }.size) return url
    return url.substring(0, i) + (if (keep.isEmpty()) "" else "?" + keep.joinToString("&")) + frag
}
private const val LANG_JS = "(function(){try{Object.defineProperty(navigator,'languages',{get:function(){return ['en-US','en']},configurable:true});Object.defineProperty(navigator,'language',{get:function(){return 'en-US'},configurable:true})}catch(e){}})();"
private const val RTC_RELAY_JS = "(function(){try{var P=window.RTCPeerConnection;if(!P)return;var N=function(c,o){c=c||{};c.iceTransportPolicy='relay';return new P(c,o)};N.prototype=P.prototype;window.RTCPeerConnection=N;if(window.webkitRTCPeerConnection)window.webkitRTCPeerConnection=N}catch(e){}})();"
private const val RTC_OFF_JS = "(function(){try{window.RTCPeerConnection=undefined;window.webkitRTCPeerConnection=undefined;window.RTCDataChannel=undefined}catch(e){}})();"

/** YouTube: removes only the top-level ad keys from player data (no recursion, streamingData and playabilityStatus are never touched) and skips short ads only while .ad-showing is present. */
private val PV_HOST = Regex("(^|\\.)(primevideo\\.com|amazon\\.[a-z.]+)$")

/** Own code. Prime Video ad plan: drop ad cue points from the playback-resources JSON before the player reads it. Shapes seen in public Prime ad-block scripts; not device-verified. */
private const val PV_JS = """(function(){try{if(window.__gwpv)return;window.__gwpv=1;
function cut(o){try{if(!o||typeof o!='object')return o;
var a=o.vodPlaybackUrls;if(a&&a.result&&a.result.playbackUrls&&typeof a.result.playbackUrls=='object'){delete a.result.playbackUrls.cuepoints;delete a.result.playbackUrls.cuepointPlaylist}
var b=o.vodPlaylistedPlaybackUrls;if(b&&b.result&&b.result.playbackUrls&&typeof b.result.playbackUrls=='object'){var p=b.result.playbackUrls;delete p.pauseBehavior;delete p.pauseAdsResolution;delete p.cuepoints;delete p.cuepointPlaylist;
if(Array.isArray(p.intraTitlePlaylist)){var k=p.intraTitlePlaylist.filter(function(x){return x&&x.type==='Main'});if(k.length)p.intraTitlePlaylist=k}}
if('cuepointPlaylist' in o)delete o.cuepointPlaylist}catch(e){}return o}
var P=JSON.parse;JSON.parse=function(t,r){var v=P.call(this,t,r);try{cut(v)}catch(e){}return v};
try{var RJ=Response.prototype.json;Response.prototype.json=function(){return RJ.call(this).then(function(v){try{cut(v)}catch(e){}return v})}}catch(e){}
try{var d=Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype,'response');if(d&&d.get){Object.defineProperty(XMLHttpRequest.prototype,'response',{configurable:true,enumerable:d.enumerable,get:function(){var v=d.get.call(this);try{if(this.responseType==='json'&&/PlaybackResources/i.test(this.responseURL||''))cut(v)}catch(e){}return v}})}}catch(e){}
}catch(e){}})();"""

private const val YT_JS = """(function(){try{if(window.__gwyt)return;window.__gwyt=1;
var K=['adPlacements','playerAds','adSlots'];
function strip(o){if(o&&typeof o=='object'&&!Array.isArray(o)){for(var i=0;i<K.length;i++){if(K[i] in o){try{delete o[K[i]]}catch(e){}}}}return o}
function fix(v){if(v&&typeof v=='object'){strip(v);if(v.playerResponse&&typeof v.playerResponse=='object')strip(v.playerResponse)}return v}
var AD=/^(adSlotRenderer|promotedSparklesWebRenderer|promotedSparklesTextSearchRenderer|compactPromotedVideoRenderer|inFeedAdLayoutRenderer|displayAdRenderer|bannerPromoRenderer|statementBannerRenderer|promotedVideoRenderer|adBreakServiceRenderer|videoMastheadAdV3Renderer|primetimePromoRenderer)$/;
function isAd(x){if(!x||typeof x!='object')return false;for(var k in x){if(AD.test(k))return true;var y=x[k];if(y&&typeof y=='object'&&!Array.isArray(y)){for(var k2 in y){if(AD.test(k2))return true}}}return false}
function walk(o,d){if(!o||typeof o!='object'||d>14)return;if(Array.isArray(o)){for(var i=o.length-1;i>=0;i--){if(isAd(o[i]))o.splice(i,1);else walk(o[i],d+1)}}else{for(var k in o){var c=o[k];if(c&&typeof c=='object')walk(c,d+1)}}}
function prune(v){try{if(v&&typeof v=='object'&&(v.contents||v.onResponseReceivedCommands||v.engagementPanels||v.onResponseReceivedActions||v.continuationContents||v.playerOverlays))walk(v,0)}catch(e){}return v}
var P=JSON.parse;JSON.parse=function(t,r){var v=P.call(this,t,r);try{fix(v);prune(v)}catch(e){}return v};
try{var cd;Object.defineProperty(window,'ytInitialData',{configurable:true,get:function(){return cd},set:function(v){try{prune(v)}catch(e){}cd=v}})}catch(e){}
try{var st=document.createElement('style');st.textContent='ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,ad-slot-renderer,ytm-ad-slot-renderer,ytd-ad-slot-renderer,#masthead-ad,ytm-statement-banner-renderer,ytm-promoted-video-renderer,.ytp-ad-overlay-container,.ytp-ad-image-overlay{display:none!important}';(document.head||document.documentElement).appendChild(st)}catch(e){}
try{var RJ=Response.prototype.json;Response.prototype.json=function(){var u=this.url||'';var p=RJ.call(this);return /youtubei\/v1\/(player|next)/.test(u)?p.then(function(v){try{fix(v)}catch(e){}return v}):p}}catch(e){}
try{var cur;Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,get:function(){return cur},set:function(v){try{fix(v)}catch(e){}cur=v}})}catch(e){}
var saved=null,vid=null;
setInterval(function(){try{var pl=document.querySelector('.html5-video-player');if(!pl)return;var v=pl.querySelector('video');
if(pl.classList.contains('ad-showing')){if(!v)return;
 var sk=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern');if(sk)sk.click();
 if(saved===null){saved=v.muted;vid=v}v.muted=true;if(isFinite(v.duration)&&v.duration>0&&v.duration<300){if(v.currentTime<v.duration-0.2)v.currentTime=v.duration-0.1}else{try{v.playbackRate=16}catch(e){}}
}else if(saved!==null){if(vid){vid.muted=saved;try{vid.playbackRate=1}catch(e){}}saved=null;vid=null}}catch(e){}},150);
}catch(e){}})();"""

/** Counts elements currently hidden by cosmetic rules (rules added with insertRule into empty style sheets) and reports it for the Shield panel. */
private const val COSM_COUNT_JS = """(function(){try{if(window.top!==window)return;
function run(){try{var n=0,seen=new Set();for(var i=0;i<document.styleSheets.length;i++){var sh=document.styleSheets[i],o=sh.ownerNode;if(!o||o.tagName!='STYLE'||o.textContent)continue;var rs;try{rs=sh.cssRules}catch(e){continue}
for(var j=0;j<rs.length&&j<1500;j++){var sel=rs[j].selectorText;if(!sel)continue;try{var l=document.querySelectorAll(sel);for(var k=0;k<l.length;k++)seen.add(l[k])}catch(e){}}}
GhostShieldBridge.cosm(seen.size)}catch(e){}}
addEventListener('load',function(){setTimeout(run,1500)});setTimeout(run,6000)}catch(e){}})();"""
