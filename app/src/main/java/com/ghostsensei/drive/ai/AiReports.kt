package com.ghostsensei.drive.ai

import android.content.Context
import com.ghostsensei.drive.Graph
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * v2.6: "Report this reply" on Ghost AI answers. Kept ONLY on this phone (no server); Settings → About shows the count
 * and can copy them, so the user can send them to Cloud Ghost himself if he wants.
 */
object AiReports {
    @Serializable data class Report(val at: Long, val question: String, val answer: String, val meta: String)
    private val json = Json { ignoreUnknownKeys = true }
    private fun prefs() = Graph.app.getSharedPreferences("ai_reports", Context.MODE_PRIVATE)

    fun all(): List<Report> = runCatching { json.decodeFromString<List<Report>>(prefs().getString("list", "[]") ?: "[]") }.getOrDefault(emptyList())

    fun add(m: AiMessageEntity) {
        Thread {
            val q = runCatching { kotlinx.coroutines.runBlocking { AiChat.dao.lastMessages(m.sessionId, 50) }.firstOrNull { it.fromUser && it.id < m.id }?.text }.getOrNull().orEmpty()
            val list = (all() + Report(System.currentTimeMillis(), q.take(500), m.text.take(2000), m.meta)).takeLast(200)
            prefs().edit().putString("list", json.encodeToString(list)).apply()
        }.start()
    }

    fun clear() = prefs().edit().remove("list").apply()
}
