package com.ghostsensei.drive.ai.ui

import com.ghostsensei.drive.data.AppLang
import java.util.Locale

/**
 * v2.7 Gemini-style Ghost AI screen: the pure (testable) pieces — greeting, suggestions, model-pill texts,
 * voice language and the Markdown block splitter (code fences). No Android calls in here.
 */
object ChatUiText {
    fun pick(lang: AppLang, en: String, hing: String, hi: String): String = when (lang) {
        AppLang.ENGLISH -> com.ghostsensei.drive.core.UiTr.of(en); AppLang.HINDI -> hi; else -> hing
    }

    /** First word of the saved name, tidy, or "" (no "Guest", no e-mail addresses). */
    fun shortName(raw: String?): String {
        val n = raw.orEmpty().trim()
        if (n.isEmpty() || n.contains('@')) return ""
        val first = n.split(Regex("\\s+")).first().take(20)
        if (first.equals("guest", ignoreCase = true)) return ""
        return first.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    fun greeting(lang: AppLang, rawName: String?): String {
        val n = shortName(rawName)
        return if (n.isEmpty()) pick(lang, "Hi, what can I do for you?", "Bolo, kya karna hai?", "बोलिए, क्या करना है?")
        else pick(lang, "Hi $n, what can I do?", "Bolo $n, kya karna hai?", "बोलिए $n, क्या करना है?")
    }

    fun subtitle(lang: AppLang): String = pick(lang,
        "What would you like to talk about?",
        "Kya baat karein?",
        "किस बारे में बात करें?")

    /** label = what the chip shows; prompt = what gets sent (same words, so the chat reads naturally). */
    data class Suggestion(val icon: String, val label: String) { val prompt: String get() = label }

    fun suggestions(lang: AppLang): List<Suggestion> = listOf(
        Suggestion("photo", pick(lang, "Help me write something", "Kuch likhne mein madad karo", "कुछ लिखने में मदद करें")),
        Suggestion("video", pick(lang, "Explain a topic", "Koi topic samjhao", "कोई विषय समझाएँ")),
        Suggestion("storage", pick(lang, "Brainstorm an idea", "Ek idea sochte hain", "एक विचार सोचें")),
        Suggestion("face", pick(lang, "Let's chat", "Bas baat karte hain", "बात करते हैं")),
    )

    fun inputHint(lang: AppLang, hasAttachments: Boolean): String =
        if (hasAttachments) pick(lang, "e.g. describe this photo", "jaise: is photo ko samjhao", "जैसे: इस फ़ोटो को समझाओ")
        else pick(lang, "Ask Ghost AI…", "Ghost AI se poochho…", "Ghost AI से पूछिए…")

    enum class Choice { SMART, LIGHT, SMALL, ONLINE }

    fun pillLabel(choice: Choice): String = when (choice) {
        Choice.SMALL -> "Ghost AI Small"; Choice.SMART -> "Ghost AI Smart"; Choice.LIGHT -> "Ghost AI Light"; Choice.ONLINE -> "Ghost AI Online"
    }

    fun gb(bytes: Long): String {
        val g = bytes / 1_000_000_000.0
        return if (g >= 1) String.format(Locale.ROOT, "%.1f GB", g) else String.format(Locale.ROOT, "%d MB", (bytes / 1_000_000L).coerceAtLeast(1))
    }

    fun description(lang: AppLang, choice: Choice): String = when (choice) {
        Choice.SMALL -> pick(lang, "Qwen 0.5B · smaller text model · CPU · device test needed", "Qwen 0.5B · chhota text model · CPU · phone test baaki", "Qwen 0.5B · छोटा टेक्स्ट मॉडल · CPU · फ़ोन पर जाँच बाकी")
        Choice.SMART -> pick(lang, "Most capable · best Hindi · sees photos · on your phone", "Sabse powerful · Hindi mein best · photo bhi dekhe · phone pe", "सबसे ताकतवर · हिंदी में बेस्ट · फ़ोटो भी देखे · फ़ोन पर")
        Choice.LIGHT -> pick(lang, "Quicker, for smaller phones · on your phone", "Tez, chhote phone ke liye · phone pe", "तेज़, छोटे फ़ोन के लिए · फ़ोन पर")
        Choice.ONLINE -> pick(lang, "Uses your Ghost AI key · needs internet", "Teri Ghost AI key se · internet chahiye", "आपकी Ghost AI key से · इंटरनेट चाहिए")
    }

    /** Status line of one entry in the model picker. [downloading]/[done]/[total] only matter for the selected model. */
    fun status(lang: AppLang, choice: Choice, downloaded: Boolean, downloading: Boolean, done: Long, total: Long, error: String?, onlineKeySet: Boolean): String {
        if (choice == Choice.ONLINE) return if (onlineKeySet) pick(lang, "Ready ✓", "Taiyaar ✓", "तैयार ✓")
            else pick(lang, "Add your Ghost AI key in Settings", "Settings mein Ghost AI key daalo", "सेटिंग्स में Ghost AI key डालें")
        if (downloaded) return pick(lang, "Downloaded ✓", "Download ho gaya ✓", "डाउनलोड हो गया ✓")
        if (downloading) return pick(lang, "Downloading ${percent(done, total)}%", "Download ho raha hai ${percent(done, total)}%", "डाउनलोड हो रहा है ${percent(done, total)}%")
        if (!error.isNullOrBlank()) return pick(lang, "Download failed — tap to retry", "Download ruk gaya — dobara try karo", "डाउनलोड रुक गया — फिर से कोशिश करें")
        if (done > 0) return pick(lang, "Paused ${percent(done, total)}%", "Ruka hua ${percent(done, total)}%", "रुका हुआ ${percent(done, total)}%")
        return pick(lang, "Not downloaded", "Download nahi hua", "डाउनलोड नहीं हुआ")
    }

    fun percent(done: Long, total: Long): Int = if (total <= 0) 0 else ((done * 100) / total).toInt().coerceIn(0, 100)

    fun downloadTitle(lang: AppLang, choice: Choice, bytes: Long): String {
        val name = when (choice) { Choice.SMALL -> "Small"; Choice.LIGHT -> "Light"; else -> "Smart" }
        return pick(lang, "Download $name · ${gb(bytes)}", "$name download karo · ${gb(bytes)}", "$name डाउनलोड करें · ${gb(bytes)}")
    }

    fun wifiNote(lang: AppLang): String = pick(lang, "Wi-Fi recommended · one time · works offline after", "Wi-Fi recommended · ek hi baar · fir offline chalega", "Wi-Fi बेहतर · सिर्फ़ एक बार · फिर ऑफ़लाइन चलेगा")

    /** Smart on a phone under 6 GB RAM: warn, never block. ramGb <= 0 means unknown → no note. */
    fun slowNote(lang: AppLang, choice: Choice, ramGb: Double): String? =
        if (choice == Choice.SMART && ramGb > 0 && ramGb < 5.5) pick(lang, "Smart may be slow on this phone — Light is there too", "Is phone pe Smart dheema ho sakta hai — Light bhi hai", "इस फ़ोन पर Smart धीमा हो सकता है — Light भी है") else null

    /** Speech-recognizer language from the app language. */
    fun speechLang(lang: AppLang): String = if (lang == AppLang.ENGLISH) "en-IN" else "hi-IN"

    /**
     * v2.9.17: voice typing / 🔊 read-aloud language — an international app language uses its own voice
     * (Japanese UI → "ja-JP"), everything else stays as before.
     */
    fun speechLang(lang: AppLang, ui: com.ghostsensei.drive.data.UiLocale?): String =
        ui?.takeIf { it.international }?.speechTag ?: speechLang(lang)

    /** Search in the chat-history drawer: every word must appear in the title (case-insensitive). */
    fun matches(title: String, query: String): Boolean {
        val words = query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        val t = title.lowercase(Locale.ROOT)
        return words.all { t.contains(it) }
    }
}

/** A chunk of a Ghost AI answer: ordinary Markdown text, or a fenced code block. */
sealed interface MdBlock {
    data class Text(val md: String) : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
}

object ChatMarkdown {
    /**
     * Splits ``` fences out of an answer. An unclosed fence (answer still streaming) runs to the end.
     * Text blocks keep their inner newlines; empty text between blocks is dropped.
     */
    fun blocks(md: String): List<MdBlock> {
        val out = ArrayList<MdBlock>()
        val lines = md.replace("\r", "").split("\n")
        val text = StringBuilder()
        var code: StringBuilder? = null
        var codeLang = ""
        fun flushText() {
            val s = text.toString().trim('\n')
            if (s.isNotBlank()) out += MdBlock.Text(s)
            text.setLength(0)
        }
        for (line in lines) {
            val t = line.trimStart()
            if (t.startsWith("```")) {
                if (code == null) {
                    flushText()
                    code = StringBuilder(); codeLang = t.removePrefix("```").trim()
                } else {
                    out += MdBlock.Code(codeLang, code.toString().trimEnd('\n'))
                    code = null; codeLang = ""
                }
                continue
            }
            val c = code
            if (c != null) c.append(line).append('\n') else text.append(line).append('\n')
        }
        code?.let { out += MdBlock.Code(codeLang, it.toString().trimEnd('\n')) }
        flushText()
        return out
    }

    /** Plain text for Copy / Share: markers gone, code kept as is. */
    fun plain(md: String, stripInline: (String) -> String): String = blocks(md).joinToString("\n\n") { b ->
        when (b) { is MdBlock.Text -> stripInline(b.md); is MdBlock.Code -> b.code }
    }
}
