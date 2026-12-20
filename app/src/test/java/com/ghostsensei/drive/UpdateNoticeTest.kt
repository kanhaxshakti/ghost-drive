package com.ghostsensei.drive

import com.ghostsensei.drive.update.UpdateAbi
import com.ghostsensei.drive.update.UpdateJson
import com.ghostsensei.drive.update.UpdateManager
import com.ghostsensei.drive.update.UpdateRules
import com.ghostsensei.drive.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateNoticeTest {
    private val full = """
        {"version":"2.9.9","versionCode":24,"minSdk":26,"published":"2026-11-03","popup":true,
         "notes":{"en":["Bots section","Smart Adjust"],"hing":["Bots section","Smart Adjust (Filter | Adjust)"],"hi":["बॉट्स सेक्शन"]},
         "website":"https://ghostdrive.sites.tab.bot/","telegram":"https://t.me/CloudGhost_Store",
         "apks":{"universal":{"file":"GhostDrive_v2.9.9_universal.apk","size":41000000},
                 "arm64-v8a":{"file":"GhostDrive_v2.9.9_arm64.apk","size":27000000},
                 "armeabi-v7a":{"file":"GhostDrive_v2.9.9_32bit.apk","size":25000000}},
         "somethingNew":{"x":1}}
    """.trimIndent()

    @Test fun parsesTheFullShape() {
        val i = UpdateJson.parse(full)!!
        assertEquals("2.9.9", i.version); assertEquals(24, i.versionCode); assertEquals(26, i.minSdk)
        assertEquals("2026-11-03", i.published); assertTrue(i.popup)
        assertEquals("https://ghostdrive.sites.tab.bot/", i.website)
        assertEquals("CloudGhost_Store", i.telegram)
        assertEquals("tg://resolve?domain=CloudGhost_Store", i.telegramAppUri)
        assertEquals("https://t.me/CloudGhost_Store", i.telegramWebUrl)
        assertEquals(3, i.apks.size); assertEquals(27000000L, i.apks[UpdateAbi.ARM64]!!.size)
        assertEquals(listOf("Bots section", "Smart Adjust (Filter | Adjust)"), i.notesFor("hing"))
    }

    @Test fun tolerantParsing() {
        // strings for numbers, a plain notes list, odd ABI keys, no website/telegram → defaults
        val i = UpdateJson.parse("""{"versionCode":"25","notes":["one","two"],"apks":{"arm64":{"size":"123"},"32bit":{"size":5}},"popup":"false"}""")!!
        assertEquals(25, i.versionCode); assertEquals("25", i.version)
        assertEquals(listOf("one", "two"), i.notesFor("hi"))          // falls back to English
        assertEquals(123L, i.apks[UpdateAbi.ARM64]!!.size); assertEquals(5L, i.apks[UpdateAbi.ARM32]!!.size)
        assertFalse(i.popup)
        assertEquals(UpdateJson.DEFAULT_WEBSITE, i.website); assertEquals(UpdateJson.DEFAULT_TELEGRAM, i.telegram)
        // notes as one string with bullets
        val j = UpdateJson.parse("""{"versionCode":26,"notes":{"en":"• a\n- b\n\n c "}}""")!!
        assertEquals(listOf("a", "b", "c"), j.notesFor("en"))
        // list-shaped apks
        val k = UpdateJson.parse("""{"versionCode":26,"apks":[{"abi":"arm64-v8a","size":9}]}""")!!
        assertEquals(9L, k.apks[UpdateAbi.ARM64]!!.size)
    }

    @Test fun rejectsBrokenFiles() {
        assertNull(UpdateJson.parse(""))
        assertNull(UpdateJson.parse("not json"))
        assertNull(UpdateJson.parse("[1,2]"))
        assertNull(UpdateJson.parse("""{"version":"2.9.9"}"""))       // no versionCode
        assertNull(UpdateJson.parse("""{"versionCode":0}"""))
        assertNull(UpdateJson.parse("""{"versionCode":"abc"}"""))
    }

    @Test fun unsafeLinksFallBack() {
        val i = UpdateJson.parse("""{"versionCode":24,"website":"http://evil.example/","telegram":"javascript:alert(1)"}""")!!
        assertEquals(UpdateJson.DEFAULT_WEBSITE, i.website); assertEquals(UpdateJson.DEFAULT_TELEGRAM, i.telegram)
        val rel = UpdateJson.parse("""{"versionCode":24,"website":"/download"}""")!!
        assertEquals("https://ghostdrive.sites.tab.bot/download", rel.website)
    }

    @Test fun telegramNames() {
        assertEquals("CloudGhost_Store", UpdateJson.telegramUser("https://t.me/CloudGhost_Store"))
        assertEquals("CloudGhost_Store", UpdateJson.telegramUser("t.me/CloudGhost_Store/12?x=1"))
        assertEquals("CloudGhost_Store", UpdateJson.telegramUser("@CloudGhost_Store"))
        assertEquals("CloudGhost_Store", UpdateJson.telegramUser("tg://resolve?domain=CloudGhost_Store&post=3"))
        assertNull(UpdateJson.telegramUser("a b"))
        assertNull(UpdateJson.telegramUser("ab"))
        assertNull(UpdateJson.telegramUser("../x"))
    }

    @Test fun abiChoice() {
        assertEquals(UpdateAbi.ARM64, UpdateAbi.forPhone(listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals(UpdateAbi.ARM32, UpdateAbi.forPhone(listOf("armeabi-v7a", "armeabi")))
        assertEquals(UpdateAbi.UNIVERSAL, UpdateAbi.forPhone(listOf("x86_64", "arm64-v8a")))
        assertEquals(UpdateAbi.UNIVERSAL, UpdateAbi.forPhone(emptyList()))
        val i = UpdateJson.parse(full)!!
        assertEquals(25000000L, UpdateAbi.hintFor(i.apks, listOf("armeabi-v7a"))!!.size)
        val onlyUniversal = UpdateJson.parse("""{"versionCode":24,"apks":{"universal":{"size":7}}}""")!!
        assertEquals(7L, UpdateAbi.hintFor(onlyUniversal.apks, listOf("arm64-v8a"))!!.size)   // split missing → universal
        assertNull(UpdateAbi.hintFor(emptyMap(), listOf("arm64-v8a")))
    }

    @Test fun availabilityAndPopupRules() {
        val i = UpdateJson.parse(full)!!
        assertTrue(UpdateRules.isAvailable(i, 23, 34))
        assertFalse(UpdateRules.isAvailable(i, 24, 34))          // same version
        assertFalse(UpdateRules.isAvailable(i, 25, 34))          // newer installed
        assertFalse(UpdateRules.isAvailable(i, 23, 25))          // phone below minSdk
        assertFalse(UpdateRules.isAvailable(null, 23, 34))
        assertTrue(UpdateRules.shouldShowPopup(i, 23, 34, alreadyShownThisProcess = false))
        assertFalse(UpdateRules.shouldShowPopup(i, 23, 34, alreadyShownThisProcess = true))   // resume / rotation
        assertFalse(UpdateRules.shouldShowPopup(i.copy(popup = false), 23, 34, false))      // server switched it off
        assertFalse(UpdateRules.shouldShowPopup(i, 24, 34, false))
        assertEquals(4_000L, UpdateRules.POPUP_MS)
        assertEquals("hing", UpdateRules.langKey("HINGLISH")); assertEquals("hi", UpdateRules.langKey("HINDI")); assertEquals("en", UpdateRules.langKey("ENGLISH"))
    }

    @Test fun managerShowsThePopupOncePerProcess() {
        UpdateManager.resetForTest(installed = 23)
        UpdateManager.check(fromColdStart = true) { full }
        assertTrue(UpdateManager.state.value is UpdateState.Available)
        assertNotNull(UpdateManager.popup.value)
        UpdateManager.consumePopup()                               // shown + closed itself
        assertNull(UpdateManager.popup.value)
        UpdateManager.check(fromColdStart = true) { full }         // same process (resume): no second popup
        assertNull(UpdateManager.popup.value)
        UpdateManager.check(fromColdStart = false) { full }        // Settings check never pops up
        assertNull(UpdateManager.popup.value)
        assertTrue(UpdateManager.state.value is UpdateState.Available)

        UpdateManager.resetForTest(installed = 23)                  // = app killed and opened again
        UpdateManager.check(fromColdStart = true) { full }
        assertNotNull(UpdateManager.popup.value)
    }

    @Test fun managerUpToDateAndOffline() {
        UpdateManager.resetForTest(installed = 24)
        UpdateManager.check(fromColdStart = true) { full }
        assertEquals(UpdateState.UpToDate(checkFailed = false), UpdateManager.state.value)
        assertNull(UpdateManager.popup.value)
        UpdateManager.resetForTest(installed = 23)
        UpdateManager.check(fromColdStart = true) { throw java.io.IOException("offline") }
        assertEquals(UpdateState.UpToDate(checkFailed = true), UpdateManager.state.value)
        assertNull(UpdateManager.popup.value)
        UpdateManager.resetForTest(installed = 23)
        UpdateManager.check(fromColdStart = true) { "<html>502</html>" }
        assertEquals(UpdateState.UpToDate(checkFailed = true), UpdateManager.state.value)
    }
}
