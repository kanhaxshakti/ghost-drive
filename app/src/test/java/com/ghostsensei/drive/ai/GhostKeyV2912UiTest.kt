package com.ghostsensei.drive.ai

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ui.OnlineAiSetting
import androidx.compose.foundation.layout.Column
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.9.12: Settings → Ghost AI Online with a new-format "AQ." key — no "needs AIza" warning, ONE status line. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
class GhostKeyV2912UiTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var app: Context
    private val aq = "AQ.Ab8RN6Lx-q_Z3.kP9vT2-wY_aB4cD5.eF6gH7iJ8kL9mN0pQrS" // not a real key
    private val g = "AIzaSyA" + "x".repeat(32)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        Graph.prefs.setLang(com.ghostsensei.drive.data.AppLang.HINGLISH)
    }

    @Test fun statusIsOneLineAndNeverAsksForAIzaWithAnAQKey() {
        assertNull(GhostKey.settingsStatus(aq, null))              // a whole AQ. key: nothing to warn about
        assertNull(GhostKey.settingsStatus(g, null))
        val ok = GhostKey.okText()
        assertEquals(ok, GhostKey.settingsStatus(aq, ok))         // the Test result is the only line
        assertTrue(ok.startsWith("✅") && ok.contains("Ghost AI") && !ok.contains("subtitle", ignoreCase = true))
        val fail = "✗ " + GhostKey.reasonText("quota")
        assertEquals(fail, GhostKey.settingsStatus(aq, fail))
        assertEquals(1, GhostKey.settingsStatus(aq, fail)!!.lines().size)
        assertTrue(GhostKey.settingsStatus("gsk_" + "a".repeat(48), null)!!.startsWith("✗"))   // another service's key: one line
        assertTrue(GhostKey.settingsStatus(aq.substring(0, 25), null)!!.startsWith("⚠"))       // cut off: one line
        val t = GhostKey.reasonText("not_chat_key")
        assertTrue(t.contains("AQ.") && t.contains("AIza"))
        for (r in listOf("not_chat_key", "bad_key")) assertFalse(listOf("Google", "Gemini", "Groq", "OpenAI").any { GhostKey.reasonText(r).contains(it) || ok.contains(it) })
    }

    @Test fun settingsScreenWithAnAQKeyShowsNoChatKeyWarning() {
        Graph.prefs.setOnlineKey("  $aq\n")
        assertEquals(aq, Graph.prefs.onlineKey.value)               // saved with its dots, no spaces
        rule.setContent { Column { OnlineAiSetting() } }
        rule.waitForIdle()
        // The custom-endpoint explanation legitimately contains this common word.
        // Verify actual warning markers, not an unrelated substring anywhere on the page.
        assertNull(GhostKey.settingsStatus(Graph.prefs.onlineKey.value,null))
        assertEquals(0, rule.onAllNodesWithText("⚠", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("✗", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("adhoori", substring = true).fetchSemanticsNodes().size)
        assertEquals(1, rule.onAllNodesWithText("Ghost AI key").fetchSemanticsNodes().size)
        assertEquals(1, rule.onAllNodesWithText("Test karo").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("AIza… ya AQ. se shuru", substring = true).fetchSemanticsNodes().size)
        Graph.prefs.setOnlineKey("")
    }
}
