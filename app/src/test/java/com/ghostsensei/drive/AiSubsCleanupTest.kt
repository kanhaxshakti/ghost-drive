package com.ghostsensei.drive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.15: AI subtitles removed — only the files they made are cleaned, never a user's own subtitle. */
class AiSubsCleanupTest {
    @Test fun onlyAiMadeFilesAreDeleted() {
        assertTrue(LegacyCleanup.isAiSubFile("auto_123_hi.srt"))
        assertTrue(LegacyCleanup.isAiSubFile("live_123_en.txt"))
        assertTrue(LegacyCleanup.isAiSubFile("live_123_en.txt.tmp"))
        assertFalse(LegacyCleanup.isAiSubFile("movie.srt"))
        assertFalse(LegacyCleanup.isAiSubFile("auto_notes.txt"))
        assertFalse(LegacyCleanup.isAiSubFile("live.srt"))
    }

    @Test fun normalSubtitleSettingsAreKept() {
        assertTrue(LegacyCleanup.AI_SUB_KEYS.all { it.startsWith("auto_") })
    }
}
