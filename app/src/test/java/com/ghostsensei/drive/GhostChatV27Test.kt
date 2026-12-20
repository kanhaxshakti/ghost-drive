package com.ghostsensei.drive

import com.ghostsensei.drive.ai.chat.ChatLang
import com.ghostsensei.drive.ai.chat.ChatTools
import com.ghostsensei.drive.ai.chat.FileFact
import com.ghostsensei.drive.ai.chat.FillerFilter
import com.ghostsensei.drive.ai.chat.Grounding
import com.ghostsensei.drive.ai.chat.Honesty
import com.ghostsensei.drive.ai.chat.LangPick
import com.ghostsensei.drive.ai.chat.PhotoOpRouter
import com.ghostsensei.drive.ai.chat.ReplyLang
import com.ghostsensei.drive.ai.chat.ToolParse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.7 Ghost AI chatbot: language routing, sticky preference, tools, honesty, filler, grounding. */
class GhostChatV27Test {
    private fun lang(q: String) = ChatLang.detect(q)?.lang

    // ---- language routing
    @Test fun devanagariIsHindi() {
        assertEquals(ReplyLang.HINDI, lang("मेरी सबसे बड़ी फ़ाइल कौन सी है?"))
        assertEquals(ReplyLang.HINDI, lang("इस फोटो को blur कर दो"))
    }

    @Test fun romanHindiIsHinglish() {
        listOf("Is photo ka background hata do", "mera sabse bada video kaunsa hai", "isko blur karke do", "Hindi main bol",
            "bhai kya haal hai", "kal kya upload kiya maine").forEach { assertEquals(it, ReplyLang.HINGLISH, lang(it)) }
    }

    @Test fun englishIsEnglish() {
        listOf("What is my biggest file?", "show me all videos from yesterday", "can you blur this photo please", "how much space is used")
            .forEach { assertEquals(it, ReplyLang.ENGLISH, lang(it)) }
    }

    @Test fun otherScriptsKeepTheirScript() {
        val bn = ChatLang.detect("আমার সবচেয়ে বড় ফাইল কোনটা?")
        assertEquals(ReplyLang.OTHER, bn?.lang); assertEquals("Bengali", bn?.script)
        val ta = ChatLang.detect("என் பெரிய கோப்பு எது?")
        assertEquals("Tamil", ta?.script)
        assertEquals(ReplyLang.OTHER, ChatLang.detect("dónde están mis fotos de vacaciones")?.lang)
    }

    @Test fun undecidableFallsBackToHistory() {
        assertNull(ChatLang.detect("👍"))
        val p = ChatLang.effective(null, "ok", listOf("mera sabse bada video kaunsa hai"), LangPick(ReplyLang.ENGLISH))
        assertEquals(ReplyLang.HINGLISH, p.lang)
        assertEquals(ReplyLang.ENGLISH, ChatLang.effective(null, "👍", emptyList(), LangPick(ReplyLang.ENGLISH)).lang)
    }

    // ---- sticky preference
    @Test fun stickyPreference() {
        assertEquals(ReplyLang.HINDI, ChatLang.stickyFrom("Hindi main bol")?.lang)
        assertEquals(ReplyLang.HINDI, ChatLang.stickyFrom("hindi me baat karo")?.lang)
        assertEquals(ReplyLang.HINDI, ChatLang.stickyFrom("हिंदी में बोलो")?.lang)
        assertEquals(ReplyLang.ENGLISH, ChatLang.stickyFrom("English mein bolo")?.lang)
        assertEquals(ReplyLang.ENGLISH, ChatLang.stickyFrom("please reply in English")?.lang)
        assertEquals(ReplyLang.HINGLISH, ChatLang.stickyFrom("hinglish me baat karo")?.lang)
        assertNull(ChatLang.stickyFrom("is photo ka background hata do"))
        assertNull(ChatLang.stickyFrom("hindi movies folder dikhao"))
    }

    @Test fun stickyBeatsMessageLanguage() {
        val sticky = LangPick(ReplyLang.HINDI)
        assertEquals(ReplyLang.HINDI, ChatLang.effective(sticky, "what is my biggest file", emptyList(), LangPick(ReplyLang.HINGLISH)).lang)
        // "jis bhasha mein likhu" = auto: follows the message again
        assertEquals(ReplyLang.ENGLISH, ChatLang.effective(LangPick(ReplyLang.OTHER, "auto"), "what is my biggest file", emptyList(), LangPick(ReplyLang.HINGLISH)).lang)
        assertEquals("HINDI", sticky.encode()); assertEquals(sticky, LangPick.decode("HINDI"))
        assertEquals(LangPick(ReplyLang.OTHER, "Bengali"), LangPick.decode("OTHER:Bengali"))
    }

    @Test fun onlyPreferenceMessages() {
        assertTrue(ChatLang.isOnlyPreference("Hindi main bol"))
        assertTrue(ChatLang.isOnlyPreference("ab se English mein bolo please"))
        assertFalse(ChatLang.isOnlyPreference("hindi mein batao mera sabse bada video kaunsa hai"))
    }

    @Test fun scriptPostCheck() {
        val hi = LangPick(ReplyLang.HINDI)
        assertFalse(ChatLang.matches("Okay, your biggest file is movie.mp4 and it is 2 GB in size.", hi))
        assertTrue(ChatLang.matches("आपकी सबसे बड़ी फ़ाइल **movie.mp4** है, जिसका साइज़ 2 GB है।", hi))
        val hing = LangPick(ReplyLang.HINGLISH)
        assertTrue(ChatLang.matches("Haan, tumhari sabse badi file movie.mp4 hai, 2 GB ki.", hing))
        assertFalse(ChatLang.matches("आपकी सबसे बड़ी फ़ाइल movie.mp4 है, जिसका साइज़ 2 GB है।", hing))
        assertTrue(ChatLang.matches("Ok 👍", hi)) // too short to judge
        assertTrue(ChatLang.rule(hi).contains("Devanagari"))
        assertTrue(ChatLang.strongerRule(hi).contains("Devanagari"))
    }

    // ---- tools
    @Test fun toolJsonParses() {
        val p = ChatTools.parse("{\"tool\":\"blur\",\"args\":{\"strength\":40}}")
        assertTrue(p is ToolParse.Call)
        val c = (p as ToolParse.Call).call
        assertEquals("blur", c.tool.id)
        assertEquals(25.0, c.num("strength")!!, 0.0) // clamped
        assertEquals("BLUR" to 25.0, ChatTools.opOf(c))
    }

    @Test fun toolJsonInFencesAndText() {
        // v2.9.17: write tools (rename/move/delete) are gone — a read tool in fences still parses, and a stray
        // "rename" from the model is never a call
        val p = ChatTools.parse("Theek hai!\n```json\n{\"tool\": \"search\", \"args\": {\"query\": \"goa trip\"}}\n```")
        assertTrue(p is ToolParse.Call)
        p as ToolParse.Call
        assertEquals("goa trip", p.call.str("query"))
        assertEquals("Theek hai!", p.text)
        val w = ChatTools.parse("{\"tool\": \"rename\", \"args\": {\"new_name\": \"x.jpg\"}}")
        assertFalse(w is ToolParse.Call)
    }

    @Test fun toolValidation() {
        assertTrue(ChatTools.parse("{\"tool\":\"launch_rocket\",\"args\":{}}") is ToolParse.Invalid)
        assertTrue(ChatTools.parse("{\"tool\":\"rename\",\"args\":{}}") is ToolParse.Invalid)          // missing new_name
        assertTrue(ChatTools.parse("{\"tool\":\"crop\",\"args\":{\"ratio\":\"7:3\"}}") is ToolParse.Invalid) // bad choice
        assertTrue(ChatTools.parse("{\"tool\": \"blur\", \"args\": {") is ToolParse.Text)                 // not a JSON object
        assertTrue(ChatTools.parse("Your biggest file is a.mp4") is ToolParse.Text)
        val e = ChatTools.parse("{\"tool\":\"expand\",\"args\":{\"ratio\":\"1:1\"}}") as ToolParse.Call
        assertEquals("EXPAND_1_1", ChatTools.opOf(e.call)!!.first)
        val a = ChatTools.parse("{\"tool\":\"adjust\",\"args\":{\"brightness\":\"0.4\"}}") as ToolParse.Call
        assertEquals("BRIGHTNESS" to 0.4, ChatTools.opOf(a.call))
        val bg = ChatTools.parse("{\"tool\":\"replace_bg\",\"args\":{\"color\":\"neela\"}}") as ToolParse.Call
        assertEquals("BG_COLOR", ChatTools.opOf(bg.call)!!.first)
        assertEquals(0xFF1E88E5.toInt().toDouble(), ChatTools.opOf(bg.call)!!.second!!, 0.0)
        val up = ChatTools.parse("{'tool':'upscale','args':{'scale':4}}") as ToolParse.Call
        assertEquals("UPSCALE_4X", ChatTools.opOf(up.call)!!.first)
    }

    @Test fun everyToolIsInThePrompt() {
        ChatTools.ALL.forEach { assertTrue(it.id, ChatTools.PROMPT.contains(it.id + "(")) }
        assertEquals(ChatTools.ALL.size, ChatTools.ALL.map { it.id }.toSet().size)
    }

    // ---- deterministic photo commands
    @Test fun photoCommands() {
        assertEquals("BLUR", PhotoOpRouter.parse("isko blur karke do")?.op)
        assertEquals("BLUR_FACES", PhotoOpRouter.parse("sabke chehre blur kar do")?.op)
        assertEquals("BLUR_FACES", PhotoOpRouter.parse("blur the faces")?.op)
        assertEquals("BOKEH", PhotoOpRouter.parse("background blur karo")?.op)
        assertEquals("BOKEH", PhotoOpRouter.parse("portrait mode laga do")?.op)
        assertEquals("SKY", PhotoOpRouter.parse("aasmaan badal do")?.op)
        assertEquals("EXPAND_9_16", PhotoOpRouter.parse("isko 9:16 mein expand karo")?.op)
        assertEquals("EXPAND_1_1", PhotoOpRouter.parse("expand to square")?.op)
        assertEquals("CROP_4_5", PhotoOpRouter.parse("crop 4:5")?.op)
        assertEquals("PIXELATE_FACES", PhotoOpRouter.parse("faces pixelate karo")?.op)
        assertEquals("ERASE", PhotoOpRouter.parse("ye aadmi ko erase karo")?.op)
        val b = PhotoOpRouter.parse("brightness kam karo")
        assertEquals("BRIGHTNESS", b?.op); assertTrue(b!!.a!! < 0)
        assertNull(PhotoOpRouter.parse("is photo ka background hata do"))  // v2.6 REMOVE_BG path
        assertNull(PhotoOpRouter.parse("mera sabse bada video kaunsa hai"))
        assertTrue(PhotoOpRouter.isStrong("BLUR")); assertFalse(PhotoOpRouter.isStrong("BRIGHTNESS"))
        assertTrue(PhotoOpRouter.mentionsPhoto("is photo ki brightness badhao"))
    }

    @Test fun aiImageCreationIsHonestlyUnsupported() {
        listOf("image banao: blue sky over mountains", "ek AI image bana do", "isko anime style banao", "generate an image of a cat", "mera cartoon banao")
            .forEach { q -> assertEquals(q, "ai_image", Honesty.unsupported(q)?.what) }
        assertTrue(Honesty.cannot(Honesty.unsupported("image banao: cat")!!, ReplyLang.HINGLISH).startsWith("Main AI image nahi bana sakta, par main tumhari photo edit kar sakta hoon"))
        // photo edits are never mistaken for image creation
        listOf("isko blur karke do", "background blur karo", "aasmaan badal do", "chehre blur kar do", "isko 9:16 mein expand karo", "is photo ka background hata do", "is image ko upscale karo")
            .forEach { q -> assertNull(q, Honesty.unsupported(q)) }
        assertNull(ChatTools.def("create_image"))
    }

    // ---- honesty
    @Test fun honestNo() {
        val u = Honesty.unsupported("AI se ek video banao cat dancing")
        assertNotNull(u)
        assertTrue(Honesty.cannot(u!!, ReplyLang.HINGLISH).startsWith("Ye main abhi nahi kar sakta"))
        assertTrue(Honesty.cannot(u, ReplyLang.HINDI).contains("नहीं कर सकता"))
        assertNotNull(Honesty.unsupported("mummy ko call karo"))
        assertNotNull(Honesty.unsupported("aaj ka cricket score batao"))
        assertNotNull(Honesty.unsupported("whatsapp bhejo rahul ko"))
        assertNull(Honesty.unsupported("is video ko trim karo"))
        assertNull(Honesty.unsupported("video editor kaise use kare"))
        assertTrue(Honesty.CAPABILITIES.contains("CANNOT"))
        assertTrue(Honesty.noAnswer(ReplyLang.ENGLISH).isNotBlank())
    }

    // ---- filler
    @Test fun fillerIsStripped() {
        val v26 = "Okay, I can definitely help with that! I'm here to help you with any questions you may have about your files."
        assertEquals("", FillerFilter.clean(v26))
        assertEquals("Your biggest file is movie.mp4 (2.1 GB).", FillerFilter.clean("Sure! I'd be happy to help. Your biggest file is movie.mp4 (2.1 GB). Let me know if you have any other questions!"))
        assertEquals("Tumhari 12 videos hain.", FillerFilter.clean("Main aapki madad ke liye yahan hoon. Tumhari 12 videos hain."))
        assertEquals("यह फ़ोटो 2 MB की है।", FillerFilter.clean("मैं आपकी मदद करने के लिए यहाँ हूँ। यह फ़ोटो 2 MB की है।"))
        val list = "Videos:\n• a.mp4\n• b.mp4"
        assertEquals(list, FillerFilter.clean(list))
        assertEquals("Okay so the photo is dark.", FillerFilter.clean("Okay so the photo is dark."))
    }

    // ---- grounding
    @Test fun groundingContext() {
        val all = listOf(
            FileFact("goa.jpg", "IMAGE", 2_000_000, "Trips", "Oct 3, 2026", resolution = "4000x3000"),
            FileFact("movie.mp4", "VIDEO", 2_200_000_000, "Movies", "Oct 1, 2026", durationSec = 7260, resolution = "1920x1080"),
            FileFact("notes.pdf", "PDF", 300_000, "", "Sep 2, 2026"),
        )
        val focus = listOf(all[0].copy(extra = "labels: beach, sea, sky; text: GOA 2026; faces: 2", mime = "image/jpeg"))
        val ctx = Grounding.build(all, listOf("Trips", "Movies"), all.take(2), focus, "Biggest: movie.mp4 2.0 GB", 1500)
        assertTrue(ctx.contains("Total: 3 files"))
        assertTrue(ctx.contains("video 1"))
        assertTrue(ctx.contains("THE FILE THE USER MEANS"))
        assertTrue(ctx.contains("goa.jpg | image | 1.9 MB | 4000x3000 | folder: Trips"))
        assertTrue(ctx.contains("beach, sea, sky"))
        assertTrue(ctx.contains("RESULT FOR THIS QUESTION"))
        assertTrue(ctx.contains("2:01:00"))
        assertTrue(ctx.contains("Folders: Trips, Movies"))
        // budget respected
        val many = (1..500).map { FileFact("file$it.jpg", "IMAGE", 1000L * it, "F", "Oct 1, 2026") }
        assertTrue(Grounding.build(many, emptyList(), many, emptyList(), null, 1500).length <= 1500 + 402)
    }

    @Test fun cardsOnlyForNamedFiles() {
        val names = listOf("goa.jpg", "movie.mp4", "IMG_20261001_101010.jpg", "a.pdf")
        assertEquals(listOf("movie.mp4"), Grounding.mentioned("Tumhari sabse lambi video movie.mp4 hai.", names))
        assertEquals(listOf("IMG_20261001_101010.jpg"), Grounding.mentioned("Ye IMG_20261001_101010 wali photo hai", names))
        assertTrue(Grounding.mentioned("Okay, I can help with that!", names).isEmpty())
    }

    // ---- v2.7 (Kanha 5:11 PM): Indian languages in chat, separate from the app language ----
    @Test fun indianScriptsAreDetected() {
        assertEquals("Bengali", ChatLang.detect("আমার সবচেয়ে বড় ভিডিও দেখাও")?.script)
        assertEquals("Tamil", ChatLang.detect("என் பெரிய வீடியோவை காட்டு")?.script)
        assertEquals("Telugu", ChatLang.detect("నా ఫోటోలు చూపించు")?.script)
        assertEquals("Gujarati", ChatLang.detect("મારા ફોટા બતાવો")?.script)
        assertEquals("Punjabi", ChatLang.detect("ਮੇਰੀਆਂ ਫੋਟੋਆਂ ਦਿਖਾਓ")?.script)
        assertEquals("Kannada", ChatLang.detect("ನನ್ನ ಫೋಟೋ ತೋರಿಸು")?.script)
        assertEquals("Malayalam", ChatLang.detect("എന്റെ ഫോട്ടോ കാണിക്കൂ")?.script)
        assertEquals("Odia", ChatLang.detect("ମୋ ଫଟୋ ଦେଖାଅ")?.script)
        assertEquals("Urdu", ChatLang.detect("میری تصویریں دکھاؤ")?.script)
        assertEquals("Assamese", ChatLang.detect("মোৰ ফটোবোৰ দেখুৱাওক")?.script)
        assertEquals("Marathi", ChatLang.detect("मला माझे फोटो दाखवा, काय आहे")?.script)
        assertEquals(ReplyLang.HINDI, ChatLang.detect("मेरी सबसे बड़ी वीडियो दिखाओ")?.lang)
    }

    @Test fun indianStickyPreferencesOnlyTouchChat() {
        assertEquals("Bengali", ChatLang.stickyFrom("bangla mein bolo")?.script)
        assertEquals("Marathi", ChatLang.stickyFrom("marathi me baat karo")?.script)
        assertEquals("Tamil", ChatLang.stickyFrom("reply in tamil")?.script)
        assertEquals("Punjabi", ChatLang.stickyFrom("Punjabi main bol")?.script)
        assertEquals(ReplyLang.HINGLISH, ChatLang.stickyFrom("hinglish main bolo")?.lang)
        assertTrue(ChatLang.isOnlyPreference("bangla mein bolo"))
        assertNull(ChatLang.stickyFrom("tamil movies folder dikhao"))
        val p = ChatLang.stickyFrom("telugu lo cheppu") ?: LangPick(ReplyLang.OTHER, "Telugu")
        assertTrue(ChatLang.rule(p).contains("Telugu"))
        assertTrue(ChatLang.matches("నా ఫోటోలు ఇక్కడ ఉన్నాయి", LangPick(ReplyLang.OTHER, "Telugu")))
        assertFalse(ChatLang.matches("Here are your photos", LangPick(ReplyLang.OTHER, "Telugu")))
        assertTrue(ChatLang.confirm(LangPick(ReplyLang.OTHER, "Bengali"), "").contains("বাংলা"))
    }
}
