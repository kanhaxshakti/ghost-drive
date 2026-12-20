package com.ghostsensei.drive.ai.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * v2.9.63 (Kanha, Nov 24: "Gemini ka nahi balki kisi bhi AI tool ka API dal sakte"): the wire format of the
 * OpenAI-compatible chat-completions protocol, pure and JVM-tested. OnlineCustom does the network side.
 * "OpenAI-compatible" means exactly this protocol (POST {endpoint}/chat/completions, Authorization: Bearer,
 * SSE "data:" chunks carrying choices[0].delta.content); APIs with other protocols are not claimed to work.
 */
object CustomProtocol {
    private val json = Json { ignoreUnknownKeys = true }

    /** Chat-completions URL for a pasted endpoint (pure, tested): trims, accepts a full path as-is. */
    fun endpointUrl(base: String): String {
        val b = base.trim().trimEnd('/')
        return if (b.endsWith("/chat/completions")) b else "$b/chat/completions"
    }

    /** Request body (pure, tested): the system text as a leading system message, then the turns.
     *  [turns] = (fromUser, text); blank texts are dropped. Roles need no alternation here. */
    fun body(system: String, turns: List<Pair<Boolean, String>>, model: String): String {
        val messages = buildJsonArray {
            if (system.isNotBlank()) add(buildJsonObject { put("role", "system"); put("content", system) })
            turns.filter { it.second.isNotBlank() }.forEach { (fromUser, text) ->
                add(buildJsonObject { put("role", if (fromUser) "user" else "assistant"); put("content", text) })
            }
        }
        return buildJsonObject {
            put("model", model)
            put("messages", messages)
            put("stream", true)
            put("temperature", 0.8)
            put("max_tokens", 2048)
        }.toString()
    }

    /** True when a streamed SSE data chunk ends the stream (pure, tested). */
    fun isDone(chunk: String): Boolean = chunk.trim() == "[DONE]"

    /** Text pieces from one streamed SSE data chunk (pure, tested). Non-stream replies are ignored. */
    fun textOf(chunk: String): String {
        if (isDone(chunk)) return ""
        val o = runCatching { json.parseToJsonElement(chunk).jsonObject }.getOrNull() ?: return ""
        val delta = ((o["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("delta") as? JsonObject
        return (delta?.get("content") as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
}
