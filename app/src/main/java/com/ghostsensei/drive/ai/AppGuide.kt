package com.ghostsensei.drive.ai

import com.ghostsensei.drive.data.AppLang

/**
 * Built-in guide to every Ghost Drive feature: short step-by-step answers in the user's language,
 * used for "kaise / how do I / kya hai" questions instead of searching files.
 */
object AppGuide {
    class Topic(val id: String, val keys: List<String>, val en: String, val hing: String, val hi: String)

    val topics: List<Topic> = listOf(
        Topic("volume", listOf("volume", "awaaz", "awaz", "aawaz", "200%", "boost", "sound", "आवाज़", "आवाज"),
            "Volume up to 200%:\n1. Open the video.\n2. Swipe up on the RIGHT side of the screen.\n3. Past 100% it becomes Boost (gold bar) up to 200%.\nOr just tell me \"set the volume to 200%\" while the video is open.",
            "Volume 200% tak:\n1. Video kholo.\n2. Screen ke RIGHT side pe upar swipe karo.\n3. 100% ke baad Boost (gold bar) 200% tak jaata hai.\nYa video khula ho to mujhe bolo \"volume 200% kar do\".",
            "वॉल्यूम 200% तक:\n1. वीडियो खोलें।\n2. स्क्रीन के दाईं ओर ऊपर स्वाइप करें।\n3. 100% के बाद बूस्ट (सुनहरी पट्टी) 200% तक जाता है।"),
        Topic("brightness", listOf("brightness", "roshni", "dark screen", "andhera", "chamak", "ब्राइटनेस"),
            "Brightness: swipe up/down on the LEFT side of the player. It starts from your phone's brightness and resets when you close the player.",
            "Brightness: player ke LEFT side pe upar/neeche swipe karo. Phone ki brightness se shuru hoti hai, player band karne pe wapas normal.",
            "ब्राइटनेस: प्लेयर के बाईं ओर ऊपर/नीचे स्वाइप करें। प्लेयर बंद करने पर सामान्य हो जाती है।"),
        Topic("seek", listOf("seek", "aage", "peeche", "skip", "10 sec", "double tap", "double-tap", "forward", "rewind"),
            "Skip: double-tap right = +10s, left = −10s (tap again quickly for +20s, +30s…). Swipe sideways to scrub, or drag the seekbar — the time bubble shows where you'll land.",
            "Skip: right pe double-tap = +10s, left pe = −10s (jaldi aur tap = +20s, +30s…). Side mein swipe karke ya seekbar kheench ke kahin bhi jao.",
            "स्किप: दाईं ओर डबल-टैप = +10s, बाईं ओर = −10s। साइड में स्वाइप या सीकबार खींचें।"),
        Topic("speed", listOf("speed", "2x", "fast", "slow", "tez", "playback speed", "स्पीड"),
            "Speed: More (⋮) → Speed for 0.25×–4×. Hold the video for 2× while you hold it (with a 2× animation). Free for everyone.",
            "Speed: More (⋮) → Speed se 0.25×–4×. Video daba ke rakho = 2× (2× animation ke saath). Sab free hai.",
            "स्पीड: More (⋮) → Speed से 0.25×–4×। वीडियो दबाकर रखें = 2× (2× एनिमेशन के साथ)। सब फ़्री है।"),
        Topic("free", listOf("premium", "paid", "free", "price", "unlock", "crown", "pro", "फ़्री", "प्रीमियम"),
            "Everything in Ghost Drive is free — no Premium, no paid plan: all themes, effects, fonts and 2× speed.",
            "Ghost Drive mein sab kuch free hai — koi Premium ya paid plan nahi: saari themes, effects, fonts aur 2× speed.",
            "Ghost Drive में सब कुछ फ़्री है — कोई Premium या पेड प्लान नहीं: सारी थीम, इफ़ेक्ट, फ़ॉन्ट और 2× स्पीड।"),
        Topic("subtitles", listOf("subtitle", "subtitles", "srt", "caption", "सबटाइटल"),
            "Subtitles: in the player tap More (⋮) → Subtitles. A .srt/.vtt with the same name in the same folder loads by itself; you can also pick one from your phone and change size/background.",
            "Subtitles: player mein More (⋮) → Subtitles. Same folder mein same naam ki .srt/.vtt apne aap lag jaati hai; phone se bhi choose kar sakte ho, size/background bhi badlo.",
            "सबटाइटल: प्लेयर में More (⋮) → Subtitles। उसी फ़ोल्डर में उसी नाम की .srt/.vtt अपने आप लगती है।"),
        Topic("audio_track", listOf("audio track", "language track", "dual audio", "hindi audio", "audio language"),
            "Audio track: More (⋮) → Audio track, then pick the language.",
            "Audio track: More (⋮) → Audio track, phir language chuno.",
            "ऑडियो ट्रैक: More (⋮) → Audio track, फिर भाषा चुनें।"),
        Topic("quality", listOf("quality", "360p", "480p", "720p", "low quality", "buffering", "data bachao", "hd"),
            "Videos always play in their original quality — there is no quality picker. Streaming starts right where you tap or seek; no need to wait for the whole file. (Want a smaller file to share? ⋮ → Edit → Compress saves a new copy.)",
            "Videos hamesha original quality mein chalti hain — quality chunne ka option nahi hai. Jahan tap/seek karo, streaming wahin se shuru hoti hai; poori file ka wait nahi. (Share ke liye chhoti file chahiye? ⋮ → Edit → Compress se nayi copy.)",
            "वीडियो हमेशा ओरिजिनल क्वालिटी में चलते हैं — क्वालिटी चुनने का विकल्प नहीं है। जहाँ टैप/सीक करें, स्ट्रीमिंग वहीं से शुरू होती है; पूरी फ़ाइल का इंतज़ार नहीं।"),
        Topic("pip", listOf("pip", "picture in picture", "chhoti window", "floating", "popup"),
            "Picture-in-picture: tap the PiP button in the player's top bar (or press Home while playing).",
            "PiP: player ke top bar mein PiP button dabao (ya chalte hue Home dabao).",
            "PiP: प्लेयर के ऊपर PiP बटन दबाएँ।"),
        Topic("ab_repeat", listOf("a-b", "ab repeat", "repeat part", "loop"),
            "A-B repeat: More (⋮) → A-B Repeat, tap A at the start and B at the end; that part loops.",
            "A-B repeat: More (⋮) → A-B Repeat, start pe A, end pe B — wo hissa repeat hoga.",
            "A-B रिपीट: More (⋮) → A-B Repeat, शुरू में A और अंत में B दबाएँ।"),
        Topic("bookmark", listOf("bookmark", "yaad rakh", "mark"),
            "Bookmarks: More (⋮) → Bookmark adds the current time (gold dots on the seekbar).",
            "Bookmark: More (⋮) → Bookmark, abhi ka time save (seekbar pe gold dots).",
            "बुकमार्क: More (⋮) → Bookmark।"),
        Topic("sleep", listOf("sleep timer", "timer", "band ho jaye", "sote"),
            "Sleep timer: More (⋮) → Sleep timer → 15/30/60 min or end of video.",
            "Sleep timer: More (⋮) → Sleep timer → 15/30/60 min ya video khatam hone pe.",
            "स्लीप टाइमर: More (⋮) → Sleep timer।"),
        Topic("lock", listOf("lock", "touch lock", "bachche", "screen lock"),
            "Touch lock: tap the lock icon in the player's top bar; tap the lock again to unlock.",
            "Touch lock: player ke top bar mein lock icon, unlock ke liye phir se lock dabao.",
            "टच लॉक: प्लेयर के ऊपर लॉक आइकन दबाएँ।"),
        Topic("rotate", listOf("rotate", "landscape", "portrait", "orientation", "full screen", "fullscreen", "aspect", "zoom", "crop", "stretch", "fit"),
            "Full screen: just turn the phone — the player follows the sensor (landscape hides the bars). The rotate button pins an orientation. Videos always open in Fit; pinch to zoom or use the aspect button for Fill/Crop.",
            "Full screen: phone ghumao — player sensor follow karta hai. Rotate button se orientation fix. Video hamesha Fit mein khulti hai; zoom ke liye pinch ya aspect button.",
            "फ़ुल स्क्रीन: फ़ोन घुमाएँ। रोटेट बटन से दिशा फ़िक्स करें। ज़ूम के लिए पिंच करें।"),
        Topic("offline", listOf("offline", "offline se hatao", "remove from offline", "offline list"),
            "Offline: only files you downloaded yourself (⋮ → Download). Playing, viewing or sharing never adds one. ⋮ → Remove from offline deletes just the phone copy; the file stays in your Drive and Telegram.",
            "Offline: sirf wo files jo tumne khud download ki (⋮ → Download). Play/dekhne/share se file nahi aati. ⋮ → Offline se hatao sirf phone ki copy hatata hai; file Drive aur Telegram me rehti hai.",
            "ऑफ़लाइन: सिर्फ़ ख़ुद डाउनलोड की फ़ाइलें। ⋮ → ऑफ़लाइन से हटाएँ सिर्फ़ फ़ोन की कॉपी हटाता है; फ़ाइल Drive और Telegram में रहती है।"),
        Topic("download", listOf("download", "gallery", "save to phone"),
            "Download: long-press or ⋮ on a file → Download. Photos go to Pictures/GhostDrive, videos to Movies/GhostDrive, music to Music/GhostDrive, others to Download/GhostDrive. Downloads are always the original quality.",
            "Download: file pe ⋮ → Download. Photos Pictures/GhostDrive, videos Movies/GhostDrive, music Music/GhostDrive, baaki Download/GhostDrive mein. Download hamesha original quality.",
            "डाउनलोड: फ़ाइल पर ⋮ → Download। हमेशा ओरिजिनल क्वालिटी।"),
        Topic("upload", listOf("upload", "backup", "daalna", "add file"),
            "Upload: tap + New → Upload files (or share files to Ghost Drive from any app). They go to the folder you're in.",
            "Upload: + New → Upload files (ya kisi bhi app se Ghost Drive pe share). Jis folder mein ho wahin jaati hain.",
            "अपलोड: + New → Upload files।"),
        Topic("folders", listOf("folder", "move", "organize", "arrange"),
            "Folders: + New → Folder. To move, long-press items → Move. Or tell me: \"create a Movies folder\", \"put these 3 files in Movies\".",
            "Folders: + New → Folder. Move ke liye items long-press → Move. Ya mujhe bolo: \"Movies folder banao\", \"in files ko Movies mein daal do\".",
            "फ़ोल्डर: + New → Folder। मूव के लिए लंबा दबाएँ → Move।"),
        Topic("star", listOf("star", "favourite", "favorite", "starred"),
            "Star: ⋮ → Star. Starred items are in the Starred tab.",
            "Star: ⋮ → Star. Starred tab mein milenge.",
            "स्टार: ⋮ → Star। Starred टैब में मिलेंगे।"),
        Topic("order", listOf("my order", "sort", "custom order", "arrange order"),
            "Order: Files tab → Sort → Name / Date / Size / My order. In My order use the drag handles; the order syncs to your other phones.",
            "Order: Files tab → Sort → Name / Date / Size / My order. My order mein handles se upar-neeche; dusre phones pe bhi sync.",
            "क्रम: Files टैब → Sort → Name / Date / Size / My order।"),
        Topic("language", listOf("language", "bhasha", "hindi", "english", "hinglish", "भाषा"),
            "Language: Settings → Language → Hinglish / English / Hindi. Or tell me \"switch the language to English\".",
            "Language: Settings → Language → Hinglish / English / Hindi. Ya bolo \"language English kar do\".",
            "भाषा: Settings → Language।"),
        Topic("theme", listOf("theme", "dark mode", "light mode", "colour", "color"),
            "Theme: Settings → Theme → Dark / Light / System. Or tell me \"switch to dark theme\".",
            "Theme: Settings → Theme → Dark / Light / System. Ya bolo \"dark theme kar do\".",
            "थीम: Settings → Theme।"),
        Topic("ai", listOf("ai", "model", "gemma", "assistant", "chat history"),
            "Ghost AI runs fully on your phone. Common commands (find, count, details, open, play, settings, photo edits) work instantly without a model. Ghost AI never changes your files — delete, move and rename are done by you from the ⋮ menu. For free questions download a model in the AI screen: Fast (small) or Better (bigger). Chats are saved; answers keep writing even if you leave the app.",
            "Ghost AI poora phone pe chalta hai. Common commands (dhundo, ginti, details, kholo, chalao, settings, photo edit) bina model turant. Ghost AI files kabhi nahi badalta — delete, move, rename tum ⋮ menu se karo. Free sawaalon ke liye AI screen mein model download karo: Fast (chhota) ya Better (bada). Chats save hoti hain; app band karne pe bhi jawab likhta rehta hai.",
            "Ghost AI पूरी तरह फ़ोन पर चलता है। सामान्य कमांड तुरंत चलते हैं।"),
        Topic("attach", listOf("attach", "📎", "paperclip", "plus icon", "+ icon", "add file", "file kaise jode", "file jodo", "drive se file", "gallery se"),
            "In Ghost AI tap 📎 (left of the message box): \"From Drive\" (search, folders, pick many) or \"From phone\" (gallery/files). Picked files show as chips; your next message applies to them: \"remove background\", \"upscale\", \"trim to 1 min\", \"merge\", \"details\", \"what's in this\", \"play\". If you ask without a file, the picker opens by itself.",
            "Ghost AI mein 📎 dabao (message box ke left): \"Drive se\" (search, folder, kai files) ya \"Phone se\" (gallery/files). Chuni files chips ban jaati hain; agla message unpe chalega: \"background hata do\", \"upscale karo\", \"1 min tak trim karo\", \"merge karo\", \"details\", \"isme kya hai\", \"play karo\". Bina file ke bologe toh picker khud khul jayega.",
            "Ghost AI में 📎 दबाएँ: ड्राइव से या फ़ोन से फ़ाइल चुनें, फिर बताइए क्या करना है। बिना फ़ाइल के कहेंगे तो पिकर खुद खुलेगा।"),
        Topic("online", listOf("online", "gemini", "api key", "online mode", "better answers"),
            "Settings → Ghost AI Online: tap “Get a free key”, copy your free Ghost AI key (starts with AIza… or AQ.), paste it and turn it on. Then chat and photo/video questions get much better answers (your messages and the images you ask about go to the AI service your key belongs to). Off = everything stays on the phone.",
            "Settings → Ghost AI Online: “Free key lo” dabao, apni free Ghost AI key (AIza… ya AQ. se shuru hoti hai) copy karke daalo aur on karo. Phir chat aur photo/video ke jawab kaafi behtar aayenge (tab tumhare message aur poochi gayi photo key wali AI service ke paas jaati hai). Off = sab phone pe hi.",
            "Settings → Ghost AI Online: अपनी फ़्री Ghost AI key (AIza… या AQ. से शुरू) डालें और चालू करें।"),
        Topic("edit_photo", listOf("photo edit", "edit photo", "background", "crop photo", "filter", "enhance", "upscale", "image edit"),
            "Photo editing: open a photo → Edit (or ⋮ → Edit). Crop, rotate, filters, brightness/contrast/saturation, Auto-enhance, Remove background, Upscale ×2/×4. Saved as a new file; the original stays. Or say \"remove the background of this photo\".",
            "Photo edit: photo kholo → Edit (ya ⋮ → Edit). Crop, rotate, filters, brightness/contrast/saturation, Auto-enhance, Background hatao, Upscale ×2/×4. Nayi file banti hai, original rehti hai. Ya bolo \"is photo ka background hata do\".",
            "फ़ोटो एडिट: फ़ोटो खोलें → Edit। नई फ़ाइल बनती है, ओरिजिनल रहती है।"),
        Topic("edit_video", listOf("video edit", "edit video", "trim", "cut", "merge", "mute", "compress", "extract audio"),
            "Video editing: ⋮ → Edit on a video. Trim, cut a middle part, crop, rotate, speed, mute or replace audio, compress, merge clips, extract audio. Runs in the background and saves a new file. Or say \"trim this video to 1 minute\".",
            "Video edit: video pe ⋮ → Edit. Trim, beech ka hissa kaatna, crop, rotate, speed, mute/audio badlo, compress, clips jodo, audio nikalo. Background mein chalta hai, nayi file banti hai. Ya bolo \"is video ko 1 min tak trim karo\".",
            "वीडियो एडिट: ⋮ → Edit। बैकग्राउंड में चलता है, नई फ़ाइल बनती है।"),
        Topic("cache", listOf("cache", "storage", "space", "jagah", "memory"),
            "Streaming cache: Settings → Streaming & Cache sets how much phone space streaming may use; it's cleaned automatically. Only Download keeps permanent copies.",
            "Streaming cache: Settings → Streaming & Cache mein limit; apne aap saaf hota hai. Sirf Download permanent copy rakhta hai.",
            "कैश: Settings → Streaming & Cache।"),
        Topic("delete", listOf("delete", "trash", "recycle", "hatana", "mitana"),
            "Delete: ⋮ → Delete asks: Move to Bin (restore any time from drawer › Bin; stays in Telegram) or Delete permanently (deletes from Telegram too, can't be undone). Bin › Empty Bin also deletes permanently.",
            "Delete: ⋮ → Delete do option deta hai: Move to Bin (drawer › Bin se wapas, Telegram me rehti hai) ya Delete permanently (Telegram se bhi delete, wapas nahi aati). Bin › Empty Bin bhi permanently delete karta hai.",
            "डिलीट: ⋮ → Delete फ़ाइल को बिन में डालता है। Ghost Drive Telegram में कभी कुछ डिलीट नहीं करता। सिर्फ़ Offline से हटाना है? ⋮ → ऑफ़लाइन से हटाएँ।"),
        Topic("streaming", listOf("stream", "streaming", "loading", "online play", "buffer"),
            "Streaming: tap any video/audio and it plays right away from Telegram, from wherever you seek — no full download. A small spinner shows only when it's actually waiting.",
            "Streaming: koi bhi video/audio tap karo, Telegram se turant chalta hai, kahin bhi seek karo — poora download nahi. Spinner sirf tab jab sach mein ruk raha ho.",
            "स्ट्रीमिंग: टैप करें, तुरंत चलता है, कहीं भी सीक करें।"),
    )

    fun topicFor(q: String): String? {
        val l = " " + q.lowercase() + " "
        var best: Topic? = null
        var bestScore = 0
        for (t in topics) {
            val s = t.keys.sumOf { k -> if (wordMatch(l, k)) k.length else 0 }
            if (s > bestScore) { bestScore = s; best = t }
        }
        return best?.id
    }

    private val cache = HashMap<String, Regex>()
    private fun wordMatch(text: String, key: String): Boolean {
        val r = cache.getOrPut(key) { Regex("(?<![\\p{L}\\d])" + Regex.escape(key) + "(?![\\p{L}\\d])") }
        return r.containsMatchIn(text)
    }

    fun answer(topicId: String?, lang: AppLang): String {
        val t = topics.firstOrNull { it.id == topicId }
        if (t == null) {
            val head = when (lang) {
                AppLang.ENGLISH -> "I can help with:"
                AppLang.HINDI -> "मैं इनमें मदद कर सकता हूँ:"
                AppLang.HINGLISH -> "Main in sab mein help kar sakta hoon:"
            }
            return head + "\n• player (volume 200%, subtitles, speed, PiP)\n• files (upload, download, folders, star, order, delete)\n• editing (photo & video)\n• settings (language, theme, cache)\n" +
                when (lang) {
                    AppLang.ENGLISH -> "Ask e.g. \"how do I add subtitles?\""
                    AppLang.HINDI -> "जैसे पूछें: \"सबटाइटल कैसे लगाएँ?\""
                    AppLang.HINGLISH -> "Jaise pucho: \"subtitle kaise lagaun?\""
                }
        }
        return when (lang) { AppLang.ENGLISH -> t.en; AppLang.HINDI -> t.hi; AppLang.HINGLISH -> t.hing }
    }

    /** Compact version of the guide for the model prompt (only the matching topic, to keep prompts short). */
    fun promptSnippet(q: String): String? = topicFor(q)?.let { id -> topics.first { it.id == id }.en }
}
