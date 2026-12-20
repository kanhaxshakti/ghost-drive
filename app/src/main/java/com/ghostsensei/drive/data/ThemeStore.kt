package com.ghostsensei.drive.data

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** v2.9.8 theme store: one downloadable theme (colours + an optional background picture). */
@Serializable
data class StoreTheme(
    val id: String,
    val name: String,
    val category: String = "",
    val dark: Boolean = true,
    val primary: String,
    val secondary: String = "",
    val background: String,
    val surface: String,
    val onBackground: String = "",
    val onSurface: String = "",
    val image: String = "",
    val version: Int = 1,
    /** v2.9.9 premium packs (e.g. Ghost Prime): icon set + shape/type tokens. */
    val icons: String = "",
    val tokens: ThemeTokens? = null,
    val premium: Boolean = false,
)

@Serializable
data class ThemeCategory(val id: String, val name: String)

@Serializable
data class ThemeEntry(
    val id: String,
    val name: String,
    val category: String = "",
    val dark: Boolean = true,
    val primary: String = "#7C5CFF",
    val background: String = "#101014",
    val surface: String = "#1C1C22",
    val preview: String,
    val preview_large: String = "",
    val file: String,
    val image: String = "",
    val bytes: Long = 0,
    val premium: Boolean = false,
)

@Serializable
data class ThemeIndex(val version: Int = 1, val updated: String = "", val count: Int = 0, val categories: List<ThemeCategory> = emptyList(), val themes: List<ThemeEntry> = emptyList())

/** Pure helpers (tested in ThemeStoreTest). */
object ThemeColorsUtil {
    private val HEX = Regex("^#?([0-9a-fA-F]{6})$")

    /** "#RRGGBB" / "RRGGBB" → 0xFFRRGGBB, or null when it isn't a 6-digit hex colour. */
    fun parseHex(s: String?): Long? {
        val m = HEX.matchEntire(s?.trim().orEmpty()) ?: return null
        return 0xFF000000L or m.groupValues[1].toLong(16)
    }

    fun toHex(argb: Long): String = "#" + (argb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')

    /** Only http(s) URLs under the store, no path tricks. */
    fun safeRelative(path: String): Boolean = path.isNotBlank() && !path.contains("..") && !path.startsWith("/") && !path.contains("://") && !path.contains('\\')

    fun validTheme(t: StoreTheme): Boolean = t.id.matches(Regex("^[a-z0-9][a-z0-9-]{0,60}$")) &&
        parseHex(t.primary) != null && parseHex(t.background) != null && parseHex(t.surface) != null &&
        (t.image.isEmpty() || safeRelative(t.image))

    /** Entries of a category (null/"all" = every theme). */
    fun inCategory(index: ThemeIndex, category: String?): List<ThemeEntry> =
        if (category.isNullOrBlank() || category == "all") index.themes else index.themes.filter { it.category == category }
}

/**
 * Themes are NOT inside the APK: the list and previews come from the Ghost Drive site, a theme is downloaded only
 * when the user taps Download, and it lives in the app's files (small: colours + one picture), removable any time.
 */
object ThemeStore {
    const val BASE = "https://ghostdrive.sites.tab.bot/themes/"
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }

    private val _installed = MutableStateFlow<List<StoreTheme>>(emptyList())
    val installed: StateFlow<List<StoreTheme>> = _installed.asStateFlow()

    fun dir(ctx: Context): File = File(ctx.filesDir, "themes").apply { mkdirs() }

    /** v2.9.13: a refusal from the theme site (404 = not published there yet). */
    class HttpError(val code: Int) : java.io.IOException("HTTP $code")

    private fun bytes(url: String, max: Long = 2_000_000, onProgress: ((Float) -> Unit)? = null): ByteArray {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code)
            val body = r.body ?: throw java.io.IOException("empty")
            val total = body.contentLength()
            if (total > max) throw java.io.IOException("too big")
            // v2.9.13: read in pieces so the Download button can show real progress
            val out = java.io.ByteArrayOutputStream(if (total in 1..max) total.toInt() else 64 * 1024)
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { inp ->
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw java.io.IOException("too big")
                    if (total > 0) onProgress?.invoke((out.size().toFloat() / total).coerceIn(0f, 1f))
                }
            }
            return out.toByteArray()
        }
    }

    /** v2.9.13: friendly words for a failed theme download (no raw errors). Pure; tested. */
    fun errorText(e: Throwable): String = when {
        e is HttpError && e.code == 404 -> com.ghostsensei.drive.ai.tr("This theme isn't on the server yet. Try another one.", "Ye theme abhi server pe nahi hai. Koi aur try karo.", "यह थीम अभी सर्वर पर नहीं है।")
        e is HttpError -> com.ghostsensei.drive.ai.tr("The theme server didn't answer. Try again.", "Theme server ne jawab nahi diya. Dobara try karo.", "थीम सर्वर ने जवाब नहीं दिया। फिर कोशिश करें।")
        e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException ->
            com.ghostsensei.drive.ai.tr("No internet. Connect and tap Retry.", "Internet nahi hai. Net on karke Retry dabao.", "इंटरनेट नहीं है। नेट चालू करके फिर कोशिश करें।")
        else -> com.ghostsensei.drive.ai.tr("Download failed. Tap Retry.", "Download nahi hua. Retry dabao.", "डाउनलोड नहीं हुआ। फिर कोशिश करें।")
    }

    suspend fun fetchIndex(): ThemeIndex = withContext(Dispatchers.IO) {
        json.decodeFromString(ThemeIndex.serializer(), String(bytes(BASE + "index.json", 1_000_000)))
    }

    suspend fun fetchBytes(relative: String, max: Long = 600_000, onProgress: ((Float) -> Unit)? = null): ByteArray = withContext(Dispatchers.IO) {
        require(ThemeColorsUtil.safeRelative(relative)); bytes(BASE + relative, max, onProgress)
    }

    fun loadInstalled(ctx: Context) {
        val list = dir(ctx).listFiles()?.mapNotNull { d ->
            runCatching { json.decodeFromString(StoreTheme.serializer(), File(d, "theme.json").readText()) }.getOrNull()?.takeIf { ThemeColorsUtil.validTheme(it) }
        }.orEmpty().sortedBy { it.name }
        _installed.value = list
    }

    fun get(ctx: Context, id: String?): StoreTheme? {
        if (id.isNullOrBlank()) return null
        val f = File(File(dir(ctx), id), "theme.json")
        return runCatching { json.decodeFromString(StoreTheme.serializer(), f.readText()) }.getOrNull()?.takeIf { ThemeColorsUtil.validTheme(it) }
    }

    fun imageFile(ctx: Context, t: StoreTheme): File? = if (t.image.isBlank()) null else File(File(dir(ctx), t.id), "bg.img").takeIf { it.isFile }

    /** Downloads one theme (its JSON + background picture) into the app's files. */
    suspend fun download(ctx: Context, e: ThemeEntry, onProgress: (Float) -> Unit = {}): StoreTheme = withContext(Dispatchers.IO) {
        onProgress(0.02f)
        val t = json.decodeFromString(StoreTheme.serializer(), String(fetchBytes(e.file, 50_000)))
        onProgress(0.1f)
        require(ThemeColorsUtil.validTheme(t)) { "bad theme" }
        val d = File(dir(ctx), t.id).apply { mkdirs() }
        if (t.image.isNotBlank()) {
            val img = fetchBytes(t.image, 600_000) { p -> onProgress(0.1f + 0.8f * p) }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(img, 0, img.size, o)
            require(o.outWidth > 0 && o.outHeight > 0) { "bad image" }
            File(d, "bg.img").writeBytes(img)
        }
        // v2.9.9: premium packs bring their own icon set (vector paths only, validated, ≤200 KB)
        if (t.icons.isNotBlank()) {
            require(ThemeColorsUtil.safeRelative(t.icons)) { "bad icons path" }
            val txt = String(fetchBytes(t.icons, 200_000))
            require(IconPack.parse(txt)?.icons?.isNotEmpty() == true) { "bad icon pack" }
            File(d, "icons.json").writeText(txt)
        }
        File(d, "theme.json").writeText(json.encodeToString(StoreTheme.serializer(), t))
        loadInstalled(ctx)
        onProgress(1f)
        t
    }

    fun remove(ctx: Context, id: String) {
        File(dir(ctx), id).deleteRecursively()
        loadInstalled(ctx)
    }
}
