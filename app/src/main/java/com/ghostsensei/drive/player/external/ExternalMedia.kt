package com.ghostsensei.drive.player.external

import java.net.URLDecoder

/**
 * v2.7 Kanha fix #4: pure (JVM-testable) helpers for a file another app hands to Ghost Player
 * ("Open with" / share). Nothing here touches Android. Tests: ExternalPlayerHelpersTest.
 */
object ExternalMedia {
    /** Extensions the manifest also matches by pathPattern (for file managers that send no mime type). */
    val VIDEO_EXTS = listOf("mkv", "mp4", "avi", "webm", "mov", "flv", "3gp", "ts", "m3u8")
    val AUDIO_EXTS = listOf("mp3", "m4a", "flac", "ogg", "wav", "opus")
    val ALL_EXTS = VIDEO_EXTS + AUDIO_EXTS

    private val MIME_BY_EXT = mapOf(
        "mkv" to "video/x-matroska", "mp4" to "video/mp4", "m4v" to "video/mp4", "avi" to "video/x-msvideo",
        "webm" to "video/webm", "mov" to "video/quicktime", "flv" to "video/x-flv", "3gp" to "video/3gpp",
        "ts" to "video/mp2t", "m3u8" to "application/x-mpegurl", "mpd" to "application/dash+xml",
        "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "aac" to "audio/aac", "flac" to "audio/flac",
        "ogg" to "audio/ogg", "wav" to "audio/wav", "opus" to "audio/opus", "amr" to "audio/amr",
    )

    /** Lower-case extension of a file name or path ("" when none). Ignores ?query and #fragment. */
    fun extensionOf(nameOrPath: String?): String {
        if (nameOrPath.isNullOrBlank()) return ""
        val clean = nameOrPath.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val dot = clean.lastIndexOf('.')
        if (dot < 0 || dot == clean.length - 1) return ""
        val ext = clean.substring(dot + 1).lowercase()
        return if (ext.length in 1..5 && ext.all { it.isLetterOrDigit() }) ext else ""
    }

    /** A mime type guessed from the extension, or null for an unknown one. */
    fun mimeFromName(nameOrPath: String?): String? = MIME_BY_EXT[extensionOf(nameOrPath)]

    /**
     * The best mime: the one the sending app gave (unless it is generic), else the guess from the name.
     * Generic = null, blank, star/star, application/octet-stream.
     */
    fun bestMime(given: String?, nameOrPath: String?): String? {
        val g = given?.trim()?.lowercase()
        val generic = g.isNullOrEmpty() || g == "*/*" || g == "application/octet-stream" || g.endsWith("/*")
        return if (!generic) g else mimeFromName(nameOrPath) ?: g?.takeIf { it.isNotEmpty() && it != "*/*" }
    }

    /** True for audio: by mime ("audio/…", application/ogg) or, without a useful mime, by extension. */
    fun isAudio(mime: String?, nameOrPath: String?): Boolean {
        val m = mime?.lowercase().orEmpty()
        if (m.startsWith("audio/")) return true
        if (m.startsWith("video/")) return false
        if (m == "application/ogg") return true
        return extensionOf(nameOrPath) in AUDIO_EXTS
    }

    /** HLS / DASH stream (needs the matching ExoPlayer source; plain files do not). */
    fun streamKind(mime: String?, nameOrPath: String?): String? {
        val m = mime?.lowercase().orEmpty()
        val e = extensionOf(nameOrPath)
        return when {
            m.contains("mpegurl") || e == "m3u8" -> "hls"
            m.contains("dash") || e == "mpd" -> "dash"
            else -> null
        }
    }

    /**
     * A human title from a Uri string when the provider gives no display name:
     * the last path segment, url-decoded, without the extension; "" for an opaque id ("12345", "msf:31").
     * "content://…/primary%3AMovies%2FMy.Film.2024.mkv" → "My.Film.2024".
     */
    fun titleFromUri(uri: String?): String {
        if (uri.isNullOrBlank()) return ""
        val path = uri.substringBefore('?').substringBefore('#').trimEnd('/')
        var seg = path.substringAfterLast('/')
        seg = runCatching { URLDecoder.decode(seg.replace("+", "%2B"), "UTF-8") }.getOrDefault(seg)
        seg = seg.substringAfterLast('/').substringAfterLast(':')
        return titleFromName(seg)
    }

    /** "My.Film.2024.mkv" → "My.Film.2024"; opaque ids ("12345", "video:42") → "". */
    fun titleFromName(name: String?): String {
        val n = name?.trim().orEmpty().substringAfterLast('/')
        if (n.isEmpty()) return ""
        val ext = extensionOf(n)
        val base = if (ext.isNotEmpty() && ext in MIME_BY_EXT) n.dropLast(ext.length + 1) else n
        if (base.isBlank() || base.all { it.isDigit() }) return ""
        return base.trim()
    }

    /** What the player shows on top: display name → Uri path → a generic label. */
    fun displayTitle(displayName: String?, uri: String?, fallback: String): String =
        titleFromName(displayName).ifEmpty { titleFromUri(uri) }.ifEmpty { fallback }

    /** True when the intent's component is the "Ghost Pop-up" alias (start straight in PiP). */
    fun isPopupComponent(className: String?): Boolean = className?.endsWith("GhostPopupAlias") == true

    /** Only these schemes are played (no javascript:, intent:, etc.). */
    fun isPlayableScheme(scheme: String?): Boolean = scheme?.lowercase() in setOf("content", "file", "http", "https")
}
