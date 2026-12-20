package com.ghostsensei.drive.ui.web

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject

data class Bookmark(val url: String, val title: String, val added: Long)
data class HistoryItem(val url: String, val title: String, val time: Long)

val SEARCH_ENGINES: List<Pair<String, String>> = listOf(
    "Google" to "https://www.google.com/search?q=",
    "DuckDuckGo" to "https://duckduckgo.com/?q=",
    "Bing" to "https://www.bing.com/search?q=",
    "Startpage" to "https://www.startpage.com/do/search?q=",
    "Ecosia" to "https://www.ecosia.org/search?q=",
    "Brave Search" to "https://search.brave.com/search?q=",
    "Yahoo" to "https://search.yahoo.com/search?p=",
    "Qwant" to "https://www.qwant.com/?q=",
    "Yandex" to "https://yandex.com/search/?text=",
    "Mojeek" to "https://www.mojeek.com/search?q=",
)

/** Filter lists that stay off until the user turns them on: they break pages more often than they help. */
const val DEFAULT_LIST_OFF = "easylist-annoyances.txt,ubo-annoyances.txt,ubo-cookies.txt,easylist-cookie.txt"

/** Ghost Web storage: bookmarks, history, settings, per-site shield exceptions, saved tabs. SharedPreferences + JSON. */
class WebStore(ctx: Context) {
    private val sp: SharedPreferences = ctx.applicationContext.getSharedPreferences("gw2_browser", Context.MODE_PRIVATE)
    /** One-time default change (v6.9): Standard tracker level, third-party cookies allowed, annoyance and cookie-notice lists off. Stored per-site levels of 0 and cookie choice 1 were the old defaults. */
    @Suppress("unused")
    private val migrated: Boolean = run {
        if (!sp.getBoolean("defv69", false)) {
            val e = sp.edit()
            e.putBoolean("tpcookies", false)
            if ((sp.getString("listOff", DEFAULT_LIST_OFF) ?: DEFAULT_LIST_OFF).isBlank()) e.putString("listOff", DEFAULT_LIST_OFF)
            runCatching {
                val o = JSONObject(sp.getString("siteCfg", "{}") ?: "{}")
                for (k in o.keys().asSequence().toList()) { val j = o.getJSONObject(k); if (j.optInt("l", 1) == 0) j.put("l", 1); if (j.optInt("c", 1) == 1) j.put("c", 2) }
                e.putString("siteCfg", o.toString())
            }
            e.putBoolean("defv69", true).apply()
        }
        true
    }

    val bookmarks = mutableStateListOf<Bookmark>()
    val history = mutableStateListOf<HistoryItem>()
    /** Sites added with "Add this site". Shown first on the New Tab page, like the tiles he asked for. */
    val pinnedSites = mutableStateListOf<Bookmark>()
    val shieldOff = mutableStateListOf<String>() // hosts with shields down

    var engine = mutableStateOf(sp.getInt("engine", 0))
    var shieldsOn = mutableStateOf(sp.getBoolean("shields", true))
    var cosmetic = mutableStateOf(sp.getBoolean("cosmetic", true))
    var httpsUpgrade = mutableStateOf(sp.getBoolean("https", true))
    var blockThirdCookies = mutableStateOf(sp.getBoolean("tpcookies", true))
    var blockScripts = mutableStateOf(sp.getBoolean("noscripts", false))
    var gpc = mutableStateOf(sp.getBoolean("gpc", true))
    var jsOn = mutableStateOf(sp.getBoolean("js", true))
    var desktop = mutableStateOf(sp.getBoolean("desktop", false))
    var forceDark = mutableStateOf(sp.getBoolean("dark", false))
    var textZoom = mutableStateOf(sp.getInt("zoom", 100))
    var saveHistory = mutableStateOf(sp.getBoolean("savehist", true))
    var homepage = mutableStateOf(sp.getString("home", "") ?: "")
    var stripParams = mutableStateOf(sp.getBoolean("strip", true))
    var langNorm = mutableStateOf(sp.getBoolean("langnorm", true))
    var socialBlock = mutableStateOf(sp.getBoolean("social", false))
    var appLinks = mutableStateOf(sp.getBoolean("applinks", true))
    var webrtc = mutableStateOf(sp.getInt("webrtc", 0)) // 0 default, 1 no IP leak (relay only), 2 block
    var privShots = mutableStateOf(sp.getBoolean("privshots", false))
    var clearOnExit = mutableStateOf(sp.getBoolean("clearexit", false))
    var closeTabsOnExit = mutableStateOf(sp.getBoolean("closetabsexit", false))
    var lockPrivate = mutableStateOf(sp.getBoolean("lockpriv", false))
    var dnt = mutableStateOf(sp.getBoolean("dnt", false))
    var fpDefault = mutableStateOf(sp.getBoolean("fpdef", true))
    var elemPriv = mutableStateOf(sp.getBoolean("elempriv", false))
    var theme = mutableStateOf(sp.getInt("theme", 0)) // 0 system, 1 dark, 2 amoled, 3 light
    var customEngineName = mutableStateOf(sp.getString("ceName", "") ?: "")
    var customEngineUrl = mutableStateOf(sp.getString("ceUrl", "") ?: "")
    var listOff = mutableStateOf(sp.getString("listOff", "") ?: "") // comma list of disabled filter-list ids
    var totalBlocked = mutableStateOf(sp.getLong("totalBlocked", 0L))
    var filterUpdated = mutableStateOf(sp.getLong("filterUpdated", 0L))

    init {
        runCatching {
            val a = JSONArray(sp.getString("bookmarks", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); bookmarks.add(Bookmark(o.getString("u"), o.optString("t"), o.optLong("a"))) }
        }
        runCatching {
            val a = JSONArray(sp.getString("history", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); history.add(HistoryItem(o.getString("u"), o.optString("t"), o.optLong("m"))) }
        }
        runCatching {
            val a = JSONArray(sp.getString("pinnedSites", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); pinnedSites.add(Bookmark(o.getString("u"), o.optString("t"), o.optLong("a"))) }
        }
        runCatching {
            val a = JSONArray(sp.getString("shieldOff", "[]"))
            for (i in 0 until a.length()) { val k = siteKey(a.getString(i)); if (!shieldOff.contains(k)) shieldOff.add(k) }
        }
    }

    val searchBase: String get() {
        if (engine.value >= SEARCH_ENGINES.size && customEngineUrl.value.contains("%s")) return customEngineUrl.value.substringBefore("%s")
        return SEARCH_ENGINES[engine.value.coerceIn(0, SEARCH_ENGINES.lastIndex)].second
    }
    val searchSuffix: String get() = if (engine.value >= SEARCH_ENGINES.size && customEngineUrl.value.contains("%s")) customEngineUrl.value.substringAfter("%s") else ""
    val engineName: String get() = if (engine.value >= SEARCH_ENGINES.size) customEngineName.value.ifBlank { "Custom" } else SEARCH_ENGINES[engine.value.coerceIn(0, SEARCH_ENGINES.lastIndex)].first

    fun saveSettings() {
        sp.edit()
            .putInt("engine", engine.value).putBoolean("shields", shieldsOn.value).putBoolean("cosmetic", cosmetic.value)
            .putBoolean("https", httpsUpgrade.value).putBoolean("tpcookies", blockThirdCookies.value)
            .putBoolean("noscripts", blockScripts.value).putBoolean("gpc", gpc.value).putBoolean("js", jsOn.value)
            .putBoolean("desktop", desktop.value).putBoolean("dark", forceDark.value).putInt("zoom", textZoom.value)
            .putBoolean("savehist", saveHistory.value).putString("home", homepage.value)
            .putBoolean("strip", stripParams.value).putBoolean("langnorm", langNorm.value).putBoolean("social", socialBlock.value)
            .putBoolean("applinks", appLinks.value).putInt("webrtc", webrtc.value).putBoolean("privshots", privShots.value)
            .putBoolean("clearexit", clearOnExit.value).putBoolean("closetabsexit", closeTabsOnExit.value).putBoolean("lockpriv", lockPrivate.value)
            .putBoolean("dnt", dnt.value).putInt("theme", theme.value).putString("ceName", customEngineName.value).putString("ceUrl", customEngineUrl.value)
            .putString("listOff", listOff.value).putBoolean("fpdef", fpDefault.value).putBoolean("elempriv", elemPriv.value)
            .putLong("totalBlocked", totalBlocked.value).putLong("filterUpdated", filterUpdated.value)
            .apply()
    }

    fun isBookmarked(url: String) = bookmarks.any { it.url == url }
    fun toggleBookmark(url: String, title: String) {
        val i = bookmarks.indexOfFirst { it.url == url }
        if (i >= 0) bookmarks.removeAt(i) else bookmarks.add(0, Bookmark(url, title.ifBlank { url }, System.currentTimeMillis()))
        saveBookmarks()
    }
    fun removeBookmark(b: Bookmark) { bookmarks.remove(b); saveBookmarks() }

    fun addPinned(url: String, title: String) {
        if (pinnedSites.any { it.url == url }) return
        pinnedSites.add(0, Bookmark(url, title.ifBlank { url }, System.currentTimeMillis()))
        savePinned()
    }
    fun removePinned(url: String) { pinnedSites.removeAll { it.url == url }; savePinned() }
    fun isPinned(url: String) = pinnedSites.any { it.url == url }
    private fun savePinned() {
        val a = JSONArray()
        pinnedSites.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("a", it.added)) }
        sp.edit().putString("pinnedSites", a.toString()).apply()
    }
    private fun saveBookmarks() {
        val a = JSONArray()
        bookmarks.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("a", it.added)) }
        sp.edit().putString("bookmarks", a.toString()).apply()
    }

    fun addHistory(url: String, title: String) {
        if (!saveHistory.value || !url.startsWith("http")) return
        if (history.isNotEmpty() && history[0].url == url) { history[0] = history[0].copy(title = title.ifBlank { history[0].title }, time = System.currentTimeMillis()) }
        else { history.add(0, HistoryItem(url, title.ifBlank { url }, System.currentTimeMillis())); while (history.size > 1500) history.removeAt(history.lastIndex) }
        saveHistory()
    }
    fun removeHistory(h: HistoryItem) { history.remove(h); saveHistory() }
    fun clearHistory() { history.clear(); saveHistory() }
    private var lastHistSave = 0L
    private fun saveHistory() {
        val now = System.currentTimeMillis()
        if (now - lastHistSave < 1500 && history.size > 1) return
        lastHistSave = now
        val a = JSONArray()
        history.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("m", it.time)) }
        sp.edit().putString("history", a.toString()).apply()
    }
    fun flushHistory() { lastHistSave = 0L; saveHistory() }

    data class SiteCfg(val scripts: Boolean = false, val cookies: Int = 1, val fp: Boolean = true, val level: Int = 1, val shred: Int = 0)
    private val siteCfg: HashMap<String, SiteCfg> by lazy {
        val m = HashMap<String, SiteCfg>()
        runCatching { val o = JSONObject(sp.getString("siteCfg", "{}") ?: "{}"); for (k0 in o.keys()) { val k = siteKey(k0); val j = o.getJSONObject(k0); m[k] = SiteCfg(j.optBoolean("s"), j.optInt("c", 1), j.optBoolean("f", true), j.optInt("l", 1), j.optInt("h", 0)) } }
        m
    }
    private val userHide: HashMap<String, MutableList<String>> by lazy {
        val m = HashMap<String, MutableList<String>>()
        runCatching { val o = JSONObject(sp.getString("userHide", "{}") ?: "{}"); for (k0 in o.keys()) { val k = siteKey(k0); val a = o.getJSONArray(k0); val l = m.getOrPut(k) { ArrayList() }; for (i in 0 until a.length()) if (!l.contains(a.getString(i))) l.add(a.getString(i)) } }
        m
    }
    /** Per-site key: same site on www./m./mobile. shares one setting. Settings never move between different sites. */
    fun siteKey(h: String): String { var x = h.trim().lowercase(); for (p in listOf("www.", "m.", "mobile.", "touch.")) if (x.startsWith(p) && x.count { it == '.' } >= 2) { x = x.substring(p.length); break }; return x }
    fun cfgFor(host: String?): SiteCfg = (host?.let { siteCfg[siteKey(it)] }) ?: SiteCfg(cookies = if (blockThirdCookies.value) 1 else 2, fp = fpDefault.value)
    fun setCfg(host: String, c: SiteCfg) {
        siteCfg[siteKey(host)] = c
        val o = JSONObject(); for ((k, v) in siteCfg) o.put(k, JSONObject().put("s", v.scripts).put("c", v.cookies).put("f", v.fp).put("l", v.level).put("h", v.shred))
        sp.edit().putString("siteCfg", o.toString()).apply()
    }
    fun resetCfg(host: String) { val k = siteKey(host); siteCfg.remove(k); userHide.remove(k); setShieldsFor(k, true); setCfg2() }
    private fun setCfg2() {
        val o = JSONObject(); for ((k, v) in siteCfg) o.put(k, JSONObject().put("s", v.scripts).put("c", v.cookies).put("f", v.fp).put("l", v.level).put("h", v.shred))
        val h = JSONObject(); for ((k, v) in userHide) h.put(k, JSONArray(v))
        sp.edit().putString("siteCfg", o.toString()).putString("userHide", h.toString()).apply()
    }
    fun hiddenAll(): Map<String, List<String>> = userHide.filter { it.value.isNotEmpty() }.mapValues { it.value.toList() }
    fun hiddenCount(): Int = userHide.values.sumOf { it.size }
    fun clearAllHidden() { userHide.clear(); setCfg2() }
    fun siteHosts(): List<String> = (siteCfg.keys + shieldOff + userHide.keys).distinct().sorted()
    fun forgetSite(host: String) { val k = siteKey(host); siteCfg.remove(k); userHide.remove(k); shieldOff.remove(k); setCfg2(); val a = JSONArray(); shieldOff.forEach { a.put(it) }; sp.edit().putString("shieldOff", a.toString()).apply() }
    fun bookmarksJson(): String { val a = JSONArray(); bookmarks.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("a", it.added)) }; return JSONObject().put("ghostWebBookmarks", 1).put("items", a).toString(2) }
    fun importBookmarks(text: String): Int {
        var n = 0
        val items = runCatching { JSONObject(text).getJSONArray("items") }.getOrNull() ?: return -1
        for (i in 0 until items.length()) { val o = items.optJSONObject(i) ?: continue; val u = o.optString("u"); if (u.startsWith("http") && bookmarks.none { it.url == u }) { bookmarks.add(Bookmark(u, o.optString("t").ifBlank { u }, o.optLong("a", System.currentTimeMillis()))); n++ } }
        saveBookmarks(); return n
    }
    fun resetSettings() {
        engine.value = 0; shieldsOn.value = true; cosmetic.value = true; httpsUpgrade.value = true; blockThirdCookies.value = true; blockScripts.value = false
        gpc.value = true; jsOn.value = true; desktop.value = false; forceDark.value = false; textZoom.value = 100; saveHistory.value = true; homepage.value = ""
        stripParams.value = true; langNorm.value = true; socialBlock.value = false; appLinks.value = true; webrtc.value = 0; privShots.value = false
        clearOnExit.value = false; closeTabsOnExit.value = false; lockPrivate.value = false; dnt.value = false; theme.value = 0
        customEngineName.value = ""; customEngineUrl.value = ""; listOff.value = DEFAULT_LIST_OFF; fpDefault.value = true; elemPriv.value = false
        siteCfg.clear(); userHide.clear(); shieldOff.clear(); setCfg2(); sp.edit().putString("shieldOff", "[]").apply(); saveSettings()
    }
    fun hiddenFor(host: String?): List<String> = host?.let { userHide[siteKey(it)] } ?: emptyList()
    fun addHidden(host: String, sel: String) { userHide.getOrPut(siteKey(host)) { ArrayList() }.add(sel); setCfg2() }
    fun removeHidden(host: String, sel: String) { val k = siteKey(host); userHide[k]?.let { it.remove(sel); if (it.isEmpty()) userHide.remove(k) }; setCfg2() }
    fun clearHidden(host: String) { userHide.remove(siteKey(host)); setCfg2() }

    fun shredHosts(mode: Int): List<String> = siteCfg.filter { it.value.shred == mode }.keys.toList()

    fun shieldsFor(host: String?): Boolean = shieldsOn.value && (host == null || !shieldOff.contains(siteKey(host)))
    fun setShieldsFor(host0: String, on: Boolean) {
        val host = siteKey(host0)
        if (on) shieldOff.remove(host) else if (!shieldOff.contains(host)) shieldOff.add(host)
        val a = JSONArray(); shieldOff.forEach { a.put(it) }
        sp.edit().putString("shieldOff", a.toString()).apply()
    }

    fun saveTabs(urls: List<String>, current: Int) {
        val a = JSONArray(); urls.forEach { a.put(it) }
        sp.edit().putString("tabs", a.toString()).putInt("tabCur", current).apply()
    }
    fun saveTabMeta(m: List<Pair<Boolean, String>>) {
        val a = JSONArray(); m.forEach { a.put(JSONObject().put("p", it.first).put("g", it.second)) }
        sp.edit().putString("tabMeta", a.toString()).apply()
    }
    fun savedTabMeta(): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        runCatching { val a = JSONArray(sp.getString("tabMeta", "[]")); for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(o.optBoolean("p") to o.optString("g")) } }
        return out
    }
    fun savedTabs(): Pair<List<String>, Int> {
        val out = ArrayList<String>()
        runCatching { val a = JSONArray(sp.getString("tabs", "[]")); for (i in 0 until a.length()) out.add(a.getString(i)) }
        return out to sp.getInt("tabCur", 0)
    }
}
