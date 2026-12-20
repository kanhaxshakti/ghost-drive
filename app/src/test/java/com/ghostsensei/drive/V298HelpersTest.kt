package com.ghostsensei.drive

import com.ghostsensei.drive.data.ThemeColorsUtil
import com.ghostsensei.drive.td.PrivateLinks
import com.ghostsensei.drive.ui.FolderLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.9.8 pure helpers: custom accent hex, folder look codec, share-bot live parse. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V298HelpersTest {
    @Test fun hex() {
        assertEquals(0xFFFF6FB5, ThemeColorsUtil.parseHex("#ff6fb5"))
        assertEquals(0xFFFF6FB5, ThemeColorsUtil.parseHex("FF6FB5"))
        assertNull(ThemeColorsUtil.parseHex("#FF6FB"))
        assertNull(ThemeColorsUtil.parseHex("#GG0000"))
        assertEquals("#FF6FB5", ThemeColorsUtil.toHex(0xFFFF6FB5))
    }

    @Test fun folderLookRoundTrip() {
        val m = mapOf("a1" to FolderLook.Style(0xFF2979FF, "🎬"), "b2" to FolderLook.Style(0L, ""), "c3" to FolderLook.Style(0L, "⭐"))
        val back = FolderLook.decode(FolderLook.encode(m))
        assertEquals(FolderLook.Style(0xFF2979FF, "🎬"), back["a1"])
        assertNull(back["b2"])                                   // default look isn't stored
        assertEquals("⭐", back["c3"]?.emoji)
        assertTrue(FolderLook.decode("garbage;;=x").isEmpty() || FolderLook.decode("garbage;;=x").size <= 1)
    }

    @Test fun liveBots() {
        val body = """{"ok":true,"checked_at":1793712748,"active":2,"total":3,"bots":[{"id":1,"username":"GhostDriveShareBot","online":true,"latency_ms":766},{"id":2,"username":"GhostbypassShareBot","online":false,"latency_ms":5000},{"id":3,"username":"not a bot","online":true}]}"""
        val l = PrivateLinks.parseLive(body, 1000L, false)!!
        assertEquals(2, l.bots.size)                             // invalid username dropped
        assertEquals(1, l.online)
        assertEquals(1793712748000L, l.checkedAtMs)
        assertNull(PrivateLinks.parseLive("{\"ok\":false}", 0, false))
        assertNull(PrivateLinks.parseLive("not json", 0, false))
    }

    @Test fun appBudget() {
        val MB = 1024L * 1024L
        // 60 MB APK + 40 MB data → at most 300-60-40-10 = 190 MB of cache, user chose 150 → 150
        assertEquals(150 * MB, com.ghostsensei.drive.core.CacheTrim.effectiveCapBytes(150, 60 * MB, 40 * MB))
        // user chose 200 → capped to 190
        assertEquals(190 * MB, com.ghostsensei.drive.core.CacheTrim.effectiveCapBytes(200, 60 * MB, 40 * MB))
        // nearly full → never below 20 MB
        assertEquals(20 * MB, com.ghostsensei.drive.core.CacheTrim.effectiveCapBytes(200, 200 * MB, 95 * MB))
    }
}
