package com.ghostsensei.drive.ai

import android.util.Base64
import com.ghostsensei.drive.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * v2.6 "Ghost AI Online": the user's OWN Google AI Studio key → Gemini Flash over HTTPS (streaming).
 * Off by default; the app sends nothing anywhere unless the user turns it on. Ghost Drive adds no content filter of
 * its own (safety thresholds are set to the lowest the API allows; Google's own non-configurable rules still apply).
 */
object OnlineAi {
    /** newest alias first, then a fixed model (the alias may not exist on older keys/regions) */
    // v2.9.8: fastest first (flash-lite starts answering soonest); a model this key doesn't have (404) falls through to the next
    val MODELS: List<String> get() = GoogleModels.CHAT // v2.9.13: new keys can't use the 2.0/2.5 models any more
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    }
    @Volatile internal var workingModel: String? = null

    val ready: Boolean get() = runCatching { Graph.prefs.onlineReady }.getOrDefault(false)

    class OnlineError(val code: Int, msg: String) : IOException(msg)

    data class Turn(val fromUser: Boolean, val text: String)

    /** Request body (pure, tested): system rules, the turns, images on the last user turn. */
    /** v2.9.8: an uploaded file (video) the last user turn refers to: (file uri, mime type). */
    data class FilePart(val uri: String, val mime: String)

    fun body(system: String, turns: List<Turn>, images: List<ByteArray> = emptyList(), model: String = "", files: List<FilePart> = emptyList()): String {
        val contents = buildJsonArray {
            // Gemini wants alternating roles that start with the user: merge neighbours with the same role
            val merged = ArrayList<Turn>()
            for (t in turns.filter { it.text.isNotBlank() }) {
                if (merged.isNotEmpty() && merged.last().fromUser == t.fromUser) merged[merged.lastIndex] = Turn(t.fromUser, merged.last().text + "\n" + t.text)
                else merged += t
            }
            while (merged.isNotEmpty() && !merged.first().fromUser) merged.removeAt(0)
            merged.forEachIndexed { i, t ->
                add(buildJsonObject {
                    put("role", if (t.fromUser) "user" else "model")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", t.text) })
                        if (i == merged.lastIndex && t.fromUser) files.forEach { f ->
                            add(buildJsonObject { put("file_data", buildJsonObject { put("mime_type", f.mime); put("file_uri", f.uri) }) })
                        }
                        if (i == merged.lastIndex && t.fromUser) images.forEach { img ->
                            add(buildJsonObject {
                                put("inline_data", buildJsonObject {
                                    put("mime_type", "image/jpeg")
                                    put("data", Base64.encodeToString(img, Base64.NO_WRAP))
                                })
                            })
                        }
                    })
                })
            }
        }
        val safety = buildJsonArray {
            // v2.9.8: the most permissive level the API allows for every adjustable category (the provider's own fixed rules still apply)
            listOf("HARM_CATEGORY_HARASSMENT", "HARM_CATEGORY_HATE_SPEECH", "HARM_CATEGORY_SEXUALLY_EXPLICIT", "HARM_CATEGORY_DANGEROUS_CONTENT", "HARM_CATEGORY_CIVIC_INTEGRITY").forEach { c ->
                add(buildJsonObject { put("category", c); put("threshold", "BLOCK_NONE") })
            }
        }
        val o = buildJsonObject {
            if (system.isNotBlank()) put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", system) }) }) })
            put("contents", contents)
            put("safetySettings", safety)
            put("generationConfig", buildJsonObject {
                put("temperature", 0.8); put("maxOutputTokens", 2048)
                // v2.9.8 speed: no hidden "thinking" before the first word on 2.5-generation models
                if (thinkingOff(model)) put("thinkingConfig", buildJsonObject { put("thinkingBudget", 0) })
            })
        }
        return o.toString()
    }

    /** Models that accept thinkingConfig (2.0 models refuse the field). */
    fun thinkingOff(model: String): Boolean = GoogleModels.thinkingOff(model) // v2.9.13: "-latest" now refuses the field (400)

    /** v2.9.8: did the AI service refuse this (safety block)? Pure, tested. */
    fun blockedOf(chunk: String): Boolean {
        val o = runCatching { json.parseToJsonElement(chunk).jsonObject }.getOrNull() ?: return false
        val pf = (o["promptFeedback"] as? JsonObject)?.get("blockReason")?.jsonPrimitive?.contentOrNull
        if (!pf.isNullOrBlank()) return true
        val fr = ((o["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("finishReason")?.jsonPrimitive?.contentOrNull
        return fr == "SAFETY" || fr == "PROHIBITED_CONTENT" || fr == "BLOCKLIST" || fr == "SPII"
    }

    fun refusalText(): String = tr(
        "The AI service declined to answer this one. Try asking in a different way.",
        "AI service ne is sawaal ka jawab dene se mana kar diya. Thoda alag tarike se poochh ke dekho.",
        "AI सेवा ने इस सवाल का जवाब देने से मना कर दिया। थोड़ा अलग तरीके से पूछकर देखें।",
    )

    /** Text pieces from one streamed JSON chunk (pure, tested). */
    fun textOf(chunk: String): String {
        val o = runCatching { json.parseToJsonElement(chunk).jsonObject }.getOrNull() ?: return ""
        val cands = o["candidates"] as? JsonArray ?: return ""
        val parts = (cands.firstOrNull() as? JsonObject)?.get("content")?.let { it as? JsonObject }?.get("parts") as? JsonArray ?: return ""
        return parts.joinToString("") { p -> (p as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty() }
    }

    /** Readable reason for an HTTP error (no key, no raw service words — v2.9.13: Kanha saw "(Request contains an invalid argument.)"). */
    fun errorText(code: Int, body: String): String {
        val r = GhostKey.reason(code, body)
        if (r in setOf("bad_key", "quota", "region", "busy")) return GhostKey.reasonText(r)
        return when (code) {
            400, 404 -> tr("Ghost AI couldn't answer right now. Try again in a moment.", "Ghost AI abhi jawab nahi de paaya. Thodi der mein phir try karo.", "Ghost AI अभी जवाब नहीं दे पाया। थोड़ी देर में फिर कोशिश करें।")
            401, 403 -> GhostKey.reasonText("bad_key")
            429 -> GhostKey.reasonText("quota")
            else -> GhostKey.reasonText("busy")
        }
    }

    /** Streams an answer; [onPartial] gets the text so far. Throws [OnlineError] / IOException. */
    @Volatile private var current: okhttp3.Call? = null
    /** v2.7 stop button: cancels the answer being streamed */
    fun cancel() { runCatching { current?.cancel() } }

    suspend fun stream(system: String, turns: List<Turn>, images: List<File> = emptyList(), files: List<FilePart> = emptyList(), maxTokens: Int = 2048, onPartial: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val key = GhostKey.clean(Graph.prefs.onlineKey.value).ifBlank { throw OnlineError(401, tr("No API key set", "API key nahi daali", "API key नहीं डाली")) }
        // v2.9.11/2.9.12: one key logic — chat needs a key of the generative service ("AIza…" or new "AQ.…");
        // speech-only keys get a plain reason; a key of unknown prefix is simply tried here (the header carries it).
        val kind = GhostKey.detect(key)
        if (kind == GhostKey.Kind.GROQ || kind == GhostKey.Kind.OPENAI) throw OnlineError(401, GhostKey.reasonText("not_chat_key"))
        val imgs = images.mapNotNull { runCatching { it.readBytes() }.getOrNull() }.take(16)
        streamModels(key, { model -> body(system, turns, imgs, model, files).let { if (maxTokens != 2048) it.replace("\"maxOutputTokens\":2048", "\"maxOutputTokens\":$maxTokens") else it } }, onPartial)
    }

    /** v2.9.13: what to do with an HTTP refusal from one model (pure, tested): true = try the next model. */
    fun nextModelOn(code: Int, body: String): Boolean {
        val why = GhostKey.reason(code, body)
        if (why == "bad_key" || why == "region") return false
        return code == 400 || code == 404 || code == 408 || code == 429 || code >= 500
    }

    /**
     * v2.9.13 one model walk for chat, Live (see-your-screen) and video questions: the model that last worked first,
     * then [MODELS] in order. A 400/404/429/5xx or a timeout moves on to the next model at once; a wrong key, a blocked
     * region or no internet stops with a friendly line. Never shows the service's raw words.
     */
    suspend fun streamModels(key: String, payloadFor: (String) -> String, onPartial: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val order = listOfNotNull(workingModel) + MODELS.filter { it != workingModel }
        var last: Exception? = null
        for (model in order) {
            currentCoroutineContext().ensureActive()
            val req = GhostKey.googleRequest("$BASE$model:streamGenerateContent?alt=sse", key)
                .post(payloadFor(model).toRequestBody("application/json".toMediaType())).build()
            try {
                http.newCall(req).also { current = it }.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        val err = OnlineError(resp.code, errorText(resp.code, errBody))
                        if (nextModelOn(resp.code, errBody)) { last = err; if (workingModel == model) workingModel = null; return@use null }
                        throw err
                    }
                    val sb = StringBuilder()
                    var blocked = false
                    val src = resp.body?.source() ?: throw IOException("empty response")
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = src.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (blockedOf(data)) blocked = true
                        val piece = textOf(data)
                        if (piece.isNotEmpty()) { sb.append(piece); onPartial(sb.toString()) }
                    }
                    if (sb.isBlank() && !blocked) { last = OnlineError(503, GhostKey.reasonText("busy")); return@use null }   // an empty answer: ask the next model
                    workingModel = model
                    // v2.9.8: the provider's refusal is shown politely (never retried around)
                    if (sb.isBlank() && blocked) refusalText() else sb.toString().trim()
                }?.let { return@withContext it }
            } catch (e: OnlineError) { throw e }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: java.net.SocketTimeoutException) { last = OnlineError(408, GhostKey.reasonText("busy")) }   // too slow → next model
            catch (e: java.net.UnknownHostException) { throw OnlineError(0, GhostKey.reasonText("network")) }
            catch (e: java.net.ConnectException) { throw OnlineError(0, GhostKey.reasonText("network")) }
            catch (e: IOException) { if (current?.isCanceled() == true) throw e; last = e }
            finally { current = null }
        }
        val l = last
        throw if (l is OnlineError) l else OnlineError(0, GhostKey.reasonText("busy"))
    }

    // ---------------------------------------------------------------- v2.9.8 video upload (Files API, resumable)
    private const val UPLOAD = "https://generativelanguage.googleapis.com/upload/v1beta/files"
    private const val FILES = "https://generativelanguage.googleapis.com/v1beta/"

    /** Uploads [file] with the user's key; [onProgress] gets 0..100. Returns (name, uri) once the service says ACTIVE. */
    suspend fun uploadFile(file: File, mime: String, onProgress: (Int) -> Unit, onProcessing: () -> Unit = {}): Pair<String, String> = withContext(Dispatchers.IO) {
        val key = GhostKey.clean(Graph.prefs.onlineKey.value).ifBlank { throw OnlineError(401, tr("No API key set", "API key nahi daali", "API key नहीं डाली")) }
        val total = file.length()
        val start = GhostKey.googleRequest(UPLOAD, key)
            .header("X-Goog-Upload-Protocol", "resumable").header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", total.toString()).header("X-Goog-Upload-Header-Content-Type", mime)
            .post("{\"file\":{\"display_name\":\"ghost-video\"}}".toRequestBody("application/json".toMediaType())).build()
        val uploadUrl = http.newCall(start).execute().use { r ->
            if (!r.isSuccessful) throw OnlineError(r.code, errorText(r.code, r.body?.string().orEmpty()))
            r.header("x-goog-upload-url") ?: throw IOException("no upload url")
        }
        val chunk = 8L * 1024 * 1024
        var off = 0L
        var result = ""
        java.io.RandomAccessFile(file, "r").use { raf ->
            while (off < total) {
                currentCoroutineContext().ensureActive()
                val n = minOf(chunk, total - off).toInt()
                val buf = ByteArray(n); raf.seek(off); raf.readFully(buf)
                val last = off + n >= total
                val req = GhostKey.googleRequest(uploadUrl, key)
                    .header("X-Goog-Upload-Offset", off.toString())
                    .header("X-Goog-Upload-Command", if (last) "upload, finalize" else "upload")
                    .post(buf.toRequestBody("application/octet-stream".toMediaType())).build()
                http.newCall(req).also { current = it }.execute().use { r ->
                    if (!r.isSuccessful) throw OnlineError(r.code, errorText(r.code, r.body?.string().orEmpty()))
                    if (last) result = r.body?.string().orEmpty()
                }
                off += n
                onProgress(((off * 100) / total.coerceAtLeast(1)).toInt())
            }
        }
        var (name, uri, state) = fileInfo(result)
        if (name.isBlank()) throw IOException("upload failed")
        onProcessing()
        var waited = 0
        while (state != "ACTIVE") {
            if (state == "FAILED") throw IOException(tr("The AI service could not read this video", "AI service ye video padh nahi paayi", "AI सेवा यह वीडियो नहीं पढ़ पाई"))
            if (waited > 300) throw IOException(tr("The AI service took too long to prepare the video", "AI service ko video taiyaar karne mein bahut der lagi", "AI सेवा को वीडियो तैयार करने में बहुत देर लगी"))
            kotlinx.coroutines.delay(3000); waited += 3
            val body = http.newCall(GhostKey.googleRequest(FILES + name, key).build()).execute().use { it.body?.string().orEmpty() }
            val info = fileInfo("{\"file\":$body}")
            if (info.first.isNotBlank()) { uri = info.second; state = info.third }
        }
        name to uri
    }

    /** (name, uri, state) from an upload / get answer (pure, tested). */
    fun fileInfo(s: String): Triple<String, String, String> {
        val f = runCatching { json.parseToJsonElement(s).jsonObject["file"]?.jsonObject }.getOrNull() ?: return Triple("", "", "")
        fun g(k: String) = f[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        return Triple(g("name"), g("uri"), g("state").ifBlank { "ACTIVE" })
    }

    /** Quick key check for Settings → "Test". */
    // v2.9.12: the model-list call with the key in the header (works for "AIza…" and new "AQ.…" keys), real reason when not
    suspend fun test(): String = withContext(Dispatchers.IO) {
        val key = GhostKey.clean(Graph.prefs.onlineKey.value)
        if (key.isBlank()) return@withContext "✗ " + GhostKey.reasonText("no_key")
        val kind = GhostKey.detect(key)
        if (kind == GhostKey.Kind.GROQ || kind == GhostKey.Kind.OPENAI) return@withContext "✗ " + GhostKey.reasonText("not_chat_key")
        try {
            val (code, body) = http.newCall(GhostKey.googleModelsRequest(key)).execute().use { it.code to it.body?.string().orEmpty() }
            if (code in 200..299) {
                if (kind == GhostKey.Kind.OTHER) GhostKey.markGoogle(key)
                GhostKey.okText()
            } else "✗ " + GhostKey.reasonText(GhostKey.reason(code, body))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { "✗ " + GhostKey.reasonText("network") }
    }
}
