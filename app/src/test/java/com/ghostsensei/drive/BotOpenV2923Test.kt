package com.ghostsensei.drive

import com.ghostsensei.drive.bots.BotFolders
import com.ghostsensei.drive.bots.BotPhotoWeb
import com.ghostsensei.drive.td.TdException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.9.23 — Kanha: "jis number se login kiya hai us account se bot khulta hi nahin, baaki sare khul jaate".
 * Bot photos must never spend the logged-in account's Telegram username look-ups (resolveUsername limit is per account),
 * folder creation stops at the first FLOOD_WAIT, and the public t.me page is read safely.
 */
class BotOpenV2923Test {
    private val main = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }

    @Test fun botPhotosNeverUseTheTelegramAccount() {
        val src = File(main, "com/ghostsensei/drive/bots/BotPhotoLoader.kt").readText()
        val code = src.lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/**") }.joinToString("\n")
        assertFalse("no TDLib look-ups for photos", code.contains("SearchPublicChat"))
        assertFalse("no TDLib client for photos", code.contains("TdClient") || code.contains("TdApi"))
        assertFalse("no Graph.td for photos", code.contains("Graph.td"))
    }

    @Test fun ogImageFromABotPage() {
        val html = """<html><head><meta property="og:title" content="Temp Mail">
            <meta property="og:image" content="https://cdn4.telesco.pe/file/AbC_d-9.jpg?x=1&amp;y=2">
            </head></html>"""
        assertEquals("https://cdn4.telesco.pe/file/AbC_d-9.jpg?x=1&y=2", BotPhotoWeb.ogImage(html))
    }

    @Test fun telegramDefaultLogoMeansNoPhoto() {
        assertNull(BotPhotoWeb.ogImage("""<meta property="og:image" content="https://telegram.org/img/t_logo_2x.png">"""))
        assertNull(BotPhotoWeb.ogImage("<html>no meta</html>"))
    }

    @Test fun onlyTelegramCdnOverHttps() {
        assertTrue(BotPhotoWeb.allowedImage("https://cdn1.telesco.pe/file/x.jpg"))
        assertFalse(BotPhotoWeb.allowedImage("http://cdn1.telesco.pe/file/x.jpg"))
        assertFalse(BotPhotoWeb.allowedImage("https://evil.example/telesco.pe/x.jpg"))
        assertFalse(BotPhotoWeb.allowedImage("https://telesco.pe.evil.example/x.jpg"))
        assertFalse(BotPhotoWeb.allowedImage("not a url"))
    }

    @Test fun usernamesAreCheckedBeforeAnyRequest() {
        assertTrue(BotPhotoWeb.validUsername("tempmailbot"))
        assertFalse(BotPhotoWeb.validUsername("a/b"))
        assertFalse(BotPhotoWeb.validUsername("abc"))
        assertFalse(BotPhotoWeb.validUsername("x".repeat(33)))
        assertEquals("https://t.me/tempmailbot", BotPhotoWeb.pageUrl("tempmailbot"))
    }

    @Test fun webGetHandles429AndNotFoundAndSizeCap() {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "30"))
            s.enqueue(MockResponse().setResponseCode(404))
            s.enqueue(MockResponse().setBody("x".repeat(5000)))
            s.enqueue(MockResponse().setBody("hello"))
            s.start()
            val url = s.url("/p").toString()
            val e = runCatching { BotPhotoWeb.get(url, 1000) }.exceptionOrNull()
            assertTrue(e is BotPhotoWeb.HttpStatus)
            assertEquals(429, (e as BotPhotoWeb.HttpStatus).code)
            assertEquals(30L, com.ghostsensei.drive.bots.BotPhotoGate.floodWaitSeconds(e.code, e.message))
            assertNull(BotPhotoWeb.get(url, 1000))
            assertNull("bigger than the cap", BotPhotoWeb.get(url, 1000))
            assertEquals("hello", BotPhotoWeb.get(url, 1000)!!.toString(Charsets.UTF_8))
        }
    }

    @Test fun folderLookupsRecogniseFloodWait() {
        assertTrue(BotFolders.isFlood(TdException(429, "Too Many Requests: retry after 3600")))
        assertTrue(BotFolders.isFlood(TdException(420, "FLOOD_WAIT_86400")))
        assertFalse(BotFolders.isFlood(TdException(400, "USERNAME_NOT_OCCUPIED")))
        assertFalse(BotFolders.isFlood(RuntimeException("timeout")))
    }

    @Test fun folderLookupLoopStopsAtFirstFlood() {
        val src = File(main, "com/ghostsensei/drive/bots/BotFolders.kt").readText()
        assertTrue(src.contains("if (floodAt >= 0) { failures += BotFailure(u, FLOOD_MSG); continue }"))
        assertTrue(src.contains("if (isFlood(it)) floodAt = i"))
    }

    @Test fun publicAvatarAddressAndNoPhotoGif() {
        assertEquals("https://t.me/i/userpic/320/nick_bypass_bot.jpg", BotPhotoWeb.userpicUrl("nick_bypass_bot"))
        // Telegram answers a missing photo with a 1x1 gif: never shown as a logo
        val gif = "GIF89a".toByteArray() + ByteArray(36)
        assertFalse(BotPhotoWeb.looksLikePhoto(gif))
        val jpg = ByteArray(1000).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        assertTrue(BotPhotoWeb.looksLikePhoto(jpg))
        val png = ByteArray(1000).also { it[0] = 0x89.toByte(); it[1] = 'P'.code.toByte(); it[2] = 'N'.code.toByte(); it[3] = 'G'.code.toByte() }
        assertTrue(BotPhotoWeb.looksLikePhoto(png))
        assertFalse("too small", BotPhotoWeb.looksLikePhoto(ByteArray(100).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }))
    }

    @Test fun photoMustEndOnTelegramCdn() {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setBody("x".repeat(500)))
            s.start()
            // a local / foreign host is never accepted as a bot photo
            assertNull(BotPhotoWeb.get(s.url("/i/userpic/320/x.jpg").toString(), 10_000, mustEndOnCdn = true))
        }
    }
}
