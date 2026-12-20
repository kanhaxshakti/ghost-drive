package com.ghostsensei.drive

import com.ghostsensei.drive.ui.settings.SettingsIndex
import com.ghostsensei.drive.ui.settings.SettingsPage
import org.junit.Assert.*
import org.junit.Test

class ReadingVoiceSettingsIndexTest {
    @Test fun voiceTermsResolveToDirectActionNotGenericAiPage() {
        listOf("Tts", "TTS", "voice", "reading", "natural", "Hindi", "awaaz", "आवाज़", "speech", "voiceover").forEach { query ->
            val hits = SettingsIndex.search(query).filter { it.action == SettingsIndex.ACTION_READING_VOICES }
            assertEquals(query, 1, hits.size)
            assertEquals(SettingsPage.AI, hits.single().page)
        }
    }
    @Test fun ordinaryPagesRetainPageNavigationAndBlankHasNoResults() {
        assertTrue(SettingsIndex.search("").isEmpty())
        assertTrue(SettingsIndex.search("cache").all { it.action == null })
        assertTrue(SettingsIndex.search("natural voice").any { it.action == SettingsIndex.ACTION_READING_VOICES })
    }
}
