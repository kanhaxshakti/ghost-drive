package com.ghostsensei.drive

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.ghostsensei.drive.ai.voice.VoiceCatalog
import com.ghostsensei.drive.ai.voice.VoicePackIO
import com.k2fsa.sherpa.onnx.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** Run ONLY with -PgdInstrumentation -PgdVoiceNativeProof, not the stripped UI APK.
 * adb shell mkdir -p /sdcard/Android/data/com.ghostsensei.drive/files/native-voice-proof
 * adb push the SEVEN exact model files into that directory before running this class.
 * No Telegram account, private text, network call, or user's saved license preference is used.
 */
class OfflineVoiceNativeTest {
    @Test fun realJniGeneratesAllTenHindiPresetsAndEnglishAndAudioTrackAcceptsReturnedRate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val archive = File(context.getExternalFilesDir(null), "native-voice-model.tar.bz2")
        val dir = if (archive.exists()) File(context.cacheDir, "native-voice-proof") else
            File(context.getExternalFilesDir(null), "native-voice-proof")
        if (archive.exists()) {
            assertEquals(VoiceCatalog.SHA256, VoiceCatalog.hash(archive))
            VoicePackIO.extract(archive, dir)
        }
        assertTrue("Missing or unverified native voice fixture: ${dir.path}", VoicePackIO.verify(dir))
        fun path(name: String) = File(dir, name).absolutePath
        val evidence=File(context.getExternalFilesDir("evidence"),"native-voice").apply {mkdirs()}
        fun saveNeutralAudio(name: String,audio: GeneratedAudio) {
            require(audio.samples.size <= audio.sampleRate * 30)
            val bytes=audio.samples.size*2
            File(evidence,name).outputStream().buffered().use {out ->
                fun text(value: String){out.write(value.toByteArray(Charsets.US_ASCII))}
                fun le(value: Int,count: Int){repeat(count){out.write((value ushr (it*8)) and 255)}}
                text("RIFF");le(36+bytes,4);text("WAVEfmt ");le(16,4);le(1,2);le(1,2)
                le(audio.sampleRate,4);le(audio.sampleRate*2,4);le(2,2);le(16,2);text("data");le(bytes,4)
                audio.samples.forEach {le((it.coerceIn(-1f,1f)*32767f).toInt(),2)}
            }
        }
        val engine = OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(
            supertonic = OfflineTtsSupertonicModelConfig(
                durationPredictor = path("duration_predictor.int8.onnx"),
                textEncoder = path("text_encoder.int8.onnx"), vectorEstimator = path("vector_estimator.int8.onnx"),
                vocoder = path("vocoder.int8.onnx"), ttsJson = path("tts.json"),
                unicodeIndexer = path("unicode_indexer.bin"), voiceStyle = path("voice.bin")),
            numThreads = 2)))
        try {
            assertEquals(10, engine.numSpeakers())
            var one: GeneratedAudio? = null
            for (sid in 0..9) {
                val start = System.currentTimeMillis()
                val generated = engine.generateWithConfig("नमस्ते। यह मशीन से बनी आवाज़ का नमूना है।",
                    GenerationConfig(sid = sid, numSteps = 5, extra = mapOf("lang" to "hi")))
                assertTrue("sid $sid sample rate", generated.sampleRate in 8000..96000)
                assertTrue("sid $sid non-empty speech", generated.samples.size > generated.sampleRate / 2)
                assertTrue("sid $sid finite speech", generated.samples.all { it.isFinite() })
                assertTrue("sid $sid non-silent speech", generated.samples.any { abs(it) > .005f })
                Log.i("GhostVoiceProof", "sid=$sid rate=${generated.sampleRate} samples=${generated.samples.size} elapsedMs=${System.currentTimeMillis() - start}")
                if (sid == 0) one = generated
                if (sid == 0 || sid == 5) saveNeutralAudio("hindi-preset-$sid.wav",generated)
            }
            val english = engine.generateWithConfig("Hello. This is a machine-generated voice sample.",
                GenerationConfig(sid = 5, numSteps = 5, extra = mapOf("lang" to "en")))
            assertTrue(english.sampleRate in 8000..96000)
            assertTrue(english.samples.size > english.sampleRate / 2)
            assertTrue(english.samples.all {it.isFinite()})
            assertTrue(english.samples.any {abs(it)>.005f})
            saveNeutralAudio("english-preset-5.wav",english)
            val audio = requireNotNull(one)
            val samples = audio.samples.copyOf(minOf(audio.samples.size, audio.sampleRate))
            val player = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(audio.sampleRate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size * 4).build()
            try {
                // MODE_STATIC has no static data until the first successful write.
                assertTrue(player.state == AudioTrack.STATE_NO_STATIC_DATA || player.state == AudioTrack.STATE_INITIALIZED)
                assertEquals(samples.size, player.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING))
                assertEquals(AudioTrack.STATE_INITIALIZED, player.state)
                player.play(); Thread.sleep(1200)
                assertTrue("Playback head advanced", player.playbackHeadPosition > 0)
            } finally { player.release() }
        } finally { engine.release() }
    }
}
