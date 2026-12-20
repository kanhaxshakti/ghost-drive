package com.ghostsensei.drive.ai.chat

import java.util.Locale

/**
 * v2.7 (Kanha: "jo nahi kar payega use bata dega ki main yah nahin kar sakta"): what Ghost AI can do (given to the
 * model), the requests it can never do (answered honestly without the model), and the honest fallback. Pure.
 */
object Honesty {
    /** Capability list for the system prompt (English: the models follow English instructions best). */
    val CAPABILITIES = """
You CAN: chat about any topic; answer questions about the user's drive using ONLY the DRIVE FACTS; find/list/sort files; open or play a file; show file details; rename, move or delete a file (delete asks first);
photo tools on a photo: blur, pixelate, blur faces, remove background, replace background colour, AI Ultra HD upscale, AI Erase (opens the brush), AI Bokeh, AI Sky replace, Expand canvas, brightness/contrast/saturation/warmth, filters (grayscale, sepia, vivid, vintage, sharpen), crop to a ratio, rotate, flip;
video tools: trim, merge 2+ videos, play; describe what is in a photo.
You CANNOT: create or generate new AI images from text, turn photos into anime/cartoon styles, make AI videos, browse the internet or know live news/scores/prices, send messages/WhatsApp/email, make calls, set alarms, see files that are not in the drive or attached, change phone settings.
""".trim()

    data class Unsupported(val what: String, val closest: String?)

    private val RULES: List<Pair<Regex, Unsupported>> = listOf(
        Regex("^(?!.*\\b(edit|editor|trim|merge)\\b)(?=.*\\b(ai|a\\.i\\.|artificial)\\b)(?=.*\\b(video|vdo|vidio|clip|animation)\\b)(?=.*\\b(bana|banao|banado|bnao|banake|create|generate|make)\\b).*|text\\s+(se|to)\\s+video", RegexOption.IGNORE_CASE)
            to Unsupported("ai_video", "video_editor"),
        Regex("\\b(image|img|photo|pic|picture|tasveer|tasvir|wallpaper|drawing|painting|logo|poster|sticker)\\s+(bana|banao|banado|bnao|banake|generate|create|draw)\\b|\\b(generate|create|make|draw)\\s+(me\\s+)?(an?\\s+)?(ai\\s+)?(image|picture|photo|drawing|painting|logo|wallpaper)\\b|\\b(anime|cartoon|pixar|ghibli|disney|3d\\s+character)\\b|\\bai\\s+(image|photo|pic|art)\\b|text\\s+(se|to)\\s+(image|photo)", RegexOption.IGNORE_CASE)
            to Unsupported("ai_image", "photo_tools"),
        Regex("\\b(call|phone)\\s+(karo|kar\\s+do|lagao|laga\\s+do|kardo)|\\bcall\\s+(him|her|someone|mom|papa|my)\\b|make a (phone )?call", RegexOption.IGNORE_CASE)
            to Unsupported("call", null),
        Regex("\\b(whatsapp|sms|email|e-mail|mail|message|msg)\\s+(bhejo|bhej\\s+do|send\\s+karo|kar\\s+do|kardo|send)\\b|send (a |an )?(whatsapp|sms|email|message)", RegexOption.IGNORE_CASE)
            to Unsupported("send_message", "share"),
        Regex("\\b(alarm|reminder)\\s+(lagao|laga\\s+do|set\\s+karo|set)\\b|set (an? )?(alarm|reminder)", RegexOption.IGNORE_CASE)
            to Unsupported("alarm", null),
        Regex("\\b(live|aaj\\s+ka|today'?s?|abhi\\s+ka|latest)\\s+(score|news|khabar|weather|mausam|price|rate|bhav)|\\b(cricket|match)\\s+score\\b|\\bsearch\\s+(google|internet|online)\\b|google\\s+(karo|kar\\s+do|pe\\s+dekho)", RegexOption.IGNORE_CASE)
            to Unsupported("internet", null),
    )

    fun unsupported(q: String): Unsupported? = RULES.firstOrNull { it.first.containsMatchIn(q) }?.second

    /** Short polite "I can't do this yet" + the closest thing, in the reply language. */
    fun cannot(u: Unsupported, lang: ReplyLang): String {
        val (en, hing, hi) = when (u.what) {
            "ai_video" -> Triple("I can't make AI videos yet — no video model runs well on a phone yet.", "Ye main abhi nahi kar sakta — AI video banane wala koi model abhi phone pe theek se nahi chalta.", "यह मैं अभी नहीं कर सकता — AI वीडियो बनाने वाला कोई मॉडल अभी फ़ोन पर ठीक से नहीं चलता।")
            "ai_image" -> return when (lang) {   // Kanha's wording (v2.7)
                ReplyLang.HINDI -> "मैं AI इमेज नहीं बना सकता, पर आपकी फ़ोटो एडिट कर सकता हूँ: AI इरेज़, ब्लर, AI बोके, आसमान बदलना, एक्सपैंड, अल्ट्रा HD, कटआउट — 📎 से फ़ोटो लगाइए और बताइए।"
                ReplyLang.ENGLISH -> "I can't create AI images, but I can edit your photos: AI Erase, blur, AI Bokeh, change the sky, Expand, Ultra HD, Cutout — attach a photo with 📎 and tell me."
                else -> "Main AI image nahi bana sakta, par main tumhari photo edit kar sakta hoon: AI Erase, blur, AI Bokeh, sky badalna, Expand, Ultra HD, Cutout — 📎 se photo lagao aur bolo."
            }
            "call" -> Triple("I can't make phone calls — I only work inside Ghost Drive.", "Ye main nahi kar sakta — main call nahi laga sakta, sirf Ghost Drive ke andar kaam karta hoon.", "यह मैं नहीं कर सकता — मैं कॉल नहीं लगा सकता, सिर्फ़ Ghost Drive के अंदर काम करता हूँ।")
            "send_message" -> Triple("I can't send messages or emails myself.", "Ye main nahi kar sakta — message ya email main khud nahi bhej sakta.", "यह मैं नहीं कर सकता — मैसेज या ईमेल मैं खुद नहीं भेज सकता।")
            "alarm" -> Triple("I can't set alarms or reminders.", "Ye main nahi kar sakta — alarm/reminder nahi laga sakta.", "यह मैं नहीं कर सकता — अलार्म/रिमाइंडर नहीं लगा सकता।")
            "internet" -> Triple("I can't check the internet, so I don't know live news, scores or prices.", "Ye main nahi kar sakta — main internet nahi dekh sakta, isliye live news/score/price nahi pata.", "यह मैं नहीं कर सकता — मैं इंटरनेट नहीं देख सकता, इसलिए लाइव न्यूज़/स्कोर नहीं पता।")
            else -> Triple("I can't do that yet.", "Ye main abhi nahi kar sakta.", "यह मैं अभी नहीं कर सकता।")
        }
        val closest = when (u.closest) {
            "video_editor" -> Triple(" Closest I can do: edit your videos (trim, merge, text, music) in the video editor.", " Iske paas wala kaam kar sakta hoon: video editor mein video edit (trim, merge, text, music).", " इसके बदले: वीडियो एडिटर में वीडियो एडिट (ट्रिम, मर्ज, टेक्स्ट, म्यूज़िक) कर सकता हूँ।")
            "photo_tools" -> Triple(" But I can edit your photos: AI Erase, blur, AI Bokeh, change the sky, Expand, Ultra HD, Cutout — attach a photo with 📎 and tell me.", " Par photo edit kar sakta hoon: AI Erase, blur, AI Bokeh, sky badalna, Expand, Ultra HD, Cutout — 📎 se photo lagao aur bolo.", " पर फ़ोटो एडिट कर सकता हूँ: AI इरेज़, ब्लर, AI बोके, आसमान बदलना, एक्सपैंड, अल्ट्रा HD, कटआउट — 📎 से फ़ोटो लगाइए और बताइए।")
            "share" -> Triple(" I can open the file so you can share it with the Send button.", " File khol deta hoon, Send button se khud share kar lo.", " फ़ाइल खोल देता हूँ, Send बटन से शेयर कर लीजिए।")
            else -> Triple("", "", "")
        }
        return when (lang) {
            ReplyLang.HINDI -> hi + closest.third
            ReplyLang.ENGLISH -> en + closest.first
            else -> hing + closest.second
        }
    }

    /** When the model returned only filler / nothing usable. */
    fun noAnswer(lang: ReplyLang): String = when (lang) {
        ReplyLang.HINDI -> "माफ़ कीजिए, इसका सही जवाब मेरे पास नहीं है। अपनी ड्राइव के बारे में पूछिए, या फ़ोटो अटैच करके बताइए क्या करना है (जैसे \"इसे ब्लर कर दो\")।"
        ReplyLang.ENGLISH -> "Sorry, I don't have a good answer for that. Ask me about your drive, or attach a photo and tell me what to do (e.g. \"blur it\")."
        else -> "Sorry, iska sahi jawab mere paas nahi hai. Drive ke baare mein poochho, ya photo attach karke bolo kya karna hai (jaise \"isko blur kar do\")."
    }

    fun isMeaningless(q: String): Boolean = q.lowercase(Locale.ROOT).trim().isEmpty()
}
