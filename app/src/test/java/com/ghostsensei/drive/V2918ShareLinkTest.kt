package com.ghostsensei.drive

import com.ghostsensei.drive.td.PrivateLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.9.18 (Kanha 2:15 PM "share link kaha gaya", 2:17 PM "bot active kitne hai ye bhi nahi dikh raha"):
 * 2.9.17 was built with an EMPTY share-bot name, so PrivateLinks.enabled was false and both the file-menu
 * "Share link" row and Settings › "Share bots: N active" were hidden. These tests keep that from shipping again.
 */
@RunWith(RobolectricTestRunner::class)   // real org.json for parseLive/parseBots
class V2918ShareLinkTest {
    private fun src(): File = listOf(File("src/main/java/com/ghostsensei/drive"), File("app/src/main/java/com/ghostsensei/drive")).first { it.isDirectory }

    @Test fun buildHasShareBot() {
        assertTrue("SHARE_BOT_USERNAME must be set in the build", BuildConfig.SHARE_BOT_USERNAME.isNotBlank())
        assertTrue(PrivateLinks.validBot(PrivateLinks.botUsername))
        assertTrue("Share link must be enabled", PrivateLinks.enabled)
    }

    @Test fun fileMenuHasShareLinkRightUnderShare() {
        val lines = File(src(), "ui/DriveScreen.kt").readLines()
        val share = lines.indexOfFirst { it.contains("R.string.action_share)") && it.contains("SheetRow") }
        assertTrue("Share row present", share >= 0)
        // the very next non-comment line is the Share link row
        val next = lines.drop(share + 1).first { !it.trim().startsWith("//") }
        assertTrue("Share link row directly under Share: $next", next.contains("R.string.action_private_link") && next.contains("PrivateLinks.enabled"))
    }

    @Test fun multiSelectBarHasShareLinkForOneFile() {
        val s = File(src(), "ui/DriveScreen.kt").readText()
        assertTrue(s.contains("sel_share_link"))
        assertTrue(s.contains("privateLinkFor = linkFile"))
    }

    @Test fun settingsShowsShareBotsWhenEnabled() {
        val s = File(src(), "ui/settings/SettingsPages.kt").readText()
        val gate = s.indexOf("if (com.ghostsensei.drive.td.PrivateLinks.enabled)")
        assertTrue(gate >= 0)
        assertTrue("ShareBotsLiveRow sits inside the enabled block", s.indexOf("ShareBotsLiveRow()", gate) > gate)
    }

    @Test fun liveCountFromServerBody() {
        val body = """{"ok":true,"checked_at":1793782342,"active":2,"total":2,"bots":[{"id":1,"username":"GhostDriveShareBot","online":true,"latency_ms":861},{"id":2,"username":"GhostbypassShareBot","online":false,"latency_ms":776}]}"""
        val live = PrivateLinks.parseLive(body, 1000L, false)
        assertNotNull(live)
        assertEquals(2, live!!.bots.size)
        assertEquals(1, live.online)
        assertEquals(listOf("GhostDriveShareBot", "GhostbypassShareBot"),
            PrivateLinks.parseBots("""{"ok":true,"bots":[{"id":1,"username":"GhostDriveShareBot"},{"id":2,"username":"GhostbypassShareBot"}],"default":"GhostDriveShareBot"}"""))
    }

    @Test fun builtInBotIsTheFallback() {
        assertEquals(PrivateLinks.botUsername, PrivateLinks.chooseBot(null, emptyList(), 0))
        assertEquals("GhostbypassShareBot", PrivateLinks.chooseBot("GhostbypassShareBot", emptyList(), 0))
    }
}
