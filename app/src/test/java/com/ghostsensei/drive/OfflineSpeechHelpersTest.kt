package com.ghostsensei.drive

import com.ghostsensei.drive.ai.voice.OfflineSpeech
import org.junit.Assert.*
import org.junit.Test

/** Pure playback-verdict helper: generated-silence detection. */
class OfflineSpeechHelpersTest {
    @Test fun silentBufferIsNotAudible() {
        assertFalse(OfflineSpeech.hasAudibleSamples(FloatArray(0)))
        assertFalse(OfflineSpeech.hasAudibleSamples(FloatArray(2048)))
        assertFalse(OfflineSpeech.hasAudibleSamples(FloatArray(16) { 1e-5f }))   // below threshold
    }

    @Test fun anyRealSignalIsAudible() {
        assertTrue(OfflineSpeech.hasAudibleSamples(FloatArray(2048).also { it[1023] = 0.5f }))
        assertTrue(OfflineSpeech.hasAudibleSamples(FloatArray(64).also { it[0] = -0.01f }))
    }
}
