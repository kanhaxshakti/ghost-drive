package com.ghostsensei.drive

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.AiDb
import com.ghostsensei.drive.ai.AiMessageEntity
import com.ghostsensei.drive.ai.AiSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiHistoryTest {
    @Test fun delayedPartialCannotReopenTerminalAnswer() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AiDb::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.dao()
            val session = dao.insertSession(AiSessionEntity(title = "Race test", createdAt = 1, updatedAt = 1))
            val id = dao.insertMessage(AiMessageEntity(sessionId = session, fromUser = false, text = "", createdAt = 2, status = "writing"))
            dao.updateWriting(id, "partial")
            assertEquals("partial", dao.message(id)!!.text)
            for (status in listOf("done", "error")) {
                dao.updateMessage(id, "terminal answer", status, "1.0 s")
                dao.updateWriting(id, "late partial")
                val final = dao.message(id)!!
                assertEquals(status, final.status)
                assertEquals("terminal answer", final.text)
                assertEquals("1.0 s", final.meta)
            }
        } finally { db.close() }
    }
    @Test fun sessionsMessagesRenameDeleteAndInterrupted() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AiDb::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        val s1 = dao.insertSession(AiSessionEntity(title = "Nayi chat", createdAt = 1, updatedAt = 1))
        val s2 = dao.insertSession(AiSessionEntity(title = "Second", createdAt = 2, updatedAt = 2))
        dao.insertMessage(AiMessageEntity(sessionId = s1, fromUser = true, text = "hi", createdAt = 3))
        val w = dao.insertMessage(AiMessageEntity(sessionId = s1, fromUser = false, text = "par", createdAt = 4, status = "writing"))
        dao.updateMessage(w, "partial answer", "writing", "")
        dao.touch(s1, 10)
        assertEquals(listOf(s1, s2), dao.sessions().first().map { it.id })        // newest first
        dao.renameSession(s1, "Movies")
        assertEquals("Movies", dao.session(s1)!!.title)
        dao.failInterrupted(" …")
        val msgs = dao.messages(s1).first()
        assertEquals(2, msgs.size)
        assertEquals("error", msgs[1].status); assertEquals("partial answer …", msgs[1].text)
        dao.deleteMessagesOf(s1); dao.deleteSession(s1)
        assertEquals(listOf(s2), dao.sessions().first().map { it.id })
        assertEquals(0, dao.messages(s1).first().size)
        db.close()
    }
}
