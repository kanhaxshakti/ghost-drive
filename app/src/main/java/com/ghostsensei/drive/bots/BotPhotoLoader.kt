package com.ghostsensei.drive.bots

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * v2.9.20 Bot profile photos for the Bots directory.
 *
 * v2.9.23 (Kanha, Nov 5: "jis number se login kiya hai us account se bot khulta hi nahin, baaki sare khul jaate"):
 * photos are now read from Telegram's PUBLIC web avatar (t.me/i/userpic → telesco.pe, else the og:image of t.me/<bot>),
 * with NO Telegram account.
 * Before, every bot row on screen called TDLib searchPublicChat (= Telegram's resolveUsername) with the user's
 * logged-in account — hundreds of look-ups while scrolling a 500-bot list. Telegram limits username look-ups per
 * ACCOUNT (FLOOD_WAIT, up to a day); once that account was limited, the official Telegram app on the SAME account
 * could not open tg://resolve?domain=<bot> links either, while the person's other accounts opened them fine.
 * Ghost Drive no longer spends that account limit for photos at all. Rules for when a fetch may start stay in [BotPhotoGate].
 */
object BotPhotoLoader {
    val gate = BotPhotoGate(maxConcurrent = 3)
    private const val PREFS = "gd_bot_photos_v1"
    private const val NONE_PREFIX = "none:"
    private const val NONE_TTL_MS = 3L * 24 * 3600 * 1000      // "no photo" is remembered across app runs for 3 days
    private const val SETTLE_MS = 250L
    private val bitmaps = LruCache<String, ImageBitmap>(96)

    /** Already decoded photo (no work), for the first frame of a row. */
    fun cached(username: String): ImageBitmap? = gate.readyPath(username)?.let { bitmaps.get(it) }

    /** Real photo for this bot, or null = keep the letter circle. Never throws (except cancellation). Uses no Telegram account. */
    suspend fun load(context: Context, username: String): ImageBitmap? {
        val app = context.applicationContext
        val key = BotPhotoGate.key(username)
        if (key.isEmpty() || !BotPhotoWeb.validUsername(key)) return null
        cached(key)?.let { return it }
        if (gate.readyPath(key) == null) savedPath(app, key)?.let { p ->
            decode(p)?.let { gate.remember(key, p); return it } ?: forget(app, key)
        }
        gate.readyPath(key)?.let { p -> decode(p)?.let { return it } }
        if (knownNoPhoto(app, key)) return null

        delay(SETTLE_MS)                       // fast scroll: rows that fly past never start a fetch
        while (true) {
            // v2.9.23: no login needed any more — the public page is read without an account.
            when (gate.decide(key, loggedIn = true, visible = true)) {
                BotPhotoGate.Decision.START -> break
                BotPhotoGate.Decision.WAIT -> delay(200)
                BotPhotoGate.Decision.SKIP -> return gate.readyPath(key)?.let { decode(it) }
            }
        }
        var done = false
        try {
            val path = withContext(Dispatchers.IO) { fetchPublicPhoto(app, key) }
            done = true
            if (path == null) { gate.onNoPhoto(key); rememberNoPhoto(app, key); return null }
            gate.onReady(key, path)
            save(app, key, path)
            return decode(path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BotPhotoWeb.HttpStatus) {
            done = true
            gate.onError(key, e.code, e.message)
        } catch (e: Throwable) {
            done = true
            gate.onError(key, 0, e.message ?: "offline")
        } finally {
            if (!done) gate.onCancelled(key)
        }
        return null
    }

    /**
     * Local path of the downloaded photo, or null when the bot has no photo.
     * 1st: https://t.me/i/userpic/320/<bot>.jpg (one request; Telegram redirects it to the photo on telesco.pe,
     * answers 404 + a 1x1 gif when there is none). 2nd: the og:image of https://t.me/<bot>.
     */
    private fun fetchPublicPhoto(app: Context, key: String): String? {
        val bytes = BotPhotoWeb.get(BotPhotoWeb.userpicUrl(key), maxBytes = 2 * 1024 * 1024, mustEndOnCdn = true)?.takeIf { BotPhotoWeb.looksLikePhoto(it) }
            ?: run {
                val html = BotPhotoWeb.get(BotPhotoWeb.pageUrl(key), maxBytes = 256 * 1024)?.toString(Charsets.UTF_8) ?: return null
                val img = BotPhotoWeb.ogImage(html) ?: return null
                BotPhotoWeb.get(img, maxBytes = 2 * 1024 * 1024, mustEndOnCdn = true)?.takeIf { BotPhotoWeb.looksLikePhoto(it) }
            } ?: return null
        val dir = File(app.cacheDir, "bot_photos").apply { mkdirs() }
        val out = File(dir, "$key.jpg")
        val tmp = File(dir, "$key.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(out)) { tmp.delete(); return null }
        trimCache(dir)
        return out.path
    }

    /** Keeps the photo folder small: at most [MAX_FILES] photos, oldest go first (a removed one is simply fetched again). */
    private const val MAX_FILES = 600
    private fun trimCache(dir: File) {
        runCatching {
            val all = dir.listFiles()?.filter { it.isFile } ?: return
            if (all.size <= MAX_FILES) return
            all.sortedBy { it.lastModified() }.take(all.size - MAX_FILES).forEach { it.delete() }
        }
    }

    private suspend fun decode(path: String): ImageBitmap? {
        bitmaps.get(path)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                if (!File(path).isFile) return@runCatching null
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, o)
                var s = 1
                while (o.outWidth / (s * 2) >= 160 && o.outHeight / (s * 2) >= 160) s *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            }.getOrNull()
        } ?: return null
        bitmaps.put(path, bmp)
        return bmp
    }

    private fun prefs(app: Context) = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun savedPath(app: Context, key: String): String? = runCatching {
        prefs(app).getString(key, null)?.takeIf { File(it).isFile }
    }.getOrNull()

    private fun save(app: Context, key: String, path: String) {
        runCatching { prefs(app).edit().putString(key, path).remove(NONE_PREFIX + key).apply() }
    }

    private fun forget(app: Context, key: String) {
        runCatching { prefs(app).edit().remove(key).apply() }
    }

    private fun knownNoPhoto(app: Context, key: String): Boolean = runCatching {
        val at = prefs(app).getLong(NONE_PREFIX + key, 0L)
        at > 0L && System.currentTimeMillis() - at < NONE_TTL_MS
    }.getOrDefault(false)

    private fun rememberNoPhoto(app: Context, key: String) {
        runCatching { prefs(app).edit().putLong(NONE_PREFIX + key, System.currentTimeMillis()).apply() }
    }
}

/** v2.9.23: the pure, JVM-tested part of reading a bot's public t.me page (no Telegram account involved). */
object BotPhotoWeb {
    class HttpStatus(val code: Int, message: String) : Exception(message)

    private val USERNAME = Regex("^[a-z0-9_]{4,32}$")
    private val OG_IMAGE = Regex("""<meta\s+property="og:image"\s+content="([^"]+)"""", RegexOption.IGNORE_CASE)

    fun validUsername(key: String): Boolean = USERNAME.matches(key)

    fun pageUrl(key: String): String = "https://t.me/$key"

    /** Telegram's public avatar address for a username (redirects to telesco.pe). */
    fun userpicUrl(key: String): String = "https://t.me/i/userpic/320/$key.jpg"

    /** A real JPEG/PNG/WebP of a usable size — not Telegram's 1x1 "no photo" gif. */
    fun looksLikePhoto(b: ByteArray): Boolean {
        if (b.size < 256) return false
        val jpg = b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()
        val png = b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()
        val webp = b.size > 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP"
        return jpg || png || webp
    }

    /** The bot's own photo URL from the page, or null for Telegram's default logo / anything not on Telegram's CDN. */
    fun ogImage(html: String): String? {
        val raw = OG_IMAGE.find(html)?.groupValues?.get(1)?.replace("&amp;", "&")?.trim() ?: return null
        return raw.takeIf { allowedImage(it) }
    }

    /** Only https images on Telegram's photo CDN (telesco.pe); telegram.org/img/t_logo*.png = "no photo". */
    fun allowedImage(url: String): Boolean {
        val u = runCatching { URL(url) }.getOrNull() ?: return false
        if (!u.protocol.equals("https", true)) return false
        val host = u.host.lowercase()
        return host == "telesco.pe" || host.endsWith(".telesco.pe")
    }

    /** Seconds from a Retry-After header, or Telegram's usual pause when it is missing. */
    fun retryAfterMessage(code: Int, header: String?): String =
        "Too Many Requests: retry after " + (header?.trim()?.toLongOrNull()?.coerceIn(1L, 86_400L) ?: 600L) + " (HTTP $code)"

    /**
     * Bytes of a small https GET, or null on 404 / too big / (with [mustEndOnCdn]) a redirect that does not end on
     * Telegram's photo CDN. Throws [HttpStatus] on 429 / 5xx and IOException offline.
     */
    fun get(url: String, maxBytes: Int, mustEndOnCdn: Boolean = false): ByteArray? {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 10000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) GhostDrive-Android")
        }
        try {
            val code = c.responseCode
            if (code == 429) throw HttpStatus(429, retryAfterMessage(code, c.getHeaderField("Retry-After")))
            if (code >= 500) throw HttpStatus(code, "HTTP $code")
            if (code !in 200..299) return null
            if (mustEndOnCdn && !allowedImage(c.url.toString())) return null
            if (c.contentLengthLong > maxBytes) return null
            c.inputStream.use { ins ->
                val buf = java.io.ByteArrayOutputStream()
                val b = ByteArray(16 * 1024)
                while (true) {
                    val n = ins.read(b); if (n < 0) break
                    buf.write(b, 0, n)
                    if (buf.size() > maxBytes) return null
                }
                return buf.toByteArray()
            }
        } finally { c.disconnect() }
    }
}
