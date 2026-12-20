package com.ghostsensei.drive.update

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/*
 * v2.9.9 "small changes" (Kanha 7:38 PM Nov 3): live remote content — no version change, no popup.
 * https://ghostdrive.sites.tab.bot/live/manifest.json lists files (sha256 each): config/flags, texts, notes, theme &
 * icon packs, the bots list. They are downloaded into filesDir/live/sets/<seq>/, verified, and switched to as a whole set.
 * A set that the app never ran healthily with is rolled back to the last good one. Code is NOT hot-swapped — code
 * changes still need a new APK.
 */

data class LiveFile(val path: String, val url: String, val size: Long, val sha256: String)

data class LiveManifest(
    val seq: Int,
    val id: String,
    val minVersionCode: Int,
    val maxVersionCode: Int?,
    val files: List<LiveFile>,
)

object LiveManifestJson {
    const val URL = "https://ghostdrive.sites.tab.bot/live/manifest.json"
    const val MAX_FILE = 8L * 1024 * 1024
    const val MAX_TOTAL = 20L * 1024 * 1024
    const val MAX_FILES = 200
    private val SHA = Regex("^[0-9a-f]{64}$")
    private val SEGMENT = Regex("^[A-Za-z0-9._-]{1,80}$")

    /** "themes/prime.zip" ok; "../x", "/abs", "a//b", "a\\b", hidden ".x" segments → null */
    fun safePath(p: String): String? {
        val s = p.trim()
        if (s.isEmpty() || s.length > 200 || s.startsWith("/") || s.contains('\\')) return null
        val parts = s.split('/')
        if (parts.size > 4 || parts.any { it.isEmpty() || it.startsWith(".") || !SEGMENT.matches(it) }) return null
        return s
    }

    /**
     * Tolerant, but strict where it matters: every file needs a safe path, an https URL (relative = next to the
     * manifest), and a real sha256; one bad entry rejects the whole manifest (a half set is never applied).
     */
    fun parse(text: String, baseUrl: String = URL, allowHttp: Boolean = false): LiveManifest? = with(J) {
        val root = obj(text) ?: return null
        val seq = root.int("seq") ?: root.int("version") ?: return null
        if (seq <= 0) return null
        val arr = root["files"] as? JsonArray ?: return null
        if (arr.size > MAX_FILES) return null
        val files = ArrayList<LiveFile>()
        var total = 0L
        val seen = HashSet<String>()
        for (e in arr) {
            val o = e as? JsonObject ?: return null
            val path = o.str("path")?.let { safePath(it) } ?: return null
            if (!seen.add(path)) return null
            val url = resolveHttps(baseUrl, o.str("url") ?: path, allowHttp) ?: return null
            val sha = o.str("sha256")?.lowercase()?.takeIf { SHA.matches(it) } ?: return null
            val size = o.long("size") ?: -1L
            if (size > MAX_FILE) return null
            total += size.coerceAtLeast(0)
            files += LiveFile(path, url, size, sha)
        }
        if (total > MAX_TOTAL) return null
        LiveManifest(seq, root.str("id") ?: seq.toString(), root.int("minVersionCode") ?: 0, root.int("maxVersionCode"), files)
    }

    fun appliesTo(m: LiveManifest, appVersionCode: Int): Boolean =
        appVersionCode >= m.minVersionCode && (m.maxVersionCode == null || appVersionCode <= m.maxVersionCode)
}

/**
 * The switch / rollback bookkeeping, pure. [current] = the set in use (0 = built-in defaults), [lastGood] = the last set
 * the app ran healthily with, [trial] = a set not yet proven healthy, [strikes] = processes that used the trial set and
 * ended before [healthy], [bad] = sets rolled back (never fetched again).
 */
data class LiveState(
    val current: Int = 0,
    val lastGood: Int = 0,
    val trial: Int = 0,
    val strikes: Int = 0,
    val bad: Set<Int> = emptySet(),
) {
    /** At process start. A trial set that already failed [MAX_STRIKES] processes is rolled back to [lastGood]. */
    fun onBoot(): Pair<LiveState, Boolean> {
        if (trial == 0) return this to false
        return if (strikes >= MAX_STRIKES) LiveState(current = lastGood, lastGood = lastGood, bad = bad + trial) to true
        else copy(strikes = strikes + 1) to false
    }

    /** May a fetched manifest with [seq] be applied? */
    fun accepts(seq: Int): Boolean = seq > current && seq !in bad

    /** A newly downloaded + verified set is in use now (it counts as one process using it). */
    fun activated(seq: Int): LiveState = copy(current = seq, trial = seq, strikes = 1)

    /** The app ran long enough with the current set: it becomes the last good one. */
    fun healthy(): LiveState = if (trial == 0) copy(lastGood = current) else copy(lastGood = current, trial = 0, strikes = 0)

    /** sets that must stay on disk */
    fun keep(): Set<Int> = setOf(current, lastGood, trial) - 0

    fun encode(): String = "$current;$lastGood;$trial;$strikes;" + bad.sorted().joinToString(",")

    companion object {
        const val MAX_STRIKES = 2
        fun decode(s: String?): LiveState {
            val p = s?.split(';') ?: return LiveState()
            if (p.size < 5) return LiveState()
            return runCatching {
                LiveState(p[0].toInt(), p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].split(',').mapNotNull { it.toIntOrNull() }.toSet())
            }.getOrDefault(LiveState())
        }
    }
}

/** Parsed config.json / texts.json of the active set (pure; built-in defaults = empty). */
data class LiveData(
    val seq: Int = 0,
    val flags: Map<String, Boolean> = emptyMap(),
    val values: JsonObject = JsonObject(emptyMap()),
    /** key → (langKey → text) */
    val texts: Map<String, Map<String, String>> = emptyMap(),
    val notes: Map<String, List<String>> = emptyMap(),
) {
    fun flag(name: String, default: Boolean): Boolean = flags[name] ?: default
    fun string(name: String): String? = (values[name] as? JsonPrimitive)?.contentOrNull
    fun int(name: String): Int? = (values[name] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
    fun value(name: String): JsonElement? = values[name]

    /** remote text in [langKey], else its English, else null (callers then use the built-in tr(...)). */
    fun text(key: String, langKey: String): String? = texts[key]?.let { it[langKey] ?: it["en"] }

    companion object {
        fun parse(seq: Int, config: String?, texts: String?, notes: String?): LiveData = with(J) {
            val c = config?.let { obj(it) }
            val flags = (c?.get("flags") as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.booleanOrNull?.let { k to it } }?.toMap().orEmpty()
            val values = c?.get("values") as? JsonObject ?: JsonObject(emptyMap())
            val t = texts?.let { obj(it) }?.mapNotNull { (k, v) ->
                (v as? JsonObject)?.mapNotNull { (lang, s) -> (s as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { langKeyOf(lang) to it } }?.toMap()
                    ?.takeIf { it.isNotEmpty() }?.let { k to it }
            }?.toMap().orEmpty()
            val n = notes?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }?.let { notes(it) }.orEmpty()
            LiveData(seq, flags, values, t, n)
        }
    }
}

/** Android side: fetch, verify, store, switch, roll back. */
object LiveContent {
    private const val TAG = "GhostLive"
    const val HEALTHY_AFTER_MS = 20_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val booted = AtomicBoolean(false)
    @Volatile private var root: File? = null
    @Volatile private var appVersionCode = com.ghostsensei.drive.BuildConfig.VERSION_CODE
    @Volatile var manifestUrl: String = LiveManifestJson.URL

    private val _data = MutableStateFlow(LiveData())
    /** the active set's config/flags/texts/notes; seq changes whenever a new set is switched in */
    val data: StateFlow<LiveData> = _data.asStateFlow()

    private val defaultHttp by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()
    }
    /** tests talk to a local plain-http server; real builds accept https only */
    @Volatile internal var allowHttpForTest = false
    private val http: OkHttpClient get() = defaultHttp

    private fun prefs(c: Context) = c.getSharedPreferences("ghost_live", Context.MODE_PRIVATE)
    private fun sets(): File = File(root!!, "sets")
    private fun setDir(seq: Int) = File(sets(), seq.toString())

    /**
     * Call once at app start (GhostApp.onCreate or MainActivity.onCreate). Applies the boot rollback rule, loads the
     * active set, then (in the background) fetches the manifest and marks the set healthy after [HEALTHY_AFTER_MS].
     */
    fun start(context: Context, fetch: Boolean = true) {
        if (android.os.Build.FINGERPRINT == "robolectric") return   // JVM tests: no background network / disk work
        if (!booted.compareAndSet(false, true)) return
        val app = context.applicationContext
        root = File(app.filesDir, "live")
        scope.launch {
            lock.withLock {
                val (st, rolledBack) = readState(app).onBoot()
                if (rolledBack) Log.w(TAG, "rolled back live content to set ${st.current}")
                writeState(app, st)
                load(st.current)
                prune(st)
            }
            if (fetch) runCatching { refresh(app) }.onFailure { Log.w(TAG, "live refresh failed: ${it.message}") }
            delay(HEALTHY_AFTER_MS)
            markHealthy(app)
        }
    }

    /** The active set's file, e.g. file("bots/bots.json") / file("themes/prime.zip"); null = use the built-in copy. */
    fun file(path: String): File? {
        val seq = _data.value.seq
        if (seq == 0 || root == null) return null
        val p = LiveManifestJson.safePath(path) ?: return null
        return File(setDir(seq), p).takeIf { it.isFile }
    }

    fun flag(name: String, default: Boolean): Boolean = _data.value.flag(name, default)

    /** remote text for [key] in the app language, else [fallback] (pass the built-in tr(...)). */
    fun text(key: String, fallback: String): String =
        _data.value.text(key, runCatching { UpdateRules.langKey(com.ghostsensei.drive.Graph.prefs.lang.value.name) }.getOrDefault("en")) ?: fallback

    suspend fun markHealthy(context: Context) = lock.withLock {
        val st = readState(context).healthy()
        writeState(context, st)
        prune(st)
    }

    /** Fetch the manifest; download + verify a newer set and switch to it. Returns true when a new set is live. */
    suspend fun refresh(context: Context): Boolean = lock.withLock {
        val text = get(manifestUrl, 256 * 1024)?.toString(Charsets.UTF_8) ?: return false
        val m = LiveManifestJson.parse(text, manifestUrl, allowHttpForTest) ?: return false
        var st = readState(context)
        if (!st.accepts(m.seq) || !LiveManifestJson.appliesTo(m, appVersionCode)) return false
        val tmp = File(sets(), "${m.seq}.tmp").apply { deleteRecursively(); mkdirs() }
        try {
            for (f in m.files) {
                val dst = File(tmp, f.path).apply { parentFile?.mkdirs() }
                val reuse = existing(st.current, f)   // unchanged file: copy from the current set, no download
                if (reuse != null) reuse.copyTo(dst, overwrite = true)
                else {
                    val bytes = get(f.url, if (f.size > 0) f.size else LiveManifestJson.MAX_FILE) ?: throw IllegalStateException("download ${f.path}")
                    if (f.size > 0 && bytes.size.toLong() != f.size) throw IllegalStateException("size ${f.path}")
                    if (sha256(bytes) != f.sha256) throw IllegalStateException("sha256 ${f.path}")
                    dst.writeBytes(bytes)
                }
                if (sha256(dst) != f.sha256) throw IllegalStateException("verify ${f.path}")
            }
            val final = setDir(m.seq)
            final.deleteRecursively()
            if (!tmp.renameTo(final)) throw IllegalStateException("rename")
        } catch (t: Throwable) {
            Log.w(TAG, "live set ${m.seq} rejected: ${t.message}")
            tmp.deleteRecursively()
            return false
        }
        st = st.activated(m.seq)
        writeState(context, st)
        load(m.seq)
        prune(st)
        Log.i(TAG, "live content set ${m.seq} (${m.id}) active")
        true
    }

    private fun existing(seq: Int, f: LiveFile): File? {
        if (seq == 0) return null
        val old = File(setDir(seq), f.path)
        return old.takeIf { it.isFile && (f.size <= 0 || it.length() == f.size) && sha256(it) == f.sha256 }
    }

    private fun load(seq: Int) {
        if (seq == 0) { _data.value = LiveData(); return }
        val d = setDir(seq)
        fun read(n: String) = File(d, n).takeIf { it.isFile && it.length() < 2 * 1024 * 1024 }?.readText()
        _data.value = runCatching { LiveData.parse(seq, read("config.json"), read("texts.json"), read("notes.json")) }.getOrElse { LiveData(seq) }
    }

    private fun prune(st: LiveState) {
        val keep = st.keep().map { it.toString() }.toSet()
        sets().listFiles()?.forEach { if (it.name !in keep) it.deleteRecursively() }
    }

    private fun readState(c: Context) = LiveState.decode(prefs(c).getString("state", null))
    private fun writeState(c: Context, s: LiveState) { prefs(c).edit().putString("state", s.encode()).commit() }

    private fun get(url: String, max: Long): ByteArray? {
        val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            if (body.contentLength() > max) return null
            val out = java.io.ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) return null
                }
            }
            return out.toByteArray()
        }
    }

    internal fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    internal fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { i -> val buf = ByteArray(64 * 1024); while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** tests: point at a folder, a URL and an app version without an Android Context */
    internal fun resetForTest(dir: File, url: String, versionCode: Int) {
        booted.set(false); root = dir; manifestUrl = url; appVersionCode = versionCode; _data.value = LiveData()
    }
}
