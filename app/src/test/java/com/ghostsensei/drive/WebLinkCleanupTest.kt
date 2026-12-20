package com.ghostsensei.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class WebLinkCleanupTest {
    @Test fun oldPrefsNameIsTheRemovedOptionsFile() {
        assertEquals("ghost_" + "tele" + "pack", LegacyCleanup.OLD_WEBLINK_PREFS)
    }
}
