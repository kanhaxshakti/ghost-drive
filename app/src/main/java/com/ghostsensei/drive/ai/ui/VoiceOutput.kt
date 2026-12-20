package com.ghostsensei.drive.ai.ui

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * v2.9.8 Ghost AI "Speak mode": replies read aloud with the phone's own (on-device, free) text-to-speech.
 * [speak] calls onDone on the main thread when the whole reply was spoken (used to listen again in conversation mode).
 */
class VoiceOutput(context: Context) {
    private val app = context.applicationContext
    private val offline = com.ghostsensei.drive.ai.voice.OfflineSpeech(app)
    var error: String? = null
        private set
    init { com.ghostsensei.drive.ai.voice.OfflineVoicePack.initialize(app) }
    /** Explicit preview does not change the saved reading voice. [onStarted] fires when audio actually starts playing. */
    fun preview(text: String, language: String, sid: Int, onError: (String) -> Unit, done: () -> Unit, onStarted: () -> Unit = {}) {
        stop()
        offline.speak(text, language, sid, onError, done, onStarted)
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var ready = false
    private var pending: Triple<String, String, () -> Unit>? = null
    private var pendingNoVoice: (() -> Unit)? = null
    private var pendingStarted: (() -> Unit)? = null
    @Volatile private var initDone = false
    private var onDone: (() -> Unit)? = null
    // Phone-TTS only: fires once when the engine actually starts speaking (the offline pack has its own
    // playhead-based onStarted). Cleared on done/error/stop so a stale callback can never fire twice.
    @Volatile private var onStartedTts: (() -> Unit)? = null
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        initDone = true
        main.post {
            val nv = pendingNoVoice; pendingNoVoice = null
            pending?.let { (t, l, d) -> pending = null; val st = pendingStarted; pendingStarted = null; if (ready) speak(t, l, nv ?: {}, d, st ?: {}) else nv?.invoke() }
        }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { main.post { onStartedTts?.invoke(); onStartedTts = null } }
            override fun onDone(utteranceId: String?) { if (utteranceId == LAST) main.post { onDone?.invoke(); onDone = null; onStartedTts = null } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { main.post { error = "Phone text-to-speech stopped."; val d = onDone; onDone = null; onStartedTts = null; d?.invoke() } }
        })
    }

    val speaking: Boolean get() = offline.speaking || runCatching { tts.isSpeaking }.getOrDefault(false)

    /**
     * v2.9.17: [onNoVoice] runs (main thread) when the phone has no text-to-speech engine or no voice for [langTag];
     * nothing is spoken then (the chat offers the phone's TTS settings).
     */
    /** [onStarted] fires (main thread) when audio actually starts playing, after model load and generation.
     *  Until then the caller should show a "preparing" state: the first offline read-aloud on a phone can
     *  take several seconds (128 MB model load + generation) with otherwise no visible feedback. */
    fun speak(text: String, langTag: String, onNoVoice: () -> Unit = {}, done: () -> Unit = {}, onStarted: () -> Unit = {}) {
        val clean = text.trim()
        if (clean.isEmpty()) { main.post { done() }; return }   // v2.9.63 r2: an empty reply still releases the caller (clears preparing/reading state)
        error = null
        val selection = com.ghostsensei.drive.ai.voice.OfflineVoicePack.choice.value
        if (selection.sid >= 0) {
            pending = null; pendingNoVoice = null; pendingStarted = null; onDone = null; onStartedTts = null; runCatching { tts.stop() }
            val language = if (selection.language == "auto") com.ghostsensei.drive.ai.voice.VoiceCatalog.language(langTag) else selection.language
            if (language == null) {
                error = "This language is not in the offline pack. Choose phone TTS or a supported language in Reading voices."
                onNoVoice(); return
            }
            offline.speak(clean, language, selection.sid, { reason -> error = reason; onNoVoice() }, done, onStarted)
            return
        }
        offline.stop()
        if (!ready) {
            if (initDone) { onNoVoice(); return }   // engine failed to start → no TTS on this phone
            pending = Triple(clean, langTag, done); pendingNoVoice = onNoVoice; pendingStarted = onStarted; return
        }
        val avail = runCatching { tts.isLanguageAvailable(Locale.forLanguageTag(langTag.ifBlank { "en-IN" })) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (!hasVoice(avail)) { onNoVoice(); return }
        runCatching { tts.language = Locale.forLanguageTag(langTag.ifBlank { "en-IN" }) }
        onDone = done
        onStartedTts = onStarted
        val chunks = chunks(clean)
        chunks.forEachIndexed { i, c ->
            tts.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == chunks.lastIndex) LAST else "p$i")
        }
    }

    fun stop() { offline.stop(); onDone = null; pending = null; pendingNoVoice = null; pendingStarted = null; onStartedTts = null; runCatching { tts.stop() } }

    fun shutdown() { stop(); offline.shutdown(); runCatching { tts.shutdown() } }

    companion object {
        private const val LAST = "ghost_last"

        /** True when TextToSpeech.isLanguageAvailable says a voice can speak (pure, tested). */
        fun hasVoice(availability: Int): Boolean = availability >= TextToSpeech.LANG_AVAILABLE

        /**
         * Voice language for the chosen app language (pure, tested): Hinglish/Hindi/English keep the mic's
         * Indian tags (hi-IN / en-IN); every other app language reads in its own language.
         */
        fun langFor(uiTag: String, speechLang: String): String = when {
            uiTag.equals("hi-Latn", true) || uiTag.equals("hi", true) || uiTag.equals("en", true) -> speechLang
            uiTag.isBlank() -> speechLang
            else -> uiTag
        }

        /** The phone's text-to-speech settings (to install a voice); falls back to the system settings. */
        fun openTtsSettings(context: Context) {
            val flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            runCatching { context.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS").addFlags(flags)) }
                .recoverCatching { context.startActivity(android.content.Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(flags)) }
                .recoverCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(flags)) }
        }

        /** TTS has a max input length; split on sentence ends (pure, tested). */
        fun chunks(text: String, max: Int = 3000): List<String> {
            if (text.length <= max) return listOf(text)
            val out = ArrayList<String>()
            var rest = text
            while (rest.length > max) {
                val cut = rest.substring(0, max).let { s -> maxOf(s.lastIndexOf(". "), s.lastIndexOf("। "), s.lastIndexOf("\n")).takeIf { it > max / 3 } ?: max }
                out += rest.substring(0, cut + 1).trim()
                rest = rest.substring(cut + 1)
            }
            if (rest.isNotBlank()) out += rest.trim()
            return out
        }
    }
}
