package com.ghostsensei.drive

import com.ghostsensei.drive.ai.readingVoiceEntryLabel
import org.junit.Assert.*
import org.junit.Test

class ReadingVoiceEntryLabelTest {
    private val en: (String, String, String) -> String = { e, _, _ -> e }
    @Test fun selectedPresetShowsItsName() =
        assertEquals("Machine-generated voice · Asha", readingVoiceEntryLabel(0, "Asha", ready = true, busy = false, en))
    @Test fun installingAnnouncesProgressNotInstallInvite() =
        assertEquals("Reading voices · installing…", readingVoiceEntryLabel(-1, null, ready = false, busy = true, en))
    @Test fun installedButPhoneDefaultStillOffersTheTen() =
        assertEquals("Reading voices · Phone TTS · 10 voices installed", readingVoiceEntryLabel(-1, null, ready = true, busy = false, en))
    @Test fun uninstalledInvitesTheOneTimeInstall() =
        assertEquals("Reading voices · Phone TTS · get 10 natural voices", readingVoiceEntryLabel(-1, null, ready = false, busy = false, en))
}
