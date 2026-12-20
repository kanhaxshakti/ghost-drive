package com.ghostsensei.drive.ai

import okhttp3.Request

/**
 * v2.9.12: new-format keys ("AQ." + ~50 characters with dots, dashes and underscores) are the same service as "AIza…"
 * keys. 2.9.11 only knew "AIza", so an "AQ." key went to the wrong service and came back "not valid" (Kanha, Nov 4).
 * Every call to that service sends the key in the x-goog-api-key header (new keys work only there), never as ?key=.
 *
 * v2.9.11 one key logic for every "Ghost AI key": the key's own prefix picks its service,
 * pasted keys are cleaned, and every failure has a real reason.
 * v2.9.15: AI/Live subtitles were removed from the app (Kanha, Nov 4 2:34 AM), with their speech services.
 */
object GhostKey {
    enum class Kind { GOOGLE, GROQ, OPENAI, OTHER, NONE }

    /** Pasted keys often carry spaces, new lines, quotes or a "key:" label — keep only the key itself. */
    fun clean(raw: String?): String {
        if (raw == null) return ""
        var s = raw.replace("\u200B", "").replace("\uFEFF", "").trim()
        // drop a label like `API key: …` / `GEMINI_API_KEY=…`
        Regex("^[A-Za-z_ ]*(key|KEY|Key)\\s*[:=]\\s*").find(s)?.let { if (it.range.first == 0) s = s.substring(it.range.last + 1) }
        s = s.trim().trim('"', '\'', '`', '“', '”', '‘', '’', '<', '>', '(', ')', '[', ']').trim()
        // a key never contains white space: remove line breaks / spaces a copy added
        s = s.replace(Regex("\\s+"), "")
        return s
    }

    fun detect(rawKey: String?): Kind {
        val k = clean(rawKey)
        return when {
            k.isEmpty() -> Kind.NONE
            k.startsWith("AIza") || k.startsWith("AQ.") -> Kind.GOOGLE
            k.startsWith("gsk_") -> Kind.GROQ
            k.startsWith("sk-") -> Kind.OPENAI
            // v2.9.12: a dotted key of any other prefix is a new-format key of the same service — try it there first
            k.contains('.') -> Kind.GOOGLE
            k in confirmedGoogle -> Kind.GOOGLE
            else -> Kind.OTHER
        }
    }

    /** Looks like a whole key (not cut off while copying). */
    fun looksComplete(rawKey: String?): Boolean {
        val k = clean(rawKey)
        return when (detect(k)) {
            Kind.GOOGLE -> when {
                k.startsWith("AIza") -> k.length in 35..45 && k.all { it.isAsciiKeyChar() }
                k.startsWith("AQ.") -> k.length in 40..120 && k.all { it.isAsciiKeyChar() || it == '.' }
                else -> k.length in 30..200 && k.all { it.isAsciiKeyChar() || it == '.' }
            }
            Kind.GROQ -> k.length >= 40
            Kind.OPENAI -> k.length >= 30
            Kind.OTHER -> k.length >= 16
            Kind.NONE -> false
        }
    }

    private fun Char.isAsciiKeyChar() = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9' || this == '-' || this == '_'

    /** True for both key formats of the generative service ("AIza…" and the new "AQ.…"). */
    fun isGoogle(rawKey: String?): Boolean = detect(rawKey) == Kind.GOOGLE

    /** v2.9.12: unknown-prefix keys that answered the generative service's model list (200) this session. */
    private val confirmedGoogle = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    fun markGoogle(rawKey: String?) { clean(rawKey).takeIf { it.isNotEmpty() }?.let { confirmedGoogle.add(it) } }

    const val GOOGLE_BASE = "https://generativelanguage.googleapis.com/v1beta/"

    /** Every call to the generative service: the key rides the x-goog-api-key header, never the URL. */
    fun googleRequest(url: String, rawKey: String): Request.Builder =
        Request.Builder().url(url).header("x-goog-api-key", clean(rawKey))

    /** The cheap "does this key work" call (Test key, unknown-prefix probe). */
    fun googleModelsRequest(rawKey: String): Request = googleRequest(GOOGLE_BASE + "models?pageSize=50", rawKey).get().build()

    /**
     * Short reason code for a failed call: bad_key / quota / region / model_missing / busy / bad_request / http_N.
     * [body] is the service's error JSON/text (never shown raw; the key is never in it).
     */
    fun reason(code: Int, body: String): String {
        val b = body.lowercase()
        return when {
            code == 401 || code == 403 && !b.contains("location") && !b.contains("region") -> "bad_key"
            b.contains("api key not valid") || b.contains("api_key_invalid") || b.contains("invalid api key") || b.contains("incorrect api key") -> "bad_key"
            b.contains("user location is not supported") || b.contains("not available in your country") || b.contains("unsupported_country") || b.contains("region") && code in 400..403 -> "region"
            code == 429 || b.contains("resource_exhausted") || b.contains("quota") -> "quota"
            code == 404 || b.contains("is not found for api version") || b.contains("model_not_found") || b.contains("does not exist") -> "model_missing"
            code >= 500 -> "busy"
            code == 400 -> "bad_request"
            code == 413 -> "too_big"
            else -> "http_$code"
        }
    }

    /** Hinglish/English/Hindi text for a reason code (the same words everywhere). */
    fun reasonText(reason: String): String = when (reason) {
        "no_key" -> tr("Add your Ghost AI key first (free).", "Pehle apni Ghost AI key daalo (free).", "पहले अपनी Ghost AI key डालें (फ़्री)।")
        "bad_key" -> tr("This key is not valid. Copy the whole key again (no spaces) and paste it.",
            "Ye key valid nahi hai. Poori key dobara copy karke paste karo (bina space).",
            "यह key सही नहीं है। पूरी key फिर से कॉपी करके डालें।")
        "quota" -> tr("This key's free limit is used up for now (per minute/day). Wait a bit and try again.",
            "Is key ki free limit abhi khatam (per minute/din). Thodi der baad try karo.",
            "इस key की फ़्री सीमा अभी ख़त्म है। थोड़ी देर बाद कोशिश करें।")
        "region" -> tr("This key's service isn't available in your region/network. Try another network or key.",
            "Is key ki service aapke region/network mein nahi chal rahi. Doosra network ya key try karo.",
            "इस key की सेवा आपके क्षेत्र/नेटवर्क में उपलब्ध नहीं है।")
        "model_missing" -> tr("No Ghost AI model is available for this key right now.", "Is key pe abhi koi Ghost AI model nahi mila.", "इस key पर अभी कोई Ghost AI मॉडल नहीं मिला।")
        "busy" -> tr("The AI service is busy. Try again in a minute.", "AI service busy hai. 1 minute baad try karo.", "AI सेवा व्यस्त है। 1 मिनट बाद कोशिश करें।")
        "network" -> tr("No internet. Check the connection and try again.", "Internet nahi hai. Connection check karke dobara try karo.", "इंटरनेट नहीं है। कनेक्शन जाँचें।")
        "bad_request" -> tr("The service did not accept this request.", "Service ne ye request nahi maani.", "सेवा ने यह अनुरोध नहीं माना।")
        "not_chat_key" -> tr("This key is for another service. Ghost AI needs a Ghost AI key (starts with “AIza…” or “AQ.”).",
            "Ye key kisi aur service ki hai. Ghost AI ke liye Ghost AI key chahiye (“AIza…” ya “AQ.” se shuru hoti hai).",
            "यह key किसी और सेवा की है। Ghost AI के लिए Ghost AI key चाहिए (“AIza…” या “AQ.” से शुरू होती है)।")
        else -> tr("Something went wrong ($reason).", "Kuch gadbad hui ($reason).", "कुछ गड़बड़ हुई ($reason)।")
    }

    /** v2.9.12 Settings → Ghost AI Online: the ONE status line under the key (the Test result wins; never two lines). */
    fun settingsStatus(draft: String, testResult: String?): String? {
        if (testResult != null) return testResult
        val k = clean(draft)
        if (k.isEmpty()) return null
        val kind = detect(k)
        if (kind == Kind.GROQ || kind == Kind.OPENAI) return "✗ " + reasonText("not_chat_key")
        if (!looksComplete(k)) return "⚠ " + tr("This key looks cut off — copy the whole key.", "Ye key adhoori lag rahi hai — poori key copy karo.", "यह key अधूरी लगती है — पूरी key कॉपी करें।")
        return null
    }

    /** v2.9.12: the Test result for a working key. */
    fun okText(): String = "✅ " + tr("Key works — Ghost AI is ready.", "Key chal rahi hai — Ghost AI ready.", "Key चल रही है — Ghost AI तैयार।")

    /** Where to get a free key (opens in the browser). */
    fun helpUrl(kind: Kind): String = when (kind) {
        Kind.GROQ -> "https://console.groq.com/keys"
        Kind.OPENAI -> "https://platform.openai.com/api-keys"
        else -> "https://aistudio.google.com/apikey"
    }
}
