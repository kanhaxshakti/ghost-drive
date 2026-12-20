package com.ghostsensei.drive.ui.v3

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * v2.9.15 theme library (Kanha, Nov 4 2:36–2:41 AM).
 *  - EVERY theme follows one flow: card "⬇ Download" → theme page → Download (progress) → Lagao/Apply → Applied ✓.
 *    Built-in themes are not "already downloaded" any more: Download installs the theme's pack (its tokens + mascot +
 *    previews, written to the app's files and read back) — no network needed, so they still work offline afterwards.
 *  - Downloaded tab = only what the user downloaded (built-in installs + online downloads). Delete → back to Download.
 *    The applied theme is kept as downloaded on update so nothing breaks; "Original Ghost" is the default look,
 *    always there, never counted as a download.
 *  - Favourites (heart) on every theme; Favourites tab.
 *  - v2.9.16 (Kanha 4:12 AM: "sab premium ko hatao"): every theme, effect and font is free — no Premium anywhere.
 * Keys: "original", "v3:<id>", "store:<id>". Everything here except install/remove/load is pure and JVM-tested.
 */
object ThemeLibrary {
    const val ORIGINAL = "original"
    private const val KEY_INSTALLED = "builtin_installed"
    private const val KEY_FAVS = "favourites"
    private const val KEY_MIGRATED = "library_v2915"

    private val _installed = MutableStateFlow<Set<String>>(emptySet())
    /** Built-in (v3) theme ids the user downloaded. */
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()
    private val _favs = MutableStateFlow<Set<String>>(emptySet())
    /** Favourite keys ("v3:…", "store:…", "original"). */
    val favourites: StateFlow<Set<String>> = _favs.asStateFlow()
    @Volatile private var loaded = false

    private fun sp(ctx: Context) = ctx.getSharedPreferences(ThemeV3Prefs.FILE, Context.MODE_PRIVATE)
    fun dir(ctx: Context): File = File(ctx.filesDir, "themes_builtin").apply { mkdirs() }
    fun packFile(ctx: Context, id: String): File = File(dir(ctx), "$id.json")

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = sp(ctx)
        var set = p.getStringSet(KEY_INSTALLED, emptySet()).orEmpty().filter { ThemeCatalogV3.BY_ID.containsKey(it) }.toSet()
        if (!p.getBoolean(KEY_MIGRATED, false)) {
            // update from 2.9.14: the theme that is on stays downloaded (nothing changes on screen)
            set = migrate(set, p.getString(ThemeV3Prefs.KEY_THEME, null))
            set.forEach { id -> runCatching { writePack(ctx, id) } }
            p.edit().putStringSet(KEY_INSTALLED, set).putBoolean(KEY_MIGRATED, true).apply()
        }
        // a pack file deleted by "clear storage"/cache tools → the theme is simply not downloaded any more
        val current = p.getString(ThemeV3Prefs.KEY_THEME, null)
        _installed.value = set.filter { it == current || packFile(ctx, it).isFile }.toSet()
        // Refresh only already-installed built-in packs from the bundled design tokens.
        // No downloads removed, no selected theme/favourites reset, no network or new installs.
        _installed.value.forEach { id ->
            ThemeCatalogV3.get(id)?.let { theme ->
                if (!packValid(theme, runCatching { packFile(ctx,id).readText() }.getOrNull()))
                    runCatching { writePack(ctx,id) }
            }
        }
        _favs.value = p.getStringSet(KEY_FAVS, emptySet()).orEmpty().toSet()
    }

    /** Pure: the installed set after the one-time 2.9.15 migration. */
    fun migrate(installed: Set<String>, appliedV3: String?): Set<String> =
        if (appliedV3 != null && ThemeCatalogV3.BY_ID.containsKey(appliedV3)) installed + appliedV3 else installed

    fun isInstalled(id: String): Boolean = id in _installed.value

    /** The theme's pack: everything the theme needs, as data (no pictures — the scenes are drawn in code). */
    fun packJson(t: ThemeV3): String = buildString {
        append("{\"id\":\"").append(t.id).append("\",\"name\":\"").append(t.name.replace("\"", "'")).append('"')
        append(",\"family\":\"").append(t.family.name).append("\",\"dark\":").append(t.dark)
        for ((k, v) in listOf("bg" to t.bg, "bg2" to t.bg2, "surface" to t.surface, "primary" to t.primary, "secondary" to t.secondary, "onBg" to t.onBg))
            append(",\"").append(k).append("\":\"").append(java.lang.Long.toHexString(v)).append('"')
        append(",\"backdrop\":\"").append(t.backdrop.name).append("\",\"card\":\"").append(t.card.name).append("\",\"corner\":").append(t.corner)
        append(",\"face\":\"").append(t.face.name).append("\",\"mascot\":\"").append(t.mascot.name).append("\",\"version\":2915}")
    }

    /** Pure: does a pack on disk belong to this theme (written whole, same id)? */
    fun packValid(t: ThemeV3, text: String?): Boolean = text != null && text == packJson(t)

    private fun writePack(ctx: Context, id: String) {
        val t = ThemeCatalogV3.get(id) ?: return
        val f = packFile(ctx, id)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(packJson(t)); tmp.renameTo(f)
    }

    /**
     * Download (install) a built-in theme: write its pack, read it back and check it, warm its colours/shapes/type.
     * [onProgress] goes 0 → 1; the steps are real, and the bar is shown for at least [minMs] so it never just blinks.
     */
    suspend fun install(ctx: Context, id: String, minMs: Long = 900, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val t = ThemeCatalogV3.get(id) ?: error("unknown theme")
        val start = System.currentTimeMillis()
        suspend fun step(p: Float) {
            onProgress(p)
            val due = (minMs * p).toLong() - (System.currentTimeMillis() - start)
            if (due > 0) delay(due)
        }
        step(0.1f)
        writePack(ctx, id); step(0.45f)
        check(packValid(t, runCatching { packFile(ctx, id).readText() }.getOrNull())) { "pack" }; step(0.7f)
        ThemeV3Engine.scheme(t, true); ThemeV3Engine.shapes(t); ThemeV3Engine.typography(t); step(1f)
        val next = _installed.value + id
        sp(ctx).edit().putStringSet(KEY_INSTALLED, next).apply()
        _installed.value = next
    }

    fun remove(ctx: Context, id: String) {
        runCatching { packFile(ctx, id).delete() }
        val next = _installed.value - id
        sp(ctx).edit().putStringSet(KEY_INSTALLED, next).apply()
        _installed.value = next
        if (ThemeV3Prefs.themeId.value == id) ThemeV3Prefs.setTheme(ctx, null)
    }

    fun toggleFavourite(ctx: Context, key: String) {
        val next = toggled(_favs.value, key)
        sp(ctx).edit().putStringSet(KEY_FAVS, next).apply()
        _favs.value = next
    }

    /** Pure. */
    fun toggled(set: Set<String>, key: String): Set<String> = if (key in set) set - key else set + key

    /** Test hook. */
    fun resetForTest(installed: Set<String> = emptySet(), favs: Set<String> = emptySet()) { loaded = false; _installed.value = installed; _favs.value = favs }

    // ─────────────────────────────────────────────── pure list logic (tested)

    fun keyOf(t: ThemeV3) = "v3:" + t.id
    fun keyOf(e: com.ghostsensei.drive.data.ThemeEntry) = "store:" + e.id

    /** Downloaded keys in list order: built-in downloads first (catalog order), then online downloads. Original never. */
    fun downloadedKeys(builtinInstalled: Set<String>, storeInstalled: Set<String>, storeOrder: List<String>): List<String> =
        ThemeCatalogV3.ALL.filter { it.id in builtinInstalled }.map { "v3:" + it.id } +
            (storeOrder.filter { it in storeInstalled } + storeInstalled.filter { it !in storeOrder }.sorted()).map { "store:$it" }

    /** Favourite keys in list order (original, built-ins, online). */
    fun favouriteKeys(favs: Set<String>, storeOrder: List<String>): List<String> =
        listOfNotNull(ORIGINAL.takeIf { it in favs }) + ThemeCatalogV3.ALL.map { "v3:" + it.id }.filter { it in favs } +
            storeOrder.map { "store:$it" }.filter { it in favs }

    /** Tag chips for a theme page. */
    fun tags(t: ThemeV3): List<String> = buildList {
        add(if (t.dark) "Dark" else "Light")
        add(when (t.family) {
            ThemeFamily.GHOST_CLASSIC -> "Ghost"; ThemeFamily.GHOST_PRIME -> "Prime"; ThemeFamily.NEON -> "Neon"
            ThemeFamily.ANIME_INK -> "Anime"; ThemeFamily.RETRO_PIXEL -> "Retro"; ThemeFamily.NATURE -> "Nature"
            ThemeFamily.SPACE -> "Space"; ThemeFamily.MINIMAL_LIGHT -> "Minimal"; ThemeFamily.AMOLED -> "AMOLED"
            ThemeFamily.FESTIVAL -> "Festival"; ThemeFamily.THREE_D -> "3D"
        })
        if (t.isAnimated) add("Animated")
        if (t.mascot != MascotLook.NONE) add("Ghost buddy")
    }.distinct()

    fun tags(e: com.ghostsensei.drive.data.ThemeEntry): List<String> = listOfNotNull(
        if (e.dark) "Dark" else "Light", e.category.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() },
        "Picture".takeIf { e.image.isNotBlank() },
    ).distinct()

    /** "You might also like": same family first, then same dark/light, never the theme itself. */
    fun similar(t: ThemeV3, n: Int = 6): List<ThemeV3> =
        (ThemeCatalogV3.ALL.filter { it.family == t.family && it.id != t.id } +
            ThemeCatalogV3.ALL.filter { it.family != t.family && it.dark == t.dark && it.isAnimated }).distinctBy { it.id }.take(n)
}

/** The theme page's one big button (pure; tested). v2.9.16: no locked state — every theme is free. */
object ThemeButton {
    enum class S { DOWNLOAD, DOWNLOADING, APPLY, APPLIED }

    fun of(installed: Boolean, downloading: Boolean, applied: Boolean): S = when {
        applied -> S.APPLIED
        downloading -> S.DOWNLOADING
        installed -> S.APPLY
        else -> S.DOWNLOAD
    }

    fun label(s: S, progress: Float = 0f, bytes: Long = 0): String = when (s) {
        S.DOWNLOAD -> tx("Download", "Download", "डाउनलोड") + (if (bytes > 0) " · " + com.ghostsensei.drive.core.formatBytes(bytes) else "")
        S.DOWNLOADING -> tx("Downloading", "Download ho raha", "डाउनलोड हो रहा") + " ${(progress * 100).toInt().coerceIn(0, 100)}%"
        S.APPLY -> tx("Apply", "Lagao", "लगाएँ")
        S.APPLIED -> tx("Applied ✓", "Laga hai ✓", "लगी है ✓")
    }
}
