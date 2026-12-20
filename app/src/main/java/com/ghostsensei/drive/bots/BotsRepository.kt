package com.ghostsensei.drive.bots

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * v2.9.9: where the bot list comes from, in order:
 *  1. the backend's approved list  https://ghostdrive-share.sites.tab.bot/bots/directory  (only Ghost Bot Checker
 *     changes Kanha approved reach it),
 *  2. the website copy             https://ghostdrive.sites.tab.bot/bots/bots.json,
 *  3. the last good copy cached in filesDir/bots_directory.json (small, < 512 KB).
 * A body that doesn't parse is never cached and never replaces a good list.
 */
object BotsRepository {
    val SOURCES = listOf(
        "https://ghostdrive-share.sites.tab.bot/bots/directory",
        "https://ghostdrive.sites.tab.bot/bots/bots.json",
    )
    const val CACHE_FILE = "bots_directory.json"
    private const val FRESH_MS = 6 * 60 * 60 * 1000L

    enum class Source { NETWORK, WEBSITE, CACHE, NONE }

    data class State(
        val dir: BotDirectory? = null,
        val source: Source = Source.NONE,
        val loading: Boolean = false,
        val failed: Boolean = false,
        val fetchedAt: Long = 0L,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val lock = Mutex()

    /** Pure core (tested): try each source, then the cache. Returns the directory, where it came from, and the raw body to cache. */
    data class Loaded(val dir: BotDirectory, val source: Source, val bodyToCache: String?)

    fun load(fetch: (String) -> String?, readCache: () -> String?, sources: List<String> = SOURCES): Loaded? {
        // v2.9.22 (Kanha 8:16 AM Nov 5: "aaj bot update nahi hua"): every source is read and the one updated LAST wins
        // (ties → the earlier source, i.e. the backend), so a stale copy in one place can't hide a newer list in the other.
        var best: Loaded? = null
        sources.forEachIndexed { i, url ->
            val body = runCatching { fetch(url) }.getOrNull()
            BotDirectoryParser.parse(body)?.let { dir ->
                val cand = Loaded(dir, if (i == 0) Source.NETWORK else Source.WEBSITE, body)
                if (best == null || BotUpdated.newer(best!!.dir, dir) !== best!!.dir) best = cand
            }
        }
        val cached = runCatching { readCache() }.getOrNull()
        val cachedDir = BotDirectoryParser.parse(cached)
        // A reachable server can regress or serve an old copy. Never roll back a newer good local catalog.
        if (cachedDir != null && (best == null || BotUpdated.newer(best!!.dir, cachedDir) === cachedDir)) {
            return Loaded(cachedDir, Source.CACHE, null)
        }
        return best
    }

    /** Shows the cache at once, then refreshes from the network (skipped while fresh unless [force]). */
    suspend fun refresh(context: Context, force: Boolean = false) = lock.withLock {
        val app = context.applicationContext
        val file = File(app.filesDir, CACHE_FILE)
        if (_state.value.dir == null) {
            val cached = withContext(Dispatchers.IO) { runCatching { file.takeIf { it.isFile && it.length() < BotDirectoryParser.MAX_BYTES }?.readText() }.getOrNull() }
            BotDirectoryParser.parse(cached)?.let { _state.value = State(it, Source.CACHE, fetchedAt = file.lastModified()) }
        }
        val s = _state.value
        if (!force && s.source != Source.CACHE && s.dir != null && System.currentTimeMillis() - s.fetchedAt < FRESH_MS) return@withLock
        // v2.9.33 (Kanha: "bot screen spin karta hai"): a refresh over a list already on screen is silent (no spinner over the rows)
        _state.value = s.copy(loading = s.dir == null, failed = false)
        val got = withContext(Dispatchers.IO) {
            load(::httpGet, { runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull() })
        }
        if (got == null) { _state.value = _state.value.copy(loading = false, failed = _state.value.dir == null); return@withLock }
        got.bodyToCache?.let { body ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(app.filesDir, "$CACHE_FILE.tmp"); tmp.writeText(body); tmp.renameTo(file)
                }
            }
        }
        _state.value = State(got.dir, got.source, loading = false, failed = false,
            fetchedAt = if (got.source == Source.CACHE) file.lastModified() else System.currentTimeMillis())
    }

    private fun httpGet(url: String): String? = runCatching {
        val c = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 6000; readTimeout = 8000; instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "GhostDrive-Android")
            // v2.9.22: never a stale copy from a cache between the phone and the server
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Pragma", "no-cache")
        }
        try {
            if (c.responseCode !in 200..299) return@runCatching null
            val len = c.contentLengthLong
            if (len > BotDirectoryParser.MAX_BYTES) return@runCatching null
            c.inputStream.use { ins ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = ins.read(chunk); if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > BotDirectoryParser.MAX_BYTES) return@runCatching null
                }
                buf.toString("UTF-8")
            }
        } finally { c.disconnect() }
    }.getOrNull()
}
