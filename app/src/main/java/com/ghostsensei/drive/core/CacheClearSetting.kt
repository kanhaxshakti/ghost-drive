package com.ghostsensei.drive.core

/**
 * v2.9.46 (Shakti: "cache clear ke section mein add kar do - video dekhne ke kitne minute/second baad temporary
 * cache clear ho; default 1 minute"): pure rules for the watched-video cache-clear delay. The user picks a
 * preset OR types his own number in seconds or minutes; only the phone's temporary cache is affected -
 * Telegram/Drive originals and permanent downloads are never deleted.
 */
object CacheClearSetting {
    const val MIN_SEC = 10
    const val MAX_SEC = 86_400          // 24 hours
    const val DEFAULT_SEC = 60          // default stays 1 minute (v2.9.46 ask)

    /** One-tap choices shown above the custom entry. */
    val PRESETS_SEC = listOf(30, 60, 300, 600, 1800, 3600)

    fun clamp(sec: Int): Int = sec.coerceIn(MIN_SEC, MAX_SEC)

    /**
     * Parse a typed custom value: a positive whole number of [minutes] (or seconds when false) inside
     * [MIN_SEC]..[MAX_SEC]; null when the text is not a usable duration.
     */
    fun parseCustom(text: String, minutes: Boolean): Int? {
        val n = text.trim().toIntOrNull() ?: return null
        if (n <= 0) return null
        val sec = if (minutes) n * 60 else n
        return if (sec in MIN_SEC..MAX_SEC) sec else null
    }

    /** Short label for a duration, matching the preset style ("30 sec" / "5 min"). */
    fun label(sec: Int): String = when {
        sec < 60 -> "$sec sec"
        sec % 60 == 0 -> "${sec / 60} min"
        else -> "${sec / 60} min ${sec % 60} sec"
    }
}
