package com.ghostsensei.drive.ui.settings

/** v2.7 Settings pages (the top-level categories). */
enum class SettingsPage { ACCOUNT, APPEARANCE, LANGUAGE, AI, PLAYER, EDITING, UPLOADS, STORAGE, NOTIFICATIONS, PRIVACY, ABOUT }

/**
 * The searchable list of every setting row: which page it lives on, its title (English + Hinglish) and extra
 * keywords (Hindi / Hinglish / English words people type). Pure Kotlin so it is unit-tested.
 */
object SettingsIndex {
    /** Direct actions: a search hit with a non-null [Entry.action] opens that feature itself, not its page. */
    const val ACTION_READING_VOICES = "reading_voices"

    data class Entry(val page: SettingsPage, val en: String, val hing: String, val keywords: String = "", val action: String? = null)

    val ALL: List<Entry> = listOf(
        Entry(SettingsPage.ACCOUNT, "Your name", "Tera naam", "name naam account profile user ghost ai greeting"),
        Entry(SettingsPage.ACCOUNT, "Telegram account", "Telegram account", "phone number login telegram"),
        Entry(SettingsPage.ACCOUNT, "Log out", "Logout", "logout sign out signout nikal"),
        Entry(SettingsPage.APPEARANCE, "Animation", "Animation", "animation speed slow fast off smooth bouncy fade motion"),
        Entry(SettingsPage.APPEARANCE, "Theme", "Theme", "dark light amoled black night mode system theme"),
        Entry(SettingsPage.APPEARANCE, "Accent colour", "Accent colour", "color colour rang accent"),
        Entry(SettingsPage.APPEARANCE, "Text size", "Text size", "font size bada chhota text large small"),
        Entry(SettingsPage.APPEARANCE, "Default view", "Default view", "grid list view layout"),
        Entry(SettingsPage.LANGUAGE, "App language", "App ki bhasha", "language bhasha hindi english hinglish bengali marathi tamil telugu gujarati urdu kannada odia malayalam punjabi assamese nepali konkani maithili sanskrit"),
        Entry(SettingsPage.LANGUAGE, "Ghost AI reply language", "Ghost AI ki jawab bhasha", "chat language reply bhasha ai"),
        Entry(SettingsPage.AI, "Ghost AI models", "Ghost AI models", "model light smart download install plugin offline ai"),
        Entry(SettingsPage.AI, "Ghost AI Online (Ghost AI key)", "Ghost AI Online (Ghost AI key)", "online gemini api key internet"),
        Entry(SettingsPage.AI, "Understand photos (AI)", "Photo samjho (AI)", "photo samjho understand content index temple mandir labels search"),
        Entry(SettingsPage.AI, "Clear chat history", "Chat history saaf karo", "chat history delete clear"),
        // Direct route: search opens the Reading voices dialog itself, not just the AI page.
        Entry(SettingsPage.AI, "Reading voices", "Reading voices (awaaz)",
            "tts voice voices reading natural hindi awaaz aavaaz voiceover speak speech sound audio bolna sunna male female offline \u0906\u0935\u093e\u091c\u093c \u0906\u0935\u093e\u091c \u092c\u094b\u0932\u0928\u093e \u0938\u0941\u0928\u0928\u093e",
            action = ACTION_READING_VOICES),
        Entry(SettingsPage.AI, "Custom model links (Advanced)", "Custom model links (Advanced)", "url link advanced custom"),
        Entry(SettingsPage.PLAYER, "Default speed", "Default speed", "speed playback video player"),
        Entry(SettingsPage.PLAYER, "Swipe gestures", "Swipe gestures", "gesture swipe volume brightness seek"),
        Entry(SettingsPage.PLAYER, "Resume where you left", "Wahin se shuru karo", "resume continue position"),
        Entry(SettingsPage.PLAYER, "Background play", "Background play", "background audio music screen off"),
        Entry(SettingsPage.PLAYER, "Picture-in-picture", "Chhoti window (PiP)", "pip popup picture window"),
        Entry(SettingsPage.PLAYER, "Subtitle size", "Subtitle size", "subtitle caption srt size"),
        Entry(SettingsPage.PLAYER, "Default aspect ratio", "Default aspect ratio", "aspect ratio fit fill zoom stretch"),
        Entry(SettingsPage.PLAYER, "Seek step", "Seek step", "seek skip double tap forward rewind seconds"),
        Entry(SettingsPage.PLAYER, "Volume boost limit", "Volume boost limit", "volume boost loud 200"),
        Entry(SettingsPage.PLAYER, "Controls auto-hide", "Controls auto-hide", "controls hide timeout"),
        Entry(SettingsPage.EDITING, "Export quality", "Export quality", "export quality save editor photo video"),
        Entry(SettingsPage.EDITING, "Watermark text", "Watermark text", "watermark logo text editor"),
        Entry(SettingsPage.UPLOADS, "Camera auto-backup", "Camera auto-backup", "backup camera gallery upload auto"),
        Entry(SettingsPage.UPLOADS, "Wi-Fi only", "Sirf Wi-Fi pe", "wifi data mobile network"),
        Entry(SettingsPage.STORAGE, "Streaming cache limit", "Streaming cache limit", "cache storage space limit"),
        Entry(SettingsPage.STORAGE, "Clear cache", "Cache saaf karo", "clear cache free space storage"),
        Entry(SettingsPage.NOTIFICATIONS, "Notifications", "Notifications", "notification alert sound channel"),
        Entry(SettingsPage.PRIVACY, "App lock (PIN / fingerprint)", "App lock (PIN / fingerprint)", "lock pin fingerprint biometric password security"),
        Entry(SettingsPage.PRIVACY, "Hide content in recents", "Recents mein chhupao", "secure screenshot recent apps hide privacy"),
        Entry(SettingsPage.PRIVACY, "Terms and Privacy policy", "Terms aur Privacy policy", "terms privacy policy legal"),
        Entry(SettingsPage.ABOUT, "Version", "Version", "version about update"),
        Entry(SettingsPage.ABOUT, "How it works", "Kaise kaam karta hai", "how help works telegram"),
        Entry(SettingsPage.ABOUT, "Licences", "Licences", "license licence open source credits"),
    )

    /** Every word of [query] must appear in the title or keywords (case-insensitive). Blank → nothing. */
    fun search(query: String): List<Entry> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return ALL.filter { e ->
            val hay = (e.en + " " + e.hing + " " + e.keywords + " " + e.page.name).lowercase()
            words.all { hay.contains(it) }
        }
    }
}
