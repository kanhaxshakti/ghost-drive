package com.ghostsensei.drive.player

import com.ghostsensei.drive.ai.tr

/**
 * v2.9.17 (Kanha: a Telegram video stopped at 0:42 with "Playback stopped (ERROR_CODE_UNSPECIFIED). Retry."):
 * the player first recovers on its own — up to [MAX_SILENT] quiet retries at the SAME position (re-prepare + seek),
 * waiting 1 s, 2 s, 4 s — and only then shows a message. The message is plain words, never a raw error code.
 * After [CALM_MS] of normal playback the retry budget is full again.
 */
class PlayerRecovery {
    private var tries = 0
    private var lastRetryAt = 0L
    private var playingSince = -1L

    val attempts: Int get() = tries

    /** True = retry silently now (after [delayMs]); false = show [errorText]. Format/decoder errors (3xxx/4xxx) get one try. */
    fun shouldRetry(code: Int, nowMs: Long): Boolean {
        val max = if (code / 1000 == 3 || code / 1000 == 4) 1 else MAX_SILENT
        return tries < max
    }

    fun onRetry(nowMs: Long) { tries++; lastRetryAt = nowMs; playingSince = -1L }

    /** Call while the video is really playing (STATE_READY + isPlaying); refills the budget after [CALM_MS]. */
    fun onPlaying(nowMs: Long) {
        if (playingSince < 0) playingSince = nowMs
        if (tries > 0 && nowMs - playingSince >= CALM_MS) tries = 0
    }

    /** User pressed Retry / a new video started. */
    fun reset() { tries = 0; playingSince = -1L }

    companion object {
        const val MAX_SILENT = 3
        const val CALM_MS = 20_000L

        fun delayMs(attempt: Int): Long = 1_000L shl (attempt - 1).coerceIn(0, 4)

        /** Human words for a player error (lang 0 = English, 1 = Hinglish, 2 = Hindi); no codes. */
        fun errorText(code: Int, lang: Int): String = when (code / 1000) {
            3, 4 -> when (lang) {
                0 -> "This video format can't be played here. Try \"Open in another player\"."
                2 -> "यह वीडियो फ़ॉर्मेट यहाँ नहीं चल रहा। \"दूसरे प्लेयर में खोलें\" आज़माएँ।"
                else -> "Ye video format yahan nahi chal raha. \"Doosre player mein kholo\" try karo."
            }
            else -> when (lang) {
                0 -> "Video stopped — the network is slow. Try again."
                2 -> "वीडियो रुक गया — नेटवर्क धीमा है। फिर से कोशिश करें।"
                else -> "Video ruk gaya — network slow hai. Dobara try karo."
            }
        }

        /** Same, in the app's current language (tr helper). */
        fun errorText(code: Int): String = when (code / 1000) {
            3, 4 -> errorText(code, 0).let { tr(it, errorText(code, 1), errorText(code, 2)) }
            else -> tr(errorText(code, 0), errorText(code, 1), errorText(code, 2))
        }

        /** One line for logcat / the local diagnostics file: the code name + the cause chain (no user content). */
        fun describe(e: Throwable): String {
            val sb = StringBuilder()
            var c: Throwable? = e; var d = 0
            while (c != null && d < 6) {
                if (d > 0) sb.append(" <- ")
                sb.append(c.javaClass.simpleName).append(": ").append(c.message?.take(160))
                c = c.cause; d++
            }
            return sb.toString()
        }
    }
}
