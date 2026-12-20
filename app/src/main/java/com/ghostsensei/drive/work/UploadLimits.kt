package com.ghostsensei.drive.work

/** v2.7: Telegram's per-file limit (2000 MiB, 4000 MiB with Premium) — checked before an upload starts. */
object UploadLimits {
    const val FREE_MAX = 2000L * 1024 * 1024
    const val PREMIUM_MAX = 4000L * 1024 * 1024

    fun maxBytes(premium: Boolean): Long = if (premium) PREMIUM_MAX else FREE_MAX

    /** null = OK; else the message to show (in the app's tr() languages, chosen by [lang]: 0 en, 1 hinglish, 2 hindi). */
    fun tooBig(size: Long, premium: Boolean, lang: Int = 1): String? {
        if (size <= 0L || size <= maxBytes(premium)) return null
        val cap = if (premium) "4 GB" else "2 GB"
        return when (lang) {
            0 -> "This file is too big for Telegram: one file can be at most $cap" + (if (premium) "." else " (4 GB on Telegram's Premium accounts).")
            2 -> "यह फ़ाइल Telegram के लिए बहुत बड़ी है: एक फ़ाइल अधिकतम $cap हो सकती है" + (if (premium) "।" else " (Telegram के Premium अकाउंट पर 4 GB)।")
            else -> "Ye file Telegram ke liye bahut badi hai: ek file max $cap ho sakti hai" + (if (premium) "." else " (Telegram ke Premium account pe 4 GB).")
        }
    }
}
