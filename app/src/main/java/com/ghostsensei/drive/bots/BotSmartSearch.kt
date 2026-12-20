package com.ghostsensei.drive.bots

import java.util.Locale

/**
 * v2.9.22 (Kanha 8:16 AM Nov 5): "image edit karne ke liye bot batao" in the Bots search box → every bot that fits,
 * best first. Two layers:
 *  1. on the phone, instant, works offline: the question is split into words, Hinglish/Hindi words are mapped to
 *     what they mean ("edit" → editor, filter, retouch, background…), and every visible bot is scored on its name,
 *     username, descriptions and category. All bots with a real hit are returned (no cap).
 *  2. Ghost AI Online (only when the user added their own key): a compact list (number | @username | category |
 *     short description) of the bots the user may see goes with the question, the answer is a list of numbers, best
 *     first. It re-orders / adds to layer 1; a wrong or empty answer never removes layer-1 hits. Cached per question.
 * The 18+ switch is applied BEFORE either layer sees the list, so hidden bots can never be suggested.
 * Pure parts JVM-tested in BotsV2922Test.
 */
object BotSmartSearch {
    data class Hit(val category: BotCategory, val bot: BotEntry, val score: Double)

    /** Hinglish / Hindi / English words → what to look for in a bot's text (lower case, substring match). */
    private val CONCEPTS: Map<String, List<String>> = mapOf(
        "edit" to listOf("edit", "editor", "retouch", "filter", "enhance", "background", "remove bg", "crop", "collage", "photo"),
        "image" to listOf("image", "photo", "picture", "pic", "img", "wallpaper", "art"),
        "video" to listOf("video", "clip", "reel", "youtube", "movie"),
        "download" to listOf("download", "saver", "save", "downloader", "grab"),
        "music" to listOf("music", "song", "audio", "mp3", "spotify", "lyrics", "shazam"),
        "convert" to listOf("convert", "converter", "pdf", "format", "compress", "file"),
        "translate" to listOf("translat", "language", "dictionary"),
        "ai" to listOf("ai", "gpt", "assistant", "chat", "llm", "generate"),
        "generate" to listOf("generat", "create", "draw", "art", "ai image", "text to image"),
        "game" to listOf("game", "play", "quiz", "trivia"),
        "group" to listOf("group", "admin", "moderat", "manage", "anti-spam", "welcome"),
        "news" to listOf("news", "headline", "update"),
        "study" to listOf("study", "learn", "education", "exam", "quiz", "course", "homework", "math"),
        "shop" to listOf("shop", "deal", "price", "offer", "coupon", "buy"),
        "crypto" to listOf("crypto", "bitcoin", "coin", "wallet", "price"),
        "sticker" to listOf("sticker", "emoji", "gif", "meme"),
        "movie" to listOf("movie", "film", "series", "imdb", "show", "anime"),
        "weather" to listOf("weather", "rain", "forecast", "temperature"),
        "reminder" to listOf("remind", "todo", "task", "schedule", "alarm", "note"),
        "voice" to listOf("voice", "speech", "tts", "transcri", "audio"),
        "text" to listOf("text", "ocr", "write", "caption"),
        "fitness" to listOf("fitness", "health", "workout", "diet", "yoga"),
        "code" to listOf("code", "developer", "github", "programming", "api"),
        "chat" to listOf("chat", "talk", "companion", "friend"),
        "email" to listOf("mail", "email", "inbox"),
        "file" to listOf("file", "storage", "cloud", "upload", "share"),
        "qr" to listOf("qr", "barcode", "scan"),
        "face" to listOf("face", "avatar", "selfie", "portrait"),
        "anonymous" to listOf("anonymous", "random", "stranger", "dating"),
        "background" to listOf("background", "bg", "remove bg", "cutout"),
    )

    /** Words people type → the concept above. */
    private val ALIASES: Map<String, String> = mapOf(
        "edit" to "edit", "editing" to "edit", "editor" to "edit", "sudhar" to "edit", "sundar" to "edit", "badlo" to "edit", "badalna" to "edit", "badalne" to "edit", "एडिट" to "edit",
        "image" to "image", "images" to "image", "photo" to "image", "photos" to "image", "pic" to "image", "pics" to "image", "picture" to "image", "pictures" to "image", "tasveer" to "image", "tasvir" to "image", "फोटो" to "image", "फ़ोटो" to "image", "तस्वीर" to "image",
        "video" to "video", "videos" to "video", "reel" to "video", "reels" to "video", "वीडियो" to "video",
        "download" to "download", "downloader" to "download", "save" to "download", "डाउनलोड" to "download",
        "music" to "music", "song" to "music", "songs" to "music", "gana" to "music", "gaana" to "music", "gaane" to "music", "gane" to "music", "audio" to "music", "गाना" to "music", "गाने" to "music",
        "convert" to "convert", "converter" to "convert", "pdf" to "convert", "compress" to "convert",
        "translate" to "translate", "translator" to "translate", "anuvad" to "translate", "translation" to "translate", "अनुवाद" to "translate",
        "ai" to "ai", "gpt" to "ai", "chatgpt" to "ai", "assistant" to "ai",
        "generate" to "generate", "banao" to "generate", "banane" to "generate", "bana" to "generate", "create" to "generate", "draw" to "generate",
        "game" to "game", "games" to "game", "khel" to "game", "khelne" to "game",
        "group" to "group", "groups" to "group", "admin" to "group", "manage" to "group",
        "news" to "news", "khabar" to "news", "samachar" to "news", "समाचार" to "news",
        "study" to "study", "padhai" to "study", "padhne" to "study", "exam" to "study", "learn" to "study", "education" to "study", "पढ़ाई" to "study",
        "shopping" to "shop", "shop" to "shop", "deal" to "shop", "deals" to "shop", "coupon" to "shop", "kharid" to "shop",
        "crypto" to "crypto", "bitcoin" to "crypto",
        "sticker" to "sticker", "stickers" to "sticker", "meme" to "sticker", "gif" to "sticker",
        "movie" to "movie", "movies" to "movie", "film" to "movie", "series" to "movie", "anime" to "movie",
        "weather" to "weather", "mausam" to "weather", "मौसम" to "weather",
        "remind" to "reminder", "reminder" to "reminder", "yaad" to "reminder", "todo" to "reminder", "notes" to "reminder",
        "voice" to "voice", "awaaz" to "voice", "awaz" to "voice", "speech" to "voice", "आवाज़" to "voice",
        "text" to "text", "ocr" to "text", "likhna" to "text", "likho" to "text",
        "fitness" to "fitness", "health" to "fitness", "gym" to "fitness", "yoga" to "fitness", "sehat" to "fitness",
        "code" to "code", "coding" to "code", "developer" to "code", "programming" to "code",
        "chat" to "chat", "baat" to "chat", "baatein" to "chat", "companion" to "chat", "dost" to "chat",
        "mail" to "email", "email" to "email",
        "file" to "file", "files" to "file", "storage" to "file", "cloud" to "file",
        "qr" to "qr", "scan" to "qr", "scanner" to "qr", "barcode" to "qr",
        "face" to "face", "selfie" to "face", "avatar" to "face", "chehra" to "face",
        "anonymous" to "anonymous", "random" to "anonymous", "stranger" to "anonymous", "dating" to "anonymous",
        "background" to "background", "bg" to "background",
    )

    /** Words that carry no meaning in a bot question ("mujhe … ke liye bot batao"). */
    private val FILLER = setOf(
        "mujhe", "muje", "mere", "mera", "meri", "liye", "lie", "ke", "ki", "ka", "ko", "se", "me", "mein", "main", "aur", "ya",
        "bot", "bots", "batao", "bata", "bataiye", "suggest", "karo", "kar", "karne", "karna", "karta", "kare", "do", "dedo", "de",
        "chahiye", "chaiye", "koi", "kuch", "sab", "saare", "sare", "saari", "sari", "wala", "wale", "wali", "best", "accha", "acha",
        "achha", "please", "pls", "plz", "for", "the", "a", "an", "to", "of", "and", "or", "me", "my", "i", "want", "need", "some",
        "show", "find", "give", "which", "what", "is", "are", "telegram", "hai", "hain", "ho", "hota", "jo", "jisse", "that", "can",
        "मुझे", "के", "लिए", "बॉट", "बताओ", "करने", "का", "की", "को",
    )

    fun words(query: String): List<String> =
        query.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}@_ ]"), " ").split(Regex("\\s+"))
            .map { it.trim().removePrefix("@") }.filter { it.isNotEmpty() && it !in FILLER }

    /** Does this look like a question in words ("… ke liye bot batao") rather than a name to look up? */
    fun isNaturalQuery(query: String): Boolean {
        val raw = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (raw.size < 2) return false
        return raw.any { it in FILLER } || words(query).any { ALIASES.containsKey(it) }
    }

    private fun haystack(c: BotCategory, b: BotEntry): String =
        (b.username + " " + b.name + " " + b.descEn + " " + b.descHi + " " + b.descs.values.joinToString(" ") + " " + c.name + " " + c.id + " " + c.names.values.joinToString(" "))
            .lowercase(Locale.ROOT)

    /**
     * Every bot in [cats] that matches the question, best first. [cats] must already be the 18+-filtered list
     * (BotFilter.visible). No limit: all matches come back.
     */
    fun local(cats: List<BotCategory>, query: String): List<Hit> {
        val ws = words(query)
        if (ws.isEmpty()) return emptyList()
        val concepts = ws.mapNotNull { ALIASES[it] }.distinct()
        val plain = ws.filter { it !in ALIASES && it.length >= 2 }
        val out = ArrayList<Hit>()
        for (c in cats) for (b in c.bots) {
            val h = haystack(c, b)
            val name = (b.username + " " + b.name).lowercase(Locale.ROOT)
            var score = 0.0
            var conceptHits = 0
            for (k in concepts) {
                val terms = CONCEPTS[k].orEmpty()
                val inName = terms.any { name.contains(it) }
                val inText = terms.any { h.contains(it) }
                if (inName) { score += 3.0; conceptHits++ } else if (inText) { score += 1.5; conceptHits++ }
            }
            for (w in plain) {
                if (name.contains(w)) score += 3.0 else if (h.contains(w)) score += 1.0
            }
            if (score <= 0.0) continue
            // a bot that covers every concept asked for ranks above one that covers just one
            if (concepts.size > 1 && conceptHits == concepts.size) score += 2.0 * concepts.size
            if (b.badge) score += 0.3
            out.add(Hit(c, b, score))
        }
        // with 2+ concepts asked ("image edit"), a bot that hits only one of them is a weak match: keep it only when
        // nothing covers them all
        if (concepts.size > 1) {
            val full = out.filter { hit -> concepts.all { k -> CONCEPTS[k].orEmpty().any { haystack(hit.category, hit.bot).contains(it) } } }
            if (full.isNotEmpty()) return full.sortedWith(compareByDescending<Hit> { it.score }.thenBy { it.bot.username.lowercase(Locale.ROOT) })
        }
        return out.sortedWith(compareByDescending<Hit> { it.score }.thenBy { it.bot.username.lowercase(Locale.ROOT) })
    }

    /** The compact list sent to Ghost AI Online: "n|@user|category|short description", one per line (visible bots only). */
    fun compactList(cats: List<BotCategory>): Pair<String, List<Pair<BotCategory, BotEntry>>> {
        val flat = cats.flatMap { c -> c.bots.map { c to it } }
        val text = flat.mapIndexed { i, (c, b) -> "${i + 1}|@${b.username}|${c.id}|${b.descEn.ifBlank { b.name }.replace('\n', ' ').take(70)}" }.joinToString("\n")
        return text to flat
    }

    fun prompt(query: String, list: String): String =
        "You pick Telegram bots from a fixed list for a user of the Ghost Drive app. The user asked: \"" + query.take(200) + "\".\n" +
            "List (number|@username|category|description):\n" + list + "\n\n" +
            "Reply with ONLY the numbers of ALL bots from the list that really fit the request, best first, comma-separated " +
            "(e.g. 12,4,57). Never invent bots. If none fit, reply 0."

    /** Numbers in the model's reply → bots (unknown numbers ignored, duplicates dropped). */
    fun parseAnswer(reply: String, flat: List<Pair<BotCategory, BotEntry>>): List<Hit> {
        val seen = HashSet<Int>()
        val nums = Regex("\\d+").findAll(reply).mapNotNull { it.value.toIntOrNull() }.filter { it in 1..flat.size && seen.add(it) }.toList()
        return nums.mapIndexed { rank, n -> val (c, b) = flat[n - 1]; Hit(c, b, 1000.0 - rank) }
    }

    /** Online order first, then any phone-found hit the model left out. */
    fun merge(online: List<Hit>, local: List<Hit>): List<Hit> {
        val seen = HashSet<String>()
        return (online + local).filter { seen.add(it.bot.username.lowercase(Locale.ROOT)) }
    }

    /** Group hits back into categories (for the existing list UI), keeping the ranking inside each one and ordering
     *  categories by their best hit. */
    fun asCategories(hits: List<Hit>): List<BotCategory> {
        val order = LinkedHashMap<String, MutableList<Hit>>()
        hits.forEach { order.getOrPut(it.category.id) { ArrayList() }.add(it) }
        return order.values.map { l -> l.first().category.copy(bots = l.map { it.bot }) }
    }

    // ------------------------------------------------------------- cache of online answers (per question + list)
    private val cache = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean = size > 40
    }

    fun cacheKey(query: String, cats: List<BotCategory>): String =
        words(query).sorted().joinToString(" ") + "#" + cats.sumOf { it.bots.size } + "#" + cats.joinToString(",") { it.id }.hashCode()

    @Synchronized fun cached(key: String): List<String>? = cache[key]
    @Synchronized fun remember(key: String, usernames: List<String>) { cache[key] = usernames }

    fun fromUsernames(cats: List<BotCategory>, usernames: List<String>): List<Hit> = usernames.mapIndexedNotNull { rank, u ->
        BotFilter.find(cats, u)?.let { (c, b) -> Hit(c, b, 1000.0 - rank) }
    }
}

/** v2.9.22: "Updated: <time>" in the Bots screen. The list's "updated" field is "YYYY-MM-DD" (old lists) or full ISO-8601. */
object BotUpdated {
    /** Epoch ms (UTC), or null when it can't be read. A plain date counts as that day's 00:00 UTC. */
    fun parse(s: String?): Long? {
        val t = s?.trim().orEmpty()
        if (t.isEmpty()) return null
        Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").matchEntire(t)?.let { m ->
            return runCatching {
                java.time.LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
                    .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull()
        }
        return runCatching { java.time.OffsetDateTime.parse(t).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.Instant.parse(t).toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(t).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    /** True when the field carries a time of day (not just a date). */
    fun hasTime(s: String?): Boolean = s?.trim()?.contains('T') == true

    /** Shown text in the phone's time zone: "5 Nov, 8:42 AM" (or "5 Nov" for a date-only list). */
    fun label(s: String?, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? {
        val ms = parse(s) ?: return null
        val z = java.time.Instant.ofEpochMilli(ms).atZone(if (hasTime(s)) zone else java.time.ZoneOffset.UTC)
        val pat = if (hasTime(s)) "d MMM, h:mm a" else "d MMM yyyy"
        return java.time.format.DateTimeFormatter.ofPattern(pat, locale).format(z)
    }

    /** Of two lists, the one updated last (ties → the first, i.e. the backend). */
    fun newer(a: BotDirectory?, b: BotDirectory?): BotDirectory? {
        if (a == null) return b
        if (b == null) return a
        val ta = parse(a.updated) ?: 0L
        val tb = parse(b.updated) ?: 0L
        return if (tb > ta) b else a
    }
}
