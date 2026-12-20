package com.ghostsensei.drive

import com.ghostsensei.drive.data.Accents
import com.ghostsensei.drive.data.AppLockMath
import com.ghostsensei.drive.data.FontSize
import com.ghostsensei.drive.ui.settings.AppLock
import com.ghostsensei.drive.ui.settings.SettingsIndex
import com.ghostsensei.drive.ui.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {
    @Test fun searchFindsByTitleKeywordAndHinglish() {
        assertTrue(SettingsIndex.search("theme").any { it.page == SettingsPage.APPEARANCE })
        assertTrue(SettingsIndex.search("AMOLED").any { it.page == SettingsPage.APPEARANCE })
        assertTrue(SettingsIndex.search("bhasha").any { it.page == SettingsPage.LANGUAGE })
        assertTrue(SettingsIndex.search("tamil").any { it.page == SettingsPage.LANGUAGE })
        assertTrue(SettingsIndex.search("fingerprint").any { it.page == SettingsPage.PRIVACY })
        assertTrue(SettingsIndex.search("seek step").any { it.page == SettingsPage.PLAYER })
        assertTrue(SettingsIndex.search("  WATERMARK ").any { it.page == SettingsPage.EDITING })
        assertTrue(SettingsIndex.search("cache").any { it.page == SettingsPage.STORAGE })
        assertTrue(SettingsIndex.search("licence").any { it.page == SettingsPage.ABOUT })
    }

    @Test fun searchEdgeCases() {
        assertTrue(SettingsIndex.search("").isEmpty())
        assertTrue(SettingsIndex.search("   ").isEmpty())
        assertTrue(SettingsIndex.search("zzzqqq").isEmpty())
        assertTrue(SettingsIndex.search("theme zzzqqq").isEmpty())   // every word must match
    }

    @Test fun everyPageIsSearchable() {
        SettingsPage.entries.forEach { p -> assertTrue("$p has no index entry", SettingsIndex.ALL.any { it.page == p }) }
    }

    @Test fun pinRules() {
        assertTrue(AppLockMath.validPin("1234"))
        assertTrue(AppLockMath.validPin("12345678"))
        assertFalse(AppLockMath.validPin("123"))
        assertFalse(AppLockMath.validPin("123456789"))
        assertFalse(AppLockMath.validPin("12a4"))
        assertEquals(AppLockMath.hash("1234"), AppLockMath.hash("1234"))
        assertNotEquals(AppLockMath.hash("1234"), AppLockMath.hash("1235"))
        assertEquals(64, AppLockMath.hash("0000").length)
    }

    @Test fun lockGrace() {
        assertTrue(AppLock.shouldLock(0L, 5_000L))                      // cold start
        assertFalse(AppLock.shouldLock(100_000L, 100_000L + 10_000L))    // quick trip to a picker
        assertTrue(AppLock.shouldLock(100_000L, 100_000L + AppLock.GRACE_MS))
    }

    @Test fun accentsAndFonts() {
        assertEquals(8, Accents.ARGB.size)
        assertEquals(Accents.ARGB.size, Accents.NAMES.size)
        assertEquals(1.0f, FontSize.NORMAL.scale)
        assertTrue(FontSize.entries.zipWithNext().all { (a, b) -> a.scale < b.scale })
    }
}
