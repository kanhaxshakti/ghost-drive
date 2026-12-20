package com.ghostsensei.drive

import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.ghostsensei.drive.ai.AiIntent
import com.ghostsensei.drive.ai.DriveQueryEngine
import com.ghostsensei.drive.ai.IntentParser
import com.ghostsensei.drive.ai.chat.ChatTools
import com.ghostsensei.drive.ai.chat.PhotoOpRouter
import com.ghostsensei.drive.ai.ui.VoiceInput
import com.ghostsensei.drive.ai.ui.VoiceOutput
import com.ghostsensei.drive.ui.ChatImeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.17 Ghost AI fixes: read-only AI, no "4K", voice typing fallbacks, read-aloud in every mode, keyboard math. */
class V2917GhostAiTest {

    @Test fun aiToolListHasNoWriteOperation() {
        val ids = ChatTools.ALL.map { it.id }.toSet()
        for (w in ChatTools.WRITE_IDS) assertFalse("write tool '$w' must not be offered to Ghost AI", w in ids)
        assertTrue("read tools stay", "search" in ids || "list" in ids)
    }

    @Test fun removeBackgroundChipIsNeverADelete() {
        for (q in listOf("Remove this photo's background", "remove background", "Is photo ka background hatao", "bg hata do", "इस फ़ोटो का बैकग्राउंड हटाओ")) {
            val i = IntentParser.parse(q)
            assertFalse("'$q' parsed as $i", i is AiIntent.Delete)
        }
        // and the chip still reaches a background tool (photo router or the edit parser)
        val chip = "Remove this photo's background"
        val viaRouter = PhotoOpRouter.parse(chip) != null
        val viaEdit = IntentParser.parse(chip) is AiIntent.Edit
        assertTrue("chip must map to a background edit, router=$viaRouter edit=$viaEdit", viaRouter || viaEdit)
    }

    @Test fun deleteWordsStillRecognisedButNeverRun() {
        // the parser still understands the ask (so the reply can explain), the chat answers read-only (AiChat.handle)
        assertTrue(IntentParser.parse("delete holiday.jpg") is AiIntent.Delete)
    }

    @Test fun resolutionLabelsNeverSay4K() {
        val labels = listOf(4320, 3840, 2160, 1440, 1080).map { DriveQueryEngine.labelForShortSide(it) }
        assertEquals(listOf("4320p", "2160p", "2160p", "1440p", "1080p"), labels)
        labels.forEach { assertFalse(it.contains("4K", ignoreCase = true)) }
    }

    @Test fun voiceTypingFallsBackOnRealErrors() {
        assertFalse(VoiceInput.retryable(SpeechRecognizer.ERROR_NO_MATCH))
        assertFalse(VoiceInput.retryable(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertFalse(VoiceInput.retryable(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
        for (c in listOf(SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 12 /* LANGUAGE_NOT_SUPPORTED */, 13 /* LANGUAGE_UNAVAILABLE */)) assertTrue(VoiceInput.retryable(c))
    }

    @Test fun readAloudLanguageFollowsAppLanguage() {
        assertEquals("hi-IN", VoiceOutput.langFor("hi-Latn", "hi-IN"))
        assertEquals("en-IN", VoiceOutput.langFor("en", "en-IN"))
        assertEquals("bn", VoiceOutput.langFor("bn", "en-IN"))
        assertEquals("ja", VoiceOutput.langFor("ja", "en-IN"))
        assertTrue(VoiceOutput.hasVoice(TextToSpeech.LANG_AVAILABLE))
        assertTrue(VoiceOutput.hasVoice(TextToSpeech.LANG_COUNTRY_AVAILABLE))
        assertFalse(VoiceOutput.hasVoice(TextToSpeech.LANG_MISSING_DATA))
        assertFalse(VoiceOutput.hasVoice(TextToSpeech.LANG_NOT_SUPPORTED))
    }

    @Test fun starredBotsSectionOnTop() {
        val a = com.ghostsensei.drive.bots.BotEntry("AlphaBot", "Alpha", "")
        val b = com.ghostsensei.drive.bots.BotEntry("BetaBot", "Beta", "")
        val cats = listOf(
            com.ghostsensei.drive.bots.BotCategory("x", "X", bots = listOf(a, b)),
            com.ghostsensei.drive.bots.BotCategory("y", "Y", adult = true, bots = listOf(b)),
        )
        val p = com.ghostsensei.drive.ui.bots.BotsStarredLogic.pick(cats, setOf("betabot"))
        assertEquals(listOf("BetaBot"), p.map { it.first.username })   // once, even if in two categories
        assertEquals(emptyList<Any>(), com.ghostsensei.drive.ui.bots.BotsStarredLogic.pick(cats, emptySet()))
    }

    @Test fun recentRowFolderPath() {
        val f = mapOf("klunk" to ("klunk" to null), "op" to ("op" to "klunk"), "a" to ("A" to "b"), "b" to ("B" to "a"))
        assertEquals("klunk › op", com.ghostsensei.drive.core.FolderPathText.of("op", f))
        assertEquals("klunk", com.ghostsensei.drive.core.FolderPathText.of("klunk", f))
        assertEquals(null, com.ghostsensei.drive.core.FolderPathText.of("gone", f))
        assertEquals("A › B", com.ghostsensei.drive.core.FolderPathText.of("b", f)) // a cycle never hangs
    }

    @Test fun orphanedFilesComeBackToRoot() {
        val folders = setOf("klunk", "op")
        val items = listOf(1L to null, 2L to "klunk", 3L to "Trash-deleted", 4L to "op", 5L to "gone")
        assertEquals(listOf(3L, 5L), com.ghostsensei.drive.core.OrphanRepair.orphanItems(items, folders))
        val fl = listOf("klunk" to null, "op" to "klunk", "x" to "missing", "self" to "self")
        assertEquals(listOf("x", "self"), com.ghostsensei.drive.core.OrphanRepair.orphanFolders(fl, folders + "x" + "self"))
    }

    @Test fun inputBarClearsTheKeyboardEvenWithoutInsets() {
        // phone delivers the keyboard inset → that wins (smooth)
        assertEquals(900, ChatImeMath.bottomPx(imePx = 900, navPx = 48, frameKeyboardPx = 0))
        // phone delivers NO inset inside the dialog (Kanha's phone) → the window-frame keyboard height is used
        assertEquals(870, ChatImeMath.bottomPx(imePx = 0, navPx = 48, frameKeyboardPx = 870))
        // keyboard closed → only the navigation bar
        assertEquals(48, ChatImeMath.bottomPx(imePx = 0, navPx = 48, frameKeyboardPx = 0))
        assertEquals(870, ChatImeMath.frameKeyboardPx(rootHeight = 2400, visibleBottom = 1530))
        assertEquals(0, ChatImeMath.frameKeyboardPx(rootHeight = 2400, visibleBottom = 2280))   // just the nav bar
    }
}
