package com.ghostsensei.drive

import com.ghostsensei.drive.ai.DataQueryParser
import com.ghostsensei.drive.ai.DriveQueryEngine
import com.ghostsensei.drive.ai.GhostAiPrompt
import com.ghostsensei.drive.ai.MediaFacts
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/** v2.9.16: Ghost AI knows it lives inside Ghost Drive; 10 messy Hinglish drive asks (app-side engine or drive overview). */
class V2916DriveAgentTest {
    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    // Sunday 1 Nov 2026, 13:30 IST
    private val now: Long = Calendar.getInstance(zone).apply { set(2026, Calendar.NOVEMBER, 1, 13, 30, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private val day = 86_400_000L
    private val GB = 1L shl 30
    private val MB = 1L shl 20

    private val folders = listOf(
        FolderEntity("mov", "Movies", null, 0),
        FolderEntity("hol", "Hollywood", "mov", 0),
        FolderEntity("pic", "Photos", null, 0),
        FolderEntity("doc", "Documents", null, 0),
        FolderEntity("emp", "Old Stuff", null, 0),
        FolderEntity("emp2", "Empty Child", "emp", 0),
    )

    private fun item(id: Long, name: String, kind: String, size: Long, ageDays: Double, folder: String?, dur: Int = 0, w: Int = 0, h: Int = 0, star: Boolean = false, caption: String = "", mime: String = "") =
        ItemEntity(messageId = id, date = now - (ageDays * day).toLong(), kind = kind, tgName = name, mime = mime.ifBlank { if (kind == "VIDEO") "video/mp4" else if (kind == "IMAGE") "image/jpeg" else "application/pdf" },
            size = size, caption = caption, fileId = id.toInt(), thumbFileId = null, mini = null, width = w, height = h, duration = dur, isForward = false,
            folderId = folder, starred = star)

    private val items = listOf(
        item(1, "Avengers Endgame.mkv", "VIDEO", (4.2 * GB).toLong(), 30.0, "hol", dur = 10860, w = 3840, h = 1606),
        item(2, "Interstellar.mp4", "VIDEO", (2.5 * GB).toLong(), 10.0, "hol", dur = 10140, w = 1920, h = 800),
        item(3, "Family trip goa.mp4", "VIDEO", 900 * MB, 0.1, "mov", dur = 600, w = 1080, h = 1920, star = true), // today
        item(4, "reel1.mp4", "VIDEO", 12 * MB, 1.0, null, dur = 30, w = 720, h = 1280),                         // yesterday
        item(5, "IMG_001.jpg", "IMAGE", 3 * MB, 1.0, "pic", w = 4000, h = 3000),
        item(6, "IMG_002.jpg", "IMAGE", 200 * 1024, 40.0, "pic", w = 1080, h = 1080),
        item(7, "Aadhar card.pdf", "PDF", 400 * 1024, 100.0, "doc", star = true),
        item(8, "Resume.pdf", "PDF", 150 * 1024, 3.0, "doc"),
        item(9, "Interstellar (1).mp4", "VIDEO", (2.5 * GB).toLong(), 2.0, null, dur = 10140, w = 1920, h = 800),
        item(10, "camera_doc_video.mp4", "VIDEO", 300 * MB, 5.0, "mov", w = 320, h = 180), // document: thumbnail dims only
        item(11, "rendition", "VIDEO", 100 * MB, 1.0, null, caption = "#gd-rendition 360p"),
    )
    private val names = folders.map { it.name }

    private fun p(s: String) = DataQueryParser.parse(s, names, now, zone)
    private fun eng(lang: AppLang = AppLang.HINGLISH, facts: Map<Long, MediaFacts> = emptyMap()) = DriveQueryEngine(items, folders, facts, lang, now, zone)
    private fun ask(s: String, lang: AppLang = AppLang.HINGLISH): DriveQueryEngine.Answer? {
        val q = p(s) ?: DataQueryParser.parseLoose(s, names, now, zone)
        return q?.let { eng(lang).run(it) }
    }

    private val asks = listOf(
        "meri drive mein kitni videos hain", "kal wali photo dikhao", "sabse badi file konsi hai", "duplicate hata do",
        "mere pdf dikhao", "Movies folder mein kya hai", "aaj kya upload kiya", "storage kitna use hua",
        "interstellar chalao", "meri drive ka summary do",
    )

    @Test fun promptSaysInsideGhostDrive() {
        val p = GhostAiPrompt.base("Kanha")
        assertTrue(p.contains("inside the Ghost Drive app"))
        assertTrue(p.contains("file details (names, types, sizes, dates, folders)"))
        assertTrue(p.contains("only the supplied drive facts and attached content"))
        assertTrue(p.contains("not arbitrary unseen file contents"))
        assertTrue(p.contains("only after they tap Confirm"))
        assertEquals("", GhostAiPrompt.base("Kanha", fileContext = false))
        assertFalse(p.contains("Gemini") || p.contains("Google") || p.contains("OpenAI"))
    }

    @Test fun tenMessyAsks() {
        val out = StringBuilder()
        for (s in asks) {
            val a = ask(s)
            val engine = a != null && a.text.isNotBlank() && a.total > 0
            val overview = GhostAiPrompt.looksLikeDrive(s)
            // every ask is handled: the app's own engine answers it exactly, or the model gets the drive overview
            assertTrue("unhandled: $s", engine || overview)
            out.append("ASK: ").append(s).append("\n  engine: ").append(if (engine) "yes (${a!!.total} results)" else "no").append(" | drive overview to model: ").append(overview).append("\n")
            if (engine) out.append("  ").append(com.ghostsensei.drive.ui.Markdown.strip(a!!.text).replace("\n", "\n  ").take(600)).append("\n")
        }
        val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        dir?.let { File(it, "agent_asks.txt").writeText(out.toString()) }
        println(out)
    }
}
