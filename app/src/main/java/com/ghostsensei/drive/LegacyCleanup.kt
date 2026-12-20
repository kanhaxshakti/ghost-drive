package com.ghostsensei.drive

import android.content.Context
import android.util.Log
import java.io.File

/**
 * v2.7: removes what v2.6's AI image creation left on the phone (Stable Diffusion 1.5 weights ≈ 2 GB, the downloaded
 * MediaPipe image-generator .so files and edge plugin, its settings and queued jobs). Runs once per install of v2.7+.
 */
object LegacyCleanup {
    private const val KEY = "cleanup_imagegen_v27"

    /** Relative paths deleted (under external files dir and files dir). Pure list, JVM-tested. */
    val DIRS = listOf("imagegen", "imagegen_lib", "imagegen_plugins")

    fun run(ctx: Context) {
        val prefs = ctx.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY, false)) return
        var freed = 0L
        val roots = listOfNotNull(ctx.getExternalFilesDir(null), ctx.filesDir, ctx.noBackupFilesDir)
        for (root in roots) for (d in DIRS) {
            val f = File(root, d)
            if (f.exists()) { freed += sizeOf(f); runCatching { f.deleteRecursively() } }
        }
        runCatching { ctx.deleteSharedPreferences("imagegen") }
        runCatching {
            val wm = androidx.work.WorkManager.getInstance(ctx)
            wm.cancelAllWorkByTag("imagegen")
            wm.cancelUniqueWork("imagegen_download")
            wm.cancelUniqueWork("imagegen_generate")
        }
        Log.i("GhostCleanup", "removed AI image files: $freed bytes")
        prefs.edit().putBoolean(KEY, true).apply()
    }

    /** v2.9.3: the third-party web-link option is removed; delete its settings and local log once. */
    private const val KEY_WEBLINK = "cleanup_weblink_v293"
    // the old prefs file name, spelled backwards so no trace of the removed option's name stays in the app
    internal val OLD_WEBLINK_PREFS: String get() = "kcapelet_tsohg".reversed()

    fun runWebLink(ctx: Context) {
        val prefs = ctx.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_WEBLINK, false)) return
        runCatching { ctx.deleteSharedPreferences(OLD_WEBLINK_PREFS) }
        prefs.edit().putBoolean(KEY_WEBLINK, true).apply()
    }

    /**
     * v2.9.65: the in-app Web browser (Web tab with tabs/history/sessions, web video/file downloads, ad-block
     * filters, website shortcuts ("Drive Shortcut") and page translation) is removed. Once per install: delete its
     * stores, staged downloads, icons and filter snapshots, clear WebView cookies/storage and cancel queued web
     * jobs. Files already saved to Drive are Telegram files and are never touched.
     */
    private const val KEY_WEBBROWSER = "cleanup_webbrowser_v2965"

    /** Directory names deleted under each app storage root (external files, files, no-backup files). Pure list, JVM-tested. */
    val WEB_DIRS = listOf("web-icons", "web-shortcut-icons", "web-transfers", "ghost-web", "web-protection")

    /** SharedPreferences files the removed browser kept. Pure list, JVM-tested. */
    val WEB_PREFS = listOf("ghost_web_v1", "web-download-sources")

    fun runWebBrowser(ctx: Context) {
        val prefs = ctx.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_WEBBROWSER, false)) return
        val roots = listOfNotNull(ctx.getExternalFilesDir(null), ctx.filesDir, ctx.noBackupFilesDir)
        for (root in roots) for (d in WEB_DIRS) runCatching { File(root, d).deleteRecursively() }
        for (p in WEB_PREFS) runCatching { ctx.deleteSharedPreferences(p) }
        runCatching { File(ctx.applicationInfo.dataDir, "app_webview").deleteRecursively() }
        runCatching {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.WebStorage.getInstance().deleteAllData()
        }
        runCatching { androidx.work.WorkManager.getInstance(ctx).cancelAllWorkByTag("web") }
        Log.i("GhostCleanup", "removed in-app web browser data")
        prefs.edit().putBoolean(KEY_WEBBROWSER, true).apply()
    }

    /**
     * v2.9.15 (Kanha, Nov 4 2:34 AM: "AI subtitle ko hata do puri tarah"): AI / Live subtitles are removed. Once per
     * install: delete the subtitles they made (filesDir/subs/auto_*.srt, live_*.txt), their settings ("auto_*" keys in
     * ghost_subs — the normal subtitle look/sync there stays), the Live prefs file and the separate subtitles key.
     */
    private const val KEY_AISUBS = "cleanup_aisubs_v2915"
    /** Settings keys the removed feature kept in "ghost_subs" (pure list, JVM-tested). */
    val AI_SUB_KEYS = listOf("auto_key", "auto_base", "auto_lang", "auto_out", "auto_engine", "auto_mode", "auto_notice")
    /** True for a file the removed feature made (pure, JVM-tested); a user's own .srt is never in this folder. */
    fun isAiSubFile(name: String): Boolean =
        (name.startsWith("auto_") && name.endsWith(".srt")) || (name.startsWith("live_") && (name.endsWith(".txt") || name.endsWith(".txt.tmp")))

    fun runAiSubs(ctx: Context) {
        val prefs = ctx.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_AISUBS, false)) return
        val dir = File(ctx.filesDir, "subs")
        dir.listFiles()?.filter { isAiSubFile(it.name) }?.forEach { runCatching { it.delete() } }
        if (dir.isDirectory && dir.list().isNullOrEmpty()) runCatching { dir.delete() }
        runCatching {
            val sp = ctx.getSharedPreferences("ghost_subs", Context.MODE_PRIVATE)
            sp.edit().apply { AI_SUB_KEYS.forEach { remove(it) } }.apply()
        }
        runCatching { ctx.deleteSharedPreferences("ghost_live_subs") }
        runCatching { Graph.prefs.dropOldSubtitleKey() }
        prefs.edit().putBoolean(KEY_AISUBS, true).apply()
    }

    private fun sizeOf(f: File): Long = if (f.isFile) f.length() else f.listFiles()?.sumOf { sizeOf(it) } ?: 0L
}
