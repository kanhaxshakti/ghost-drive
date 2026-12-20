package com.ghostsensei.drive

import com.ghostsensei.drive.td.PrivateLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.9.1 multi-bot: parsing the server's bot list / pick, choosing a bot, and the per-link bot. (Robolectric for real org.json.) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareBotsTest {
    @Test fun parsesBotList() {
        assertEquals(listOf("GhostDriveShareBot", "GDShareTwoBot"),
            PrivateLinks.parseBots("""{"ok":true,"bots":[{"id":1,"username":"GhostDriveShareBot"},{"id":2,"username":"GDShareTwoBot"}],"default":"GhostDriveShareBot"}"""))
        assertEquals(listOf("GhostDriveShareBot"),
            PrivateLinks.parseBots("""{"ok":true,"bots":[{"id":1,"username":"GhostDriveShareBot"},{"id":2,"username":"not a bot"},{"id":3,"username":"x_bot"},{"id":4,"username":"GhostDriveShareBot"}]}"""))
        assertNull(PrivateLinks.parseBots("""{"ok":false}"""))
        assertNull(PrivateLinks.parseBots("<html>502</html>"))
        assertNull(PrivateLinks.parseBots(null))
    }

    @Test fun parsesNext() {
        assertEquals("GDShareTwoBot", PrivateLinks.parseNext("""{"ok":true,"id":2,"username":"GDShareTwoBot"}"""))
        assertNull(PrivateLinks.parseNext("""{"ok":false,"error":"no bot"}"""))
        assertNull(PrivateLinks.parseNext("""{"ok":true,"username":"evil.com/x"}"""))
        assertNull(PrivateLinks.parseNext("garbage"))
    }

    @Test fun choosesServerPickThenCacheThenBuiltIn() {
        assertEquals("GDShareTwoBot", PrivateLinks.chooseBot("GDShareTwoBot", listOf("A1234Bot"), 0, "GhostDriveShareBot"))
        val cached = listOf("GhostDriveShareBot", "GDShareTwoBot", "GDShareThreeBot")
        assertEquals(listOf("GhostDriveShareBot", "GDShareTwoBot", "GDShareThreeBot", "GhostDriveShareBot"),
            (0..3).map { PrivateLinks.chooseBot(null, cached, it, "GhostDriveShareBot") })
        assertEquals("GDShareTwoBot", PrivateLinks.chooseBot("bad name!", cached, 1, "GhostDriveShareBot"))
        assertEquals("GhostDriveShareBot", PrivateLinks.chooseBot(null, emptyList(), 5, "GhostDriveShareBot"))
        assertEquals("GDShareThreeBot", PrivateLinks.chooseBot(null, cached, -1, "GhostDriveShareBot"))   // never a negative index
    }

    @Test fun linkRemembersItsBot() {
        assertEquals("GDShareTwoBot", PrivateLinks.botFromUrl("https://t.me/GDShareTwoBot?start=AbCdEfGhIjKlMnOpQrSt12"))
        assertNull(PrivateLinks.botFromUrl("https://example.com/GDShareTwoBot?start=x"))
        assertTrue(PrivateLinks.validBot("GhostDriveShareBot"))
        assertFalse(PrivateLinks.validBot("SomeChannel"))
        val old = PrivateLinks.Link("AbCdEfGhIjKlMnOpQrSt12", "https://t.me/GhostDriveShareBot?start=AbCdEfGhIjKlMnOpQrSt12", "a.pdf", 1L shl 20,
            PrivateLinks.Mode.PUBLIC, "", 1, 0, false)
        assertEquals("GhostDriveShareBot", old.botName)                // a v2.8/2.9.0 link: from its URL
        assertEquals("GDShareTwoBot", old.copy(bot = "GDShareTwoBot").botName)
        assertEquals("https://t.me/GDShareTwoBot?start=c0de", PrivateLinks.linkUrl("GDShareTwoBot", "c0de"))
    }
}
