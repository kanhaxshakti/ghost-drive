package com.ghostsensei.drive.ai.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * v2.7 mic in the Ghost AI input: Android's own speech recognizer (offline when the phone has the language pack).
 * Partial words go into the text field as you speak. Every platform call is guarded — no recognizer → [onError].
 * Must be used from the main thread.
 */
class VoiceInput(private val context: Context) {
    var listening by mutableStateOf(false)
        private set
    /** 0..1 loudness for the mic animation */
    var level by mutableFloatStateOf(0f)
        private set
    private var rec: SpeechRecognizer? = null

    fun available(): Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    fun intent(lang: String, preferOffline: Boolean = true): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)

    /** Returns false when it could not start (the caller then tries the system voice-typing screen). */
    fun start(lang: String, preferOffline: Boolean = true, onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (Int) -> Unit): Boolean {
        stop()
        if (!available()) return false
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull() ?: return false
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { level = 0f }
            override fun onError(error: Int) { finish(); onError(error) }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                finish(); onFinal(t)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onPartial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        return runCatching { r.startListening(intent(lang, preferOffline)); listening = true; true }.getOrElse { finish(); false }
    }

    private fun finish() {
        listening = false; level = 0f
        val r = rec; rec = null
        runCatching { r?.destroy() }
    }

    /** Stops listening; whatever was heard so far still arrives through onResults. */
    fun stopListening() { runCatching { rec?.stopListening() } }

    fun stop() { runCatching { rec?.cancel() }; finish() }

    companion object {
        /**
         * v2.9.17: errors worth another route (offline pack missing, language not available, recognizer busy or broken,
         * network/server trouble) — the chat then tries online recognition, then the phone's voice-typing screen.
         * Nothing heard / no permission are not retried (pure, tested).
         */
        fun retryable(code: Int): Boolean = when (code) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> false
            else -> true
        }

        /** A short line for a recognizer error code (null = ignore quietly, e.g. nothing heard). */
        fun errorText(code: Int, pick: (String, String, String) -> String): String? = when (code) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> pick("Didn't catch that — try again", "Sunai nahi diya — fir se bolo", "सुनाई नहीं दिया — फिर से बोलिए")
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> pick("Microphone permission is off", "Mic ki permission band hai", "माइक की अनुमति बंद है")
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> pick("Voice typing needs internet for this language", "Is bhasha ki voice typing ke liye internet chahiye", "इस भाषा की वॉइस टाइपिंग के लिए इंटरनेट चाहिए")
            SpeechRecognizer.ERROR_CLIENT -> null
            else -> pick("Voice typing didn't work", "Voice typing nahi chali", "वॉइस टाइपिंग नहीं चली")
        }
    }
}
