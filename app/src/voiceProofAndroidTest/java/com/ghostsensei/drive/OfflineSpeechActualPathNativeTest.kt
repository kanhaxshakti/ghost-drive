package com.ghostsensei.drive

import android.media.AudioManager
import android.content.Context
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.ghostsensei.drive.ai.voice.OfflineSpeech
import com.ghostsensei.drive.ai.voice.OfflineVoicePack
import com.ghostsensei.drive.ai.voice.VoiceCatalog
import com.ghostsensei.drive.ai.voice.VoicePackIO
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Disposable emulator only. Actual production wrapper, verified neutral model and fixed text.
 * This proves bounded JNI/streaming completion or a visible error callback, not physical audibility.
 * Never run against a person's installed app or preferences.
 */
class OfflineSpeechActualPathNativeTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun fixture() {
        val archive = File(context.getExternalFilesDir(null), "native-voice-model.tar.bz2")
        assertTrue("Neutral fixture archive required", archive.isFile)
        assertEquals(VoiceCatalog.SHA256, VoiceCatalog.hash(archive))
        val unpacked = File(context.cacheDir, "actual-path-neutral-model")
        VoicePackIO.extract(archive, unpacked)
        assertTrue("Neutral model verification", VoicePackIO.verify(unpacked))
        val destination = OfflineVoicePack.model(context)
        assertTrue("Only clean disposable emulator model directory permitted", !destination.exists())
        assertTrue(unpacked.copyRecursively(destination))
        // Consent applies only to this disposable test fixture, never user preferences.
        OfflineVoicePack.agree(context)
        OfflineVoicePack.initialize(context)
        val end = SystemClock.elapsedRealtime() + 30_000
        while (OfflineVoicePack.state.value.busy && SystemClock.elapsedRealtime() < end) Thread.sleep(50)
        assertTrue("Actual pack initialization must become ready", OfflineVoicePack.state.value.ready)
    }

    @Test fun actualPreviewAndReadPathCompleteAndStopRestartUsesRealJniAndStreamingAudio() {
        fixture()
        val evidence = File(context.getExternalFilesDir("evidence"), "actual-offline-speech").apply { mkdirs() }
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        File(evidence, "fixture-route.txt").writeText(
            "emulatorOnly=true\nphysicalAudibilityVerified=false\nmediaVolume=${manager.getStreamVolume(AudioManager.STREAM_MUSIC)}\nmediaMuted=${manager.isStreamMute(AudioManager.STREAM_MUSIC)}\n")
        val preview = OfflineSpeech(context)
        val reading = OfflineSpeech(context)
        fun finish(output: OfflineSpeech, text: String, language: String, sid: Int, name: String) {
            val done = CountDownLatch(1)
            val error = AtomicReference<String?>(null)
            val start = SystemClock.elapsedRealtime()
            output.speak(text, language, sid, onError = { error.set(it); done.countDown() }, done = { done.countDown() })
            val ended = done.await(90, TimeUnit.SECONDS)
            File(evidence, "$name.txt").writeText("completed=$ended\nerror=${error.get()}\nelapsedMs=${SystemClock.elapsedRealtime()-start}\n")
            assertTrue("$name timed out on actual wrapper", ended)
            assertNull("$name actual wrapper error", error.get())
        }
        try {
            finish(preview, "नमस्ते। यह मशीन से बनी आवाज़ है।", "hi", 0, "preview-hindi")
            finish(reading, "Hello. This is a neutral machine generated reading sample.", "en", 5, "read-english")
            val unexpected = AtomicReference<String?>(null)
            preview.speak("This long neutral sample is cancelled before it finishes.", "en", 0,
                onError = { unexpected.set("error after cancel: $it") }, done = { unexpected.set("done after cancel") })
            preview.stop()
            finish(reading, "Restarted reading after stopping the preview.", "en", 5, "restart-after-preview-stop")
            assertNull("Cancelled work must not report stale completion", unexpected.get())
        } finally {
            preview.shutdown()
            reading.shutdown()
        }
    }
}
