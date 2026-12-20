package com.ghostsensei.drive.ai

import java.util.Locale

/** Edits the AI can start by itself ("is photo ka background hata do"). */
enum class EditOp(val forImage: Boolean, val forVideo: Boolean) {
    REMOVE_BG(true, false), ENHANCE(true, false), UPSCALE_2X(true, false), UPSCALE_4X(true, false),
    ROTATE(true, true), GRAYSCALE(true, false),
    TRIM(false, true), MUTE(false, true), EXTRACT_AUDIO(false, true), COMPRESS(false, true), SPEED(false, true),
    /** v2.6: join 2+ videos in order ("merge karo", "jod do") */
    MERGE(false, true),
    OPEN_EDITOR(true, true),
}

enum class SortKey { NAME, DATE, SIZE, TYPE }

/**
 * Deterministic understanding of common drive commands in Hinglish / English / Hindi, so they are answered
 * instantly without the language model. Anything it does not recognise is [AiIntent.Chat] → model fallback.
 */
sealed interface AiIntent {
    data class Find(val query: String) : AiIntent
    data class CreateFolder(val name: String) : AiIntent
    data class Rename(val target: String, val newName: String) : AiIntent
    data class Move(val target: String, val folder: String) : AiIntent
    data class Delete(val target: String) : AiIntent
    data class Star(val target: String, val star: Boolean) : AiIntent
    /** v2.9.22: "X restore karo", "Bin se X wapas lao" */
    data class Restore(val target: String) : AiIntent
    /** v2.9.22: "X ka share link banao" */
    data class ShareLink(val target: String) : AiIntent
    data class Sort(val key: SortKey, val descending: Boolean) : AiIntent
    data object Summary : AiIntent
    data class Play(val target: String) : AiIntent
    /** [seconds]: TRIM = (start, end) in seconds when given; SPEED = factor; ROTATE = degrees. */
    data class Edit(val op: EditOp, val target: String, val a: Double? = null, val b: Double? = null) : AiIntent
    data object Help : AiIntent
    /** "How do I …" about an app feature → answered from the built-in guide ([AppGuide]). */
    data class HowTo(val topic: String?) : AiIntent
    /** Change a setting directly ("dark theme", "language Hindi", "volume 200% kar do"). */
    data class Setting(val key: String, val value: String) : AiIntent
    data class Chat(val text: String) : AiIntent
}

object IntentParser {
    /** v2.9.17: background-removal wording (en / Hinglish / Hindi) — must never be read as "delete". */
    /** v2.9.17: "Remove this photo's background", "bg hata do" — remove-word and background-word anywhere in the ask. */
    internal val BG_REMOVE_RX = Regex("(?i)(\\b(remove|erase|delete|hata|hatao|hatado|nikal|nikalo|mita|mitao)\\b.*(back\\s*ground|\\bbg\\b))|((back\\s*ground|\\bbg\\b).*\\b(remove|erase|hata|hatao|hata\\s+do|hatado|nikal|nikalo|mita|mitao)\\b)")
    internal val BG_RX = Regex("(?i)(back\\s*ground|\\bbg\\b|बैकग्राउंड|पृष्ठभूमि)")
    /** Words that point at "the current thing" (open photo/video, or the item the chat is about). */
    val THIS_WORDS = setOf("is", "isko", "iska", "iski", "ise", "this", "it", "yeh", "ye", "इस", "इसे", "इसका", "इसकी", "यह")

    private val FILLER = setOf(
        "please", "plz", "pls", "karo", "kar", "do", "de", "dena", "dijiye", "kijiye", "karna", "karde", "kardo",
        "wala", "wali", "wale", "ka", "ki", "ke", "ko", "me", "mein", "main", "se", "the", "a", "an", "my", "meri", "mera",
        "mere", "file", "files", "naam", "name", "named", "called", "folder", "to", "into", "in", "hai", "hain",
        "करो", "कर", "दो", "का", "की", "के", "को", "में", "से", "फ़ाइल", "फाइल", "फ़ोल्डर", "फोल्डर", "नाम",
    )

    fun parse(raw: String): AiIntent {
        if (GhostAiPrompt.isGeneralExplanation(raw)) return AiIntent.Chat(raw)
        val text = raw.trim()
        val norm = text.replace(Regex("[?!।]+"), " ").replace(Regex("\\s+"), " ").trim()
        val q = " " + norm.lowercase(Locale.ROOT) + " "
        if (q.isBlank()) return AiIntent.Chat(text)
        // names keep the user's own capitals: find the lower-case match back in the original text
        fun o(lower: String): String {
            val t = lower.trim()
            val i = norm.lowercase(Locale.ROOT).indexOf(t)
            return if (i >= 0 && norm.length >= i + t.length) norm.substring(i, i + t.length) else t
        }

        // how-to questions first: "How do I boost volume to 200%?" is a question, not a file search
        if (isQuestionAboutApp(q)) return AiIntent.HowTo(AppGuide.topicFor(q))
        setting(q)?.let { return it }
        edit(q, text)?.let { return it }

        // ---- create folder
        Regex("(?:make|create|new|bana[oa]?|banao|bana do)\\s+(?:a\\s+)?(?:new\\s+)?folder\\s+(?:named\\s+|called\\s+)?[\"“']?(.+?)[\"”']?\\s*$").find(q.trim())?.let {
            return AiIntent.CreateFolder(folderName(o(it.groupValues[1])))
        }
        Regex("^(?:new\\s+)?folder\\s+(?:banao|bana do|bana|create karo|create|banaiye)\\s+[\"“']?(.+?)[\"”']?\\s*$").find(q.trim())?.let {
            return AiIntent.CreateFolder(folderName(o(it.groupValues[1])))
        }
        Regex("^[\"“']?(.+?)[\"”']?\\s+(?:naam ka |name ka |नाम का )?(?:folder|फ़ोल्डर|फोल्डर)\\s+(?:banao|bana do|bana|create karo|बनाओ|बना दो)\\s*$").find(q.trim())?.let {
            return AiIntent.CreateFolder(folderName(o(it.groupValues[1])))
        }

        // ---- rename: "rename X to Y", "X ka naam Y kar do", "X को Y नाम दो"
        // v2.6: "rename karo Holiday" / "rename kar do Holiday" / "naam badlo Holiday" → the attached / current file
        Regex("^(?:rename\\s+(?:karo|kar do|kardo|kar de|kar)|naam\\s+(?:badlo|badal do|badal ke|rakho|rakh do)|नाम\\s+(?:बदलो|बदल दो|रखो))\\s+(?:to\\s+|as\\s+)?[\"“']?(.+?)[\"”']?\\s*$").find(q.trim())?.let {
            return AiIntent.Rename("this", o(it.groupValues[1]).trim('"', '“', '”', '\''))
        }
        Regex("^rename\\s+(.+?)\\s+(?:to|as)\\s+[\"“']?(.+?)[\"”']?\\s*$").find(q.trim())?.let {
            return AiIntent.Rename(clean(it.groupValues[1]), o(it.groupValues[2]).trim('"', '“', '”', '\''))
        }
        Regex("^rename\\s+(?:to|as)\\s+[\"“']?(.+?)[\"”']?\\s*$").find(q.trim())?.let {
            return AiIntent.Rename("this", o(it.groupValues[1]).trim('"', '“', '”', '\''))
        }
        Regex("^(.+?)\\s+(?:ka|का)\\s+(?:naam|name|नाम)\\s+[\"“']?(.+?)[\"”']?\\s+(?:kar do|kardo|karo|rakh do|rakho|कर दो|करो|रखो)\\s*$").find(q.trim())?.let {
            return AiIntent.Rename(clean(it.groupValues[1]), o(it.groupValues[2]).trim('"', '“', '”', '\''))
        }

        // ---- move: "move X to Y", "X ko Y folder mein daal do / move kar do"
        Regex("^move\\s+(.+?)\\s+(?:to|into|in)\\s+(.+?)(?:\\s+folder)?\\s*$").find(q.trim())?.let {
            return AiIntent.Move(clean(it.groupValues[1]), clean(o(it.groupValues[2])))
        }
        Regex("^(.+?)\\s+(?:ko|को)\\s+(.+?)\\s+(?:folder\\s+|फ़ोल्डर\\s+)?(?:mein|me|में)\\s+(?:daal do|dal do|daalo|dalo|move kar do|move karo|bhej do|rakh do|डाल दो|रख दो)\\s*$").find(q.trim())?.let {
            return AiIntent.Move(clean(it.groupValues[1]), clean(o(it.groupValues[2])))
        }

        // ---- v2.9.22 restore from the Bin: "restore X", "X restore kar do", "bin se X wapas lao"
        Regex("^(?:restore|undelete|recover)\\s+(.+?)\\s*(?:kar do|kardo|karo)?\\s*$").find(q.trim())?.let { return AiIntent.Restore(clean(it.groupValues[1].removePrefix("from bin ").removePrefix("bin se "))) }
        Regex("^(?:bin|trash|recycle bin|बिन)\\s+(?:se|me se|mein se|से)\\s+(.+?)\\s+(?:wapas|vapas|वापस)\\s*(?:lao|la do|laao|le aao|kar do|karo|लाओ|ला दो)?\\s*$").find(q.trim())?.let { return AiIntent.Restore(clean(it.groupValues[1])) }
        Regex("^(.+?)\\s+(?:ko\\s+|को\\s+)?(?:restore|wapas|vapas|वापस)\\s*(?:lao|la do|laao|le aao|kar do|kardo|karo|लाओ|ला दो)\\s*$").find(q.trim())?.let { return AiIntent.Restore(clean(it.groupValues[1])) }

        // ---- v2.9.22 share link: "X ka share link banao", "share link for X"
        Regex("^(?:share\\s+link|link)\\s+(?:of|for)\\s+(.+?)\\s*$").find(q.trim())?.let { return AiIntent.ShareLink(clean(it.groupValues[1])) }
        Regex("^(.+?)\\s+(?:ka|ki|ke|का|की)\\s+(?:share\\s+|private\\s+)?(?:link|लिंक)\\s+(?:banao|bana do|banado|do|de do|chahiye|bhejo|बनाओ|दो)\\s*$").find(q.trim())?.let { return AiIntent.ShareLink(clean(it.groupValues[1])) }

        // ---- delete (to Trash) — v2.9.17: "remove (this photo's) background" is a photo edit, never a delete
        val bgAsk = BG_RX.containsMatchIn(q)
        if (!bgAsk) Regex("^(?:delete|remove|trash)\\s+(.+?)\\s*$").find(q.trim())?.let { return AiIntent.Delete(clean(it.groupValues[1])) }
        if (!bgAsk) Regex("^(.+?)\\s+(?:ko\\s+|को\\s+)?(?:delete|hata do|hatao|mita do|trash)\\s*(?:kar do|kardo|karo)?\\s*$").find(q.trim())?.let {
            return AiIntent.Delete(clean(it.groupValues[1]))
        }
        if (!bgAsk) Regex("^(.+?)\\s+(?:को\\s+)?(?:डिलीट|हटा दो|मिटा दो)\\s*(?:कर दो|करो)?\\s*$").find(q.trim())?.let {
            return AiIntent.Delete(clean(it.groupValues[1]))
        }

        // ---- star / unstar
        Regex("^(?:unstar|un-star)\\s+(.+?)\\s*$").find(q.trim())?.let { return AiIntent.Star(clean(it.groupValues[1]), false) }
        Regex("^(?:star|favourite|favorite)\\s+(.+?)\\s*$").find(q.trim())?.let { return AiIntent.Star(clean(it.groupValues[1]), true) }
        Regex("^(.+?)\\s+(?:ko\\s+)?(?:star|favourite|favorite)\\s+(?:kar do|kardo|karo)\\s*$").find(q.trim())?.let {
            return AiIntent.Star(clean(it.groupValues[1]), true)
        }

        // ---- sort
        if (hasAny(q, " sort ", " order ", " arrange ", " sajao ", " क्रम ")) {
            val desc = hasAny(q, " desc", " ulta", " reverse", " newest", " latest", " largest", " biggest", " badi ", " bade ", " nayi ", " naye ")
            val key = when {
                hasAny(q, " size", " badi", " bade", " chhoti", " largest", " smallest", " साइज") -> SortKey.SIZE
                hasAny(q, " date", " time", " nayi", " naye", " purani", " newest", " oldest", " latest", " तारीख") -> SortKey.DATE
                hasAny(q, " type", " kind", " प्रकार") -> SortKey.TYPE
                else -> SortKey.NAME
            }
            return AiIntent.Sort(key, desc)
        }

        // ---- summary of what's where
        if (hasAny(q, " kya kahan", " kya kaha ", " what's where", " whats where", " what is where", " summary", " summarise",
                " summarize", " overview", " storage kitna", " kitni files", " how many files", " सारांश", " क्या कहाँ")) return AiIntent.Summary

        // ---- play / open
        Regex("^(?:play|open|chalao|chala do|kholo|khol do|चलाओ|खोलो)\\s+(.+?)\\s*$").find(q.trim())?.let { return AiIntent.Play(clean(it.groupValues[1])) }
        Regex("^(.+?)\\s+(?:chala do|chalao|play karo|play kar do|khol do|kholo|open karo|चला दो|खोलो)\\s*$").find(q.trim())?.let {
            return AiIntent.Play(clean(it.groupValues[1]))
        }

        // ---- help
        if (hasAny(q, " help ", " madad ", " मदद ", " what can you do", " kya kya kar sakte", " kya kar sakte ho", " तुम क्या कर सकते")) return AiIntent.Help

        // ---- find
        Regex("^(?:find|search|show|dhundo|dhoondo|dikhao|dikha do|खोजो|दिखाओ)\\s+(?:me\\s+|mujhe\\s+)?(.+?)\\s*$").find(q.trim())?.let {
            return AiIntent.Find(clean(it.groupValues[1]))
        }
        Regex("^(.+?)\\s+(?:kahan|kaha|kidhar|कहाँ|कहां)\\s*(?:hai|hain|he|रखी|है)?.*$").find(q.trim())?.let {
            return AiIntent.Find(clean(it.groupValues[1]))
        }
        Regex("^(.+?)\\s+(?:dikhao|dikha do|dhundo|dhoondo|search karo|find karo|दिखाओ|खोजो)\\s*$").find(q.trim())?.let {
            return AiIntent.Find(clean(it.groupValues[1]))
        }
        Regex("^where(?:'s| is| are)\\s+(?:my\\s+)?(.+?)\\s*$").find(q.trim())?.let { return AiIntent.Find(clean(it.groupValues[1])) }
        if (hasAny(q, " sabse badi", " largest", " biggest", " recent", " kal ki", " aaj ki", " pdfs ", " videos ", " photos ")) {
            return AiIntent.Find(clean(q))
        }
        // a bare feature name ("subtitles", "pip") → the guide
        AppGuide.topicFor(q)?.let { if (q.trim().split(" ").size <= 3) return AiIntent.HowTo(it) }
        return AiIntent.Chat(text)
    }

    private val QUESTION = listOf(
        " kaise ", " kese ", " kaisa ", " how do i ", " how can i ", " how to ", " how does ", " kya hai ", " what is ", " what does ",
        " kahan milega", " kaha milega", " where can i find", " where is the setting", " can i ", " kya main ", " kya mai ",
        " कैसे ", " क्या है ", " कहाँ मिलेगा",
    )

    private fun isQuestionAboutApp(q: String): Boolean {
        if (!hasAny(q, *QUESTION.toTypedArray())) return false
        // "aadhar card kahan hai" is a file search; "volume kaise badhaye" is a how-to
        return AppGuide.topicFor(q) != null || hasAny(q, " app ", " ghost drive", " feature", " setting")
    }

    private fun setting(q: String): AiIntent.Setting? {
        val act = hasAny(q, " kar do", " kardo", " karo", " set ", " switch", " change", " laga do", " lagao", " on ", " off ", " chalu", " band ",
            " enable", " disable", " turn ", " कर दो", " करो", " चालू", " बंद ")
        return when {
            hasAny(q, " dark theme", " dark mode", " theme dark", " डार्क") && act || q.trim() == "dark mode" || q.trim() == "dark theme" -> AiIntent.Setting("theme", "DARK")
            hasAny(q, " light theme", " light mode", " theme light", " लाइट") && act || q.trim() == "light mode" -> AiIntent.Setting("theme", "LIGHT")
            hasAny(q, " system theme", " theme system", " auto theme") -> AiIntent.Setting("theme", "SYSTEM")
            hasAny(q, " language", " bhasha", " भाषा", " lang ") && hasAny(q, " hindi", " हिंदी") && !hasAny(q, "hinglish") -> AiIntent.Setting("lang", "HINDI")
            hasAny(q, " language", " bhasha", " भाषा", " lang ") && hasAny(q, " english", " इंग्लिश", " अंग्रेज़ी") -> AiIntent.Setting("lang", "ENGLISH")
            hasAny(q, " language", " bhasha", " भाषा", " lang ") && hasAny(q, " hinglish") -> AiIntent.Setting("lang", "HINGLISH")
            hasAny(q, " volume", " awaaz", " awaz", " आवाज़") && act -> {
                val pct = Regex("(\\d{1,3})\\s*%").find(q)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("(\\d{2,3})").find(q)?.value?.toIntOrNull()
                if (pct != null) AiIntent.Setting("volume", pct.coerceIn(0, 200).toString()) else null
            }
            else -> null
        }
    }

    private fun edit(q: String, original: String): AiIntent.Edit? {
        val target = { wordsToStrip: List<String> -> targetPhrase(q, wordsToStrip) }
        return when {
            hasAny(q, "background hata", "background remove", "remove background", "remove the background", "bg remove", "remove bg",
                "background nikal", "background mita", "बैकग्राउंड हटा", "पृष्ठभूमि हटा") || BG_REMOVE_RX.containsMatchIn(q) ->
                AiIntent.Edit(EditOp.REMOVE_BG, target(listOf("background", "bg", "hata", "hatao", "remove", "nikal", "mita", "बैकग्राउंड", "हटा", "पृष्ठभूमि")))
            hasAny(q, "upscale", "hd kar", "hd bana", "resolution badha", "4x", "2x bada", "badi kar", "sharp kar") && !hasAny(q, " speed", " fast") -> {
                val four = hasAny(q, "4x", "x4", "4 guna", "4 times")
                AiIntent.Edit(if (four) EditOp.UPSCALE_4X else EditOp.UPSCALE_2X, target(listOf("upscale", "hd", "bana", "resolution", "badha", "4x", "x4", "2x", "x2", "sharp", "badi", "bada")))
            }
            hasAny(q, "enhance", "auto fix", "autofix", "behtar bana", "achha bana", "acchi bana", "sudhaar", "बेहतर बना") ->
                AiIntent.Edit(EditOp.ENHANCE, target(listOf("enhance", "auto", "fix", "autofix", "behtar", "achha", "acchi", "bana", "sudhaar")))
            hasAny(q, "black and white", "black & white", "b&w", "grayscale", "greyscale", "black white") ->
                AiIntent.Edit(EditOp.GRAYSCALE, target(listOf("black", "and", "white", "&", "b&w", "grayscale", "greyscale", "bana")))
            hasAny(q, "rotate", "ghuma", "घुमा") -> {
                val deg = Regex("(90|180|270)").find(q)?.value?.toDouble() ?: 90.0
                AiIntent.Edit(EditOp.ROTATE, target(listOf("rotate", "ghuma", "ghumao", "घुमाओ", "घुमा", "90", "180", "270", "degree", "degrees")), deg)
            }
            hasAny(q, " mute", "awaaz hata", "awaz hata", "sound hata", "audio hata", "aawaz hata", "remove audio", "remove sound", "आवाज़ हटा", "आवाज हटा") ->
                AiIntent.Edit(EditOp.MUTE, target(listOf("mute", "awaaz", "awaz", "aawaz", "sound", "audio", "hata", "remove", "आवाज़", "आवाज", "हटा")))
            hasAny(q, "extract audio", "audio nikal", "mp3 bana", "gaana nikal", "audio alag", "sirf audio", "only audio", "ऑडियो निकाल") ->
                AiIntent.Edit(EditOp.EXTRACT_AUDIO, target(listOf("extract", "audio", "nikal", "nikalo", "mp3", "bana", "gaana", "alag", "sirf", "only", "ऑडियो", "निकालो", "निकाल")))
            hasAny(q, "compress", "size kam", "chhota kar", "chota kar", "kam size", "साइज कम", "छोटा कर") ->
                AiIntent.Edit(EditOp.COMPRESS, target(listOf("compress", "size", "kam", "chhota", "chota", "kar", "साइज", "कम", "छोटा")))
            hasAny(q, " speed", "fast kar", "slow kar", "slow motion", "tez kar", "dheema") -> {
                val f = Regex("(\\d+(?:\\.\\d+)?)\\s*x").find(q)?.groupValues?.get(1)?.toDoubleOrNull()
                    ?: if (hasAny(q, "slow", "dheema")) 0.5 else 2.0
                AiIntent.Edit(EditOp.SPEED, target(listOf("speed", "fast", "slow", "motion", "tez", "dheema", "kar", "x")), f.coerceIn(0.25, 4.0))
            }
            hasAny(q, " trim", " cut ", " kaat", " kat do", " काट") -> {
                val times = Regex("(\\d{1,2}:\\d{2}(?::\\d{2})?|\\d+(?:\\.\\d+)?)\\s*(min|mins|minute|minutes|मिनट|s|sec|secs|second|seconds|सेकंड)?").findAll(q)
                    .mapNotNull { m -> parseTime(m.groupValues[1])?.let { v -> if (m.groupValues[2].startsWith("min") || m.groupValues[2] == "मिनट") v * 60 else v } }.toList()
                val firstN = hasAny(q, "pehle", "pahle", "first", "shuru", "starting", "पहले")
                val lastN = hasAny(q, "aakhri", "akhiri", "last", "end ke", "आखिरी")
                val upTo = hasAny(q, " tak", " until", " till", " up to", " upto", " तक")
                val (a, b) = when {
                    times.size >= 2 -> times[0] to times[1]                       // keep a..b
                    times.size == 1 && firstN -> times[0] to null                // drop the first N s
                    times.size == 1 && lastN -> null to -times[0]                // drop the last N s
                    times.size == 1 && upTo -> 0.0 to times[0]                   // keep 0..N
                    else -> null to null
                }
                AiIntent.Edit(EditOp.TRIM, target(listOf("trim", "cut", "kaat", "kaato", "kat", "pehle", "pahle", "first", "last", "aakhri", "akhiri",
                    "second", "seconds", "sec", "s", "to", "se", "tak", "shuru", "end", "min", "mins", "minute", "minutes", "until", "till", "upto", "up", "काटो", "काट", "पहले", "आखिरी", "सेकंड", "मिनट", "तक")), a, b)
            }
            hasAny(q, "merge", "jod do", " jodo", "jod de", "jod ke", "combine", "join kar", "join karo", "join them", "ek saath jod", "mila do", " milao",
                "जोड़ दो", "जोड़ो", "जोड दो", "जोडो", "मिला दो") && !hasAny(q, " folder", " फ़ोल्डर", " फोल्डर", " playlist") ->
                AiIntent.Edit(EditOp.MERGE, target(listOf("merge", "jod", "jodo", "combine", "join", "them", "mila", "milao", "ek", "saath", "videos", "clips", "dono", "sab", "saari",
                    "जोड़", "जोड़ो", "जोड", "जोडो", "मिला")))
            hasAny(q, " edit ", "edit karo", "edit kar", "editor") -> AiIntent.Edit(EditOp.OPEN_EDITOR, target(listOf("edit", "editor", "karo", "kar", "open", "kholo")))
            else -> null
        }?.let { if (it.target.isBlank()) it.copy(target = "this") else it }
    }

    /** "1:20" → 80.0, "1:02:03" → 3723.0, "15" → 15.0 */
    fun parseTime(s: String): Double? {
        val parts = s.split(":").map { it.toDoubleOrNull() ?: return null }
        return when (parts.size) {
            1 -> parts[0]
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    private fun targetPhrase(q: String, opWords: List<String>): String {
        val drop = opWords.toSet() + FILLER + setOf("photo", "pic", "picture", "image", "video", "clip", "फ़ोटो", "फोटो", "वीडियो", "and", "aur")
        val words = q.trim().split(" ").filter { it.isNotBlank() }
        val kept = words.filter { w -> w !in drop && opWords.none { o -> w.startsWith(o) && o.length >= 4 } && w.toDoubleOrNull() == null && !w.matches(Regex("\\d{1,2}:\\d{2}(:\\d{2})?")) }
        if (kept.isEmpty() || kept.all { it in THIS_WORDS }) return "this"
        return kept.filter { it !in THIS_WORDS }.joinToString(" ").ifBlank { "this" }
    }

    private fun clean(s: String): String {
        val words = s.trim().trim('"', '“', '”', '\'').split(Regex("\\s+")).filter { it.isNotBlank() }
        val kept = words.filter { it.lowercase(Locale.ROOT) !in FILLER }
        // v2.6: "delete karo" / "play karo" (only filler words) means the attached / current file, not a file named "karo"
        if (kept.isEmpty()) return "this"
        val out = kept.joinToString(" ").trim().trim('"', '“', '”', '\'')
        return if (out.isBlank() || out.lowercase(Locale.ROOT) in THIS_WORDS) "this" else out
    }

    private fun folderName(s: String): String {
        // keep the user's words (case from the original isn't available here → Title-case first letter)
        val n = s.trim().trim('"', '“', '”', '\'').removeSuffix(" naam ka").removeSuffix(" name ka").trim()
        return n
    }

    private fun hasAny(q: String, vararg keys: String) = keys.any { q.contains(it) }
}
