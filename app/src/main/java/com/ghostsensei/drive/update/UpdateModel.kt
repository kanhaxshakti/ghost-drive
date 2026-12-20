package com.ghostsensei.drive.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

/**
 * v2.9.9 update notice (Kanha 7:38 PM + 7:42 PM, Nov 3): a big update (higher versionCode) shows a small popup that closes
 * itself; Settings → About shows "Update available vX", what's new, and two buttons — website / Telegram channel. The app
 * itself downloads/installs nothing. This file is pure Kotlin (no Android) so it is unit-tested on the JVM.
 */
data class ApkHint(val abi: String, val file: String?, val size: Long)

data class UpdateInfo(
    val version: String,
    val versionCode: Int,
    /** "en" / "hing" / "hi" → bullet lines */
    val notes: Map<String, List<String>>,
    val minSdk: Int,
    val published: String?,
    /** server switch: false = no start-up popup for this release (Settings still shows it). Default true. */
    val popup: Boolean,
    /** https page with the download buttons */
    val website: String,
    /** Telegram channel username (no @) */
    val telegram: String,
    /** optional, only for the "this APK fits your phone · 26 MB" hint; keys from [UpdateAbi] */
    val apks: Map<String, ApkHint>,
) {
    /** What's-new lines in the app's language; English, then any language, as fallbacks. */
    fun notesFor(langKey: String): List<String> =
        notes[langKey]?.takeIf { it.isNotEmpty() } ?: notes["en"]?.takeIf { it.isNotEmpty() } ?: notes.values.firstOrNull { it.isNotEmpty() }.orEmpty()

    val telegramAppUri: String get() = "tg://resolve?domain=$telegram"
    val telegramWebUrl: String get() = "https://t.me/$telegram"
}

object UpdateAbi {
    const val UNIVERSAL = "universal"
    const val ARM64 = "arm64-v8a"
    const val ARM32 = "armeabi-v7a"

    /**
     * Which APK fits this phone. [supportedAbis] is Build.SUPPORTED_ABIS (preferred first): arm64 → arm64-v8a,
     * 32-bit arm → armeabi-v7a, anything else (x86, unknown) → universal.
     */
    fun forPhone(supportedAbis: List<String>): String {
        val primary = supportedAbis.firstOrNull()?.lowercase() ?: return UNIVERSAL
        return when {
            primary.startsWith("arm64") -> ARM64
            primary.startsWith("armeabi") -> ARM32
            else -> UNIVERSAL
        }
    }

    /** the published hint for this phone, falling back to universal */
    fun hintFor(apks: Map<String, ApkHint>, supportedAbis: List<String>): ApkHint? =
        apks[forPhone(supportedAbis)] ?: apks[UNIVERSAL]

    /** published key → our key (tolerates "arm64", "32bit", "armv7", "all" …). */
    internal fun normalize(key: String): String? = when (key.trim().lowercase().replace('_', '-')) {
        "universal", "all", "fat", "any" -> UNIVERSAL
        "arm64-v8a", "arm64", "arm64v8a", "aarch64", "64bit", "64-bit" -> ARM64
        "armeabi-v7a", "armeabi", "armv7", "arm32", "32bit", "32-bit", "arm" -> ARM32
        else -> null
    }
}

/** Tolerant JSON helpers shared by version.json and the live-content manifest. */
internal object J {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }
    fun obj(text: String): JsonObject? = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
    fun JsonObject.prim(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }
    fun JsonObject.str(k: String): String? = prim(k)?.content?.trim()?.takeIf { it.isNotEmpty() }
    fun JsonObject.long(k: String): Long? = prim(k)?.content?.trim()?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }
    fun JsonObject.int(k: String): Int? = long(k)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
    fun JsonObject.bool(k: String): Boolean? = prim(k)?.content?.trim()?.lowercase()?.let { if (it == "true" || it == "1") true else if (it == "false" || it == "0") false else null }

    /** https only; relative URLs resolve against [base]. */
    fun resolveHttps(base: String, url: String, allowHttp: Boolean = false): String? = runCatching {
        val u = URI(base).resolve(url.trim())
        val okScheme = u.scheme.equals("https", ignoreCase = true) || (allowHttp && u.scheme.equals("http", ignoreCase = true))
        if (okScheme && !u.host.isNullOrBlank()) u.toString() else null
    }.getOrNull()

    fun lines(e: JsonElement?): List<String> = when (e) {
        is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
        is JsonPrimitive -> if (e.isString) e.content.split('\n').map { it.trim().removePrefix("•").removePrefix("-").trim() }.filter { it.isNotEmpty() } else emptyList()
        else -> emptyList()
    }

    fun langKeyOf(k: String): String = when (k.trim().lowercase()) {
        "en", "english" -> "en"; "hing", "hinglish", "hi-latn" -> "hing"; "hi", "hindi" -> "hi"; else -> k.trim().lowercase()
    }

    /** {"en":[..],"hing":[..]} or a plain list / string (= English) */
    fun notes(e: JsonElement?): Map<String, List<String>> = when (e) {
        is JsonObject -> e.mapNotNull { (k, v) -> lines(v).takeIf { it.isNotEmpty() }?.let { langKeyOf(k) to it } }.toMap()
        null, JsonNull -> emptyMap()
        else -> lines(e).takeIf { it.isNotEmpty() }?.let { mapOf("en" to it) } ?: emptyMap()
    }
}

object UpdateJson {
    const val VERSION_URL = "https://ghostdrive.sites.tab.bot/version.json"
    const val DEFAULT_WEBSITE = ApkDistribution.WEBSITE
    const val DEFAULT_TELEGRAM = "CloudGhost_Store"

    private val TG_USER = Regex("^[A-Za-z][A-Za-z0-9_]{3,31}$")

    /**
     * Tolerant parse: unknown fields ignored, numbers may be strings, notes may be a plain list (= English) or a string,
     * apks may be an object or a list. Missing / non-https website and a bad Telegram name fall back to the defaults.
     * Returns null when versionCode is missing or not positive.
     */
    fun parse(text: String, baseUrl: String = VERSION_URL): UpdateInfo? = with(J) {
        val root = obj(text) ?: return null
        val vc = root.int("versionCode") ?: root.int("version_code") ?: root.int("vc") ?: return null
        if (vc <= 0) return null
        val apks = LinkedHashMap<String, ApkHint>()
        fun add(keyHint: String?, o: JsonObject) {
            val key = (o.str("abi") ?: keyHint)?.let { UpdateAbi.normalize(it) } ?: return
            apks.putIfAbsent(key, ApkHint(key, o.str("file") ?: o.str("url"), o.long("size") ?: o.long("bytes") ?: -1L))
        }
        when (val a = root["apks"]) {
            is JsonObject -> a.forEach { (k, v) -> (v as? JsonObject)?.let { add(k, it) } }
            is JsonArray -> a.forEach { v -> (v as? JsonObject)?.let { add(null, it) } }
            else -> {}
        }
        UpdateInfo(
            version = root.str("version") ?: root.str("versionName") ?: root.str("version_name") ?: vc.toString(),
            versionCode = vc,
            notes = notes(root["notes"] ?: root["whatsNew"] ?: root["changelog"]),
            minSdk = root.int("minSdk") ?: root.int("min_sdk") ?: 0,
            published = root.str("published"),
            popup = root.bool("popup") ?: true,
            website = (root.str("website") ?: root.str("websiteUrl") ?: root.str("url"))?.let { resolveHttps(baseUrl, it) } ?: DEFAULT_WEBSITE,
            telegram = telegramUser(root.str("telegram") ?: root.str("telegramUrl")) ?: DEFAULT_TELEGRAM,
            apks = apks,
        )
    }

    /** "https://t.me/CloudGhost_Store", "t.me/x", "@x", "x", "tg://resolve?domain=x" → "x" (validated) */
    fun telegramUser(raw: String?): String? {
        val s = raw?.trim() ?: return null
        val name = when {
            s.startsWith("tg://", ignoreCase = true) -> Regex("domain=([^&]+)").find(s)?.groupValues?.get(1)
            s.contains("t.me/", ignoreCase = true) -> s.substringAfter("t.me/").substringAfter("T.ME/").substringBefore('/').substringBefore('?')
            else -> s.removePrefix("@")
        } ?: return null
        return name.takeIf { TG_USER.matches(it) && !it.endsWith("_") }
    }
}

/** "should we show it" rules — pure. */
object UpdateRules {
    /** An update exists for this install. [sdkInt] guards minSdk. */
    fun isAvailable(info: UpdateInfo?, installedVersionCode: Int, sdkInt: Int): Boolean =
        info != null && info.versionCode > installedVersionCode && (info.minSdk <= 0 || sdkInt >= info.minSdk)

    /**
     * Kanha 7:38 PM: on a cold start a SMALL popup that closes itself. Once per process (= cold start), only when an
     * update is available and the server did not switch the popup off. Resume / rotation / coming back from Settings
     * never show it again; the next cold start shows it again while the update is still not installed.
     */
    fun shouldShowPopup(info: UpdateInfo?, installedVersionCode: Int, sdkInt: Int, alreadyShownThisProcess: Boolean): Boolean =
        !alreadyShownThisProcess && isAvailable(info, installedVersionCode, sdkInt) && info!!.popup

    /** How long the popup stays before it closes itself. */
    const val POPUP_MS = 4_000L

    /** Notes language key from the app's inline-text style name (AppLang.name). */
    fun langKey(appLangName: String): String = when (appLangName) { "HINGLISH" -> "hing"; "HINDI" -> "hi"; else -> "en" }
}
