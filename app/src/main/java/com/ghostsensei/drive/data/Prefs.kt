package com.ghostsensei.drive.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.core.MetaPlaylist
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

data class ApiCredentials(val apiId: Int, val apiHash: String)

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

enum class AppLang(val tag: String, val label: String) {
    HINGLISH("hi-Latn", "Hinglish"),
    ENGLISH("en", "English"),
    HINDI("hi", "हिंदी (Hindi)"),
}


/**
 * v2.7: the app's UI language (string resources + dates/numbers via the per-app locale). [style] is the
 * AppLang used by the inline tr(en, hinglish, hindi) texts; languages without inline texts use English there.
 */
enum class UiLocale(
    val tag: String, val nativeName: String, val englishName: String, val style: AppLang,
    /** v2.9.17: listed under "International" in the picker (languages for people outside India). */
    val international: Boolean = false,
    /** v2.9.17: speech (voice typing / read-aloud) language for the international locales. */
    val speechTag: String? = null,
) {
    HINGLISH("hi-Latn", "Hinglish", "Hinglish", AppLang.HINGLISH),
    ENGLISH("en", "English", "English", AppLang.ENGLISH),
    HINDI("hi", "हिंदी", "Hindi", AppLang.HINDI),
    BENGALI("bn", "বাংলা", "Bengali", AppLang.ENGLISH),
    MARATHI("mr", "मराठी", "Marathi", AppLang.ENGLISH),
    TELUGU("te", "తెలుగు", "Telugu", AppLang.ENGLISH),
    TAMIL("ta", "தமிழ்", "Tamil", AppLang.ENGLISH),
    GUJARATI("gu", "ગુજરાતી", "Gujarati", AppLang.ENGLISH),
    URDU("ur", "اردو", "Urdu", AppLang.ENGLISH),
    KANNADA("kn", "ಕನ್ನಡ", "Kannada", AppLang.ENGLISH),
    ODIA("or", "ଓଡ଼ିଆ", "Odia", AppLang.ENGLISH),
    MALAYALAM("ml", "മലയാളം", "Malayalam", AppLang.ENGLISH),
    PUNJABI("pa", "ਪੰਜਾਬੀ", "Punjabi", AppLang.ENGLISH),
    ASSAMESE("as", "অসমীয়া", "Assamese", AppLang.ENGLISH),
    NEPALI("ne", "नेपाली", "Nepali", AppLang.ENGLISH),
    KONKANI("kok", "कोंकणी", "Konkani", AppLang.ENGLISH),
    MAITHILI("mai", "मैथिली", "Maithili", AppLang.ENGLISH),
    SANSKRIT("sa", "संस्कृतम्", "Sanskrit", AppLang.ENGLISH),

    // v2.9.17 (Kanha 9:36 AM Nov 4: "Indian ke alawa language add karo jisse bahar ke log bhi download kar paye").
    // Their res/values-xx/strings.xml are translated; the inline tr() texts show English (style ENGLISH), like the Indian ones.
    SPANISH("es", "Español", "Spanish", AppLang.ENGLISH, true, "es-ES"),
    PORTUGUESE_BR("pt-BR", "Português (Brasil)", "Portuguese (Brazil)", AppLang.ENGLISH, true, "pt-BR"),
    ARABIC("ar", "العربية", "Arabic", AppLang.ENGLISH, true, "ar"),
    INDONESIAN("in", "Bahasa Indonesia", "Indonesian", AppLang.ENGLISH, true, "id-ID"),
    FRENCH("fr", "Français", "French", AppLang.ENGLISH, true, "fr-FR"),
    GERMAN("de", "Deutsch", "German", AppLang.ENGLISH, true, "de-DE"),
    RUSSIAN("ru", "Русский", "Russian", AppLang.ENGLISH, true, "ru-RU"),
    TURKISH("tr", "Türkçe", "Turkish", AppLang.ENGLISH, true, "tr-TR"),
    VIETNAMESE("vi", "Tiếng Việt", "Vietnamese", AppLang.ENGLISH, true, "vi-VN"),
    JAPANESE("ja", "日本語", "Japanese", AppLang.ENGLISH, true, "ja-JP"),
    KOREAN("ko", "한국어", "Korean", AppLang.ENGLISH, true, "ko-KR"),
    CHINESE_SIMPLIFIED("zh-CN", "简体中文", "Chinese (Simplified)", AppLang.ENGLISH, true, "zh-CN"),
    FILIPINO("fil", "Filipino", "Filipino", AppLang.ENGLISH, true, "fil-PH"),
    THAI("th", "ไทย", "Thai", AppLang.ENGLISH, true, "th-TH"),
    PERSIAN("fa", "فارسی", "Persian", AppLang.ENGLISH, true, "fa-IR"),
    ITALIAN("it", "Italiano", "Italian", AppLang.ENGLISH, true, "it-IT");

    /** v2.9.17: Arabic and Persian (and Urdu) lay out right-to-left. */
    val rtl: Boolean get() = tag == "ar" || tag == "fa" || tag == "ur"

    companion object {
        fun fromLegacy(l: AppLang): UiLocale = when (l) {
            AppLang.HINGLISH -> HINGLISH
            AppLang.ENGLISH -> ENGLISH
            AppLang.HINDI -> HINDI
        }
        fun fromTag(tag: String?): UiLocale? {
            val t = tag?.trim()?.replace('_', '-') ?: return null
            entries.firstOrNull { it.tag.equals(t, ignoreCase = true) }?.let { return it }
            // v2.9.17: the same languages under the other codes a phone may report
            val lang = t.substringBefore('-').lowercase(java.util.Locale.ROOT)
            return when {
                lang == "id" || lang == "in" -> INDONESIAN
                lang == "tl" || lang == "fil" -> FILIPINO
                lang == "pt" -> PORTUGUESE_BR
                lang == "zh" && !t.contains("Hant", ignoreCase = true) && !t.endsWith("-TW", true) && !t.endsWith("-HK", true) && !t.endsWith("-MO", true) -> CHINESE_SIMPLIFIED
                else -> null
            }
        }
        /** v2.9.17: the picker's two groups — Hinglish/English/Hindi + Indian languages first, then International. */
        val indian: List<UiLocale> get() = entries.filter { !it.international }
        val world: List<UiLocale> get() = entries.filter { it.international }
        /**
         * Stored v2.7 choice wins; otherwise the old (v2.0–v2.6) AppLang name; otherwise [default].
         * v2.9.8: a new install starts in English (was Hinglish); an update keeps what it had.
         */
        fun fromStored(uiLocaleName: String?, legacyLangName: String?, default: UiLocale = HINGLISH): UiLocale =
            uiLocaleName?.let { n -> entries.firstOrNull { it.name == n } }
                ?: legacyLangName?.let { n -> AppLang.entries.firstOrNull { it.name == n } }?.let { fromLegacy(it) }
                ?: default

        /** v2.9.8: default UI language — English on a fresh install, Hinglish for an update that never chose one. */
        fun defaultFor(freshInstall: Boolean): UiLocale = if (freshInstall) ENGLISH else HINGLISH
    }
}

/** v2.7 accent colours (index stored in prefs "accent"; 0 = the Ghost violet). */
object Accents {
    val ARGB: List<Long> = listOf(0xFF7C5CFF, 0xFF2F8CFF, 0xFF00B8A9, 0xFF22C55E, 0xFFFFB020, 0xFFFF6B35, 0xFFFF4D8D, 0xFFE53935)
    val NAMES: List<String> = listOf("Ghost violet", "Electric blue", "Teal", "Green", "Gold", "Orange", "Pink", "Red")
}

/** v2.7 font sizes: small / normal / large → a font scale multiplier. */
enum class FontSize(val scale: Float) { SMALL(0.9f), NORMAL(1.0f), LARGE(1.15f), HUGE(1.3f) }

/** Settings & persistent state. api_id / api_hash live in EncryptedSharedPreferences. */
class Prefs(context: Context) {
    private val appContext = context.applicationContext
    // Pin storage and preferences to the same account for this instance, including in-flight callers.
    private val accountId = Accounts.activeId(context)
    private val packagedApi by lazy { PackagedApi.read { appContext.assets.open(PackagedApi.ASSET) } }
    // v2.9.45: LAZY — EncryptedSharedPreferences/keystore init can take seconds on some phones and used to
    // block Application.onCreate (intermittent black launch). First secure read now happens in
    // loadSecureStateBlocking(), which Graph calls on a background thread before the UI leaves the splash.
    private val secure: SharedPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { openSecure(context) }
    private val plain: SharedPreferences = context.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE)
    /**
     * v2.9.46 multi-login: account-scoped state (the account's index/sync cursors, offline saves, folders,
     * playlists, per-chat languages). Lives in its own file per account so a second login never sees or
     * overwrites the first account's data; app settings (theme, cache, player...) stay global in [plain].
     */
    private val acct: SharedPreferences = context.getSharedPreferences(
        AccountsStore.uiPrefsName(accountId), Context.MODE_PRIVATE,
    )

    init {
        // One-time: the original account's keys move from ghost_ui into its account file (copy, then remove).
        if (!acct.getBoolean("acct_migrated_v2946", false)) {
            val keys = setOf(
                "meta_msg", "last_full_sync", "auto_backup", "auto_backup_since",
                "folder_orders_json", "playlists_json", "offline_generation", "perm_msgs", "perm_files",
            )
            val e = acct.edit()
            var moved = false
            plain.all.forEach { (k, v) ->
                if (k in keys || k.startsWith("chat_lang_")) {
                    when (v) {
                        is Long -> e.putLong(k, v)
                        is Int -> e.putInt(k, v)
                        is Boolean -> e.putBoolean(k, v)
                        is String -> e.putString(k, v)
                        is Set<*> -> @Suppress("UNCHECKED_CAST") e.putStringSet(k, v as? Set<String> ?: emptySet())
                    }
                    moved = true
                }
            }
            e.putBoolean("acct_migrated_v2946", true).apply()
            if (moved) plain.edit { keys.forEach { remove(it) }; plain.all.keys.filter { it.startsWith("chat_lang_") }.forEach { remove(it) } }
            // The kept-offline files of the original account move into its account-scoped folder too.
            val gen = acct.getLong("offline_generation", 0L)
            val oldDir = java.io.File(context.filesDir, "offline/session-$gen")
            val newDir = java.io.File(context.filesDir, "offline/session-${accountId}-$gen")
            if (oldDir.exists() && !newDir.exists()) runCatching { oldDir.renameTo(newDir) }
        }
    }
    /** v2.9.8: nothing saved yet = a new install (read before anything below writes). */
    private val freshInstall: Boolean = plain.all.isEmpty() || plain.getBoolean("fresh_install_v298", false)
    private val json = Json { ignoreUnknownKeys = true }

    private val _api = MutableStateFlow<ApiCredentials?>(null)
    val api: StateFlow<ApiCredentials?> = _api.asStateFlow()

    /** Suspend until [loadSecureStateBlocking] has completed successfully. */
    suspend fun awaitSecureLoaded() { secureLoaded.first { it } }

    /** True once the encrypted store has been opened and api/terms/online-key state is loaded. Never set on failure. */
    private val _secureLoaded = MutableStateFlow(false)
    val secureLoaded: StateFlow<Boolean> = _secureLoaded.asStateFlow()
    /**
     * True when opening/reading the encrypted store failed (keystore unavailable, corrupt file).
     * The encrypted file is left untouched and the app must NOT fall through to login (a silent
     * re-login could overwrite credentials we failed to READ). The UI offers an explicit Retry.
     */
    private val _secureLoadFailed = MutableStateFlow(false)
    val secureLoadFailed: StateFlow<Boolean> = _secureLoadFailed.asStateFlow()
    private val secureLoadLock = Any()

    /**
     * Opens the encrypted store and loads every secure-backed startup value (api credentials, terms
     * acceptance, online key). Success sets [secureLoaded]; any failure (including thread interrupt)
     * sets [secureLoadFailed] and leaves state unloaded - failure is never treated as "no credentials".
     * Idempotent. Call from a BACKGROUND thread; Graph calls it during init, synchronously under
     * Robolectric so tests keep the old eager behavior.
     */
    fun loadSecureStateBlocking() {
        if (_secureLoaded.value) return
        synchronized(secureLoadLock) {
            if (_secureLoaded.value) return
            _secureLoadFailed.value = false
            try {
                // Probe first: any keystore/store failure throws HERE, before anything reads defaults.
                val terms = secure.getString("terms_accepted", null)
                _api.value = readApi() ?: builtInApi()
                _termsAccepted.value = com.ghostsensei.drive.core.TermsInfo.isAccepted(terms)
                _onlineKey.value = secure.getString("gemini_key", "") ?: ""
                _customAiKey.value = secure.getString("custom_ai_key", "") ?: ""
                _secureLoaded.value = true
            } catch (t: Throwable) {
                if (t is InterruptedException) Thread.currentThread().interrupt()
                _secureLoadFailed.value = true
            }
        }
    }

    /** User-triggered retry from the startup error screen. */
    fun retrySecureLoad() {
        if (!_secureLoaded.value) loadSecureStateBlocking()
    }

    private val _theme = MutableStateFlow(
        runCatching { ThemeMode.valueOf(plain.getString("theme", "DARK") ?: "DARK") }.getOrDefault(ThemeMode.DARK)
    )
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    // v2.7: the UI locale (18 languages). Old installs map their stored AppLang ("lang") to the matching locale.
    private val _uiLocale = MutableStateFlow(UiLocale.fromStored(plain.getString("ui_locale", null), plain.getString("lang", null), UiLocale.defaultFor(freshInstall)))

    /** v2.9.8: has the person picked a language (the picker shown before login)? */
    private val _langChosen = MutableStateFlow(plain.getBoolean("lang_chosen", plain.contains("ui_locale")).also {
        if (freshInstall) plain.edit { putBoolean("fresh_install_v298", true) }   // stays "fresh" until a language is chosen
    })
    val langChosen: StateFlow<Boolean> = _langChosen.asStateFlow()
    fun chooseLanguage(u: UiLocale) {
        plain.edit { putBoolean("lang_chosen", true); putBoolean("fresh_install_v298", false) }
        _langChosen.value = true
        setUiLocale(u)
    }
    val uiLocale: StateFlow<UiLocale> = _uiLocale.asStateFlow()

    /** Text style of the inline tr() texts = the chosen UI locale's style. */
    private val _lang = MutableStateFlow(_uiLocale.value.style)
    val lang: StateFlow<AppLang> = _lang.asStateFlow()

    private val _grid = MutableStateFlow(plain.getBoolean("grid", false))
    val grid: StateFlow<Boolean> = _grid.asStateFlow()

    // v2.9.8: the app keeps (almost) nothing — default 150 MB, choices 50–200 MB; a bigger old value moves to 150 MB once.
    private val _streamCacheCapMb = MutableStateFlow(run {
        if (!plain.getBoolean("cap_migrated_v298", false)) {
            val m = com.ghostsensei.drive.core.CacheTrim.migrateCap(if (plain.contains("stream_cache_cap_mb")) plain.getInt("stream_cache_cap_mb", 300) else null)
            plain.edit { putInt("stream_cache_cap_mb", m); putBoolean("cap_migrated_v298", true) }
        }
        plain.getInt("stream_cache_cap_mb", com.ghostsensei.drive.core.CacheTrim.DEFAULT_CAP_MB).coerceIn(50, 200)
    })
    val streamCacheCapMb: StateFlow<Int> = _streamCacheCapMb.asStateFlow()

    // v2.9.46 (Shakti: "cache clear ke section mein add kar do - video dekhne ke kitne minute/second baad temporary
    // cache clear ho; default 1 minute; 10 minute chune toh 10 minute baad apne aap clear"): how long a closed
    // video's local copy stays on the phone before it is cleared. Telegram/Drive originals are never deleted.
    private val _cacheClearAfterSec = MutableStateFlow(plain.getInt("cache_clear_after_sec", com.ghostsensei.drive.core.CacheClearSetting.DEFAULT_SEC).let { com.ghostsensei.drive.core.CacheClearSetting.clamp(it) })
    val cacheClearAfterSec: StateFlow<Int> = _cacheClearAfterSec.asStateFlow()

    private val _videoCacheMb = MutableStateFlow(com.ghostsensei.drive.core.VideoCacheSetting.clamp(plain.getInt("video_cache_mb", com.ghostsensei.drive.core.VideoCacheSetting.DEFAULT_MB)))
    val videoCacheMb: StateFlow<Int> = _videoCacheMb.asStateFlow()
    fun setVideoCacheMb(mb: Int) {
        val c = com.ghostsensei.drive.core.VideoCacheSetting.clamp(mb)
        plain.edit { putInt("video_cache_mb", c) }
        _videoCacheMb.value = c
    }

    private val _aiModelUrl = MutableStateFlow(
        plain.getString("ai_url_smart_v27", "") ?: ""
    )
    val aiModelUrl: StateFlow<String> = _aiModelUrl.asStateFlow()

    // v2.9.7: Terms & Conditions + Privacy Policy agreement (encrypted prefs; reset on logout, re-asked when the version changes)
    private val _termsAccepted = MutableStateFlow(false)   // real value: loadSecureStateBlocking()
    val termsAccepted: StateFlow<Boolean> = _termsAccepted.asStateFlow()
    fun acceptTerms() {
        runCatching { secure.edit(commit = true) { putString("terms_accepted", com.ghostsensei.drive.core.TermsInfo.record(System.currentTimeMillis())) } }
        _termsAccepted.value = true
    }
    fun resetTerms() {
        runCatching { secure.edit(commit = true) { remove("terms_accepted") } }
        _termsAccepted.value = false
    }

    // v2.6: the user's own name (Ghost AI greets them by it) — stored on this phone only
    private val _userName = MutableStateFlow(plain.getString("user_name", "") ?: "")
    val userName: StateFlow<String> = _userName.asStateFlow()
    fun setUserName(n: String) { val v = n.trim().take(40); plain.edit { putString("user_name", v) }; _userName.value = v }

    // v2.6 Ghost AI Online: the user's own Gemini API key (encrypted), on/off
    private val _onlineKey = MutableStateFlow("")   // real value: loadSecureStateBlocking()
    val onlineKey: StateFlow<String> = _onlineKey.asStateFlow()
    fun setOnlineKey(k: String) { val v = com.ghostsensei.drive.ai.GhostKey.clean(k); secure.edit { putString("gemini_key", v) }; _onlineKey.value = v; setOnline(v.isNotEmpty()) } // v2.9.13: a saved key turns Online on
    /** v2.9.15: AI/Live subtitles removed — the old separate subtitles key is wiped from the secure store once. */
    fun dropOldSubtitleKey() { runCatching { secure.edit { remove("speech_key") } } }
    /**
     * v2.9.13 (Kanha, Nov 4 1:24 AM: chat showed "Turn on Ghost AI" with a valid key — the Online switch was off and the
     * chat sat on an offline model that was never downloaded). Online is the default: once on upgrade, a phone that has
     * a key gets Online switched on (the switch stays, so anyone can turn it off again).
     */
    private val _online = MutableStateFlow(
        if (!plain.getBoolean("online_default_v2913", false)) {
            val hasKey = _onlineKey.value.isNotBlank()
            val on = plain.getBoolean("ai_online", false) || hasKey
            plain.edit { putBoolean("ai_online", on); putBoolean("online_default_v2913", true) }
            on
        } else plain.getBoolean("ai_online", false)
    )
    val online: StateFlow<Boolean> = _online.asStateFlow()
    fun setOnline(on: Boolean) { plain.edit { putBoolean("ai_online", on) }; _online.value = on }
    val onlineReady: Boolean get() = _online.value && _onlineKey.value.isNotBlank()

    // v2.9.63 (Kanha, Nov 24: "kisi bhi AI tool ka API dal sakte"): an optional OpenAI-compatible chat
    // endpoint he configures himself (endpoint + model + his own key). Google Gemini stays the default and
    // is untouched; ai_provider switches the online chat path. Text chat only on custom (no media upload).
    private val _aiProvider = MutableStateFlow(plain.getString("ai_provider", "google") ?: "google")
    val aiProvider: StateFlow<String> = _aiProvider.asStateFlow()
    fun setAiProvider(p: String) { val v = if (p == "custom") "custom" else "google"; plain.edit { putString("ai_provider", v) }; _aiProvider.value = v }
    private val _customAiEndpoint = MutableStateFlow(plain.getString("ai_custom_endpoint", "") ?: "")
    val customAiEndpoint: StateFlow<String> = _customAiEndpoint.asStateFlow()
    fun setCustomAiEndpoint(v: String) { val s = v.trim(); plain.edit { putString("ai_custom_endpoint", s) }; _customAiEndpoint.value = s }
    private val _customAiModel = MutableStateFlow(plain.getString("ai_custom_model", "") ?: "")
    val customAiModel: StateFlow<String> = _customAiModel.asStateFlow()
    fun setCustomAiModel(v: String) { val s = v.trim(); plain.edit { putString("ai_custom_model", s) }; _customAiModel.value = s }
    private val _customAiKey = MutableStateFlow("")   // real value: loadSecureStateBlocking()
    val customAiKey: StateFlow<String> = _customAiKey.asStateFlow()
    fun setCustomAiKey(k: String) { val v = com.ghostsensei.drive.ai.GhostKey.clean(k); secure.edit { putString("custom_ai_key", v) }; _customAiKey.value = v }
    /** Custom provider is usable: chosen AND fully configured. */
    val customAiReady: Boolean get() = _aiProvider.value == "custom" && _customAiEndpoint.value.isNotBlank() && _customAiModel.value.isNotBlank() && _customAiKey.value.isNotBlank()

    // v2.7: sticky reply language per chat ("Hindi main bol") — key = session id
    fun chatLang(sessionId: Long): String = acct.getString("chat_lang_$sessionId", "") ?: ""
    fun setChatLang(sessionId: Long, v: String) { acct.edit { putString("chat_lang_$sessionId", v) } }

    // v2.7: shared simple settings (written by Settings, read by features)
    fun plainString(key: String, def: String = ""): String = plain.getString(key, def) ?: def

    /** v2.9.46 multi-login: per-account UI state (last tab/folder/sort) - see [acct]. */
    fun acctString(key: String, def: String = ""): String = acct.getString(key, def) ?: def
    fun acctBool(key: String): Boolean = acct.getBoolean(key, false)
    fun setAcctString(key: String, v: String) { acct.edit { putString(key, v) } }
    fun setPlainString(key: String, v: String) { plain.edit { putString(key, v) } }
    fun plainInt(key: String, def: Int = 0): Int = plain.getInt(key, def)
    fun setPlainInt(key: String, v: Int) { plain.edit { putInt(key, v) } }

    fun plainBool(key: String): Boolean = plain.getBoolean(key, false)
    fun setPlainBool(key: String, v: Boolean) { plain.edit { putBoolean(key, v) } }

    // v2.4: model choice (Fast default) + editable URL for the Fast model
    private val _aiModel = MutableStateFlow(
        // v2.7: Light (Qwen2.5 1.5B) / Smart (Gemma 3n E2B). First run picks by RAM; the v2.6 Fast/Better choice is not carried over.
        plain.getString("ai_model_v27", null)?.let { s -> runCatching { com.ghostsensei.drive.ai.AiModel.valueOf(s) }.getOrNull() }
            ?: com.ghostsensei.drive.ai.AiModel.defaultFor(context)
    )
    val aiModel: StateFlow<com.ghostsensei.drive.ai.AiModel> = _aiModel.asStateFlow()
    fun setAiModel(m: com.ghostsensei.drive.ai.AiModel) { plain.edit { putString("ai_model_v27", m.name) }; _aiModel.value = m }

    /** v2.7: optional custom URL for the Light model; blank = the built-in verified mirrors. */
    private val _aiModelUrlFast = MutableStateFlow(plain.getString("ai_url_light_v27", "") ?: "")
    val aiModelUrlFast: StateFlow<String> = _aiModelUrlFast.asStateFlow()
    fun setAiModelUrlFast(url: String) {
        val u = url.trim()
        plain.edit { putString("ai_url_light_v27", u) }; _aiModelUrlFast.value = u
    }
    /** Custom URL for the chosen model, or "" for the built-in mirrors. */
    fun currentModelUrl(): String = when (_aiModel.value) {
        com.ghostsensei.drive.ai.AiModel.LIGHT -> _aiModelUrlFast.value
        com.ghostsensei.drive.ai.AiModel.SMART -> _aiModelUrl.value
        com.ghostsensei.drive.ai.AiModel.SMALL -> ""
    }


    private val _folderOrders = MutableStateFlow(readFolderOrders())
    val folderOrders: StateFlow<Map<String, List<String>>> = _folderOrders.asStateFlow()

    private val _playlists = MutableStateFlow(readPlaylists())
    val playlists: StateFlow<List<MetaPlaylist>> = _playlists.asStateFlow()

    private fun readApi(): ApiCredentials? {
        val id = secure.getInt("api_id", 0)
        val hash = secure.getString("api_hash", null)
        return if (id > 0 && !hash.isNullOrBlank()) ApiCredentials(id, hash) else null
    }

    /** Developer-app credentials added only during local packaging, with the legacy compile-time fallback retained. */
    fun builtInApi(): ApiCredentials? = runCatching {
        packagedApi ?: com.ghostsensei.drive.td.LoginAuth.effective(null, com.ghostsensei.drive.BuildConfig.GD_API_ID, com.ghostsensei.drive.BuildConfig.GD_API_HASH)
    }.getOrNull()

    val hasBuiltInApi: Boolean get() = builtInApi() != null

    /** The user's own api_id/api_hash ("Use your own API ID", Settings > Advanced), or null = built-in. */
    val apiOverride: ApiCredentials? get() = readApi()?.takeIf { it != builtInApi() }

    /** Removes only the user's own api_id/api_hash (back to the built-in ones). Other secure prefs stay. */
    fun clearApiOverride() {
        secure.edit { remove("api_id"); remove("api_hash") }
        _api.value = builtInApi()
    }

    fun saveApi(c: ApiCredentials) {
        // v2.7: saving the built-in credentials = "no override" (so Graph.changeCredentials(builtIn) clears it).
        if (c == builtInApi()) { clearApiOverride(); return }
        secure.edit {
            putInt("api_id", c.apiId)
            putString("api_hash", c.apiHash)
        }
        _api.value = c
    }

    fun clearApi() {
        secure.edit { clear() }
        _api.value = null
    }

    var metaMessageId: Long
        get() = acct.getLong("meta_msg", 0L)
        set(v) = acct.edit { putLong("meta_msg", v) }

    var lastFullSync: Long
        get() = acct.getLong("last_full_sync", 0L)
        set(v) = acct.edit { putLong("last_full_sync", v) }

    fun setTheme(t: ThemeMode) {
        plain.edit { putString("theme", t.name) }
        _theme.value = t
    }

    /** Old API (Ghost AI "language badlo", v2.6 code): picks the matching UI locale. */
    fun setLang(l: AppLang) = setUiLocale(UiLocale.fromLegacy(l))

    fun setUiLocale(u: UiLocale) {
        plain.edit { putString("ui_locale", u.name); putString("lang", u.style.name) }
        _uiLocale.value = u
        _lang.value = u.style
        runCatching {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(u.tag))
        }
    }

    fun applySavedLocale() {
        runCatching {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(_uiLocale.value.tag))
        }
    }

    // ---- v2.7 Settings: appearance
    private val _accent = MutableStateFlow(plain.getInt("accent", 0).coerceIn(0, Accents.ARGB.size - 1))
    val accent: StateFlow<Int> = _accent.asStateFlow()
    fun setAccent(i: Int) { val v = i.coerceIn(0, Accents.ARGB.size - 1); plain.edit { putInt("accent", v); remove("accent_custom") }; _accent.value = v; _customAccent.value = null }

    // v2.9.8: custom accent (#RRGGBB typed or picked); overrides the 8 presets while set
    private val _customAccent = MutableStateFlow<Long?>(plain.getLong("accent_custom", 0L).takeIf { it != 0L })
    val customAccent: StateFlow<Long?> = _customAccent.asStateFlow()
    fun setCustomAccent(argb: Long?) {
        plain.edit { if (argb == null) remove("accent_custom") else putLong("accent_custom", argb) }
        _customAccent.value = argb
    }

    // v2.9.8: a theme downloaded from the theme store (id of a folder in files/themes), or none
    private val _storeTheme = MutableStateFlow(plain.getString("store_theme", null))
    val storeTheme: StateFlow<String?> = _storeTheme.asStateFlow()
    fun setStoreTheme(id: String?) {
        plain.edit { if (id == null) remove("store_theme") else putString("store_theme", id) }
        _storeTheme.value = id
    }

    private val _fontSize = MutableStateFlow(runCatching { FontSize.valueOf(plain.getString("font_size", "NORMAL") ?: "NORMAL") }.getOrDefault(FontSize.NORMAL))
    val fontSize: StateFlow<FontSize> = _fontSize.asStateFlow()
    fun setFontSize(f: FontSize) { plain.edit { putString("font_size", f.name) }; _fontSize.value = f }

    // ---- v2.7 Settings: player defaults (read by PlayerScreen when a video opens)
    val playerDefaultSpeed: Float get() = plain.getFloat("player_speed", 1.0f).coerceIn(0.25f, 4f)
    fun setPlayerDefaultSpeed(v: Float) { plain.edit { putFloat("player_speed", v.coerceIn(0.25f, 4f)) } }
    val playerSwipeGestures: Boolean get() = plain.getBoolean("player_gestures", true)
    fun setPlayerSwipeGestures(v: Boolean) { plain.edit { putBoolean("player_gestures", v) } }
    val playerResume: Boolean get() = plain.getBoolean("player_resume", true)
    fun setPlayerResume(v: Boolean) { plain.edit { putBoolean("player_resume", v) } }
    val playerSeekStepSec: Int get() = plain.getInt("player_seek_step", 10).let { if (it in SEEK_STEPS) it else 10 }
    fun setPlayerSeekStepSec(v: Int) { plain.edit { putInt("player_seek_step", if (v in SEEK_STEPS) v else 10) } }
    val playerBoostCap: Int get() = plain.getInt("player_boost_cap", 200).coerceIn(100, 200)
    fun setPlayerBoostCap(v: Int) { plain.edit { putInt("player_boost_cap", v.coerceIn(100, 200)) } }
    val playerDefaultAspect: String get() = plain.getString("player_aspect", "FIT") ?: "FIT"
    fun setPlayerDefaultAspect(v: String) { plain.edit { putString("player_aspect", v) } }

    // ---- v2.7 Settings: privacy
    val hideInRecents: Boolean get() = plain.getBoolean("secure_recents", false)
    fun setHideInRecents(v: Boolean) { plain.edit { putBoolean("secure_recents", v) } }
    val appLockOn: Boolean get() = plain.getBoolean("app_lock", false) && appLockPinHash().isNotEmpty()
    val appLockBiometric: Boolean get() = plain.getBoolean("app_lock_bio", true)
    fun setAppLockBiometric(v: Boolean) { plain.edit { putBoolean("app_lock_bio", v) } }
    private fun appLockPinHash(): String = runCatching { secure.getString("app_lock_pin", "") }.getOrNull() ?: ""
    /** Turns the lock on with this PIN (4–8 digits), or off with null. */
    fun setAppLock(pin: String?) {
        if (pin == null) { runCatching { secure.edit { remove("app_lock_pin") } }; plain.edit { putBoolean("app_lock", false) }; return }
        runCatching { secure.edit { putString("app_lock_pin", AppLockMath.hash(pin)) } }
        plain.edit { putBoolean("app_lock", true) }
    }
    fun checkAppLockPin(pin: String): Boolean = appLockPinHash().let { it.isNotEmpty() && it == AppLockMath.hash(pin) }

    fun setGrid(g: Boolean) {
        plain.edit { putBoolean("grid", g) }
        _grid.value = g
    }

    fun setStreamCacheCapMb(mb: Int) {
        val clamped = mb.coerceIn(50, 200)
        plain.edit { putInt("stream_cache_cap_mb", clamped) }
        _streamCacheCapMb.value = clamped
    }

    fun setCacheClearAfterSec(sec: Int) {
        val clamped = com.ghostsensei.drive.core.CacheClearSetting.clamp(sec)
        plain.edit { putInt("cache_clear_after_sec", clamped) }
        _cacheClearAfterSec.value = clamped
    }

    fun setAiModelUrl(url: String) {
        val u = url.trim()
        plain.edit { putString("ai_url_smart_v27", u) }
        _aiModelUrl.value = u
    }

    // ---- Custom Folder Order (A5)
    private fun readFolderOrders(): Map<String, List<String>> {
        val raw = acct.getString("folder_orders_json", null) ?: return emptyMap()
        return runCatching {
            json.decodeFromString(
                MapSerializer(String.serializer(), ListSerializer(String.serializer())),
                raw
            )
        }.getOrDefault(emptyMap())
    }

    fun saveFolderOrders(map: Map<String, List<String>>) {
        val cleaned = map.filterValues { it.isNotEmpty() }
        val raw = json.encodeToString(
            MapSerializer(String.serializer(), ListSerializer(String.serializer())),
            cleaned
        )
        acct.edit { putString("folder_orders_json", raw) }
        _folderOrders.value = cleaned
    }

    fun setOrderForFolder(folderId: String?, keys: List<String>) {
        val k = folderId ?: MetaIndex.ROOT_ORDER_KEY
        val next = _folderOrders.value.toMutableMap()
        if (keys.isEmpty()) next.remove(k) else next[k] = keys.distinct()
        saveFolderOrders(next)
    }

    fun hasCustomOrder(folderId: String?): Boolean {
        val k = folderId ?: MetaIndex.ROOT_ORDER_KEY
        return !_folderOrders.value[k].isNullOrEmpty()
    }

    // ---- Playlists (A6)
    private fun readPlaylists(): List<MetaPlaylist> {
        val raw = acct.getString("playlists_json", null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(MetaPlaylist.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    fun savePlaylists(list: List<MetaPlaylist>) {
        val raw = json.encodeToString(ListSerializer(MetaPlaylist.serializer()), list)
        acct.edit { putString("playlists_json", raw) }
        _playlists.value = list
    }

    // ---- Permanent Downloads vs Temporary Stream Cache (A2)
    // v2.9.6: "Offline" is keyed ONLY on the Saved-Messages message id (stable, unique). v2.9.5 also matched on the
    // TDLib file id, which is a local number: the same Telegram file in two messages shares one, and after the TDLib
    // database is rebuilt (new api_id/hash) the numbers start again and point at other files — so files the user
    // never downloaded showed up in Offline. perm_files is now only a guard that keeps the local copy of an offline
    // file out of the stream-cache cleanup; it never puts a file in Offline.
    /** Logout rotates the namespace: message ids and byte lengths alone cannot identify an account's files. */
    @Synchronized
    fun offlineGeneration(): Long = acct.getLong("offline_generation", 0L)
    /** The account+generation scoped offline session folder name (per-account isolation of kept copies). */
    fun offlineSessionDirName(generation: Long = offlineGeneration()): String =
        "offline/session-${accountId}-$generation"

    private val offlineCopies: OfflineCopies
        get() = OfflineCopies(java.io.File(appContext.filesDir, offlineSessionDirName()))
    private val _offlineIds = MutableStateFlow(readOfflineIds())
    /** Message ids with an explicitly saved, verified durable local copy. Pending saves are in Activity. */
    val offlineIds: StateFlow<Set<Long>> = _offlineIds

    private fun readOfflineIds(): Set<Long> = (acct.getStringSet("perm_msgs", emptySet()) ?: emptySet())
        .mapNotNull { it.toLongOrNull() }.filter { it != 0L && localOfflineFile(it) != null }.toSet()

    /** Verified on disk without any Telegram calls, including on a cold offline launch. */
    @Synchronized
    fun localOfflineFile(messageId: Long): java.io.File? {
        if (messageId.toString() !in (acct.getStringSet("perm_msgs", emptySet()) ?: emptySet())) return null
        return offlineCopies.ready(messageId, acct.getLong("offline_ready:$messageId", -1L))
    }

    @Synchronized
    fun markOfflineReady(messageId: Long, bytes: Long, generation: Long = offlineGeneration()) {
        check(generation == offlineGeneration()) { "Offline session changed" }
        check(messageId.toString() in (acct.getStringSet("perm_msgs", emptySet()) ?: emptySet())) { "Offline save was removed" }
        check(offlineCopies.ready(messageId, bytes) != null) { "Offline copy is not complete" }
        acct.edit { putLong("offline_ready:$messageId", bytes) }
        _offlineIds.value = readOfflineIds()
    }

    @Synchronized
    fun refreshOfflineReady() { _offlineIds.value = readOfflineIds() }

    /** Only the explicit Download / "Make available offline" calls this. */
    @Synchronized
    fun markPermanentDownload(messageId: Long, fileId: Int) {
        if (messageId == 0L) return
        val msgs = (acct.getStringSet("perm_msgs", emptySet()) ?: emptySet()).toMutableSet()
        val files = (acct.getStringSet("perm_files", emptySet()) ?: emptySet()).toMutableSet()
        msgs += messageId.toString()
        if (fileId != 0) files += fileId.toString()
        acct.edit {
            putStringSet("perm_msgs", msgs)
            putStringSet("perm_files", files)
        }
        _offlineIds.value = readOfflineIds()
    }

    /** v2.9.6 "Remove from offline": clears only this phone's flag (nothing in Telegram). */
    @Synchronized
    fun unmarkPermanentDownload(messageId: Long, fileIds: Collection<Int>) {
        val msgs = (acct.getStringSet("perm_msgs", emptySet()) ?: emptySet()).toMutableSet()
        val files = (acct.getStringSet("perm_files", emptySet()) ?: emptySet()).toMutableSet()
        msgs -= messageId.toString()
        files -= fileIds.filter { it != 0 }.map { it.toString() }.toSet()
        acct.edit {
            putStringSet("perm_msgs", msgs)
            putStringSet("perm_files", files)
            remove("offline_ready:$messageId")
        }
        _offlineIds.value = readOfflineIds()
    }

    /** Is this file in Offline (the user downloaded it)? Message id only. */
    fun isOffline(messageId: Long): Boolean = messageId != 0L && messageId in _offlineIds.value

    /**
     * Must the local copy be kept (cache cleanup / editor temp files)? True for an offline message, or for a file id
     * that an offline message uses. Never used to decide what shows in Offline.
     */
    @Synchronized
    fun isPermanentDownload(messageId: Long, fileId: Int): Boolean {
        if (messageId.toString() in (acct.getStringSet("perm_msgs", emptySet()) ?: emptySet())) return true
        if (fileId == 0) return false
        val files = acct.getStringSet("perm_files", emptySet()) ?: emptySet()
        return fileId.toString() in files
    }

    /** v2.9.6 upgrade fix: rebuilds the keep-guard from the current file ids of the offline messages. */
    fun rebuildPermanentFiles(fileIds: Collection<Int>) {
        acct.edit { putStringSet("perm_files", fileIds.filter { it != 0 }.map { it.toString() }.toSet()) }
    }

    /** Raw v2.9.5 sets, for the one-time upgrade fix. */
    fun legacyPermanentSets(): Pair<Set<String>, Set<String>> =
        (acct.getStringSet("perm_msgs", emptySet()) ?: emptySet()).toSet() to (acct.getStringSet("perm_files", emptySet()) ?: emptySet()).toSet()

    @Synchronized
    fun setPermanentMessages(ids: Collection<Long>) {
        acct.edit { putStringSet("perm_msgs", ids.filter { it != 0L }.map { it.toString() }.toSet()) }
        _offlineIds.value = readOfflineIds()
    }

    var autoBackup: Boolean
        get() = acct.getBoolean("auto_backup", false)
        set(v) = acct.edit { putBoolean("auto_backup", v) }

    var autoBackupWifiOnly: Boolean
        get() = plain.getBoolean("auto_backup_wifi", true)
        set(v) = plain.edit { putBoolean("auto_backup_wifi", v) }

    /** MediaStore DATE_ADDED (seconds) of the newest camera item already queued. */
    var autoBackupSince: Long
        get() = acct.getLong("auto_backup_since", 0L)
        set(v) = acct.edit { putLong("auto_backup_since", v) }

    @Synchronized
    fun clearSession() {
        acct.edit {
            putLong("offline_generation", offlineGeneration() + 1L)
            remove("meta_msg")
            remove("last_full_sync")
            remove("auto_backup")
            remove("auto_backup_since")
            remove("folder_orders_json")
            remove("playlists_json")
            remove("perm_msgs")
            remove("perm_files")
        }
        acct.edit { acct.all.keys.filter { it.startsWith("offline_ready:") || it.startsWith("nav_") || it.startsWith("sort_folder_") }.forEach { remove(it) } }
        resetTerms()   // v2.9.7: agree again after logout
        _offlineIds.value = emptySet()
        _folderOrders.value = emptyMap()
        _playlists.value = emptyList()
    }

    companion object {
        val SEEK_STEPS = listOf(5, 10, 15, 30)
        /** Gemma 3 270M (q8, ~300 MB). Public mirror of litert-community/gemma-3-270m-it; editable. */
        const val DEFAULT_AI_FAST_URL =
            "https://huggingface.co/RavenAllen/gemma3-270m-it-q8.task/resolve/main/gemma3-270m-it-q8.task?download=true"
        const val DEFAULT_AI_MODEL_URL =
            "https://huggingface.co/WilburDev/gemma3-1b-it-int4/resolve/main/gemma3-1b-it-int4.task?download=true"

        private fun create(context: Context): SharedPreferences {
            val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            return EncryptedSharedPreferences.create(
                context, "ghost_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        /** Test hook: replaces the encrypted store factory (startup failure-path tests). */
        @Volatile internal var secureFactoryForTest: ((Context) -> SharedPreferences)? = null

        /**
         * v2.9.45: on keystore/store failure this THROWS instead of deleting the encrypted file and
         * silently falling back to empty plaintext prefs (the old behavior could make saved credentials
         * invisible and later overwrite them). The failure surfaces via [Prefs.secureLoadFailed] with an
         * explicit user Retry; the file is never touched. Robolectric keeps a plain-prefs fallback so
         * unit tests do not depend on a device keystore.
         */
        private fun openSecure(context: Context): SharedPreferences {
            secureFactoryForTest?.let { return it(context) }
            if (android.os.Build.FINGERPRINT == "robolectric") {
                return try { create(context) }
                catch (e: Exception) { context.getSharedPreferences("ghost_secure_test", Context.MODE_PRIVATE) }
            }
            return create(context)
        }
    }
}

/** v2.7 app lock PIN rules + hash (pure, unit-tested). */
object AppLockMath {
    fun validPin(pin: String): Boolean = pin.length in 4..8 && pin.all { it in '0'..'9' }
    fun hash(pin: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(("ghostdrive-lock:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
