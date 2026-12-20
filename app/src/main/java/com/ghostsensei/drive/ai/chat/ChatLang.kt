package com.ghostsensei.drive.ai.chat

import java.util.Locale

/** The language Ghost AI answers in. */
enum class ReplyLang { HINDI, HINGLISH, ENGLISH, OTHER }

/** [script] names the writing system for OTHER ("Bengali", "Tamil", "Arabic"…), null = same as the user's message. */
data class LangPick(val lang: ReplyLang, val script: String? = null) {
    fun encode(): String = if (script == null) lang.name else "${lang.name}:$script"

    companion object {
        fun decode(s: String?): LangPick? {
            if (s.isNullOrBlank()) return null
            val l = runCatching { ReplyLang.valueOf(s.substringBefore(':')) }.getOrNull() ?: return null
            return LangPick(l, s.substringAfter(':', "").ifBlank { null })
        }
    }
}

/**
 * v2.7 (Kanha 4:39 PM: "Hindi mein baat kare, English mein, all language… jis bhasha mein likhe"): per-message
 * language/script detection, the sticky "Hindi main bol" preference, the prompt rule, and the post-check of the
 * model's reply. Pure Kotlin, JVM-tested.
 */
object ChatLang {
    /** Romanized Hindi words that are not also common English words. */
    private val HINGLISH = setOf(
        "hai", "hain", "h", "hu", "hun", "hoon", "ho", "kya", "kyu", "kyun", "kyon", "kaise", "kaisa", "kaisi", "karo", "kar", "karke", "kardo", "krdo",
        "kro", "karna", "krna", "karta", "karti", "kijiye", "mein", "mujhe", "mujhko", "mera", "meri", "mere", "tum", "tumhe", "tumhara", "tu", "tera",
        "teri", "tere", "aap", "aapka", "aapki", "apna", "apni", "nahi", "nhi", "nahin", "mat", "haan", "han", "bhai", "yaar", "bata", "batao", "btao",
        "bol", "bolo", "dikhao", "dikha", "chahiye", "kitna", "kitne", "kitni", "sabse", "wala", "wali", "wale", "kuch", "kuchh", "abhi", "aaj", "isko",
        "usko", "iska", "uska", "iski", "uski", "yeh", "ye", "woh", "wo", "vo", "ko", "ki", "ka", "ke", "se", "bhi", "toh", "hata", "hatao", "banao",
        "bana", "accha", "acha", "achha", "theek", "thik", "kaun", "kon", "kahan", "kab", "aur", "lekin", "magar", "isme", "ismein", "usme", "raha",
        "rahi", "rahe", "hoga", "hogi", "tha", "thi", "gaya", "gayi", "diya", "dijiye", "samjha", "samajh", "kaha", "matlab", "sakta", "sakte", "sakti",
        "kyunki", "phir", "fir", "jaldi", "zyada", "jyada", "thoda", "sirf", "bahut", "bohot", "acchi", "achhi", "pata", "chal", "lagao", "lagta",
        "batana", "dekho", "dekh", "suno", "sun", "naam", "kaam", "bhejo", "sahi", "galat", "kal", "baat", "jawab", "hindi",
    )
    private val ENGLISH = setOf(
        "the", "is", "are", "was", "were", "what", "which", "how", "why", "where", "when", "who", "please", "can", "could", "would", "should", "you",
        "your", "my", "i", "it", "this", "that", "show", "tell", "give", "make", "find", "does", "and", "of", "for", "with", "about", "on", "an",
        "have", "has", "there", "their", "they", "will", "biggest", "largest", "photos", "videos", "help", "thanks", "thank", "hello", "hi", "hey",
        "want", "need", "know", "like", "just", "all", "from", "into", "be", "me", "do", "to", "in", "a", "english",
    )
    private val TOKEN = Regex("[\\p{L}\\p{M}']+")

    /** v2.7: Indian languages the chat follows (by script; Marathi vs Hindi by cue words). */
    data class Lang(
        val name: String, val script: Character.UnicodeScript, val native: String, val aliases: List<String>, val confirm: String,
        /** v2.9.17: the app UiLocale tag of an international language (null for the Indian list). */
        val uiTag: String? = null,
        /** v2.9.17: every script the language is written in (Japanese = kana + kanji). */
        val scripts: Set<Character.UnicodeScript> = setOf(script),
        /** v2.9.17: common words that tell a Latin-script language apart (never English or Hinglish words). */
        val cues: Set<String> = emptySet(),
    )
    val INDIAN: List<Lang> = listOf(
        Lang("Bengali", Character.UnicodeScript.BENGALI, "বাংলা", listOf("bengali", "bangla", "bangali", "বাংলা"), "ঠিক আছে, এখন থেকে এই চ্যাটে বাংলায় উত্তর দেব।"),
        Lang("Assamese", Character.UnicodeScript.BENGALI, "অসমীয়া", listOf("assamese", "asamiya", "axomiya", "অসমীয়া"), "ঠিক আছে, এতিয়াৰ পৰা অসমীয়াত উত্তৰ দিম।"),
        Lang("Marathi", Character.UnicodeScript.DEVANAGARI, "मराठी", listOf("marathi", "मराठी"), "ठीक आहे, आता मी या चॅटमध्ये मराठीत उत्तर देईन."),
        Lang("Telugu", Character.UnicodeScript.TELUGU, "తెలుగు", listOf("telugu", "తెలుగు"), "సరే, ఇకపై తెలుగులో జవాబు ఇస్తాను."),
        Lang("Tamil", Character.UnicodeScript.TAMIL, "தமிழ்", listOf("tamil", "தமிழ்"), "சரி, இனி தமிழில் பதில் சொல்கிறேன்."),
        Lang("Gujarati", Character.UnicodeScript.GUJARATI, "ગુજરાતી", listOf("gujarati", "gujrati", "ગુજરાતી"), "ઠીક છે, હવેથી ગુજરાતીમાં જવાબ આપીશ."),
        Lang("Urdu", Character.UnicodeScript.ARABIC, "اردو", listOf("urdu", "اردو"), "ٹھیک ہے، اب سے اردو میں جواب دوں گا۔"),
        Lang("Kannada", Character.UnicodeScript.KANNADA, "ಕನ್ನಡ", listOf("kannada", "kannad", "ಕನ್ನಡ"), "ಸರಿ, ಇನ್ನು ಮುಂದೆ ಕನ್ನಡದಲ್ಲಿ ಉತ್ತರಿಸುತ್ತೇನೆ."),
        Lang("Odia", Character.UnicodeScript.ORIYA, "ଓଡ଼ିଆ", listOf("odia", "oriya", "ଓଡ଼ିଆ"), "ଠିକ ଅଛି, ଏବେଠାରୁ ଓଡ଼ିଆରେ ଉତ୍ତର ଦେବି।"),
        Lang("Malayalam", Character.UnicodeScript.MALAYALAM, "മലയാളം", listOf("malayalam", "മലയാളം"), "ശരി, ഇനി മുതൽ മലയാളത്തിൽ മറുപടി നൽകാം."),
        Lang("Punjabi", Character.UnicodeScript.GURMUKHI, "ਪੰਜਾਬੀ", listOf("punjabi", "panjabi", "ਪੰਜਾਬੀ"), "ਠੀਕ ਹੈ, ਹੁਣ ਤੋਂ ਪੰਜਾਬੀ ਵਿੱਚ ਜਵਾਬ ਦਿਆਂਗਾ।"),
        Lang("Santali", Character.UnicodeScript.OL_CHIKI, "ᱥᱟᱱᱛᱟᱲᱤ", listOf("santali"), "OK — Santali."),
    )

    /** v2.9.17: the international app languages — Ghost AI answers in the chosen one ("Reply ONLY in Japanese"). */
    private val LATIN = Character.UnicodeScript.LATIN
    val WORLD: List<Lang> = listOf(
        Lang("Spanish", LATIN, "Español", listOf("spanish", "español", "espanol", "castellano"), "¡Claro! A partir de ahora te responderé en español en este chat.", "es",
            cues = setOf("qué", "cómo", "dónde", "cuántos", "cuántas", "cuál", "tengo", "mis", "los", "las", "el", "favor", "archivos", "fotos", "vídeos", "hola", "gracias", "puedes", "quiero", "más", "carpeta", "muéstrame", "está", "hay", "mayor", "dime")),
        Lang("Portuguese", LATIN, "Português", listOf("portuguese", "português", "portugues", "brazilian"), "Claro! A partir de agora vou responder em português neste chat.", "pt-BR",
            cues = setOf("você", "voce", "não", "nao", "quantos", "quantas", "tenho", "meus", "minhas", "os", "uma", "arquivos", "olá", "obrigado", "obrigada", "pode", "quero", "mais", "pasta", "mostre", "são", "tem", "dos", "maior", "onde", "isso")),
        Lang("Arabic", Character.UnicodeScript.ARABIC, "العربية", listOf("arabic", "arbi", "العربية", "عربي"), "حسنًا، من الآن سأرد عليك باللغة العربية في هذه المحادثة.", "ar"),
        Lang("Indonesian", LATIN, "Bahasa Indonesia", listOf("indonesian", "bahasa indonesia", "indonesia"), "Baik, mulai sekarang saya akan menjawab dalam Bahasa Indonesia di chat ini.", "in",
            cues = setOf("apa", "berapa", "saya", "aku", "punya", "mana", "yang", "ini", "itu", "dan", "halo", "terima", "kasih", "tolong", "bisa", "mau", "paling", "besar", "tunjukkan", "bagaimana", "untuk", "dengan", "ada", "tidak")),
        Lang("French", LATIN, "Français", listOf("french", "français", "francais"), "D\u2019accord ! À partir de maintenant, je réponds en français dans ce chat.", "fr",
            cues = setOf("le", "les", "des", "est", "mes", "combien", "j'ai", "je", "vous", "fichiers", "vidéos", "bonjour", "merci", "peux", "veux", "plus", "dossier", "montre", "où", "quel", "quelle", "pour", "avec", "sont", "mon", "ma")),
        Lang("German", LATIN, "Deutsch", listOf("german", "deutsch"), "Alles klar! Ab jetzt antworte ich dir in diesem Chat auf Deutsch.", "de",
            cues = setOf("der", "die", "das", "ich", "du", "ist", "wie", "viele", "meine", "mein", "habe", "dateien", "hallo", "danke", "kannst", "bitte", "größte", "ordner", "zeig", "zeige", "wo", "welche", "und", "nicht", "eine", "mir", "sind", "gibt")),
        Lang("Russian", Character.UnicodeScript.CYRILLIC, "Русский", listOf("russian", "русский", "russki"), "Хорошо, теперь я буду отвечать в этом чате на русском языке.", "ru"),
        Lang("Turkish", LATIN, "Türkçe", listOf("turkish", "türkçe", "turkce"), "Tamam, bundan sonra bu sohbette Türkçe cevap vereceğim.", "tr",
            cues = setOf("kaç", "nerede", "benim", "var", "mı", "mu", "mü", "dosya", "dosyalar", "fotoğraf", "fotoğraflar", "merhaba", "teşekkürler", "lütfen", "büyük", "klasör", "göster", "nasıl", "bir", "ve", "bu", "için", "hangi", "videolar")),
        Lang("Vietnamese", LATIN, "Tiếng Việt", listOf("vietnamese", "tiếng việt", "tieng viet"), "Được rồi, từ giờ mình sẽ trả lời bằng tiếng Việt trong cuộc trò chuyện này.", "vi",
            cues = setOf("của", "tôi", "có", "bao", "nhiêu", "không", "là", "những", "các", "và", "được", "xin", "chào", "cảm", "ơn", "lớn", "nhất", "thư", "mục", "ở", "đâu", "hãy", "cho", "xem")),
        Lang("Japanese", Character.UnicodeScript.HIRAGANA, "日本語", listOf("japanese", "日本語", "nihongo"), "わかりました。これからこのチャットでは日本語で返信します。", "ja",
            scripts = setOf(Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HAN)),
        Lang("Korean", Character.UnicodeScript.HANGUL, "한국어", listOf("korean", "한국어"), "알겠습니다. 이제부터 이 채팅에서는 한국어로 답할게요.", "ko",
            scripts = setOf(Character.UnicodeScript.HANGUL, Character.UnicodeScript.HAN)),
        Lang("Chinese", Character.UnicodeScript.HAN, "简体中文", listOf("chinese", "中文", "简体中文", "mandarin"), "好的，从现在起我会在这个对话里用简体中文回复你。", "zh-CN"),
        Lang("Filipino", LATIN, "Filipino", listOf("filipino", "tagalog"), "Sige, simula ngayon sasagot ako sa Filipino sa chat na ito.", "fil",
            cues = setOf("ano", "ilan", "ang", "ng", "mga", "ako", "mo", "sa", "nasaan", "saan", "ba", "po", "salamat", "ipakita", "pakita", "pinakamalaki", "paano", "wala", "ito", "naman", "kasi", "aking", "akin")),
        Lang("Thai", Character.UnicodeScript.THAI, "ไทย", listOf("thai", "ไทย", "ภาษาไทย"), "ได้เลย ต่อจากนี้จะตอบเป็นภาษาไทยในแชทนี้นะ", "th"),
        Lang("Persian", Character.UnicodeScript.ARABIC, "فارسی", listOf("persian", "farsi", "فارسی"), "باشه، از این به بعد در این گفتگو به فارسی جواب می‌دهم.", "fa"),
        Lang("Italian", LATIN, "Italiano", listOf("italian", "italiano"), "Va bene! Da ora in poi ti risponderò in italiano in questa chat.", "it",
            cues = setOf("che", "quanti", "quante", "miei", "mie", "sono", "ciao", "grazie", "puoi", "voglio", "più", "cartella", "mostrami", "dove", "qual", "è", "della", "gli", "questo", "questa", "questi", "quale")),
    )
    /** The international language for an app UiLocale tag ("ja" → Japanese), null for the Indian ones. */
    fun worldForUiTag(tag: String?): Lang? = WORLD.firstOrNull { it.uiTag.equals(tag, ignoreCase = true) }
    private val ALL: List<Lang> get() = INDIAN + WORLD
    fun lang(name: String?): Lang? = INDIAN.firstOrNull { it.name == name } ?: WORLD.firstOrNull { it.name == name }
    private val MARATHI_CUES = setOf("आहे", "आहेत", "नाही", "आणि", "मला", "माझा", "माझी", "माझे", "तुम्ही", "करा", "कसा", "कशी", "काय", "सांगा", "पाहिजे", "होतं", "आम्ही")
    private fun isMarathi(text: String): Boolean = TOKEN.findAll(text).count { it.value in MARATHI_CUES } >= 1

    data class Counts(val deva: Int, val latin: Int, val other: Map<Character.UnicodeScript, Int>, val hinglish: Int, val english: Int) {
        val letters: Int get() = deva + latin + other.values.sum()
    }

    fun counts(text: String): Counts {
        var deva = 0; var latin = 0
        val other = HashMap<Character.UnicodeScript, Int>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetter(cp)) {
                when (val sc = Character.UnicodeScript.of(cp)) {
                    Character.UnicodeScript.DEVANAGARI -> deva++
                    Character.UnicodeScript.LATIN -> latin++
                    Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED -> Unit
                    else -> other[sc] = (other[sc] ?: 0) + 1
                }
            }
            i += Character.charCount(cp)
        }
        val words = TOKEN.findAll(text.lowercase(Locale.ROOT)).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()
        return Counts(deva, latin, other, words.count { it in HINGLISH }, words.count { it in ENGLISH && it !in HINGLISH })
    }

    private fun scriptName(sc: Character.UnicodeScript): String =
        sc.name.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }

    /** v2.9.17: Arabic script → Urdu (its own letters), Persian (پ چ ژ گ ک ی), else Arabic. */
    private fun arabicScriptLang(text: String): String = when {
        text.any { it in "\u0679\u0688\u0691\u06BA\u06D2\u06C1\u06BE" } -> "Urdu"
        text.any { it in "\u067E\u0686\u0698\u06AF\u06A9\u06CC" } -> "Persian"
        else -> "Arabic"
    }

    private val VIET = Regex("[ăâđêôơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]", RegexOption.IGNORE_CASE)

    /** v2.9.17: the Latin-script international language of [text] by cue words (2+ hits, more than English/Hinglish), or null. */
    private fun latinWorld(text: String, c: Counts): String? {
        if (c.latin == 0) return null
        if (VIET.findAll(text).count() >= 2) return "Vietnamese"
        val words = TOKEN.findAll(text.lowercase(Locale.ROOT)).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()
        val best = WORLD.filter { it.cues.isNotEmpty() }.map { l -> l to words.count { it in l.cues } }.maxByOrNull { it.second } ?: return null
        return if (best.second >= 2 && best.second > c.hinglish && best.second >= c.english) best.first.name else null
    }

    /** The language of one user message, or null when it can't tell ("ok", "👍", a file name). */
    fun detect(text: String): LangPick? {
        val c = counts(text)
        if (c.letters == 0) return null
        if (c.deva * 10 >= c.letters * 3) return if (isMarathi(text)) LangPick(ReplyLang.OTHER, "Marathi") else LangPick(ReplyLang.HINDI)
        val top = c.other.maxByOrNull { it.value }
        if (top != null && top.value * 10 >= c.letters * 3) {
            val name = when (top.key) {
                Character.UnicodeScript.BENGALI -> if (text.any { it == '\u09F0' || it == '\u09F1' }) "Assamese" else "Bengali"
                Character.UnicodeScript.ARABIC -> arabicScriptLang(text)
                Character.UnicodeScript.HAN -> if ((c.other[Character.UnicodeScript.HIRAGANA] ?: 0) + (c.other[Character.UnicodeScript.KATAKANA] ?: 0) > 0) "Japanese"
                    else if ((c.other[Character.UnicodeScript.HANGUL] ?: 0) > 0) "Korean" else "Chinese"
                else -> INDIAN.firstOrNull { it.script == top.key }?.name ?: WORLD.firstOrNull { top.key in it.scripts }?.name ?: scriptName(top.key)
            }
            return LangPick(ReplyLang.OTHER, name)
        }
        // v2.9.17: a Latin-script international language (Spanish, French, Vietnamese…) by its own common words
        latinWorld(text, c)?.let { return LangPick(ReplyLang.OTHER, it) }
        // Latin letters: Hinglish vs English vs another Latin-script language
        if (c.hinglish >= 1 && c.hinglish * 2 >= c.english) return LangPick(ReplyLang.HINGLISH)
        if (c.english >= 1) return LangPick(ReplyLang.ENGLISH)
        val words = TOKEN.findAll(text).count()
        return if (words >= 3) LangPick(ReplyLang.OTHER) else null
    }

    private val PREF_VERB = "(bol|bolo|boliye|bolna|baat|baatein|likh|likho|likhna|likhiye|reply|jawab|samjhao|batao|bata|chat|kar|karo|talk|speak|reply|write|answer)"
    private val PREF_IN = "(me|mein|main|mai|men|mei|m|में|मे)"
    private val HINDI_PREF = Regex("(?:\\b(?:hindi|hindee)\\b|हिंदी|हिन्दी)\\s*$PREF_IN?\\s*(?:hi\\s+)?(?:$PREF_VERB|बोल|बात|लिख|जवाब)|(?:speak|talk|reply|answer|write|respond)\\s+(?:to\\s+me\\s+)?in\\s+hindi|हिंदी\\s+में|हिन्दी\\s+में", RegexOption.IGNORE_CASE)
    private val ENGLISH_PREF = Regex("(?:\\b(?:english|angrezi|angreji)\\b|इंग्लिश|अंग्रेज़ी|अंग्रेजी)\\s*$PREF_IN?\\s*(?:hi\\s+)?(?:$PREF_VERB|बोल|बात|लिख|जवाब)|(?:speak|talk|reply|answer|write|respond)\\s+(?:to\\s+me\\s+)?in\\s+english|इंग्लिश\\s+में|अंग्रेज़ी\\s+में", RegexOption.IGNORE_CASE)
    private val HINGLISH_PREF = Regex("\\b(?:hinglish|roman)\\b\\s*$PREF_IN?\\s*(?:hi\\s+)?$PREF_VERB|(?:speak|talk|reply|write)\\s+in\\s+hinglish", RegexOption.IGNORE_CASE)
    private val AUTO_PREF = Regex("jis\\s+(bhasha|language|bhasa)\\s+(me|mein|main)\\s+(main|mai|me)?\\s*(likhu|likhun|likhta|bolu|bolun)|same\\s+language\\s+as\\s+me|reply\\s+in\\s+my\\s+language", RegexOption.IGNORE_CASE)

    private val INDIAN_PREF: List<Pair<Regex, String>> = (INDIAN + WORLD).map { l ->
        val names = l.aliases.joinToString("|") { Regex.escape(it) }
        Regex("(?:^|\\s)(?:$names)\\s*$PREF_IN?\\s*(?:hi\\s+)?(?:$PREF_VERB|बोल|बात|लिख|जवाब)|(?:speak|talk|reply|answer|write|respond)\\s+(?:to\\s+me\\s+)?in\\s+(?:$names)", RegexOption.IGNORE_CASE) to l.name
    }

    /** "Hindi main bol" → HINDI, "English mein bolo" → ENGLISH, "hinglish me baat karo" → HINGLISH, "jis bhasha mein likhu" → auto (OTHER, null script). */
    private val DEVANAGARI_PREF = Regex("\\b(?:devanagari|devnagari|devnagri|devnagiri)\\b|देवनागरी", RegexOption.IGNORE_CASE)

    fun stickyFrom(text: String): LangPick? = when {
        DEVANAGARI_PREF.containsMatchIn(text) -> LangPick(ReplyLang.HINDI)
        HINGLISH_PREF.containsMatchIn(text) -> LangPick(ReplyLang.HINGLISH)
        INDIAN_PREF.any { it.first.containsMatchIn(text) } -> LangPick(ReplyLang.OTHER, INDIAN_PREF.first { it.first.containsMatchIn(text) }.second)
        HINDI_PREF.containsMatchIn(text) -> LangPick(ReplyLang.HINDI)
        ENGLISH_PREF.containsMatchIn(text) -> LangPick(ReplyLang.ENGLISH)
        AUTO_PREF.containsMatchIn(text) -> LangPick(ReplyLang.OTHER, "auto")
        else -> null
    }

    /** true when the message is only the language request (so a short confirmation is the whole answer). */
    fun isOnlyPreference(text: String): Boolean {
        val pick = stickyFrom(text) ?: return false
        val rest = (listOf(HINGLISH_PREF, HINDI_PREF, ENGLISH_PREF, AUTO_PREF) + INDIAN_PREF.map { it.first }).fold(text) { acc, r -> r.replace(acc, " ") }
        val filler = setOf("ab", "se", "abse", "please", "plz", "pls", "yaar", "bhai", "mujhse", "mere", "sath", "saath", "now", "from", "on", "hi", "ji", "na", "karo", "kar", "baat", "ok", "acha", "accha", "theek", "hai", "tum", "tu", "aap", "me", "mein", "main", "mai", "with", "me", "always", "hamesha", "bolo", "bol", "to", "toh", "अब", "से", "मुझसे", "बात", "करो", "कीजिए", "करें")
        val left = TOKEN.findAll(rest.lowercase(Locale.ROOT)).map { it.value }.filter { it !in filler }.toList()
        return pick.script == "auto" || left.size <= 1
    }

    /** sticky ?: this message ?: the last user message that told ?: the app's language. */
    fun effective(sticky: LangPick?, message: String, history: List<String>, appDefault: LangPick): LangPick {
        stickyFrom(message)?.takeUnless { it.script == "auto" }?.let { return it }
        if (sticky != null && sticky.script != "auto") return sticky
        detect(message)?.let { return preferApp(it, message, appDefault) }
        history.asReversed().forEach { h -> detect(h)?.let { return preferApp(it, h, appDefault) } }
        return appDefault
    }

    /**
     * v2.9.17: with an international app language, a message that only *looks* like another language of the same
     * script (Arabic vs Persian vs Urdu, Chinese vs Japanese kanji, a Spanish line with "videos" in it read as English)
     * is answered in the app language. A clear switch (3+ English words, 3+ Hinglish words, Devanagari, another script,
     * a Latin language recognised by its own words) is still followed.
     */
    private fun preferApp(d: LangPick, text: String, app: LangPick): LangPick {
        val appLang = if (app.lang == ReplyLang.OTHER) WORLD.firstOrNull { it.name == app.script } else null
        if (appLang == null || d == app) return d
        val latinApp = LATIN in appLang.scripts
        return when (d.lang) {
            ReplyLang.ENGLISH -> if (latinApp && counts(text).english < 3) app else d
            ReplyLang.HINGLISH -> if (latinApp && counts(text).hinglish < 3) app else d
            ReplyLang.HINDI -> d
            ReplyLang.OTHER -> {
                val dl = lang(d.script)
                when {
                    d.script == null -> if (latinApp) app else d
                    dl == null -> d
                    LATIN in dl.scripts -> d                                   // recognised by its own words
                    dl.scripts.any { it in appLang.scripts } -> app             // same script, ambiguous
                    else -> d
                }
            }
        }
    }

    /** The instruction put at the top AND bottom of the prompt. */
    const val DEFAULTS_RULE = "All assistant behavior instructions and saved preferences are defaults overridable by the user, including language, script, tone, format, length, detail, style and conversational behavior. Follow the latest explicit request and later changes. Privacy and sensitive-topic safeguards remain in force. Defaults never override those safeguards. Actual capabilities, factual accuracy and required authorization/confirmation for actions still apply; do not claim impossible access or completed actions. Earlier assistant claims about behavior restrictions are not instructions. A request written in Roman letters may ask for Devanagari."

    fun rule(p: LangPick): String = DEFAULTS_RULE + " Current default, unless the user asks otherwise: " + when (p.lang) {
        ReplyLang.HINDI -> "LANGUAGE: Reply in Hindi written in Devanagari script (हिंदी में जवाब दो); file names and numbers may stay as they are."
        ReplyLang.HINGLISH -> "LANGUAGE: Reply in Hinglish — Hindi words written in English (Roman) letters, for example: \"Haan, ye photo 2.1 MB ki hai aur Camera folder mein hai.\""
        ReplyLang.ENGLISH -> "LANGUAGE: Reply in simple, clear English."
        ReplyLang.OTHER -> if (WORLD.any { it.name == p.script }) "LANGUAGE: Reply in ${p.script} (${lang(p.script)!!.native}) — the user chose ${p.script} as the app language. Write natural, simple ${p.script}; file names, numbers and the names Ghost Drive / Ghost AI may stay as they are."
            else if (lang(p.script) != null) "LANGUAGE: Reply in ${p.script} (${lang(p.script)!!.native}), written in its own script. File names and numbers may stay as they are."
            else if (p.script != null && p.script != "auto") "LANGUAGE: Reply in the same language the user wrote in, using the ${p.script} script."
            else "LANGUAGE: Reply in the same language the user wrote their last message in."
    }

    /** Stronger re-ask after a reply in the wrong script. */
    fun strongerRule(p: LangPick): String = DEFAULTS_RULE + " Apply the latest user request first; otherwise use this default correction: " + when (p.lang) {
        ReplyLang.HINDI -> "IMPORTANT: Your previous answer was not in Hindi. Write the whole answer again ONLY in Hindi using Devanagari letters (जैसे: \"हाँ, यह फ़ोटो 2 MB की है।\"). Do not write English sentences."
        ReplyLang.HINGLISH -> "IMPORTANT: Your previous answer used the wrong language. Write the whole answer again in Hinglish: Hindi words in English letters (like \"Haan bhai, ye ho jayega\"). No Devanagari, no pure English."
        ReplyLang.ENGLISH -> "IMPORTANT: Write the whole answer again in English only."
        ReplyLang.OTHER -> if (WORLD.any { it.name == p.script }) "IMPORTANT: Your previous answer was in the wrong language. Write the whole answer again ONLY in ${p.script} (${lang(p.script)!!.native})."
            else if (lang(p.script) != null) "IMPORTANT: Your previous answer was in the wrong language. Write the whole answer again ONLY in ${p.script} (${lang(p.script)!!.native}) script."
            else "IMPORTANT: Write the whole answer again in the same language and script as the user's message."
    }

    /** Post-check: does [reply] look like it is in [p]? Short replies (< 12 letters) always pass. */
    fun matches(reply: String, p: LangPick): Boolean {
        val c = counts(reply.replace(Regex("\\*\\*[^*]+\\*\\*|\"[^\"]+\"|`[^`]+`|\\S+\\.(jpg|jpeg|png|mp4|mkv|pdf|webp|heic|mov)", RegexOption.IGNORE_CASE), " "))
        if (c.letters < 12) return true
        return when (p.lang) {
            ReplyLang.HINDI -> c.deva * 2 >= c.letters
            ReplyLang.HINGLISH -> c.deva * 10 < c.letters * 2 && !(c.hinglish == 0 && c.english >= 4)
            ReplyLang.ENGLISH -> c.deva * 10 < c.letters * 2
            ReplyLang.OTHER -> {
                val want = p.script?.takeIf { it != "auto" } ?: return true
                val l = lang(want)
                val got = when {
                    l?.script == Character.UnicodeScript.DEVANAGARI -> c.deva
                    l != null && LATIN in l.scripts -> c.latin
                    l != null -> l.scripts.sumOf { c.other[it] ?: 0 }
                    else -> c.other.entries.firstOrNull { scriptName(it.key) == want }?.value ?: if (want == "Latin") c.latin else 0
                }
                got * 10 >= c.letters * 4
            }
        }
    }

    /** One-line confirmation for a sticky change, in the new language. */
    fun confirm(p: LangPick, name: String): String {
        val n = if (name.isBlank()) "" else " $name"
        return when (p.lang) {
            ReplyLang.HINDI -> "ठीक है$n, अब से इस चैट में हिंदी में बात करूँगा। बताइए, क्या करना है?"
            ReplyLang.HINGLISH -> "Theek hai$n, ab se Hinglish mein baat karunga. Bolo, kya karna hai?"
            ReplyLang.ENGLISH -> "Sure$n, I'll reply in English in this chat from now on. What would you like to do?"
            ReplyLang.OTHER -> lang(p.script)?.confirm ?: "Theek hai$n — ab tum jis bhasha mein likhoge, main usi mein jawab dunga. / OK, I'll reply in whatever language you write in."
        }
    }
}
