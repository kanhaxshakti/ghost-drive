package com.ghostsensei.drive.td

import android.content.Context
import com.ghostsensei.drive.BuildConfig
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * v2.8 "Share link": a per-file link — public, private (one person / chosen @usernames) or PIN — plus an optional browser link (≤20 MB).
 *
 * How: the app (your own Telegram account) sends a *copy* of that one Saved Messages file to the Ghost Drive
 * share bot (no re-upload — Telegram reuses the stored file) with a caption "#gdshare <nonce> <options>".
 * The bot answers "#gdlink <nonce> <code>"; the link is https://t.me/<bot>?start=<code>. When someone opens it,
 * the bot checks the rules (one-time claim / only @username / expiry / revoked) and sends just that file.
 * The bot never sees anything else in the drive. Off until [BuildConfig.SHARE_BOT_USERNAME] is set.
 */
object PrivateLinks {
    /** PUBLIC = anyone with the link; ONCE = first opener only; USER = only the chosen @usernames; PIN = anyone who knows the PIN. */
    enum class Mode(val wire: String) { PUBLIC("pub"), ONCE("once"), USER("user"), PIN("pin") }
    enum class Expiry(val wire: String, val seconds: Long) { H24("24h", 86_400), D7("7d", 604_800), NEVER("0", 0) }
    /** Browser (Chrome) link, files up to [WEB_MAX] only. A public link's browser link is plain; any other gets a signed link that expires. */
    enum class Web(val wire: String) { OFF("0"), H1("1h"), H24("24h") }
    data class Options(
        val mode: Mode = Mode.ONCE, val username: String = "", val expiry: Expiry = Expiry.H24, val protect: Boolean = false,
        val pin: String = "", val web: Web = Web.OFF,
    )

    /** Bot API getFile limit: the bot can hand a browser only files up to 20 MB. */
    const val WEB_MAX: Long = 20L * 1024 * 1024
    fun webAllowed(size: Long, protect: Boolean) = size in 1..WEB_MAX && !protect

    enum class Err { NOT_CONFIGURED, NOT_READY, UPLOADING, BOT_NOT_FOUND, NO_REPLY, BAD_USERNAME, BAD_PIN, WEB_SIZE, RATE, SEND_FAILED }
    class PrivateLinkException(val err: Err, detail: String = "") : Exception(err.name + if (detail.isNotEmpty()) ": $detail" else "")

    data class Link(
        val code: String, val url: String, val fileName: String, val messageId: Long, val mode: Mode, val username: String,
        val created: Long, val expires: Long, val protect: Boolean, val revoked: Boolean = false,
        val webUrl: String = "", val webExpires: Long = 0,
        /** v2.9.1: the share bot that holds this link (links are per bot). Old links: parsed from [url]. */
        val bot: String = "",
    ) {
        val botName: String get() = bot.ifEmpty { botFromUrl(url) ?: botUsername }
        fun expired(now: Long = System.currentTimeMillis() / 1000) = expires in 1 until now
        val active get() = !revoked && !expired()
    }

    sealed interface Reply {
        data class Created(val code: String, val webUrl: String = "") : Reply
        data class Error(val reason: String) : Reply
        data object Revoked : Reply
        data object NotFound : Reply
    }

    val botUsername: String get() = BuildConfig.SHARE_BOT_USERNAME.trim().removePrefix("@")
    private val BOT_RE = Regex("^[A-Za-z][A-Za-z0-9_]{2,30}[Bb][Oo][Tt]$")
    val enabled: Boolean get() = BOT_RE.matches(botUsername)
    fun validBot(name: String?) = name != null && BOT_RE.matches(name)

    // ---------------------------------------------------------------- v2.9.1 multi-bot (pure parts unit-tested)
    /** The share server: lists the active bots (usernames only) and says which bot should take the next link. */
    const val SERVER = "https://ghostdrive-share.sites.tab.bot"
    const val BOTS_CACHE_MS = 60L * 60 * 1000

    /** "https://t.me/<bot>?start=<code>" -> bot. */
    fun botFromUrl(url: String?): String? =
        url?.let { Regex("^https://t\\.me/([A-Za-z0-9_]{5,32})\\?start=").find(it)?.groupValues?.get(1) }?.takeIf { validBot(it) }

    /** GET /bots -> active usernames in server order (invalid names dropped); null when the body is not a bot list. */
    fun parseBots(body: String?): List<String>? = runCatching {
        val o = JSONObject(body ?: return null)
        if (!o.optBoolean("ok")) return null
        val a = o.getJSONArray("bots")
        (0 until a.length()).mapNotNull { a.getJSONObject(it).optString("username").takeIf { u -> validBot(u) } }.distinct()
    }.getOrNull()

    /** GET /bots/next -> username, or null. */
    fun parseNext(body: String?): String? = runCatching {
        val o = JSONObject(body ?: return null)
        o.optString("username").takeIf { o.optBoolean("ok") && validBot(it) }
    }.getOrNull()

    /**
     * Which bot gets a new link: the server's pick when it answered and the name is valid; otherwise the next one of the
     * cached list (rotating by [counter]); otherwise the built-in bot. Never null.
     */
    fun chooseBot(serverPick: String?, cached: List<String>, counter: Int, builtIn: String = botUsername): String = when {
        validBot(serverPick) -> serverPick!!
        cached.isNotEmpty() -> cached[Math.floorMod(counter, cached.size)]
        else -> builtIn
    }

    private fun httpGet(path: String, timeoutMs: Int = 6000): String? = runCatching {
        val c = (java.net.URL(SERVER + path).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = timeoutMs; readTimeout = timeoutMs; useCaches = false
            setRequestProperty("accept", "application/json")
        }
        try { if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText().take(64_000) } else null } finally { c.disconnect() }
    }.getOrNull()

    private val _botCount = MutableStateFlow(0)
    /** Settings: "Share bots: N active" (from the cached list; 1 = just the built-in bot). */
    val botCount: StateFlow<Int> = _botCount.asStateFlow()

    fun cachedBots(): List<String> =
        sp().getString("bots", null)?.split(',')?.filter { validBot(it) }.orEmpty()

    /** The active bot list, cached ~1 h. Falls back to the cache, then the built-in bot. */
    suspend fun bots(force: Boolean = false): List<String> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val at = sp().getLong("bots_at", 0)
        val cached = cachedBots()
        val list = if (!force && cached.isNotEmpty() && System.currentTimeMillis() - at < BOTS_CACHE_MS) cached
        else parseBots(httpGet("/bots"))?.takeIf { it.isNotEmpty() }?.also {
            sp().edit().putString("bots", it.joinToString(",")).putLong("bots_at", System.currentTimeMillis()).apply()
        } ?: cached
        val out = list.ifEmpty { listOfNotNull(botUsername.takeIf { enabled }) }
        _botCount.value = out.size
        out
    }

    // ---------------------------------------------------------------- v2.9.8 live bot health (Kanha: "bot no live update nahi hota")
    data class LiveBot(val username: String, val online: Boolean, val latencyMs: Long)
    data class Live(val bots: List<LiveBot> = emptyList(), val checkedAtMs: Long = 0L, val fetchedAtMs: Long = 0L, val fromCache: Boolean = true) {
        val online: Int get() = bots.count { it.online }
    }

    /** GET /bots/live -> Live (pure, tested); null when the body isn't one. */
    fun parseLive(body: String?, fetchedAtMs: Long, fromCache: Boolean): Live? = runCatching {
        val o = JSONObject(body ?: return null)
        if (!o.optBoolean("ok")) return null
        val a = o.getJSONArray("bots")
        val list = (0 until a.length()).mapNotNull { i ->
            val b = a.getJSONObject(i)
            b.optString("username").takeIf { validBot(it) }?.let { LiveBot(it, b.optBoolean("online"), b.optLong("latency_ms", 0)) }
        }
        Live(list, o.optLong("checked_at", 0) * 1000L, fetchedAtMs, fromCache)
    }.getOrNull()

    /** "updated just now" / "updated 3 min ago" (pure, tested). */
    fun agoText(fetchedAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val m = ((nowMs - fetchedAtMs).coerceAtLeast(0) / 60_000L)
        return when {
            fetchedAtMs <= 0L -> com.ghostsensei.drive.ai.tr("not checked yet", "abhi check nahi hua", "अभी जाँच नहीं हुई")
            m < 1 -> com.ghostsensei.drive.ai.tr("updated just now", "abhi update hua", "अभी अपडेट हुआ")
            m < 60 -> com.ghostsensei.drive.ai.tr("updated $m min ago", "$m min pehle update", "$m मिनट पहले अपडेट")
            else -> com.ghostsensei.drive.ai.tr("updated ${m / 60} h ago", "${m / 60} ghante pehle update", "${m / 60} घंटे पहले अपडेट")
        }
    }

    private val _live = MutableStateFlow(Live())
    val live: StateFlow<Live> = _live.asStateFlow()
    private val liveBusy = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Real health of every share bot from the server (it runs getMe per bot). Offline-safe: keeps the last answer. */
    suspend fun refreshLive(): Live = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (_live.value.bots.isEmpty()) sp().getString("live_json", null)?.let { j -> parseLive(j, sp().getLong("live_at", 0), true)?.let { _live.value = it } }
        if (!liveBusy.compareAndSet(false, true)) return@withContext _live.value
        try {
            val body = httpGet("/bots/live", 8000)
            val now = System.currentTimeMillis()
            parseLive(body, now, false)?.also { l ->
                sp().edit().putString("live_json", body).putLong("live_at", now).apply()
                _live.value = l
                _botCount.value = l.online
            } ?: _live.value.copy(fromCache = true).also { _live.value = it }
        } finally { liveBusy.set(false) }
    }

    /** Bots the last live check saw offline (share links skip them). */
    fun offlineBots(): Set<String> = _live.value.bots.filter { !it.online }.map { it.username.lowercase() }.toSet()

    /** The bot for the next link (server's least-used pick, else the cached list round-robin, else the built-in bot). v2.9.8: skips offline bots. */
    private suspend fun pickBot(): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (System.currentTimeMillis() - _live.value.fetchedAtMs > 5 * 60_000L) runCatching { refreshLive() }
        val off = offlineBots()
        val pick = parseNext(httpGet("/bots/next", 5000))?.takeIf { it.lowercase() !in off }
        val n = sp().getInt("rr", 0); sp().edit().putInt("rr", n + 1).apply()
        val pool = if (pick == null) bots().filter { it.lowercase() !in off } else emptyList()
        chooseBot(pick, pool, n)
    }

    // ---------------------------------------------------------------- pure helpers (unit-tested)
    private val USER_RE = Regex("^[A-Za-z][A-Za-z0-9_]{3,31}$")
    fun cleanUsername(raw: String): String? = raw.trim().removePrefix("@").let { u ->
        // accept "t.me/name" too
        u.substringAfterLast('/').takeIf { USER_RE.matches(it) }?.lowercase()
    }

    /** "@a, b  t.me/c" -> [a, b, c]; null when empty or any entry is not a valid username. Max 10. */
    fun cleanUsernames(raw: String): List<String>? {
        val parts = raw.split(',', ' ', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > 10) return null
        val out = parts.map { cleanUsername(it) ?: return null }
        return out.distinct()
    }

    private val PIN_RE = Regex("^[0-9]{4,6}$")
    fun validPin(pin: String) = PIN_RE.matches(pin)

    const val PIN_ITER = 20_000
    /** Salted PBKDF2-HMAC-SHA256 of the PIN, as "<iter>$<salt hex>$<hash hex>". Only this goes to the bot; the PIN never leaves the phone. */
    fun pinHash(pin: String, salt: ByteArray = ByteArray(16).also { rnd.nextBytes(it) }, iter: Int = PIN_ITER): String {
        val spec = javax.crypto.spec.PBEKeySpec(pin.toCharArray(), salt, iter, 256)
        val hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return "$iter$" + hex(salt) + "$" + hex(hash)
    }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** v2.9: "#gdpart <code> <i>/<n>" — parts 2..N of a split file, sent right after the link for part 1 is made. */
    fun partCaption(code: String, index: Int, count: Int) = "#gdpart $code $index/$count"
    fun parsePartReply(text: String?, code: String, index: Int): Boolean =
        text?.lineSequence()?.firstOrNull()?.trim() == "#gdpartok $code $index"

    fun caption(nonce: String, o: Options, pinHashed: String? = null, parts: Int = 1): String {
        val sb = StringBuilder("#gdshare ").append(nonce).append(" m=").append(o.mode.wire)
        if (o.mode == Mode.USER) sb.append(" u=").append(cleanUsernames(o.username)?.joinToString(",") ?: "")
        if (o.mode == Mode.PIN) sb.append(" k=").append(pinHashed ?: "")
        sb.append(" e=").append(o.expiry.wire)
        sb.append(" p=").append(if (o.protect) "1" else "0")
        if (o.web != Web.OFF && !o.protect && parts <= 1) sb.append(" w=").append(if (o.mode == Mode.PUBLIC) "pub" else o.web.wire)
        if (parts > 1) sb.append(" g=").append(parts)
        return sb.toString()
    }

    fun parseCreateReply(text: String?, nonce: String): Reply? {
        val first = text?.lineSequence()?.firstOrNull()?.trim() ?: return null
        Regex("^#gdlink ([A-Za-z0-9]+) ([A-Za-z0-9_-]{16,32})(?: (https://[A-Za-z0-9.-]+/d/[A-Za-z0-9_-]{16,32}(?:\\?t=[0-9]+\\.[A-Za-z0-9_-]+)?))?$").matchEntire(first)?.let { m ->
            return if (m.groupValues[1] == nonce) Reply.Created(m.groupValues[2], m.groupValues[3]) else null
        }
        Regex("^#gderror ([A-Za-z0-9]*) ?(\\S*)$").matchEntire(first)?.let { m ->
            return if (m.groupValues[1] == nonce) Reply.Error(m.groupValues[2]) else null
        }
        return null
    }

    fun parseRevokeReply(text: String?, code: String): Reply? {
        val first = text?.lineSequence()?.firstOrNull()?.trim() ?: return null
        return when (first) { "#gdrevoked $code" -> Reply.Revoked; "#gdnotfound $code" -> Reply.NotFound; else -> null }
    }

    fun linkUrl(bot: String, code: String) = "https://t.me/$bot?start=$code"
    /** Expiry (unix s) of a signed browser link, 0 for a plain public one or none. */
    fun webExpiry(url: String): Long = Regex("[?&]t=([0-9]+)\\.").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: 0

    /** TDLib ids of messages that are on the server are multiples of 2^20; others are still uploading. */
    fun isServerMessage(id: Long) = id > 0 && (id and ((1L shl 20) - 1)) == 0L

    private val rnd = SecureRandom()
    private const val ALNUM = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    fun newNonce(n: Int = 12) = String(CharArray(n) { ALNUM[rnd.nextInt(ALNUM.length)] })

    // ---------------------------------------------------------------- local list (this phone only)
    private val _links = MutableStateFlow<List<Link>>(emptyList())
    val links: StateFlow<List<Link>> = _links.asStateFlow()
    private var loaded = false
    private fun sp() = Graph.app.getSharedPreferences("ghost_private_links", Context.MODE_PRIVATE)

    @Synchronized fun load(): List<Link> {
        if (!loaded) {
            loaded = true
            _links.value = runCatching {
                val a = JSONArray(sp().getString("links", "[]"))
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    Link(o.getString("code"), o.getString("url"), o.optString("name"), o.optLong("msg"),
                        runCatching { Mode.valueOf(o.optString("mode")) }.getOrDefault(Mode.ONCE), o.optString("user"),
                        o.optLong("created"), o.optLong("exp"), o.optBoolean("protect"), o.optBoolean("revoked"),
                        o.optString("web"), o.optLong("wexp"), o.optString("bot"))
                }
            }.getOrDefault(emptyList())
        }
        return _links.value
    }

    @Synchronized private fun save(list: List<Link>) {
        val keep = list.sortedByDescending { it.created }.take(300)
        val a = JSONArray()
        keep.forEach { l ->
            a.put(JSONObject().put("code", l.code).put("url", l.url).put("name", l.fileName).put("msg", l.messageId)
                .put("mode", l.mode.name).put("user", l.username).put("created", l.created).put("exp", l.expires)
                .put("protect", l.protect).put("revoked", l.revoked).put("web", l.webUrl).put("wexp", l.webExpires).put("bot", l.botName))
        }
        sp().edit().putString("links", a.toString()).apply()
        _links.value = keep
    }

    fun forget(code: String) { load(); save(_links.value.filterNot { it.code == code }) }
    fun clearLocal() { sp().edit().clear().apply(); _links.value = emptyList(); loaded = true }

    // ---------------------------------------------------------------- Telegram side
    private suspend fun botChat(td: TdClient, bot: String = botUsername): TdApi.Chat {
        val chat = runCatching { td.send(TdApi.SearchPublicChat(bot)) }.getOrElse { throw PrivateLinkException(Err.BOT_NOT_FOUND, it.message ?: "") }
        val uid = (chat.type as? TdApi.ChatTypePrivate)?.userId ?: throw PrivateLinkException(Err.BOT_NOT_FOUND)
        val user = runCatching { td.send(TdApi.GetUser(uid)) }.getOrNull()
        if (user?.type !is TdApi.UserTypeBot) throw PrivateLinkException(Err.BOT_NOT_FOUND)
        val firstUseKey = "ready_" + bot.lowercase()
        if (!sp().getBoolean(firstUseKey, false)) {
            // Keep the bot chat quiet and out of the way: muted and archived. Then say hello once.
            runCatching {
                val s = TdApi.ChatNotificationSettings().apply {
                    useDefaultMuteFor = false; muteFor = 400 * 86_400
                    useDefaultSound = true; useDefaultShowPreview = true; useDefaultMuteStories = true; useDefaultStorySound = true
                    useDefaultShowStoryPoster = true; useDefaultDisablePinnedMessageNotifications = true; useDefaultDisableMentionNotifications = true
                }
                td.send(TdApi.SetChatNotificationSettings(chat.id, s))
            }
            runCatching { td.send(TdApi.AddChatToList(chat.id, TdApi.ChatListArchive())) }
            runCatching { td.send(TdApi.SendMessage(chat.id, null, null, null, null, TdApi.InputMessageText(TdApi.FormattedText("/start", arrayOf()), null, false))) }
            sp().edit().putBoolean(firstUseKey, true).apply()
        }
        return chat
    }

    private suspend fun <T> awaitBot(td: TdClient, chatId: Long, ms: Long, parse: (String?) -> T?): T? = withTimeoutOrNull(ms) {
        td.updates.filterIsInstance<TdApi.UpdateNewMessage>().mapNotNull { u ->
            val m = u.message
            if (m.chatId != chatId || m.isOutgoing) null else parse((m.content as? TdApi.MessageText)?.text?.text)
        }.first()
    }

    /** Creates a private link for one Saved Messages file. Throws [PrivateLinkException]. */
    suspend fun create(item: ItemEntity, o: Options): Link = coroutineScope {
        if (!enabled) throw PrivateLinkException(Err.NOT_CONFIGURED)
        if (o.mode == Mode.USER && cleanUsernames(o.username) == null) throw PrivateLinkException(Err.BAD_USERNAME)
        if (o.mode == Mode.PIN && !validPin(o.pin)) throw PrivateLinkException(Err.BAD_PIN)
        if (o.web != Web.OFF && !webAllowed(item.size, o.protect)) throw PrivateLinkException(Err.WEB_SIZE)
        val hashed = if (o.mode == Mode.PIN) pinHash(o.pin) else null
        if (!isServerMessage(item.messageId)) throw PrivateLinkException(Err.UPLOADING)
        val td = runCatching { Graph.repo.td() }.getOrElse { throw PrivateLinkException(Err.NOT_READY) }
        val saved = Graph.repo.savedChatId.takeIf { it != 0L } ?: throw PrivateLinkException(Err.NOT_READY)
        // v2.9: a split file -> the link carries every part (the bot sends all of them with a short note)
        val parts = Graph.repo.splitParts(item.messageId)
        if (parts.isNotEmpty() && !Graph.repo.isSplitComplete(parts)) throw PrivateLinkException(Err.SEND_FAILED, "parts missing")
        if (parts.size > 1 && o.web != Web.OFF) throw PrivateLinkException(Err.WEB_SIZE)
        // v2.9.1: the server spreads new links over the active bots; a bot that can't be found falls back to the built-in one
        var bot = pickBot()
        val chat = try { botChat(td, bot) } catch (e: PrivateLinkException) {
            if (bot.equals(botUsername, ignoreCase = true)) throw e
            bot = botUsername; botChat(td, bot)
        }
        val nonce = newNonce()
        val wait = async(start = CoroutineStart.UNDISPATCHED) { awaitBot(td, chat.id, 30_000) { parseCreateReply(it, nonce) } }
        try {
            val copy = TdApi.MessageCopyOptions(true, true, TdApi.FormattedText(caption(nonce, o, hashed, maxOf(1, parts.size)), arrayOf()), false)
            td.send(TdApi.SendMessage(chat.id, null, null, null, null, TdApi.InputMessageForwarded(saved, item.messageId, false, false, 0, copy)))
        } catch (e: Exception) {
            wait.cancel(); throw PrivateLinkException(Err.SEND_FAILED, e.message ?: "")
        }
        when (val r = wait.await()) {
            is Reply.Created -> {
                for (p in parts.drop(1)) {
                    val ok = async(start = CoroutineStart.UNDISPATCHED) { awaitBot(td, chat.id, 30_000) { if (parsePartReply(it, r.code, p.idx)) true else null } }
                    try {
                        val pc = TdApi.MessageCopyOptions(true, true, TdApi.FormattedText(partCaption(r.code, p.idx, p.count), arrayOf()), false)
                        td.send(TdApi.SendMessage(chat.id, null, null, null, null, TdApi.InputMessageForwarded(saved, p.messageId, false, false, 0, pc)))
                    } catch (e: Exception) {
                        ok.cancel(); throw PrivateLinkException(Err.SEND_FAILED, "part ${p.idx}: " + (e.message ?: ""))
                    }
                    ok.await() ?: throw PrivateLinkException(Err.NO_REPLY, "part ${p.idx}")
                }
                val now = System.currentTimeMillis() / 1000
                val link = Link(r.code, linkUrl(bot, r.code), item.name, item.messageId, o.mode,
                    if (o.mode == Mode.USER) cleanUsernames(o.username).orEmpty().joinToString(",") else "", now,
                    if (o.expiry.seconds > 0) now + o.expiry.seconds else 0, o.protect,
                    webUrl = r.webUrl, webExpires = webExpiry(r.webUrl), bot = bot)
                load(); save(listOf(link) + _links.value)
                link
            }
            is Reply.Error -> throw PrivateLinkException(when (r.reason) {
                "rate" -> Err.RATE; "username" -> Err.BAD_USERNAME; "pin" -> Err.BAD_PIN; "websize", "web-protect" -> Err.WEB_SIZE; else -> Err.SEND_FAILED }, r.reason)
            else -> throw PrivateLinkException(Err.NO_REPLY)
        }
    }

    /** Turns a link off on the bot. Throws [PrivateLinkException] when the bot can't be reached. */
    suspend fun revoke(link: Link) = coroutineScope {
        if (!enabled) throw PrivateLinkException(Err.NOT_CONFIGURED)
        val td = runCatching { Graph.repo.td() }.getOrElse { throw PrivateLinkException(Err.NOT_READY) }
        val chat = botChat(td, link.botName)
        val wait = async(start = CoroutineStart.UNDISPATCHED) { awaitBot(td, chat.id, 20_000) { parseRevokeReply(it, link.code) } }
        try {
            td.send(TdApi.SendMessage(chat.id, null, null, null, null, TdApi.InputMessageText(TdApi.FormattedText("/revoke " + link.code, arrayOf()), null, false)))
        } catch (e: Exception) {
            wait.cancel(); throw PrivateLinkException(Err.SEND_FAILED, e.message ?: "")
        }
        wait.await() ?: throw PrivateLinkException(Err.NO_REPLY)
        load(); save(_links.value.map { if (it.code == link.code) it.copy(revoked = true) else it })
    }
}
