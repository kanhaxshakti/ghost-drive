package com.ghostsensei.drive.data

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * v2.9.15 app fonts (Kanha, Nov 4 2:41 AM: "font change ka bhi option").
 * Fonts that write Hindi (Devanagari) AND English well, all under the SIL Open Font License 1.1 (listed on the
 * Licences page). NOT inside the APK: each is downloaded only when the user taps Download (Regular + Bold TTF,
 * ~0.2–0.9 MB) from the public font library, checked (a real TrueType file), kept in the app's files, removable.
 * Default = the app's own font (nothing to download). v2.9.16: every font is free.
 */
data class AppFont(val id: String, val name: String, val style: String, val files: List<Pair<String, Int>>, val bytes: Long)

object AppFonts {
    const val DEFAULT = "default"
    private const val BASE = "https://raw.githubusercontent.com/google/fonts/main/ofl/"
    private const val PREFS = "ghost_fonts"

    val ALL: List<AppFont> = listOf(
        AppFont("poppins", "Poppins", "Clean · Modern", listOf("poppins/Poppins-Regular.ttf" to 400, "poppins/Poppins-Bold.ttf" to 700), 316_312),
        AppFont("mukta", "Mukta", "Friendly · Easy to read", listOf("mukta/Mukta-Regular.ttf" to 400, "mukta/Mukta-Bold.ttf" to 700), 850_664),
        AppFont("hind", "Hind", "Simple · Sharp", listOf("hind/Hind-Regular.ttf" to 400, "hind/Hind-Bold.ttf" to 700), 586_136),
        AppFont("laila", "Laila", "Soft · Rounded", listOf("laila/Laila-Regular.ttf" to 400, "laila/Laila-Bold.ttf" to 700), 718_320),
        AppFont("rajdhani", "Rajdhani", "Tech · Square", listOf("rajdhani/Rajdhani-Regular.ttf" to 400, "rajdhani/Rajdhani-Bold.ttf" to 700), 778_540),
        AppFont("martel", "Martel", "Classic · Serif", listOf("martel/Martel-Regular.ttf" to 400, "martel/Martel-Bold.ttf" to 700), 340_436),
        AppFont("kalam", "Kalam", "Handwritten", listOf("kalam/Kalam-Regular.ttf" to 400, "kalam/Kalam-Bold.ttf" to 700), 888_256),
        AppFont("yatraone", "Yatra One", "Bold · Festive", listOf("yatraone/YatraOne-Regular.ttf" to 400), 276_324),
        AppFont("amita", "Amita", "Calligraphy", listOf("amita/Amita-Regular.ttf" to 400, "amita/Amita-Bold.ttf" to 700), 436_788),
    )
    val BY_ID: Map<String, AppFont> = ALL.associateBy { it.id }

    private val _installed = MutableStateFlow<Set<String>>(emptySet())
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()
    private val _applied = MutableStateFlow(DEFAULT)
    val applied: StateFlow<String> = _applied.asStateFlow()
    private val _family = MutableStateFlow<FontFamily?>(null)
    /** The applied font as a family (null = the app's own font). */
    val family: StateFlow<FontFamily?> = _family.asStateFlow()
    @Volatile private var loaded = false
    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }

    fun dir(ctx: Context, id: String): File = File(File(ctx.filesDir, "fonts"), id)
    private fun fileFor(ctx: Context, id: String, rel: String) = File(dir(ctx, id), rel.substringAfterLast('/'))

    /** Pure (tested): a real TrueType/OpenType file starts with one of these four tags. */
    fun looksLikeFont(head: ByteArray): Boolean {
        if (head.size < 4) return false
        val t = head.copyOfRange(0, 4)
        return t.contentEquals(byteArrayOf(0, 1, 0, 0)) || String(t, Charsets.ISO_8859_1) in setOf("true", "OTTO", "ttcf")
    }

    /** Pure (tested): the button for a font row. */
    enum class S { APPLIED, APPLY, DOWNLOAD, DOWNLOADING }
    fun state(f: AppFont?, installed: Set<String>, applied: String, downloading: Boolean): S {
        val id = f?.id ?: DEFAULT
        return when {
            id == applied -> S.APPLIED
            downloading -> S.DOWNLOADING
            f == null || id in installed -> S.APPLY
            else -> S.DOWNLOAD
        }
    }

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val inst = ALL.filter { f -> f.files.all { fileFor(ctx, f.id, it.first).isFile } }.map { it.id }.toSet()
        _installed.value = inst
        val a = sp.getString("applied", DEFAULT) ?: DEFAULT
        setApplied(ctx, if (a in inst) a else DEFAULT, save = a != DEFAULT && a !in inst)
    }

    fun familyOf(ctx: Context, id: String): FontFamily? {
        val f = BY_ID[id] ?: return null
        return runCatching {
            val fonts = f.files.map { (rel, w) -> Font(fileFor(ctx, id, rel), FontWeight(w)) }
            FontFamily(fonts)
        }.getOrNull()
    }

    fun setApplied(ctx: Context, id: String, save: Boolean = true) {
        val v = if (id == DEFAULT || id in _installed.value) id else DEFAULT
        if (save) ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("applied", v).apply()
        _applied.value = v
        _family.value = if (v == DEFAULT) null else familyOf(ctx, v)
    }

    private fun fetch(url: String, onBytes: (Long) -> Unit): ByteArray {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw ThemeStore.HttpError(r.code)
            val body = r.body ?: throw java.io.IOException("empty")
            val out = java.io.ByteArrayOutputStream(256 * 1024)
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { inp ->
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); onBytes(n.toLong())
                    if (out.size() > 3_000_000) throw java.io.IOException("too big")
                }
            }
            return out.toByteArray()
        }
    }

    /** The Regular file only, into the cache — for the live preview before Download. Returns its family. */
    suspend fun previewFamily(ctx: Context, id: String): FontFamily? = withContext(Dispatchers.IO) {
        val f = BY_ID[id] ?: return@withContext null
        if (id in _installed.value) return@withContext familyOf(ctx, id)
        val rel = f.files.first().first
        val cf = File(File(ctx.cacheDir, "font_preview"), rel.substringAfterLast('/'))
        if (!cf.isFile) {
            val b = fetch(BASE + rel) {}
            if (!looksLikeFont(b)) throw java.io.IOException("not a font")
            cf.parentFile?.mkdirs(); cf.writeBytes(b)
        }
        runCatching { FontFamily(Font(cf, FontWeight.Normal)) }.getOrNull()
    }

    suspend fun download(ctx: Context, id: String, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val f = BY_ID[id] ?: error("unknown font")
        val d = dir(ctx, id).apply { mkdirs() }
        var got = 0L
        try {
            for ((rel, _) in f.files) {
                val b = fetch(BASE + rel) { n -> got += n; onProgress((got.toFloat() / f.bytes).coerceIn(0f, 0.99f)) }
                if (!looksLikeFont(b)) throw java.io.IOException("not a font")
                val out = File(d, rel.substringAfterLast('/'))
                val tmp = File(d, out.name + ".tmp"); tmp.writeBytes(b); tmp.renameTo(out)
            }
        } catch (e: Throwable) { d.deleteRecursively(); throw e }
        onProgress(1f)
        _installed.value = _installed.value + id
    }

    fun remove(ctx: Context, id: String) {
        if (_applied.value == id) setApplied(ctx, DEFAULT)
        dir(ctx, id).deleteRecursively()
        _installed.value = _installed.value - id
    }

    fun resetForTest() { loaded = false; _installed.value = emptySet(); _applied.value = DEFAULT; _family.value = null }

    /** Every text style of [t] in [family] (sizes/weights kept). */
    fun withFamily(t: androidx.compose.material3.Typography, family: FontFamily): androidx.compose.material3.Typography {
        fun s(x: androidx.compose.ui.text.TextStyle) = x.copy(fontFamily = family)
        return t.copy(
            displayLarge = s(t.displayLarge), displayMedium = s(t.displayMedium), displaySmall = s(t.displaySmall),
            headlineLarge = s(t.headlineLarge), headlineMedium = s(t.headlineMedium), headlineSmall = s(t.headlineSmall),
            titleLarge = s(t.titleLarge), titleMedium = s(t.titleMedium), titleSmall = s(t.titleSmall),
            bodyLarge = s(t.bodyLarge), bodyMedium = s(t.bodyMedium), bodySmall = s(t.bodySmall),
            labelLarge = s(t.labelLarge), labelMedium = s(t.labelMedium), labelSmall = s(t.labelSmall),
        )
    }
}
