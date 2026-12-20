package com.ghostsensei.drive

import com.ghostsensei.drive.td.PrivateLinks
import com.ghostsensei.drive.td.PrivateLinks.Expiry
import com.ghostsensei.drive.td.PrivateLinks.Mode
import com.ghostsensei.drive.td.PrivateLinks.Options
import com.ghostsensei.drive.td.PrivateLinks.Reply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.8 Private link: the wire format between the app and the share bot (bot side: worker.mjs parseShareCaption). */
class PrivateLinksTest {
    @Test fun captionOnce() {
        assertEquals("#gdshare abc123 m=once e=24h p=0", PrivateLinks.caption("abc123", Options()))
        assertEquals("#gdshare abc123 m=once e=0 p=1", PrivateLinks.caption("abc123", Options(expiry = Expiry.NEVER, protect = true)))
    }
    @Test fun captionUser() {
        assertEquals("#gdshare n1n1n1 m=user u=bob_1 e=7d p=0", PrivateLinks.caption("n1n1n1", Options(Mode.USER, "@Bob_1", Expiry.D7)))
    }
    @Test fun usernames() {
        assertEquals("bob_1", PrivateLinks.cleanUsername(" @Bob_1 "))
        assertEquals("kanha_ghost", PrivateLinks.cleanUsername("https://t.me/kanha_ghost"))
        assertNull(PrivateLinks.cleanUsername("@ab"))
        assertNull(PrivateLinks.cleanUsername("bad name"))
        assertNull(PrivateLinks.cleanUsername("1abc"))
    }
    @Test fun parseCreate() {
        val ok = "#gdlink abc123 qNLs1kJDlefEl95mQuRULQ\n🔒 Private link ready:\nhttps://t.me/X?start=qNLs1kJDlefEl95mQuRULQ"
        assertEquals(Reply.Created("qNLs1kJDlefEl95mQuRULQ"), PrivateLinks.parseCreateReply(ok, "abc123"))
        assertNull(PrivateLinks.parseCreateReply(ok, "other1"))            // someone else's reply
        assertEquals(Reply.Error("rate"), PrivateLinks.parseCreateReply("#gderror abc123 rate\nEk ghante...", "abc123"))
        assertNull(PrivateLinks.parseCreateReply("Ye bot Ghost Drive app se...", "abc123"))
        assertNull(PrivateLinks.parseCreateReply(null, "abc123"))
    }
    @Test fun parseRevoke() {
        assertEquals(Reply.Revoked, PrivateLinks.parseRevokeReply("#gdrevoked CODE_123\n⛔", "CODE_123"))
        assertEquals(Reply.NotFound, PrivateLinks.parseRevokeReply("#gdnotfound CODE_123", "CODE_123"))
        assertNull(PrivateLinks.parseRevokeReply("#gdrevoked OTHER", "CODE_123"))
    }
    @Test fun serverIds() {
        assertTrue(PrivateLinks.isServerMessage(5L shl 20))
        assertFalse(PrivateLinks.isServerMessage((5L shl 20) + 1))
        assertFalse(PrivateLinks.isServerMessage(0))
    }
    @Test fun nonceAndUrl() {
        val n = PrivateLinks.newNonce()
        assertTrue(n.matches(Regex("[A-Za-z0-9]{12}")))
        assertEquals("https://t.me/GhostDriveShareBot?start=abc", PrivateLinks.linkUrl("GhostDriveShareBot", "abc"))
    }
    @Test fun expiry() {
        val l = PrivateLinks.Link("c", "u", "f", 1, Mode.ONCE, "", 100, 200, false)
        assertTrue(l.expired(201)); assertFalse(l.expired(199))
        assertFalse(l.copy(expires = 0).expired(10_000))
        assertFalse(l.copy(revoked = true).active)
    }
    // ---- v2.8.0: public / multi-user / PIN / browser link
    @Test fun captionPublicWithBrowser() {
        assertEquals("#gdshare pub111 m=pub e=0 p=0 w=pub", PrivateLinks.caption("pub111", Options(Mode.PUBLIC, expiry = Expiry.NEVER, web = PrivateLinks.Web.H1)))
        assertEquals("#gdshare once11 m=once e=24h p=0 w=1h", PrivateLinks.caption("once11", Options(web = PrivateLinks.Web.H1)))
        assertEquals("#gdshare once11 m=once e=24h p=1", PrivateLinks.caption("once11", Options(protect = true, web = PrivateLinks.Web.H24)))   // view-only: no browser link
    }
    @Test fun multiUser() {
        assertEquals(listOf("bob_1", "priya_k", "rahul"), PrivateLinks.cleanUsernames("@Bob_1, priya_k  t.me/rahul,@bob_1"))
        assertNull(PrivateLinks.cleanUsernames("@bob_1, @x"))
        assertNull(PrivateLinks.cleanUsernames("  "))
        assertNull(PrivateLinks.cleanUsernames((1..11).joinToString(",") { "user$it" }))
        assertEquals("#gdshare mu1111 m=user u=bob_1,priya_k e=7d p=0", PrivateLinks.caption("mu1111", Options(Mode.USER, "@bob_1 @priya_k", Expiry.D7)))
    }
    @Test fun pin() {
        assertTrue(PrivateLinks.validPin("4821")); assertTrue(PrivateLinks.validPin("123456"))
        assertFalse(PrivateLinks.validPin("123")); assertFalse(PrivateLinks.validPin("1234567")); assertFalse(PrivateLinks.validPin("12a4"))
        // same bytes the bot's WebCrypto PBKDF2 check computes (worker test uses this exact vector)
        val salt = ByteArray(16) { (it * 0x11).toByte() }
        assertEquals("20000\$00112233445566778899aabbccddeeff\$29f14a95bca7a830665b07c41c4a23a27a5f1af31d60cf04d2d86f6d2ed174e0", PrivateLinks.pinHash("4821", salt))
        val h1 = PrivateLinks.pinHash("4821"); val h2 = PrivateLinks.pinHash("4821")
        assertTrue(h1 != h2)                                   // random salt each time
        assertFalse(h1.contains("4821"))
        val c = PrivateLinks.caption("pin111", Options(Mode.PIN, pin = "4821"), h1)
        assertEquals("#gdshare pin111 m=pin k=$h1 e=24h p=0", c)
        assertFalse(c.contains(" 4821"))
    }
    @Test fun parseCreateWithWeb() {
        val pub = "#gdlink abc123 qNLs1kJDlefEl95mQuRULQ https://ghostdrive-share.sites.tab.bot/d/qNLs1kJDlefEl95mQuRULQ\nLink ready"
        assertEquals(Reply.Created("qNLs1kJDlefEl95mQuRULQ", "https://ghostdrive-share.sites.tab.bot/d/qNLs1kJDlefEl95mQuRULQ"), PrivateLinks.parseCreateReply(pub, "abc123"))
        val signed = "https://ghostdrive-share.sites.tab.bot/d/qNLs1kJDlefEl95mQuRULQ?t=1762100000.AbCdEfGhIjKlMnOpQrStUvWxYz012345"
        assertEquals(Reply.Created("qNLs1kJDlefEl95mQuRULQ", signed), PrivateLinks.parseCreateReply("#gdlink abc123 qNLs1kJDlefEl95mQuRULQ $signed", "abc123"))
        assertEquals(1762100000L, PrivateLinks.webExpiry(signed))
        assertEquals(0L, PrivateLinks.webExpiry("https://x/d/abc"))
        assertNull(PrivateLinks.parseCreateReply("#gdlink abc123 qNLs1kJDlefEl95mQuRULQ javascript:alert(1)", "abc123"))
        assertEquals(Reply.Error("websize"), PrivateLinks.parseCreateReply("#gderror abc123 websize\nBrowser link sirf 20 MB", "abc123"))
        assertEquals(Reply.Error("pin"), PrivateLinks.parseCreateReply("#gderror abc123 pin", "abc123"))
    }
    @Test fun webLimit() {
        assertTrue(PrivateLinks.webAllowed(20L * 1024 * 1024, false))
        assertFalse(PrivateLinks.webAllowed(20L * 1024 * 1024 + 1, false))
        assertFalse(PrivateLinks.webAllowed(1000, true))
        assertFalse(PrivateLinks.webAllowed(0, false))
    }
    @Test fun offWithoutBot() {
        assertEquals(BuildConfig.SHARE_BOT_USERNAME.isNotEmpty(), PrivateLinks.enabled)
    }
}
