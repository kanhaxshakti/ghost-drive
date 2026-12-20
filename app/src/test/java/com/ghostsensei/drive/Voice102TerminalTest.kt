package com.ghostsensei.drive
import android.app.Application
import android.content.Context
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.ui.VoiceOutput
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class Voice102TerminalTest {
 private fun output():VoiceOutput=VoiceOutput(ApplicationProvider.getApplicationContext<Context>())
 private fun callback(v:VoiceOutput, f:()->Unit) {v.javaClass.getDeclaredField("onDone").apply{isAccessible=true}.set(v,f)}
 @Test fun errorCompletesExactlyOnce() {val v=output();var calls=0;callback(v){calls++};val t=shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance());t.utteranceProgressListener.onError("ghost_last");shadowOf(Looper.getMainLooper()).idle();assertEquals(1,calls);assertNotNull(v.error);t.utteranceProgressListener.onError("ghost_last");shadowOf(Looper.getMainLooper()).idle();assertEquals(1,calls);v.shutdown()}
 @Test fun stopSuppressesLaterErrorCompletion() {val v=output();var calls=0;callback(v){calls++};v.stop();shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).utteranceProgressListener.onError("ghost_last");shadowOf(Looper.getMainLooper()).idle();assertEquals(0,calls);v.shutdown()}
 @Test fun emptyInputCompletes() {val v=output();var calls=0;v.speak("   ","en-IN",done={calls++});shadowOf(Looper.getMainLooper()).idle();assertEquals(1,calls);v.shutdown()}
}
