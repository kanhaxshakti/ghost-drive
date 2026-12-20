package com.ghostsensei.drive.ai

import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.chat.CustomProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * v2.9.63 (Kanha, Nov 24: "Gemini ka nahi balki kisi bhi AI tool ka API dal sakte"): an optional
 * OpenAI-compatible chat endpoint the user configures himself in Settings (endpoint + model + his own key).
 * Google Gemini stays the default and is completely untouched; the user switches providers in Settings.
 *
 * Explicit limits, also shown in Settings:
 *  - TEXT CHAT ONLY: photos/videos are never sent to a custom endpoint (there is no upload). When the user
 *    attached one, the system text says so and the answer comes without seeing it.
 *  - Covers services speaking the chat-completions protocol (OpenAI, Groq, OpenRouter, Together, Mistral
 *    and similar). Arbitrary APIs with other protocols are NOT supported and never claimed to be.
 *  - Endpoint, model and key stay on this phone, stored exactly like the Gemini key.
 */
object OnlineCustom {
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    }
    @Volatile private var current: okhttp3.Call? = null
    /** Stop button: cancels the answer being streamed. */
    fun cancel() { runCatching { current?.cancel() } }

    /** True when the user chose Online, the custom provider, and its configuration is complete.
     *  r3: honours prefs.online exactly like OnlineAi.ready (onlineReady) — picking Light/Smart in the
     *  model picker calls setOnline(false) and must take the external provider out of the path. */
    val active: Boolean get() = Graph.prefs.online.value && Graph.prefs.customAiReady

    /** System-text suffix used when the message carries media a text-only endpoint cannot receive (pure, tested). */
    fun mediaNote(hasMedia: Boolean): String =
        if (hasMedia) "\n(The user attached a photo or video; this chat service is text-only, so it was NOT sent to you. If asked to look at it, say briefly that this service cannot see images.)" else ""

    /** Streams an answer; [onPartial] gets the text so far. Throws OnlineAi.OnlineError / IOException. */
    suspend fun stream(system: String, turns: List<OnlineAi.Turn>, onPartial: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val key = GhostKey.clean(Graph.prefs.customAiKey.value).ifBlank { throw OnlineAi.OnlineError(401, tr("No API key set", "API key nahi daali", "API key नहीं डाली")) }
        val model = Graph.prefs.customAiModel.value.trim().ifBlank { throw OnlineAi.OnlineError(400, tr("Add the model name in Settings first.", "Settings mein model ka naam pehle daalo.", "सेटिंग्स में पहले मॉडल का नाम डालें।")) }
        val url = CustomProtocol.endpointUrl(Graph.prefs.customAiEndpoint.value)
        val payload = CustomProtocol.body(system, turns.map { it.fromUser to it.text }, model)
        val req = Request.Builder().url(url).header("Authorization", "Bearer $key")
            .post(payload.toRequestBody("application/json".toMediaType())).build()
        try {
            http.newCall(req).also { current = it }.execute().use { resp ->
                if (!resp.isSuccessful) throw OnlineAi.OnlineError(resp.code, OnlineAi.errorText(resp.code, resp.body?.string().orEmpty()))
                val sb = StringBuilder()
                val src = resp.body?.source() ?: throw IOException("empty response")
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = src.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (CustomProtocol.isDone(data)) break
                    val piece = CustomProtocol.textOf(data)
                    if (piece.isNotEmpty()) { sb.append(piece); onPartial(sb.toString()) }
                }
                if (sb.isBlank()) throw OnlineAi.OnlineError(503, GhostKey.reasonText("busy"))
                sb.toString().trim()
            }
        } catch (e: OnlineAi.OnlineError) { throw e }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: java.net.UnknownHostException) { throw OnlineAi.OnlineError(0, GhostKey.reasonText("network")) }
        catch (e: java.net.ConnectException) { throw OnlineAi.OnlineError(0, GhostKey.reasonText("network")) }
        catch (e: IOException) { if (current?.isCanceled() == true) throw e; throw OnlineAi.OnlineError(0, GhostKey.reasonText("busy")) }
        finally { current = null }
    }

    /** The cheap "does this configuration work" call: a one-word streamed chat. */
    suspend fun test(): String = withContext(Dispatchers.IO) {
        try {
            stream("", listOf(OnlineAi.Turn(true, "Hi"))) { }
            GhostKey.okText()
        } catch (e: Exception) {
            "✗ " + (e.message?.take(140) ?: GhostKey.reasonText("busy"))
        }
    }
}
