package com.ghostsensei.drive.bots

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * v2.9.9 Bots directory (pure, JVM-tested in BotsDirectoryTest).
 * Source JSON (backend /bots/directory, website /bots/bots.json, or the cached copy):
 * { version, updated, categories: [ { id, name, icon, adult, bots: [ { username, name, desc_en, desc_hi, free, official,
 *   tg_verified_badge, notes, ... } ] } ] }. Unknown fields are ignored; a bot or category that can't be read is skipped.
 */
enum class FreeTag { FREE, FREEMIUM, PAID }

data class BotEntry(
    val username: String,
    val name: String,
    val descEn: String,
    val descHi: String = "",
    /** Extra descriptions by language tag, from fields named desc_<tag> (e.g. desc_bn, desc_hi_deva). */
    val descs: Map<String, String> = emptyMap(),
    val free: FreeTag = FreeTag.FREE,
    val official: Boolean = false,
    val tgVerified: Boolean = false,
    val notes: String = "",
    val notesHi: String = "",
    val adult: Boolean = false,
) {
    /** Small ✓ badge: Telegram's official bots or the blue check on t.me. */
    val badge: Boolean get() = official || tgVerified
    val tgLink: String get() = "tg://resolve?domain=$username"
    val webLink: String get() = "https://t.me/$username"
}

data class BotCategory(
    val id: String,
    val name: String,
    val icon: String = "",
    val adult: Boolean = false,
    val bots: List<BotEntry> = emptyList(),
    val names: Map<String, String> = emptyMap(),
)

data class BotDirectory(val version: Int, val updated: String, val categories: List<BotCategory>) {
    val botCount: Int get() = categories.sumOf { it.bots.size }
    val hasAdult: Boolean get() = categories.any { c -> c.adult || c.bots.any { it.adult } }
}

object BotDirectoryParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val USER_RE = Regex("^[A-Za-z][A-Za-z0-9_]{1,31}$")
    const val MAX_BYTES = 512 * 1024

    fun parse(text: String?): BotDirectory? {
        if (text.isNullOrBlank() || text.length > MAX_BYTES) return null
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val cats = (root["categories"] as? JsonArray) ?: return null
        val seen = HashSet<String>()
        val out = cats.mapNotNull { el -> (el as? JsonObject)?.let { parseCategory(it, seen) } }
        if (out.isEmpty()) return null
        return BotDirectory(root.int("version") ?: 1, root.str("updated"), out)
    }

    private fun parseCategory(o: JsonObject, seen: MutableSet<String>): BotCategory? {
        val id = o.str("id").ifBlank { return null }
        val name = o.str("name").ifBlank { id }
        val bots = (o["bots"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::parseBot) }
            .filter { seen.add(it.username.lowercase()) }   // one place per bot
        val names0 = o.entries.filter { it.key.startsWith("name_") }.mapNotNull { (k, v) -> v.strOrNull()?.let { k.removePrefix("name_") to it } }.toMap()
        // v2.9.22: names may also come as one object {"names": {"hi": "…", "bn": "…"}}
        val namesObj = (o["names"] as? JsonObject)?.entries?.mapNotNull { (k, v) -> v.strOrNull()?.let { k to it } }?.toMap().orEmpty()
        val names = namesObj + names0
        // v2.9.22: the 18+ category (id "adult") is 18+ even if a list forgets the flag
        val adult = o.bool("adult") || id.equals("adult", ignoreCase = true)
        return BotCategory(id, name, o.str("icon"), adult, bots, names)
    }

    private fun parseBot(o: JsonObject): BotEntry? {
        val u = o.str("username").trim().removePrefix("@")
        if (!USER_RE.matches(u)) return null
        val en = o.str("desc_en")
        val free = when (val f = o["free"]) {
            is JsonPrimitive -> when {
                f.booleanOrNull == true -> FreeTag.FREE
                f.booleanOrNull == false -> FreeTag.PAID
                f.contentOrNull.equals("freemium", true) -> FreeTag.FREEMIUM
                f.contentOrNull.equals("paid", true) -> FreeTag.PAID
                else -> FreeTag.FREE
            }
            else -> FreeTag.FREE
        }
        val descs = o.entries.filter { it.key.startsWith("desc_") && it.key != "desc_en" && it.key != "desc_hi" }
            .mapNotNull { (k, v) -> v.strOrNull()?.takeIf { it.isNotBlank() }?.let { k.removePrefix("desc_") to it } }.toMap()
        return BotEntry(
            username = u,
            name = o.str("name").ifBlank { u },
            descEn = en,
            descHi = o.str("desc_hi"),
            descs = descs,
            free = free,
            official = o.bool("official"),
            tgVerified = o.bool("tg_verified_badge"),
            notes = o.str("notes"),
            notesHi = o.str("notes_hi"),
            adult = o.bool("adult"),
        )
    }

    private fun JsonElement.strOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.str(k: String): String = this[k]?.strOrNull() ?: ""
    private fun JsonObject.bool(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
}

/** Which text the user reads. [lang] = "en", "hinglish", "hi" or another UI tag (bn, mr, ...). English is the fallback. */
object BotText {
    fun description(b: BotEntry, lang: String): String {
        val pick = when (lang) {
            "en" -> b.descEn
            "hinglish" -> b.descHi
            "hi" -> b.descs["hi_deva"] ?: b.descHi
            else -> b.descs[lang]
        }
        return pick?.takeIf { it.isNotBlank() } ?: b.descEn.ifBlank { b.descHi }
    }

    fun notes(b: BotEntry, lang: String): String =
        if (lang != "en" && b.notesHi.isNotBlank()) b.notesHi else b.notes

    fun categoryName(c: BotCategory, lang: String): String = c.names[lang]?.takeIf { it.isNotBlank() } ?: c.name
}

/** Filtering for the screen: the 18+ gate, the "All" chip and category chips, search. */
object BotFilter {
    const val ALL = "__all__"

    /** Categories and bots the user may see. adult:true is hidden unless [adultAllowed]. Empty categories drop out. */
    fun visible(dir: BotDirectory?, adultAllowed: Boolean): List<BotCategory> =
        dir?.categories.orEmpty()
            .filter { adultAllowed || !it.adult }
            .map { c -> if (adultAllowed) c else c.copy(bots = c.bots.filter { !it.adult }) }
            .filter { it.bots.isNotEmpty() }

    /** "All" = every visible category (shown grouped under headers); otherwise just that category. */
    fun forChip(cats: List<BotCategory>, chip: String): List<BotCategory> =
        if (chip == ALL) cats else cats.filter { it.id == chip }

    fun search(cats: List<BotCategory>, query: String, lang: String): List<BotCategory> {
        val q = query.trim().removePrefix("@").lowercase()
        if (q.isEmpty()) return cats
        return cats.map { c ->
            c.copy(bots = c.bots.filter { b ->
                b.username.lowercase().contains(q) || b.name.lowercase().contains(q) ||
                    BotText.description(b, lang).lowercase().contains(q) || b.descEn.lowercase().contains(q)
            })
        }.filter { it.bots.isNotEmpty() }
    }

    /** Does this bot (or its category) need the "use at your own risk" warning? */
    fun isAdult(dir: BotDirectory?, username: String): Boolean = dir?.categories.orEmpty().any { c ->
        c.bots.any { it.username.equals(username, true) && (it.adult || c.adult) }
    }

    /** Starred bots in directory order (unknown / hidden usernames are left out). */
    fun starred(cats: List<BotCategory>, starred: Set<String>): List<BotEntry> {
        val s = starred.map { it.lowercase() }.toSet()
        return cats.flatMap { it.bots }.filter { it.username.lowercase() in s }
    }

    fun find(cats: List<BotCategory>, username: String): Pair<BotCategory, BotEntry>? =
        cats.firstNotNullOfOrNull { c -> c.bots.firstOrNull { it.username.equals(username, true) }?.let { c to it } }
}
