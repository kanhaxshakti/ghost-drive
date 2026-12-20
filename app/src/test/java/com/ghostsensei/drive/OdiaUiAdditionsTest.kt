package com.ghostsensei.drive

import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.core.UiTr
import com.ghostsensei.drive.data.UiLocale
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OdiaUiAdditionsTest {
    private val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val additions get() = JSONObject(File(root, "assets/i18n/additions/or.json").readText())
    private fun use(locale: UiLocale) {
        ApplicationProvider.getApplicationContext<android.app.Application>()
        Graph.prefs.chooseLanguage(locale)
    }
    @After fun reset() { runCatching { Graph.prefs.chooseLanguage(UiLocale.ENGLISH) } }

    @Test fun odiaNewOfflineShareAndApiLabelsUseAdditions() {
        use(UiLocale.ODIA)
        assertEquals(14, additions.length())
        additions.keys().forEach { key -> assertEquals(key, additions.getString(key), UiTr.of(key)) }
        assertNotEquals("Cancel", UiTr.of("Cancel"))
    }
    @Test fun languageSwitchDoesNotReuseOdiaCache() {
        use(UiLocale.ODIA); val odia = UiTr.of("Save offline")
        use(UiLocale.ENGLISH); assertEquals("Save offline", UiTr.of("Save offline"))
        use(UiLocale.SPANISH); assertEquals("Cancelar", UiTr.of("Cancel"))
        use(UiLocale.ODIA); assertEquals(odia, UiTr.of("Save offline"))
    }
    @Test fun apiInstructionsKeepIdentifiersAndNumberedSteps() {
        val key = additions.keys().asSequence().first { it.startsWith("Telegram isn't") }
        val text = additions.getString(key)
        listOf("my.telegram.org", "api_id", "api_hash", "\n1.", "\n2.", "\n3.").forEach { assertTrue(it, text.contains(it)) }
    }
    @Test fun logoutAndAccountFallbackDoNotBypassTranslation() {
        val source = File(root, "java/com/ghostsensei/drive/ui/SettingsScreen.kt").readText()
        assertFalse(source.contains("Text(\"Logout?\")"))
        assertFalse(source.contains("Text(\"Logout\")"))
        assertTrue(source.contains("tr(\"Log out?\""))
        assertTrue(source.contains("tr(\"Log out\""))
        assertTrue(source.contains("tr(\"Telegram account\""))
    }
}
