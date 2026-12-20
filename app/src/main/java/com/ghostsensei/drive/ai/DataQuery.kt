package com.ghostsensei.drive.ai

import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * v2.5 — Ghost AI's data brain. Turns a Hinglish / English / Hindi question about the drive into a structured
 * [DataQuery] ([DataQueryParser]) and answers it over the FULL index ([DriveQueryEngine]): every file and folder,
 * no sampling and no hidden caps. Pure Kotlin (no Android), so it is unit-tested on the JVM.
 */
@Serializable
enum class QOp { LIST, TOP, COUNT, FOLDER_CONTENTS, FOLDER_RANK, TREE, EMPTY_FOLDERS, DUPLICATES, DETAILS, CONTENT, OVERVIEW }

@Serializable
enum class QSort { SIZE, DURATION, DATE, RESOLUTION, NAME }

@Serializable
data class DataQuery(
    val op: QOp = QOp.LIST,
    val sort: QSort? = null,
    val desc: Boolean = true,
    /** explicit "top N" / singular superlative (1); null = every match */
    val limit: Int? = null,
    /** FileKind names */
    val kinds: List<String> = emptyList(),
    val exts: List<String> = emptyList(),
    /** folder as the user typed it (resolved against real folders by the engine) */
    val folder: String? = null,
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val timeLabel: String? = null,
    val minSize: Long? = null,
    val maxSize: Long? = null,
    val minDur: Int? = null,
    val maxDur: Int? = null,
    /** short side in px, inclusive lower bound / exclusive upper bound */
    val minRes: Int? = null,
    val maxRes: Int? = null,
    val resLabel: String? = null,
    /** "portrait" / "landscape" / "square" */
    val orientation: String? = null,
    val starred: Boolean = false,
    /** name / caption / folder-path search words */
    val words: List<String> = emptyList(),
    /** DETAILS / CONTENT target: "this" or name words */
    val target: String? = null,
    /** "sab dikhao": no paging */
    val all: Boolean = false,
    val page: Int = 0,
    /** "sabse badi video": also mention the longest one */
    val alsoDuration: Boolean = false,
    /** set by the loose (fallback) parser */
    val loose: Boolean = false,
)

/** Real media facts (probed on the phone) when Telegram only knows the thumbnail. */
data class MediaFacts(val width: Int, val height: Int, val durationSec: Int)

object DataQueryParser {

    // ------------------------------------------------------------------ vocabulary
    private val DEVANAGARI = mapOf(
        "सबसे" to "sabse", "बडी" to "badi", "बडा" to "bada", "बडे" to "bade", "बड़ी" to "badi", "बड़ा" to "bada", "बड़े" to "bade",
        "छोटी" to "chhoti", "छोटा" to "chhota", "छोटे" to "chhote", "लंबी" to "lambi", "लम्बी" to "lambi", "लंबा" to "lamba", "लम्बा" to "lamba",
        "लंबे" to "lambe", "फाइल" to "file", "फ़ाइल" to "file", "फाईल" to "file", "फाइलें" to "files", "फ़ाइलें" to "files", "फाइलों" to "files", "फ़ाइलों" to "files",
        "वीडियो" to "video", "विडियो" to "video", "वीडियोज़" to "videos", "वीडियोज" to "videos", "फोटो" to "photo", "फ़ोटो" to "photo", "तस्वीर" to "photo",
        "तस्वीरें" to "photos", "इमेज" to "photo", "फोटोज" to "photos", "गाना" to "audio", "गाने" to "audio", "ऑडियो" to "audio", "फोल्डर" to "folder", "फ़ोल्डर" to "folder",
        "फोल्डरों" to "folders", "फ़ोल्डरों" to "folders", "कौनसी" to "kaunsi", "कौनसा" to "kaunsa", "कौन" to "kaun", "सी" to "si", "सा" to "sa", "क्या" to "kya",
        "है" to "hai", "हैं" to "hain", "में" to "mein", "मे" to "me", "का" to "ka", "की" to "ki", "के" to "ke", "को" to "ko", "से" to "se", "आज" to "aaj",
        "कल" to "kal", "परसों" to "parso", "हफ्ते" to "hafte", "हफ़्ते" to "hafte", "सप्ताह" to "hafte", "महीने" to "mahine", "साल" to "saal", "इस" to "is",
        "पिछले" to "pichle", "दिन" to "din", "अपलोड" to "upload", "किया" to "kiya", "किये" to "kiye", "किए" to "kiye", "नई" to "nayi", "नया" to "naya",
        "नए" to "naye", "नयी" to "nayi", "पुरानी" to "purani", "पुराना" to "purana", "पुराने" to "purane", "कितनी" to "kitni", "कितने" to "kitne", "कितना" to "kitna",
        "दिखाओ" to "dikhao", "दिखाइए" to "dikhao", "दिखा" to "dikha", "बताओ" to "batao", "बताइए" to "batao", "सब" to "sab", "सारी" to "saari", "सारे" to "saare",
        "सभी" to "sabhi", "जीबी" to "gb", "एमबी" to "mb", "मिनट" to "min", "घंटे" to "ghante", "घंटा" to "ghanta", "सेकंड" to "sec", "डुप्लीकेट" to "duplicate",
        "खाली" to "khali", "स्टार" to "star", "जानकारी" to "details", "डिटेल" to "details", "डिटेल्स" to "details", "ज्यादा" to "zyada", "ज़्यादा" to "zyada",
        "कम" to "kam", "ऊपर" to "upar", "नीचे" to "neeche", "मेरी" to "meri", "मेरा" to "mera", "मेरे" to "mere", "ड्राइव" to "drive", "अंदर" to "andar",
        "डॉक्यूमेंट" to "document", "दस्तावेज़" to "document", "दस्तावेज" to "document", "साइज" to "size", "साइज़" to "size", "जगह" to "jagah", "टॉप" to "top",
        "वाली" to "wali", "वाला" to "wala", "वाले" to "wale", "और" to "aur", "डाली" to "daali", "डाला" to "daala", "रखी" to "rakhi", "पीडीएफ" to "pdf",
        "लिस्ट" to "list", "कहाँ" to "kahan", "कहां" to "kahan", "सबसे_" to "sabse",
    ).mapKeys { (k, _) -> deva(k) }

    private fun deva(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC).replace("\u093C", "")

    /** concept → spellings (typos tolerated on top of these) */
    private val CONCEPTS: Map<String, List<String>> = mapOf(
        "BIG" to listOf("bada", "badi", "bade", "bara", "bari", "bare", "bda", "bdi", "bde", "baraa", "big", "bigger", "biggest", "large", "larger", "largest",
            "heaviest", "heavy", "max", "maximum", "huge", "zyada", "jyada", "jada", "zada", "jyda"),
        "SMALL" to listOf("chhota", "chhoti", "chhote", "chota", "choti", "chote", "chhotu", "small", "smaller", "smallest", "tiny", "lightest", "min", "minimum", "halki", "halka"),
        "LONG" to listOf("lamba", "lambi", "lambe", "lmbi", "lmba", "long", "longer", "longest", "lengthy", "lengthiest"),
        "SHORT" to listOf("short", "shorter", "shortest"),
        "NEW" to listOf("naya", "nayi", "naye", "nai", "nae", "new", "newest", "latest", "recent", "recently", "recents", "taaza", "taza", "fresh", "haal", "nayaa"),
        "OLD" to listOf("purana", "purani", "purane", "old", "older", "oldest", "earliest", "pehla", "pehli", "first"),
        "SUPER" to listOf("sabse", "sbse", "sabsa", "sabsay", "sabhse", "most", "subse", "sbsy", "sabsey"),
        "TOP" to listOf("top"),
        "COUNT" to listOf("kitni", "kitne", "kitna", "ktni", "ktne", "count", "many", "number", "ginti", "total"),
        "SIZEW" to listOf("size", "jagah", "jgah", "space", "storage", "weight"),
        "VIDEO" to listOf("video", "videos", "vid", "vids", "vdo", "vedio", "vidio", "vedios", "vidios", "viedo", "videyo", "movie", "movies", "clip", "clips", "film", "films", "reel", "reels"),
        "IMAGE" to listOf("photo", "photos", "foto", "fotos", "pic", "pics", "picture", "pictures", "image", "images", "img", "imgs", "tasveer", "tasvir", "photu", "selfie", "selfies", "wallpaper", "wallpapers", "screenshot", "screenshots"),
        "AUDIO" to listOf("audio", "audios", "song", "songs", "gaana", "gaane", "gana", "gane", "music", "mp3", "voice", "recording", "recordings"),
        "DOCS" to listOf("document", "documents", "doc", "docs", "dastavez", "dastavej", "kagaz", "paper", "papers", "notes"),
        "PDF" to listOf("pdf", "pdfs"),
        "ARCHIVE" to listOf("zip", "zips", "rar", "archive", "archives"),
        "APK" to listOf("apk", "apks"),
        "FOLDER" to listOf("folder", "folders", "foldar", "fodar", "foldr", "fldr", "folde", "dir", "directory", "directories", "folderon", "foldaron"),
        "FILE" to listOf("file", "files", "fil", "fle", "fiel", "item", "items", "chiz", "cheez", "chize", "cheeze", "data"),
        "UPLOAD" to listOf("upload", "uploaded", "uploads", "uplod", "uplaod", "dala", "dali", "daala", "daali", "dale", "daale", "rakha", "rakhi", "save", "saved", "bheja", "bheji", "added", "add"),
        "TODAY" to listOf("aaj", "aj", "today", "aajj"),
        "YESTERDAY" to listOf("kal", "yesterday", "kl"),
        "DAYBEFORE" to listOf("parso", "parson", "parsho"),
        "WEEK" to listOf("hafte", "hafta", "hafton", "week", "weeks", "saptah"),
        "MONTH" to listOf("mahine", "mahina", "month", "months", "mahino"),
        "YEAR" to listOf("saal", "year", "years", "varsh", "sal"),
        "DAY" to listOf("din", "days", "day"),
        "THISW" to listOf("is", "iss", "this", "es"),
        "LASTW" to listOf("pichle", "pichhle", "pichla", "pichhla", "pichli", "last", "previous", "past", "guzre"),
        "STAR" to listOf("star", "starred", "stared", "stars", "favourite", "favourites", "favorite", "favorites", "fav", "favs", "pasandida", "pasand"),
        "DUP" to listOf("duplicate", "duplicates", "dupe", "dupes", "duplicat", "dublicate", "doosri", "repeat", "repeated", "double", "same", "ek-jaisi", "jaisi", "jaise"),
        "EMPTY" to listOf("khali", "khaali", "empty", "blank", "kaali"),
        "TREE" to listOf("tree", "structure", "hierarchy", "dhancha", "dhaancha", "map"),
        "DETAILS" to listOf("details", "detail", "info", "information", "jankari", "jaankari", "metadata", "properties", "property", "specs", "vivaran"),
        "LIST" to listOf("dikhao", "dikha", "dikhado", "dikhaao", "dikhana", "show", "list", "batao", "bata", "btao", "bta", "bolo", "find", "search", "dhundo", "dhoondo", "khojo", "dekhna", "dekho", "do", "de", "chahiye", "give", "tell", "which", "what", "kaunsi", "kaunsa", "kaun", "konsi", "konsa", "kon", "koun", "kounsi", "kya", "kahan", "kaha", "kidhar", "where", "andar", "inside"),
        "ALL" to listOf("sab", "saari", "saare", "sare", "sari", "sabhi", "all", "poori", "puri", "pura", "poora", "every", "har", "complete", "full"),
        "ABOVE" to listOf("above", "over", "upar", "uper", "more", "greater", "bigger", "larger", "plus", "atleast", "least", "zyada", "jyada", "adhik"),
        "BELOW" to listOf("below", "under", "neeche", "niche", "less", "smaller", "kam", "lower", "atmost"),
        "PORTRAIT" to listOf("vertical", "portrait", "khadi", "khade", "seedhi", "reel", "reels", "shorts"),
        "LANDSCAPE" to listOf("landscape", "horizontal", "aadi", "leti", "widescreen", "wide"),
        "SQUARE" to listOf("square", "chokor"),
        "HOWTO" to listOf("kaise", "kese", "kaisa", "kaisi", "how"),
    )

    private val CONCEPT_OF: Map<String, Set<String>> = HashMap<String, MutableSet<String>>().also { m ->
        CONCEPTS.forEach { (c, words) -> words.forEach { w -> m.getOrPut(w) { HashSet() }.add(c) } }
    }
    private val FUZZY_VOCAB: List<Pair<String, String>> = CONCEPTS.flatMap { (c, ws) -> ws.filter { it.length >= 4 && c !in setOf("LIST", "THISW") }.map { squash(it) to c } }

    private val STOP = setOf(
        // v2.6: typo'd / chatty filler is never a file name ("in image main kya je")
        "je", "mage", "mge", "hn", "hae", "hei", "kia", "kyaa", "ky", "kyu", "bhai", "yaar", "yar", "bro", "naa", "na", "toh", "tho", "zara", "jara",
        "hai", "hain", "he", "h", "ha", "hy", "kya", "kaun", "kaunsi", "konsi", "kon", "koun", "kaunsa", "konsa", "kounsi", "si", "sa", "se", "which", "what", "whats",
        "is", "are", "the", "a", "an", "my", "meri", "mera", "mere", "mujhe", "muje", "me", "mein", "main", "mai", "mei", "ma", "ke", "ka", "ki", "ko", "par", "pe",
        "wala", "wali", "wale", "ye", "yeh", "wo", "woh", "sab", "saari", "sare", "saare", "sari", "sabhi", "all", "any", "show", "dikhao", "dikha", "dikhado", "batao",
        "bata", "btao", "bta", "bolo", "list", "karo", "kar", "do", "de", "dena", "please", "pls", "plz", "tell", "give", "find", "search", "dhundo", "dhoondo", "khojo",
        "maine", "mene", "humne", "hamne", "kiya", "kiye", "kitna", "kitni", "kitne", "total", "drive", "in", "of", "for", "with", "from", "to", "and", "or", "aur",
        "bhi", "sirf", "only", "just", "abhi", "now", "there", "have", "i", "does", "did", "apni", "apna", "apne", "tha", "thi", "the", "gaya", "gayi", "gaye", "gya",
        "gyi", "hua", "hui", "hue", "raha", "rahi", "rahe", "kahan", "kaha", "kidhar", "where", "jo", "jis", "jisme", "jiska", "andar", "inside", "liye", "lie", "file",
        "files", "item", "items", "at", "on", "by", "how", "many", "much", "number", "can", "you", "me", "please", "sabse", "most", "hoon", "hu", "ho", "lo", "le",
        "chahiye", "dekho", "dekhna", "konse", "kaunse", "kaun-si", "un", "unka", "unki", "uska", "uski", "iska", "iski", "isme", "usme", "ek", "one", "it", "its",
        "this", "that", "these", "those", "please", "bhai", "yaar", "bro", "ghost", "ai", "check", "karke", "kr", "kro", "kro", "do", "na", "ji", "sir",
        "phone", "storage", "data", "save", "pe", "upar", "neeche", "se", "than", "about", "ka", "naam", "name", "named", "called", "wise", "per", "har",
        "usse", "isse", "unse", "ya", "or", "aur", "jinki", "jinka", "jiski", "wali", "jaise", "type", "hindi", "english", "hisaab", "hisab", "according", "basis", "order", "kram", "folderwise", "typewise", "kaunse", "konse", "batana", "bataiye", "dikhaiye", "hai?",
    )

    private val COMMAND = Regex(
        "\\b(rename|move|delete|trash|hata\\s?do|hatao|mita\\s?do|mitao|banao|bana\\s?do|create|unstar|sort|arrange|sajao|play|chalao|chala\\s?do|chalado|" +
            "kholo|khol\\s?do|open|trim|kaat|kaato|cut|compress|mute|rotate|ghumao|ghuma\\s?do|upscale|enhance|background|speed|edit|theme|language|bhasha|" +
            "volume|awaaz|awaz|daal\\s?do|dal\\s?do|bhej\\s?do|rakh\\s?do|copy\\s?kar|download\\s?kar|download\\s?karo|share\\s?kar|share\\s?karo)\\b" +
            "|\\bstar\\s+(kar|karo|kardo|kar\\s?do)\\b|^\\s*star\\s"
    )

    private val MORE = Regex("^\\s*(aur|or|more|next|baaki|baki|aage|agla|aagey|और)(\\s+(dikhao|dikha|dikhado|batao|bata|files|wale|wali|page|do|please|pls|दिखाओ))*\\s*$|^\\s*(show|load)\\s+more\\b|^\\s*next\\s+page\\b|^\\s*aur\\s+(dikhao|batao)\\b")
    private val SHOW_ALL = Regex("^\\s*(sab|saari|saare|sabhi|all|poori\\s+list|puri\\s+list|full\\s+list|show\\s+all|sab\\s+kuch)(\\s+(dikhao|dikha\\s+do|dikhado|batao|do|files|list|ek\\s+saath|please))*\\s*$|^\\s*show\\s+all\\b|^\\s*sab\\s+dikha")

    /** "aur dikhao" / "more" → the next page of the last answer. */
    fun isMore(raw: String): Boolean = MORE.containsMatchIn(normalize(raw))
    /** "sab dikhao" right after a paged answer → the whole list. */
    fun isShowAll(raw: String): Boolean = SHOW_ALL.containsMatchIn(normalize(raw))

    // ------------------------------------------------------------------ normalisation
    fun normalize(raw: String): String {
        var s = deva(raw)
        s = s.map { c -> if (c in '०'..'९') ('0' + (c - '०')) else c }.joinToString("")
        s = s.lowercase(Locale.ROOT)
        // Devanagari words → Hinglish
        s = s.split(Regex("\\s+")).joinToString(" ") { w ->
            val bare = w.trim('?', '!', '।', ',', '.', '"', '\'', '“', '”')
            DEVANAGARI[bare] ?: w
        }
        s = s.replace(Regex("[?!।,;\"“”()\\[\\]{}]"), " ").replace(Regex("['’`]"), "")
            .replace(Regex("(?<=\\d)\\s*(gb|mb|kb|tb|min|mins|minute|minutes|sec|secs|hr|hrs)\\b")) { " " + it.groupValues[1] }
            .replace(Regex("\\bsab\\s+se\\b"), "sabse")
            .replace(Regex("\\bkon\\s+si\\b|\\bkaun\\s+si\\b|\\bkoun\\s+si\\b"), "kaunsi")
            .replace(Regex("\\bkon\\s+sa\\b|\\bkaun\\s+sa\\b|\\bkoun\\s+sa\\b"), "kaunsa")
            .replace(Regex("\\bek\\s+jais[ie]\\b"), "ek-jaisi")
            .replace(Regex("\\bfull\\s+hd\\b|\\bfhd\\b"), "1080p")
            .replace(Regex("\\bultra\\s+hd\\b|\\buhd\\b"), "4k")
            .replace(Regex("\\bhow\\s+many\\b"), "count")
            .replace(Regex("\\bkis\\s+type\\b|\\bhar\\s+type\\b|\\btype\\s+wise\\b|\\bkind\\s+wise\\b|\\bcategory\\s+wise\\b|\\bkis\\s+tarah\\b"), " typewise ")
            .replace(Regex("\\bfolders?\\s+wise\\b|\\bhar\\s+folder\\b|\\beach\\s+folder\\b|\\bevery\\s+folder\\b|\\bper\\s+folder\\b|\\ball\\s+folders?\\s+(?:ka|ki|ke)\\s+size\\b"), " folderwise ")
            .replace(Regex("\\s+"), " ").trim()
        return s
    }

    /** "baadaa" → "bada": repeated letters collapsed (both sides, for matching only) */
    fun squash(s: String): String {
        val b = StringBuilder()
        for (c in s) if (b.isEmpty() || b.last() != c) b.append(c)
        return b.toString()
    }

    /** Optimal string alignment distance (typos incl. swapped letters). */
    fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    private val SQUASHED_CONCEPT: Map<String, Set<String>> = HashMap<String, MutableSet<String>>().also { m ->
        CONCEPTS.forEach { (c, words) -> words.forEach { w -> m.getOrPut(squash(w)) { HashSet() }.add(c) } }
    }

    fun conceptsOf(token: String): Set<String> {
        CONCEPT_OF[token]?.let { return it }
        val sq = squash(token)
        SQUASHED_CONCEPT[sq]?.let { return it }
        if (token.length < 4 || token.any { it.isDigit() }) return emptySet()
        val max = if (sq.length >= 7) 2 else 1
        var best: String? = null
        var bestD = Int.MAX_VALUE
        for ((w, c) in FUZZY_VOCAB) {
            if (kotlin.math.abs(w.length - sq.length) > max) continue
            val dd = distance(sq, w)
            if (dd < bestD) { bestD = dd; best = c }
        }
        return if (best != null && bestD <= max) setOf(best) else emptySet()
    }

    // ------------------------------------------------------------------ parse
    private val SIZE_RX = Regex("(\\d+(?:\\.\\d+)?)\\s?(tb|gb|mb|kb|g)\\b")
    private val DUR_RX = Regex("(\\d+(?:\\.\\d+)?)\\s?(ghante|ghanta|ghanton|hours|hour|hrs|hr|h|minutes|minute|mins|min|minat|seconds|second|secs|sec|s)\\b")
    private val RES_RX = Regex("\\b(8k|4k|2k|2160p?|1440p?|1080p?|720p?|480p?|360p?|240p?|144p?|hd|sd|qhd)\\b")
    private val TOPN_RX = Regex("\\btop\\s*(\\d{1,4})\\b|\\b(\\d{1,4})\\s+(?:sabse\\s+)?(?:bada|badi|bade|largest|biggest|chhoti|chhote|chhota|smallest|lambi|lambe|longest|nayi|naye|latest|newest|purani|purane|oldest|recent|shortest)\\b|\\b(?:last|latest|recent|pichli|pichhli|aakhri|akhri|bada|badi|bade|largest|biggest|chhoti|chhote|chhota|choti|chote|smallest|lambi|lambe|longest|nayi|naye|newest|purani|purane|oldest|shortest)\\s+(\\d{1,4})\\s+(?:files|videos|photos|uploads|items|pics|images|docs|songs|movies|pdfs|file|video|photo)\\b")
    private val NUMWORD = mapOf("two" to "2", "three" to "3", "teen" to "3", "four" to "4", "chaar" to "4", "char" to "4", "five" to "5", "paanch" to "5", "panch" to "5",
        "six" to "6", "chhe" to "6", "seven" to "7", "saat" to "7", "eight" to "8", "aath" to "8", "nine" to "9", "nau" to "9", "ten" to "10", "das" to "10", "twenty" to "20", "bees" to "20")

    /**
     * Strict parse: returns a query only when the text clearly asks about drive data, and null for commands
     * (rename/move/delete/edit/settings/play — [IntentParser] handles those) and app how-tos.
     */
    fun parse(raw: String, folderNames: List<String> = emptyList(), now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): DataQuery? {
        if (GhostAiPrompt.isGeneralExplanation(raw)) return null
        val s = normalize(raw)
        if (s.isBlank()) return null
        if (COMMAND.containsMatchIn(s)) return null
        return build(s, folderNames, now, zone, loose = false)
    }

    /** Loose parse for anything the strict parser and the command parser did not take: name search on the remaining words. */
    fun parseLoose(raw: String, folderNames: List<String> = emptyList(), now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): DataQuery? {
        if (GhostAiPrompt.isGeneralExplanation(raw)) return null
        val s = normalize(raw)
        if (s.isBlank()) return null
        return build(s, folderNames, now, zone, loose = true)
    }

    /** A command target like "sabse badi video" (for play / delete / move / edit) → the data query that picks it. */
    fun parseTarget(target: String, folderNames: List<String> = emptyList(), now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): DataQuery? {
        if (GhostAiPrompt.isGeneralExplanation(target)) return null
        val s = normalize(target)
        val q = build(s, folderNames, now, zone, loose = false) ?: return null
        return if (q.op == QOp.TOP || q.op == QOp.LIST && (q.sort != null || q.fromMs != null)) q else null
    }

    private data class FolderHit(val name: String, val start: Int, val end: Int)

    private fun build(s0: String, folderNames: List<String>, now: Long, zone: TimeZone, loose: Boolean): DataQuery? {
        var s = " $s0 "
        // number words → digits ("top five")
        NUMWORD.forEach { (w, d) -> s = s.replace(Regex("(?<=\\btop )$w\\b|\\b$w(?= (sabse|bad|lamb|chhot|latest|newest|biggest|largest|longest))"), d) }

        // ---- folder mention
        var folder: String? = null
        val conceptNames = setOf("VIDEO", "IMAGE", "AUDIO", "DOCS", "PDF", "ARCHIVE", "APK", "FILE", "FOLDER", "STAR")
        val sortedFolders = folderNames.filter { it.isNotBlank() }.sortedByDescending { it.length }
        for (fname in sortedFolders) {
            val fn = normalize(fname)
            if (fn.isBlank()) continue
            val variants = listOf(fn, fn.removeSuffix("s"), fn + "s").distinct().filter { it.length >= 2 }
            for (v in variants) {
                val rx = Regex("(?<![\\p{L}\\d])" + Regex.escape(v) + "(?![\\p{L}\\d])")
                val m = rx.find(s) ?: continue
                val isConceptWord = fn.split(" ").size == 1 && conceptsOf(fn).any { it in conceptNames }
                val after = s.substring(m.range.last + 1).trimStart()
                val before = s.substring(0, m.range.first).trimEnd()
                val anchored = Regex("^(folder|folders|foldar|fodar|dir|directory|me |mein|main |mai |mei |ke andar|andar|ka |ki |ke |wale folder|wala folder|wali folder)").containsMatchIn(after + " ") ||
                    before.endsWith("folder") || before.endsWith(" in")
                if (isConceptWord && !anchored) continue
                folder = fname
                s = s.replaceRange(m.range, " ")
                break
            }
            if (folder != null) break
        }
        // "X folder" / "folder X" with X not a known folder
        if (folder == null) {
            val m = Regex("\\b([\\p{L}\\d_\\-]+(?:\\s[\\p{L}\\d_\\-]+)?)\\s+(?:folder|foldar|fodar|dir)\\b").find(s)
            if (m != null) {
                val cand = m.groupValues[1].split(" ").filter { w -> w !in STOP && conceptsOf(w).none { it in setOf("SUPER", "BIG", "SMALL", "LIST", "ALL", "EMPTY", "COUNT", "SIZEW", "TREE", "THISW", "NEW", "OLD", "LONG", "SHORT", "DETAILS", "LASTW", "STAR", "DUP", "FILE", "FOLDER") } }
                if (cand.isNotEmpty() && cand.size == m.groupValues[1].split(" ").size && cand.none { it == "folderwise" || it == "typewise" }) {
                    folder = cand.joinToString(" ")
                    s = s.replaceRange(m.groups[1]!!.range, " ")
                }
            }
        }

        // ---- sizes
        var minSize: Long? = null
        var maxSize: Long? = null
        val sizes = SIZE_RX.findAll(s).toList()
        fun bytes(m: MatchResult): Long {
            val v = m.groupValues[1].toDouble()
            val mul = when (m.groupValues[2]) { "tb" -> 1L shl 40; "gb", "g" -> 1L shl 30; "mb", "m" -> 1L shl 20; else -> 1L shl 10 }
            return (v * mul).toLong()
        }
        fun dirAround(r: IntRange): Int { // +1 above, -1 below, 0 unknown
            val before = s.substring(0, r.first).trim().split(" ").takeLast(3)
            val after = s.substring(r.last + 1).trim().split(" ").take(3)
            val near = before + after
            val above = near.any { w -> conceptsOf(w).let { "ABOVE" in it || "BIG" in it || "LONG" in it } } || s.substring(r.last + 1).startsWith("+")
            val below = near.any { w -> conceptsOf(w).let { "BELOW" in it || "SMALL" in it || "SHORT" in it } }
            return when { above && !below -> 1; below && !above -> -1; below && above -> if (after.any { conceptsOf(it).let { c -> "BELOW" in c || "SMALL" in c || "SHORT" in c } }) -1 else 1; else -> 0 }
        }
        val between = Regex("\\b(beech|between|bich|ke\\s+beech)\\b").containsMatchIn(s)
        if (sizes.size >= 2 && between) {
            val a = bytes(sizes[0]); val b = bytes(sizes[1]); minSize = minOf(a, b); maxSize = maxOf(a, b)
        } else for (m in sizes) {
            when (dirAround(m.range)) { -1 -> maxSize = bytes(m); else -> minSize = bytes(m) }
        }
        sizes.reversed().forEach { m -> s = s.replaceRange(m.range, " ") }

        // ---- durations ("10 min se lambi")
        var minDur: Int? = null
        var maxDur: Int? = null
        val durs = DUR_RX.findAll(s).toList()
        for (m in durs) {
            val v = m.groupValues[1].toDouble()
            val u = m.groupValues[2]
            val sec = when { u.startsWith("gh") || u.startsWith("h") -> v * 3600; u.startsWith("min") || u == "minat" -> v * 60; else -> v }.toInt()
            when (dirAround(m.range)) { -1 -> maxDur = sec; else -> minDur = sec }
        }
        durs.reversed().forEach { m -> s = s.replaceRange(m.range, " ") }

        // ---- top N
        var limit: Int? = null
        TOPN_RX.find(s)?.let { m ->
            limit = (m.groupValues[1].ifBlank { m.groupValues[2] }.ifBlank { m.groupValues[3] }).toIntOrNull()
            val g = m.groups[1] ?: m.groups[2] ?: m.groups[3]
            if (g != null) s = s.replaceRange(g.range, " ")
        }

        // ---- resolution
        var minRes: Int? = null
        var maxRes: Int? = null
        var resLabel: String? = null
        RES_RX.find(s)?.let { m ->
            val t = m.groupValues[1]
            val orAbove = Regex("\\b(ya|or|aur|and)?\\s*(upar|above|usse\\s+upar|zyada|plus|higher|more)\\b").containsMatchIn(s.substring(m.range.last + 1).take(30)) || s.substring(m.range.last + 1).startsWith("+")
            val (lo, hi, label) = when {
                t == "8k" -> Triple(4320, null, "4320p+")
                t == "4k" || t.startsWith("2160") -> Triple(2160, null, "2160p+")
                t == "2k" || t.startsWith("1440") || t == "qhd" -> Triple(1440, 2160, "1440p")
                t.startsWith("1080") -> Triple(1080, 1440, "1080p")
                t.startsWith("720") -> Triple(720, 1080, "720p")
                t == "hd" -> Triple(720, null, "HD (720p+)")
                t.startsWith("480") -> Triple(480, 720, "480p")
                t.startsWith("360") -> Triple(360, 480, "360p")
                t.startsWith("240") -> Triple(240, 360, "240p")
                t.startsWith("144") -> Triple(1, 240, "144p")
                t == "sd" -> Triple(1, 720, "SD (<720p)")
                else -> Triple(null, null, null)
            }
            minRes = lo; maxRes = if (orAbove) null else hi; resLabel = if (orAbove && label != null) "$label+" else label
            s = s.replaceRange(m.range, " ")
        }

        // ---- exts
        val exts = Regex("\\b(mp4|mkv|mov|avi|webm|3gp|jpg|jpeg|png|webp|heic|gif|pdf|docx?|xlsx?|pptx?|txt|zip|rar|7z|apk|mp3|m4a|wav|flac|ogg|opus|srt)\\b")
            .findAll(s).map { it.value }.filter { it != "pdf" }.toList()
        exts.forEach { e -> s = s.replace(Regex("\\b$e\\b"), " ") }

        // ---- tokens → concepts
        val tokens = s.split(" ").filter { it.isNotBlank() }
        val concepts = HashMap<String, Int>()
        val leftovers = ArrayList<String>()
        val plural = tokens.any { it in setOf("files", "videos", "photos", "pics", "images", "docs", "documents", "songs", "pdfs", "items", "movies", "clips", "uploads", "reels", "vids", "audios", "fotos", "pictures", "chize", "cheeze", "folders") }
        for (tk in tokens) {
            val cs = if (tk in STOP && tk !in setOf("kitna", "kitni", "kitne", "total", "sabse", "most", "many", "sab", "saari", "sare", "saare", "sari", "sabhi", "all", "har",
                    "kya", "kaun", "kaunsi", "kaunsa", "konsi", "konsa", "kon", "koun", "kounsi", "dikhao", "dikha", "dikhado", "batao", "bata", "btao", "bta", "list", "show", "find", "search", "dhundo", "dhoondo",
                    "upar", "neeche", "is", "this", "number", "data", "file", "files", "item", "items", "storage", "andar", "inside", "kahan", "kaha", "where", "how")) emptySet() else conceptsOf(tk)
            if (cs.isEmpty()) { if (tk !in STOP && tk.length >= 2 && !tk.all { it.isDigit() || it == '.' }) leftovers.add(tk) }
            cs.forEach { concepts[it] = (concepts[it] ?: 0) + 1 }
        }
        fun has(c: String) = (concepts[c] ?: 0) > 0

        // ---- kinds
        val kinds = LinkedHashSet<String>()
        if (has("VIDEO")) kinds.add("VIDEO")
        if (has("IMAGE")) kinds.add("IMAGE")
        if (has("AUDIO")) kinds.add("AUDIO")
        if (has("PDF")) kinds.add("PDF")
        if (has("DOCS")) kinds.addAll(listOf("PDF", "DOC", "TEXT", "SHEET", "SLIDES"))
        if (has("ARCHIVE")) kinds.add("ARCHIVE")
        if (has("APK")) kinds.add("APK")

        // ---- time
        var from: Long? = null
        var to: Long? = null
        var tlabel: String? = null
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        fun startOfDay(daysAgo: Int): Long = (cal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -daysAgo); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val lastN = Regex("\\b(?:pichle|pichhle|last|past|previous|guzre)\\s+(\\d{1,4})\\s+(din|days?|hafte|weeks?|mahine|months?)\\b").find(s0)
            ?: Regex("\\b(\\d{1,4})\\s+(din|days?|hafte|weeks?|mahine|months?)\\s+(?:mein|me|main|se|ke andar|in)\\b").find(s0)
        val nAgo = Regex("\\b(\\d{1,4})\\s+(din|days?)\\s+(?:pehle|pahle|ago|purani|purana)\\b").find(s0)
        val explicitYear = Regex("\\b(20\\d\\d)\\b").find(s0)?.value?.toInt()
        val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
        val monthHit = Regex("\\b(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec|जनवरी|फरवरी|मार्च|अप्रैल|मई|जून|जुलाई|अगस्त|सितंबर|अक्टूबर|नवंबर|दिसंबर)\\b").find(s0)
        val hiMonths = listOf("जनवरी", "फरवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर")
        when {
            nAgo != null -> { val n = nAgo.groupValues[1].toInt(); from = startOfDay(n); to = startOfDay(n - 1); tlabel = "$n days ago" }
            lastN != null -> {
                val n = lastN.groupValues[1].toInt()
                val unit = lastN.groupValues[2]
                val days = when { unit.startsWith("h") || unit.startsWith("w") -> n * 7; unit.startsWith("m") -> n * 30; else -> n }
                from = startOfDay(days - 1); to = null; tlabel = "last $n ${if (days == n) "days" else if (unit.startsWith("h") || unit.startsWith("w")) "weeks" else "months"}"
            }
            has("TODAY") -> { from = startOfDay(0); tlabel = "today" }
            has("DAYBEFORE") -> { from = startOfDay(2); to = startOfDay(1); tlabel = "day before yesterday" }
            has("YESTERDAY") && !Regex("\\bkal\\s+(?:ko\\s+)?(?:karna|karunga|dekh|tak)\\b").containsMatchIn(s0) -> { from = startOfDay(1); to = startOfDay(0); tlabel = "yesterday" }
            has("WEEK") -> {
                if (has("LASTW")) {
                    val c = (cal.clone() as Calendar); c.firstDayOfWeek = Calendar.MONDAY
                    c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
                    if (c.timeInMillis > now) c.add(Calendar.DAY_OF_YEAR, -7)
                    to = c.timeInMillis; c.add(Calendar.DAY_OF_YEAR, -7); from = c.timeInMillis; tlabel = "last week"
                } else {
                    val c = (cal.clone() as Calendar); c.firstDayOfWeek = Calendar.MONDAY
                    c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
                    if (c.timeInMillis > now) c.add(Calendar.DAY_OF_YEAR, -7)
                    from = c.timeInMillis; tlabel = "this week"
                }
            }
            has("MONTH") -> {
                val c = (cal.clone() as Calendar); c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
                if (has("LASTW")) { to = c.timeInMillis; c.add(Calendar.MONTH, -1); from = c.timeInMillis; tlabel = "last month" } else { from = c.timeInMillis; tlabel = "this month" }
            }
            monthHit != null -> {
                val w = monthHit.value
                val idx = hiMonths.indexOf(w).takeIf { it >= 0 } ?: months.indexOf(w.take(3))
                if (idx >= 0) {
                    val c = (cal.clone() as Calendar)
                    val yr = explicitYear ?: c.get(Calendar.YEAR).let { y -> if (idx > c.get(Calendar.MONTH)) y - 1 else y }
                    c.set(yr, idx, 1, 0, 0, 0); c.set(Calendar.MILLISECOND, 0)
                    from = c.timeInMillis; c.add(Calendar.MONTH, 1); to = c.timeInMillis; tlabel = "${months[idx].replaceFirstChar { it.uppercase() }} $yr"
                }
            }
            explicitYear != null && sizes.isEmpty() -> {
                val c = (cal.clone() as Calendar); c.set(explicitYear, 0, 1, 0, 0, 0); c.set(Calendar.MILLISECOND, 0)
                from = c.timeInMillis; c.add(Calendar.YEAR, 1); to = c.timeInMillis; tlabel = "$explicitYear"
            }
            has("YEAR") && (has("THISW") || has("LASTW")) -> {
                val c = (cal.clone() as Calendar); c.set(Calendar.DAY_OF_YEAR, 1); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
                if (has("LASTW")) { to = c.timeInMillis; c.add(Calendar.YEAR, -1); from = c.timeInMillis; tlabel = "last year" } else { from = c.timeInMillis; tlabel = "this year" }
            }
        }
        // a month/year word that was a time phrase is not a name to search for
        if (tlabel != null) leftovers.removeAll { it.matches(Regex("20\\d\\d|\\d+")) || it in setOf("january", "february", "march", "april", "june", "july", "august", "september", "october", "november", "december", "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "pehle", "pahle", "ago") }

        // ---- orientation
        val orientation = when { has("PORTRAIT") -> "portrait"; has("LANDSCAPE") -> "landscape"; has("SQUARE") -> "square"; else -> null }

        val superl = has("SUPER") || limit != null || tokens.any { it.endsWith("est") && conceptsOf(it).any { c -> c in setOf("BIG", "SMALL", "LONG", "SHORT", "NEW", "OLD") } }
        val big = has("BIG") && minSize == null
        val small = has("SMALL") && maxSize == null
        val long = has("LONG") && minDur == null
        val short = has("SHORT") && maxDur == null
        val isNew = has("NEW")
        val isOld = has("OLD") && !(has("FILE") && tokens.contains("first") && !superl)
        val folderwise0 = s0.contains("folderwise")
        val folderWord = has("FOLDER") || folderwise0
        val fileish = has("FILE") || kinds.isNotEmpty()
        val count = has("COUNT") || tokens.contains("count")
        val sizeWord = has("SIZEW")
        val list = has("LIST") || has("ALL")
        val all = Regex("\\bshow\\s+all\\b|\\bsab\\s+(ek\\s+saath|ek\\s+sath)\\b|\\b(poori|puri|full|complete)\\s+list\\b|\\bbina\\s+page\\b|\\bwithout\\s+pag").containsMatchIn(s0) && limit == null
        val thisRef = Regex("\\b(is|iss|this|isko|iska|iski|ye|yeh|isme|ismein|in|inme|inmein|inko|these|un|unme|us|usme)\\b").containsMatchIn(s0)
        val contentAsk = Regex("\\b(me|mein|main|mai|mei|andar|inside|in)\\s+(kya|what)\\b|\\bkya\\s+(hai|h|he)\\s+(is|iss|ye|yeh|us)\\s+(video|photo|clip|pic|image)\\b|\\bwhat'?s?\\s+(is\\s+)?in\\b|\\bwhat\\s+is\\s+(in|inside)\\b|\\bkis\\s+(baare|bare)\\b|\\babout\\b").containsMatchIn(s0)
        val howTo = has("HOWTO") && !Regex("\\bhow\\s+(many|much|big|long|old)\\b").containsMatchIn(s0)
        val details = has("DETAILS") || Regex("\\b(kitni|kitna|kitne)\\s+(lambi|lamba|badi|bada|der|time)\\s+(hai|h|he)\\b|\\bresolution\\s+(kya|kitna|kitni)\\b|\\bduration\\s+(kya|kitna|kitni)\\b|\\bkab\\s+(upload|dala|daala|dali|daali)\\b").containsMatchIn(s0) && (thisRef || leftovers.isNotEmpty() || !fileish)
        val typewise = s0.contains("typewise")
        val folderwise = s0.contains("folderwise")

        val hasFilter = kinds.isNotEmpty() || exts.isNotEmpty() || from != null || to != null || minSize != null || maxSize != null || minDur != null ||
            maxDur != null || minRes != null || maxRes != null || orientation != null || has("STAR") || folder != null

        var q = DataQuery(
            kinds = kinds.toList(), exts = exts, folder = folder, fromMs = from, toMs = to, timeLabel = tlabel,
            minSize = minSize, maxSize = maxSize, minDur = minDur, maxDur = maxDur, minRes = minRes, maxRes = maxRes, resLabel = resLabel,
            orientation = orientation, starred = has("STAR"), all = all, loose = loose,
        )
        // "video kaise download kare" is a how-to, not a list of videos: only real data constraints keep it a data question
        val strongFilter = from != null || to != null || minSize != null || maxSize != null || minDur != null || maxDur != null || minRes != null || maxRes != null || has("STAR") || folder != null
        if (howTo && !superl && !strongFilter && !has("COUNT")) return null

        val sortKind: Pair<QSort, Boolean>? = when {
            long -> QSort.DURATION to true
            short -> QSort.DURATION to false
            big && !(folderWord && !fileish && folder == null) -> QSort.SIZE to true
            small && !(folderWord && !fileish && folder == null) -> QSort.SIZE to false
            isNew -> QSort.DATE to true
            isOld -> QSort.DATE to false
            Regex("\\b(size|jagah)\\s+(ke\\s+)?(hisaab|hisab|according|wise|order)|\\bby\\s+size\\b").containsMatchIn(s0) -> QSort.SIZE to !small
            Regex("\\b(duration|length|lambai)\\s+(ke\\s+)?(hisaab|hisab|according|wise|order)|\\bby\\s+(duration|length)\\b").containsMatchIn(s0) -> QSort.DURATION to !short
            Regex("\\b(date|tarikh|time)\\s+(ke\\s+)?(hisaab|hisab|according|wise|order)|\\bby\\s+date\\b").containsMatchIn(s0) -> QSort.DATE to !isOld
            Regex("\\b(best|highest|sabse\\s+achhi|sabse\\s+zyada)\\s+(quality|resolution)\\b|\\bquality\\s+(sabse|best)\\b|\\bresolution\\s+(sabse|highest)\\b").containsMatchIn(s0) -> QSort.RESOLUTION to true
            else -> null
        }
        val sortKind2 = sortKind ?: if (limit != null) QSort.DATE to true else null
        val durKinds = if (sortKind2?.first == QSort.DURATION && kinds.isEmpty()) listOf("VIDEO") else q.kinds
        q = q.copy(kinds = durKinds)

        // ---- choose the operation
        when {
            has("DUP") && (fileish || has("FILE") || tokens.any { it == "duplicate" || it == "duplicates" }) && !has("EMPTY") ->
                return q.copy(op = QOp.DUPLICATES, words = leftovers.filter { conceptsOf(it).isEmpty() })
            has("EMPTY") && (folderWord || tokens.isEmpty()) -> return q.copy(op = QOp.EMPTY_FOLDERS)
            (has("TREE") && (folderWord || tokens.size <= 3)) || (folderWord && !fileish && folder == null && (list || has("ALL")) && !big && !small && !count && !sizeWord) ->
                return q.copy(op = QOp.TREE)
            folderWord && folder == null && !fileish && (big || small || folderwise || sizeWord && (list || superl) || count && sizeWord) ->
                return q.copy(op = QOp.FOLDER_RANK, desc = !small)
            folderwise && folder == null -> return q.copy(op = QOp.FOLDER_RANK)
            folderWord && folder == null && count && !fileish -> return q.copy(op = QOp.TREE)
            typewise || (sizeWord && !hasFilter && !superl && !big && !small && (count || list)) -> return q.copy(op = QOp.OVERVIEW)
            contentAsk && (thisRef || (kinds.isNotEmpty() && leftovers.isNotEmpty())) && folder == null && !folderWord && sortKind2 == null ->
                return q.copy(op = QOp.CONTENT, target = if (thisRef && leftovers.isEmpty()) "this" else leftovers.joinToString(" ").ifBlank { "this" })
            details && sortKind2 == null && folder == null ->
                return q.copy(op = QOp.DETAILS, target = if (leftovers.isEmpty()) "this" else leftovers.joinToString(" "))
            sortKind2 != null -> {
                val singular = superl && limit == null && !plural
                val lim = limit ?: if (singular) 1 else null
                val also = sortKind2.first == QSort.SIZE && singular && (kinds == listOf("VIDEO"))
                return q.copy(op = if (lim != null) QOp.TOP else QOp.LIST, sort = sortKind2.first, desc = sortKind2.second, limit = lim,
                    alsoDuration = also, words = leftovers.filter { it !in STOP })
            }
            count || (sizeWord && hasFilter) -> return q.copy(op = QOp.COUNT, sort = QSort.SIZE, desc = true, words = leftovers)
            folder != null && !hasFilterExceptFolder(q) && leftovers.isEmpty() -> return q.copy(op = QOp.FOLDER_CONTENTS)
            hasFilter -> return q.copy(op = QOp.LIST, sort = when {
                q.minSize != null || q.maxSize != null -> QSort.SIZE
                q.minDur != null || q.maxDur != null -> QSort.DURATION
                q.minRes != null -> QSort.RESOLUTION
                else -> QSort.DATE
            }, desc = q.maxSize == null && q.maxDur == null, words = leftovers)
            (has("UPLOAD") || list) && (has("FILE") || tokens.any { it == "upload" || it == "uploads" }) && leftovers.isEmpty() ->
                return q.copy(op = QOp.LIST, sort = QSort.DATE, desc = true, all = q.all)
            loose && leftovers.isNotEmpty() -> return q.copy(op = QOp.LIST, sort = QSort.DATE, desc = true, words = leftovers)
            !loose && leftovers.isNotEmpty() && Regex("\\b(dikhao|dikha\\s+do|search|find|dhundo|dhoondo|khojo|show|list|wali|wale|wala|naam)\\b").containsMatchIn(s0) && !howTo ->
                return q.copy(op = QOp.LIST, sort = QSort.DATE, desc = true, words = leftovers)
            else -> return null
        }
    }

    private fun hasFilterExceptFolder(q: DataQuery) = q.kinds.isNotEmpty() || q.exts.isNotEmpty() || q.fromMs != null || q.toMs != null || q.minSize != null ||
        q.maxSize != null || q.minDur != null || q.maxDur != null || q.minRes != null || q.maxRes != null || q.orientation != null || q.starred
}
