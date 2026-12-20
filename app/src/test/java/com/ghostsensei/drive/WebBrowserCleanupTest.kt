package com.ghostsensei.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebBrowserCleanupTest {
    @Test fun webDirsAreTheRemovedBrowsersStores() {
        assertEquals(listOf("web-icons", "web-shortcut-icons", "web-transfers", "ghost-web", "web-protection"), LegacyCleanup.WEB_DIRS)
    }

    @Test fun webPrefsAreTheRemovedBrowsersSettings() {
        assertEquals(listOf("ghost_web_v1", "web-download-sources"), LegacyCleanup.WEB_PREFS)
    }

    @Test fun cleanupNeverTouchesDriveOrTelegramStores() {
        for (d in LegacyCleanup.WEB_DIRS) {
            assertTrue(d, d.startsWith("web-") || d == "ghost-web")
        }
    }
}
