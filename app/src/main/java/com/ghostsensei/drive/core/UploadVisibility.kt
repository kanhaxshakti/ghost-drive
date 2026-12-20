package com.ghostsensei.drive.core

/**
 * v2.7: "jab tak upload na ho tab tak yahan dikhana bhi mat" — a file shows in the Drive lists / Photos / Recent /
 * search only once Telegram has it: its message is no longer pending (has a server id) and its upload is not
 * still running. Until then it lives only in the ⇅ Activity sheet with its %.
 */
object UploadVisibility {
    /** [sendingPending]: message.sendingState != null. [uploadActive]: file.remote.isUploadingActive. */
    fun visible(sendingPending: Boolean, uploadActive: Boolean): Boolean = !sendingPending && !uploadActive

    /** A file TDLib calls downloaded whose local copy no longer exists (e.g. the deleted upload temp copy). */
    fun localCopyGone(downloadCompleted: Boolean, path: String?, exists: (String) -> Boolean): Boolean =
        downloadCompleted && !path.isNullOrEmpty() && !exists(path)

    /** Ghost Player while the file is still coming from Telegram. */
    fun loadingText(percent: Int, lang: Int = 1): String {
        val p = percent.coerceIn(0, 100)
        val tail = if (p in 1..99) " $p%" else ""
        return when (lang) { 0 -> "Loading…$tail"; 2 -> "लोड हो रहा है…$tail"; else -> "Load ho raha hai…$tail" }
    }

    fun retryText(lang: Int = 1): String = when (lang) { 0 -> "Retry"; 2 -> "फिर से कोशिश करें"; else -> "Dobara try karo" }

    /** A readable line for a player error (Media3 error codes: 2xxx source/IO, 3xxx parsing, 4xxx decoding). */
    fun playErrorText(code: Int, codeName: String, lang: Int = 1): String = when (code / 1000) {
        2 -> when (lang) {
            0 -> "Couldn't load the file from Telegram. Check the internet and retry."
            2 -> "Telegram से फ़ाइल लोड नहीं हुई। इंटरनेट देखकर फिर से कोशिश करें।"
            else -> "Telegram se file load nahi hui. Internet check karke dobara try karo."
        }
        3, 4 -> when (lang) {
            0 -> "This video format can't be played here ($codeName)."
            2 -> "यह वीडियो फ़ॉर्मेट यहाँ नहीं चल रहा ($codeName)।"
            else -> "Ye video format yahan nahi chal raha ($codeName)."
        }
        else -> when (lang) {
            0 -> "Playback stopped ($codeName). Retry."
            2 -> "प्लेबैक रुक गया ($codeName)। फिर से कोशिश करें।"
            else -> "Playback ruk gaya ($codeName). Dobara try karo."
        }
    }
}
