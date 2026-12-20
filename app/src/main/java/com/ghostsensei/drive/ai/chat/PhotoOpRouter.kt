package com.ghostsensei.drive.ai.chat

import java.util.Locale

/**
 * v2.7 fast deterministic path for clear photo commands (Kanha: "use blur karke de to vah blur karke de dega").
 * "isko blur karke do" → BLUR, "chehre blur karo" → BLUR_FACES, "background blur" → BOKEH, "aasmaan badlo" → SKY,
 * "9:16 mein expand karo" → EXPAND_9_16, "brightness badhao" → BRIGHTNESS +0.3 … Existing v2.6 ops (background hatao,
 * upscale, rotate, black & white) stay in IntentParser. Pure, JVM-tested.
 */
object PhotoOpRouter {
    data class Op(val op: String, val a: Double? = null)

    private val O = RegexOption.IGNORE_CASE
    private fun r(s: String) = Regex(s, O)

    private val FACE = r("\\b(face|faces|chehra|chehre|chehron|chera|chere|muh|munh|mooh)\\b|चेहर")
    private val BG = r("\\b(background|backgroud|bg|piche|peeche|pichhe|pichla)\\b|बैकग्राउंड|पीछे")
    private val BLUR = r("\\bblu?r+\\b|\\bblurr?(y|ed)?\\b|dhundla|dhundhla|धुंधला|ब्लर")
    private val PIXEL = r("\\bpixel+ate|\\bpixel(ize|ise|s)?\\b|\\bcensor\\b|पिक्सेल")
    private val BOKEH = r("\\bbokeh\\b|portrait\\s+(mode|effect|blur)|dslr")
    private val SKY = r("\\b(sky|aasman|aasmaan|asman|asmaan|akash|aakash)\\b|आसमान|आकाश")
    private val CHANGE = r("\\b(badlo|badal|badl|change|replace|naya|nayi|lagao|laga|kar\\s*do|karo|bana|banao|sunset|blue|clear)\\b|बदल")
    private val EXPAND = r("\\b(expand|outpaint|extend|failao|phailao|badha\\s*do\\s*canvas|canvas)\\b")
    private val ERASE = r("\\b(erase|eraser|object\\s+hata|remove\\s+(the\\s+)?(object|person|thing|man|woman|car|text|watermark)|mita\\s*do|mitao|hata\\s*do\\s+(ye|wo|is|us)\\s+(cheez|aadmi|insaan|object))\\b")
    private val CROP = r("\\bcrop\\b|\\bkaato\\b|\\bkaat\\s*do\\b")
    private val FLIP = r("\\b(flip|mirror|ulta\\s*karo|ulta\\s*kar\\s*do)\\b")
    private val SEPIA = r("\\bsepia\\b|\\bpurani\\s+photo\\b|\\bvintage\\b|\\bold\\s+look\\b")
    private val VIVID = r("\\bvivid\\b|\\bcolou?rful\\b|\\brang(een|in)\\b")
    private val SHARP = r("\\bsharp(en)?\\b|\\bsaaf\\s+karo\\b|\\bclear\\s+karo\\b")
    private val BRIGHT = r("\\bbright(ness)?\\b|\\broshni\\b|\\brosni\\b|\\bujala\\b")
    private val DARK = r("\\bdark(er)?\\b|\\bandhera\\b|\\bkala\\s+karo\\b")
    private val CONTRAST = r("\\bcontrast\\b")
    private val SAT = r("\\bsaturation\\b|\\bsaturate\\b")
    private val WARM = r("\\bwarm(th|er)?\\b|\\bgarm\\b")
    private val COOL = r("\\bcool(er)?\\b|\\bthanda\\b")
    private val LESS = r("\\b(kam|ghatao|ghata|less|reduce|decrease|low|lower|halka)\\b|कम")
    private val RATIO = Regex("\\b(1\\s*:\\s*1|9\\s*:\\s*16|4\\s*:\\s*5|16\\s*:\\s*9|square|story|reel|reels|insta(gram)?\\s*post|youtube)\\b", O)
    private val REMOVE = r("\\b(hata|hatao|hata\\s*do|remove|nikal|nikalo|mita)\\b")

    fun ratioOf(q: String): String? {
        val m = RATIO.find(q)?.value?.lowercase(Locale.ROOT)?.replace(" ", "") ?: return null
        return when {
            m == "1:1" || m == "square" -> "1_1"
            m == "9:16" || m == "story" || m.startsWith("reel") -> "9_16"
            m == "4:5" || m.startsWith("insta") -> "4_5"
            m == "16:9" || m == "youtube" -> "16_9"
            else -> null
        }
    }

    private fun num(q: String): Double? = Regex("(\\d{1,3})\\s*%?").find(q)?.groupValues?.get(1)?.toDoubleOrNull()

    fun parse(text: String): Op? {
        if (com.ghostsensei.drive.ai.GhostAiPrompt.isGeneralExplanation(text)) return null
        val q = text.lowercase(Locale.ROOT)
        val face = FACE.containsMatchIn(q)
        val bg = BG.containsMatchIn(q)
        return when {
            ERASE.containsMatchIn(q) -> Op("ERASE")
            BOKEH.containsMatchIn(q) -> Op("BOKEH", null)
            PIXEL.containsMatchIn(q) -> Op(if (face) "PIXELATE_FACES" else "PIXELATE")
            BLUR.containsMatchIn(q) && face -> Op("BLUR_FACES")
            BLUR.containsMatchIn(q) && bg -> Op("BOKEH", 0.8)
            BLUR.containsMatchIn(q) -> Op("BLUR", num(q)?.coerceIn(1.0, 25.0))
            SKY.containsMatchIn(q) && (CHANGE.containsMatchIn(q) || REMOVE.containsMatchIn(q)) -> Op("SKY", null)
            EXPAND.containsMatchIn(q) -> Op("EXPAND_" + (ratioOf(q) ?: "9_16"))
            CROP.containsMatchIn(q) && ratioOf(q) != null -> Op("CROP_" + ratioOf(q))
            FLIP.containsMatchIn(q) -> Op("FLIP_H")
            SEPIA.containsMatchIn(q) -> Op("SEPIA")
            SHARP.containsMatchIn(q) -> Op("SHARPEN")
            BRIGHT.containsMatchIn(q) -> Op("BRIGHTNESS", if (LESS.containsMatchIn(q)) -0.3 else 0.3)
            DARK.containsMatchIn(q) && !bg -> Op("BRIGHTNESS", -0.3)
            CONTRAST.containsMatchIn(q) -> Op("CONTRAST", if (LESS.containsMatchIn(q)) -0.3 else 0.3)
            SAT.containsMatchIn(q) -> Op("SATURATION", if (LESS.containsMatchIn(q)) -0.4 else 0.4)
            VIVID.containsMatchIn(q) -> Op("VIVID")
            WARM.containsMatchIn(q) -> Op("WARMTH", 0.3)
            COOL.containsMatchIn(q) && !q.contains("cool hai") -> Op("WARMTH", -0.3)
            else -> null
        }
    }

    private val STRONG = setOf("ERASE", "BOKEH", "BG_BLUR", "PIXELATE", "PIXELATE_FACES", "BLUR", "BLUR_FACES", "SKY")
    /** Ops that are clearly about a photo even without "is photo" (the others need a photo attached / named). */
    fun isStrong(op: String): Boolean = op in STRONG || op.startsWith("EXPAND")

    private val PHOTO_WORD = r("\\b(photo|photos|foto|pic|pics|picture|image|img|tasveer|tasvir|selfie|isko|isse|ise|iss|isme|this|it|ye|yeh)\\b|फ़ोटो|फोटो|तस्वीर|इसे|इसको")
    fun mentionsPhoto(q: String): Boolean = PHOTO_WORD.containsMatchIn(q)

    /** Hinglish/English/Hindi label for "… ho raha hai". */
    fun label(op: String, lang: ReplyLang): String {
        val (en, hing, hi) = when {
            op == "BLUR" -> Triple("Blur", "Blur", "ब्लर")
            op == "PIXELATE" -> Triple("Pixelate", "Pixelate", "पिक्सेलेट")
            op == "BLUR_FACES" -> Triple("Blur faces", "Chehre blur", "चेहरे ब्लर")
            op == "PIXELATE_FACES" -> Triple("Pixelate faces", "Chehre pixelate", "चेहरे पिक्सेलेट")
            op == "BOKEH" || op == "BG_BLUR" -> Triple("AI Bokeh", "AI Bokeh (background blur)", "AI बोके (बैकग्राउंड ब्लर)")
            op == "SKY" -> Triple("AI Sky", "AI Sky (aasmaan badla)", "AI स्काई (आसमान बदला)")
            op.startsWith("EXPAND") -> Triple("Expand", "Expand", "एक्सपैंड")
            op.startsWith("CROP") -> Triple("Crop", "Crop", "क्रॉप")
            op == "ERASE" -> Triple("AI Erase", "AI Erase", "AI इरेज़")
            op == "BG_COLOR" -> Triple("New background", "Naya background", "नया बैकग्राउंड")
            op.startsWith("UPSCALE") -> Triple("AI Ultra HD", "AI Ultra HD", "AI अल्ट्रा HD")
            op == "CUTOUT" || op == "REMOVE_BG" -> Triple("AI Cutout", "AI Cutout", "AI कटआउट")
            else -> op.lowercase(Locale.ROOT).replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }.let { Triple(it, it, it) }
        }
        return when (lang) { ReplyLang.HINDI -> hi; ReplyLang.ENGLISH -> en; else -> hing }
    }
}
