package com.ghostsensei.drive.ai.chat

/**
 * v2.7: strips the generic chatbot filler Kanha saw on v2.6 ("Okay, I can definitely help with that! I'm here to help
 * you with any questions…"). Whole filler sentences are dropped; real content stays. Pure, JVM-tested.
 */
object FillerFilter {
    private val O = RegexOption.IGNORE_CASE
    private val SENTENCES: List<Regex> = listOf(
        "^(okay|ok|sure|certainly|absolutely|of course|alright|great|yes|yeah|got it|no problem)[,!.]*\\s*(i\\s*(can|could|'d|would|will|'ll|am|'m)\\b.*\\b(help|assist)\\b.*)?$",
        "^(i\\s*(can|could)\\s*)?(definitely|certainly|surely)?\\s*(help|assist)\\s*(you)?\\s*(with\\s+(that|this|it))?[!.]*$",
        "^i\\s*(can|could|'d|would|will|'ll)\\s*(definitely|certainly|surely|absolutely|be\\s+(happy|glad|delighted))?\\s*(to\\s+)?(help|assist)(\\s+you)?(\\s+with\\s+(that|this|it|any\\w*\\b.*))?[!.]*$",
        "^i('m|\\s+am)\\s+(here|always here|ready|happy|glad)\\s+(to\\s+)?(help|assist).*$",
        "^(how|what)\\s+(can|may)\\s+i\\s+(help|assist)(\\s+you)?(\\s+today)?(\\s+with\\s+\\w+)?[?!.]*$",
        "^(is there )?anything else i can (help|assist|do).*$",
        "^(please\\s+)?(let me know|feel free to (ask|reach out|let me know)).*\\b(question|questions|help|anything|need|else)\\b.*$",
        "^(that's|that is|what) a (great|good|nice|wonderful) question[!.]*$",
        "^great question[!.]*$",
        "^i hope (this|that) helps[!.]*$",
        "^(happy|glad) to help[!.]*$",
        "^as an ai( language model)?[^.!?]*\\b(help|assist)\\b.*$",
        "^(main|mai|mein)\\s+(aapki|tumhari|teri)\\s+(madad|help)\\s+(karne\\s+)?(ke\\s+liye|ko)\\s+(yahan|yaha|taiyar|ready)\\s*(hoon|hu|hun)[!.]*$",
        "^(main|mai)\\s+(zaroor|jarur|bilkul)\\s+(aapki|tumhari|teri)?\\s*(madad|help)\\s+(kar\\s+sakta|karunga).*$",
        "^मैं\\s+(आपकी|तुम्हारी)\\s+मदद\\s+(करने\\s+)?(के\\s+लिए|को)\\s+(यहाँ|यहां|तैयार)\\s+हूँ[।!.]*$",
        "^(मैं\\s+)?(ज़रूर|जरूर|बिल्कुल)\\s+(आपकी\\s+)?मदद\\s+(कर\\s+सकता\\s+हूँ|करूँगा)[।!.]*$",
        "^(कोई\\s+और\\s+सवाल|और\\s+कुछ).*\\s(पूछें|बताएं|बताइए)[।!.]*$",
    ).map { Regex(it, O) }

    /** Phrases removed from the start of a sentence that otherwise carries content. */
    private val OPENERS: List<Regex> = listOf(
        "^(okay|ok|sure|certainly|absolutely|of course|alright)[,!]\\s+",
        "^as an ai( language model)?,\\s*",
        "^(great|good) question[,!]\\s*",
    ).map { Regex(it, O) }

    private val SPLIT = Regex("(?<=[.!?।])\\s+|\\n+")

    fun isFiller(sentence: String): Boolean {
        val s = sentence.trim().trim('*', '_', '"', ' ')
        if (s.isEmpty()) return true
        return SENTENCES.any { it.matches(s) }
    }

    /** The reply without filler sentences; "" when nothing but filler was said. Line breaks/bullets are kept. */
    fun clean(text: String): String {
        val lines = text.split('\n')
        val out = ArrayList<String>()
        for (line in lines) {
            if (line.isBlank()) { out += ""; continue }
            val parts = line.split(Regex("(?<=[.!?।])\\s+"))
            val kept = parts.filterNot { isFiller(it) }.toMutableList()
            if (kept.isNotEmpty()) {
                var first = kept[0]
                OPENERS.forEach { first = it.replace(first, "") }
                kept[0] = first.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            val l = kept.joinToString(" ").trim()
            if (l.isNotEmpty() && !Regex("^[-•*\\d.)\\s]+$").matches(l)) out += l
        }
        return out.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }
}
