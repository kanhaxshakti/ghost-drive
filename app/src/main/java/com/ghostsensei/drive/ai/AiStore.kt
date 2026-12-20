package com.ghostsensei.drive.ai

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Chat sessions + messages, in their own database so a drive-cache rebuild never touches chat history. */
@Entity(tableName = "ai_sessions")
data class AiSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "ai_messages", indices = [Index("sessionId")])
data class AiMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val fromUser: Boolean,
    val text: String,
    val createdAt: Long,
    /** done | writing | error */
    val status: String = "done",
    /** JSON of [StoredAction] (a confirm chip), or null */
    val action: String? = null,
    val actionDone: Boolean = false,
    /** item keys ("m:<messageId>" / "f:<folderId>") of matching drive items shown as cards */
    val itemKeys: String = "",
    /** extra line under the answer ("Fast model · 2.1 s", "instant") */
    val meta: String = "",
)

/** An action the AI prepared. type: folder | rename | move | trash | star | play | edit | setting */
@Serializable
data class StoredAction(
    val type: String,
    val keys: List<String> = emptyList(),
    val name: String? = null,
    val folderId: String? = null,
    val op: String? = null,
    val a: Double? = null,
    val b: Double? = null,
    val summary: String = "",
    /** v2.6: files attached to a user message ("attach"), or kept for a "pick" */
    val attachments: List<ChatAttachment> = emptyList(),
)

@Dao
interface AiDao {
    @Query("SELECT * FROM ai_messages WHERE fromUser=0 AND id IN (SELECT MAX(id) FROM ai_messages WHERE fromUser=0 GROUP BY sessionId)")
    fun latestAnswers(): Flow<List<AiMessageEntity>>

    @Query("SELECT * FROM ai_sessions ORDER BY updatedAt DESC")
    fun sessions(): Flow<List<AiSessionEntity>>

    @Query("SELECT * FROM ai_sessions WHERE id = :id")
    suspend fun session(id: Long): AiSessionEntity?

    @Insert
    suspend fun insertSession(s: AiSessionEntity): Long

    @Query("UPDATE ai_sessions SET title = :title WHERE id = :id")
    suspend fun renameSession(id: Long, title: String)

    @Query("UPDATE ai_sessions SET updatedAt = :t WHERE id = :id")
    suspend fun touch(id: Long, t: Long)

    @Query("DELETE FROM ai_sessions WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Query("DELETE FROM ai_messages WHERE sessionId = :id")
    suspend fun deleteMessagesOf(id: Long)

    @Query("SELECT * FROM ai_messages WHERE sessionId = :sessionId ORDER BY id")
    fun messages(sessionId: Long): Flow<List<AiMessageEntity>>

    @Query("SELECT * FROM ai_messages WHERE sessionId = :sessionId ORDER BY id DESC LIMIT :n")
    suspend fun lastMessages(sessionId: Long, n: Int): List<AiMessageEntity>

    @Query("SELECT * FROM ai_messages WHERE id = :id")
    suspend fun message(id: Long): AiMessageEntity?

    @Insert
    suspend fun insertMessage(m: AiMessageEntity): Long

    @Query("UPDATE ai_messages SET text = :text WHERE id = :id AND status = 'writing'")
    suspend fun updateWriting(id: Long, text: String)

    @Query("UPDATE ai_messages SET text = :text, status = :status, meta = :meta WHERE id = :id")
    suspend fun updateMessage(id: Long, text: String, status: String, meta: String)

    @Query("UPDATE ai_messages SET action = :action, actionDone = 0 WHERE id = :id")
    suspend fun setAction(id: Long, action: String)

    @Query("DELETE FROM ai_messages WHERE id = :id")
    suspend fun deleteMessage(id: Long)

    /** v2.7: file cards only for the files the answer names */
    @Query("UPDATE ai_messages SET itemKeys = :keys WHERE id = :id")
    suspend fun setItemKeys(id: Long, keys: String)

    @Query("UPDATE ai_messages SET actionDone = 1, meta = :meta WHERE id = :id")
    suspend fun markActionDone(id: Long, meta: String)

    @Query("UPDATE ai_messages SET status = 'error', text = text || :suffix WHERE status = 'writing'")
    suspend fun failInterrupted(suffix: String)
}

@Database(entities = [AiSessionEntity::class, AiMessageEntity::class], version = 1, exportSchema = false)
abstract class AiDb : RoomDatabase() {
    abstract fun dao(): AiDao

    companion object {
        @Volatile private var inst: AiDb? = null
        @Volatile private var instName: String? = null
        fun get(context: Context): AiDb {
            // v2.9.46 multi-login: each account chats with Ghost AI in its own database.
            val name = com.ghostsensei.drive.data.AccountsStore.aiDbName(com.ghostsensei.drive.data.Accounts.activeId(context))
            val cur = inst
            if (cur != null && instName == name) return cur
            return synchronized(this) {
                val again = inst
                if (again != null && instName == name) again
                else Room.databaseBuilder(context.applicationContext, AiDb::class.java, name).build().also {
                    runCatching { inst?.close() }
                    inst = it; instName = name
                }
            }
        }
    }
}
