package com.ghostsensei.drive

import com.ghostsensei.drive.ai.DataQuery
import com.ghostsensei.drive.ai.DataQueryParser
import com.ghostsensei.drive.ai.DriveQueryEngine
import com.ghostsensei.drive.ai.MediaFacts
import com.ghostsensei.drive.ai.QOp
import com.ghostsensei.drive.ai.QSort
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DriveQueryTest {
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
    private fun ask(s: String, lang: AppLang = AppLang.HINGLISH): DriveQueryEngine.Answer {
        val q = p(s) ?: DataQueryParser.parseLoose(s, names, now, zone)
        assertNotNull("not parsed: $s", q)
        return eng(lang).run(q!!)
    }
    private fun firstKey(a: DriveQueryEngine.Answer) = a.keys.first()

    @Test fun biggestFileAllPhrasings() {
        for (s in listOf("sabse bada file", "sabse badi file kaunsi hai?", "biggest file", "largest file", "सबसे बड़ी फाइल", "सबसे बड़ी फ़ाइल कौन सी है",
                "sbse bdi file", "sabse bda fil konsi h", "bigest file", "which is the largest file in my drive", "meri drive ki sabse badi file batao",
                "sabse jyada jagah kaunsi file le rahi hai", "sab se badi file")) {
            val q = p(s)
            assertNotNull(s, q)
            assertEquals(s, QOp.TOP, q!!.op)
            assertEquals(s, QSort.SIZE, q.sort)
            assertTrue(s, q.desc)
            assertEquals(s, 1, q.limit)
            assertEquals(s, "m:1", firstKey(eng().run(q)))
        }
    }

    @Test fun biggestVideoAndSmallestPhoto() {
        val a = ask("sabse badi video kaunsi hai")
        assertEquals("m:1", firstKey(a))
        assertTrue(a.text.contains("Avengers Endgame.mkv"))
        assertTrue(a.text.contains("(gd:m:1)"))  // tappable
        assertTrue(a.text.contains("3:01:00"))   // duration
        assertEquals("m:6", firstKey(ask("sabse chhota photo")))
        assertEquals("m:6", firstKey(ask("smallest image")))
        assertEquals("m:8", firstKey(ask("sabse chhoti pdf")))
        assertEquals("m:8", firstKey(ask("sabse chhoti file")))
    }

    @Test fun renditionsAreNeverDriveFiles() {
        val a = ask("saari videos dikhao")
        assertFalse(a.keys.contains("m:11"))
        assertEquals(6, a.total)
    }

    @Test fun topNAndLists() {
        val a = ask("top 3 largest files")
        assertEquals("m:1", a.keys[0])
        assertEquals(setOf("m:2", "m:9"), a.keys.drop(1).toSet())
        assertEquals(3, a.keys.size)
        val b = ask("5 sabse badi files")
        assertEquals(5, b.keys.size)
        val c = ask("sabse badi files")
        assertEquals(QOp.LIST, c.query.op)
        assertEquals(10, c.total) // every file, sorted
        assertEquals("m:1", c.keys.first())
    }

    @Test fun sizeThresholds() {
        for (s in listOf("1gb se badi files", "1 GB se bade files dikhao", "files above 1 gb", "1gb+ files", "1 जीबी से बड़ी फाइलें", "files bigger than 1GB")) {
            val q = p(s)
            assertNotNull(s, q)
            assertEquals(s, GB, q!!.minSize)
            val a = eng().run(q)
            assertEquals(s, 3, a.total)
        }
        val small = ask("500 mb se chhoti videos")
        assertEquals(500 * MB, small.query.maxSize)
        assertEquals(setOf("m:4", "m:10"), small.keys.toSet())
    }

    @Test fun timeQueries() {
        val today = ask("aaj kya upload kiya")
        assertEquals(listOf("m:3"), today.keys)
        val y = ask("kal kya upload kiya")
        assertEquals("yesterday", y.query.timeLabel)
        assertEquals(setOf("m:4", "m:5"), y.keys.toSet())
        assertEquals(setOf("m:4", "m:5"), ask("yesterday uploads").keys.toSet())
        assertEquals(setOf("m:4", "m:5"), ask("कल क्या अपलोड किया").keys.toSet())
        val week = ask("is hafte kya upload kiya")  // Mon 26 Oct .. now
        assertTrue(week.keys.containsAll(listOf("m:3", "m:4", "m:5", "m:9", "m:8", "m:10")))
        assertFalse(week.keys.contains("m:2"))
        val last7 = ask("pichle 7 din ki videos")
        assertTrue(last7.keys.containsAll(listOf("m:3", "m:4", "m:9", "m:10")))
        assertEquals("m:3", firstKey(ask("latest upload")))
        assertEquals("m:3", firstKey(ask("sabse nayi file")))
        assertEquals("m:7", firstKey(ask("sabse purani file")))
        assertEquals("m:7", firstKey(ask("oldest file")))
        val recent = ask("recent uploads dikhao")
        assertEquals("m:3", recent.keys.first())
        assertEquals(10, recent.total)
    }

    @Test fun durationQueries() {
        for (s in listOf("longest video", "sabse lambi video", "सबसे लंबी वीडियो", "sabse lambi movie kaunsi hai", "lonest video")) {
            val a = ask(s)
            assertEquals(s, "m:1", firstKey(a))
        }
        assertEquals("m:4", firstKey(ask("shortest video")))
        val long = ask("1 ghante se lambi videos")
        assertEquals(3600, long.query.minDur)
        assertEquals(setOf("m:1", "m:2", "m:9"), long.keys.toSet())
        // a document-video has no duration yet → reported, not hidden
        assertTrue(ask("longest video").text.contains("1 file(s)"))
        assertTrue(ask("longest video").unknownMeta.contains(10L))
        // once probed it counts
        val e = eng(facts = mapOf(10L to MediaFacts(1920, 1080, 20000)))
        assertEquals("m:10", e.run(p("longest video")!!).keys.first())
    }

    @Test fun resolutionQueries() {
        val k4 = ask("4K videos")
        assertEquals(listOf("m:1"), k4.keys)
        val p1080 = ask("1080p videos dikhao")
        assertEquals(setOf("m:3", "m:2", "m:9"), p1080.keys.toSet()) // 1920x800 (cinema) counts as 1080p
        assertEquals(setOf("m:4"), ask("720p videos").keys.toSet())
        assertEquals(setOf("m:1", "m:2", "m:3", "m:9"), ask("1080p ya usse upar ki videos").keys.toSet())
        assertEquals(setOf("m:3", "m:4"), ask("vertical videos").keys.toSet())
        // thumbnail size of a document is not its resolution
        assertNull(eng().resolutionOf(items[9]))
    }

    @Test fun folderQueries() {
        for (s in listOf("Movies folder me kya hai", "movies folder mein kya hai?", "Movies mein kya hai", "Movies folder dikhao", "what's in Movies folder", "movis folder me kya h")) {
            val q = p(s)
            assertNotNull(s, q)
            assertEquals(s, QOp.FOLDER_CONTENTS, q!!.op)
            val a = eng().run(q)
            assertTrue(s, a.text.contains("Hollywood"))
            assertTrue(s, a.text.contains("Family trip goa.mp4"))
            assertTrue(s, a.text.contains("4 files"))
        }
        val big = ask("Movies folder ki sabse badi video")
        assertEquals("m:1", big.keys.first())
        assertTrue(big.text.contains("Movies"))
        val cnt = ask("Photos folder mein kitni files hain")
        assertEquals(2, cnt.total)
        assertEquals("m:2", firstKey(ask("Hollywood ki sabse chhoti video")))
        val missing = ask("Songs folder me kya hai")
        assertTrue(missing.text.contains("nahi mila"))
        assertTrue(missing.text.contains("Hollywood"))
    }

    @Test fun folderRankTreeEmpty() {
        val r = ask("sabse bada folder kaunsa hai")
        assertEquals(QOp.FOLDER_RANK, r.query.op)
        assertEquals("f:mov", r.keys.first())
        assertTrue(r.text.contains("Movies / Hollywood"))
        val t = ask("folder tree dikhao")
        assertEquals(QOp.TREE, t.query.op)
        assertTrue(t.text.contains("Empty Child"))
        val e = ask("khali folders")
        assertEquals(QOp.EMPTY_FOLDERS, e.query.op)
        assertEquals(setOf("f:emp", "f:emp2"), e.keys.toSet())
        assertEquals(QOp.EMPTY_FOLDERS, p("empty folders dikhao")!!.op)
        assertEquals(QOp.FOLDER_RANK, p("har folder ka size batao")!!.op)
    }

    @Test fun countsAndTotals() {
        val v = ask("kitni videos hain")
        assertEquals(QOp.COUNT, v.query.op)
        assertEquals(6, v.total)
        assertTrue(v.text.contains("6 videos"))
        assertEquals(2, ask("how many pdfs").total)
        assertEquals(2, ask("total size of photos").total)
        val o = ask("type wise storage batao")
        assertEquals(QOp.OVERVIEW, o.query.op)
    }

    @Test fun duplicatesStarredSearchDetails() {
        val d = ask("duplicate files dikhao")
        assertEquals(QOp.DUPLICATES, d.query.op)
        assertEquals(setOf("m:2", "m:9"), d.keys.toSet())
        assertTrue(d.text.contains("same naam"))
        assertEquals(setOf("m:3", "m:7"), ask("starred files").keys.toSet())
        assertEquals(setOf("m:3", "m:7"), ask("star wali files dikhao").keys.toSet())
        assertEquals(listOf("m:7"), ask("aadhar wali file dikhao").keys)
        assertEquals(listOf("m:7"), ask("search aadhar").keys)
        val det = eng().run(p("is video ki details")!!, current = items[1])
        assertEquals(QOp.DETAILS, det.query.op)
        assertTrue(det.text.contains("2:49:00"))
        assertTrue(det.text.contains("1920×800"))
        val det2 = ask("Interstellar ki details")
        assertEquals("m:2", det2.keys.first())
    }

    @Test fun videoContent() {
        val q = p("is video mein kya hai")
        assertEquals(QOp.CONTENT, q!!.op)
        val a = eng().run(q, current = items[2])
        assertTrue(a.text.contains("thumbnail"))
        assertTrue(a.text.contains("1080×1920"))
        assertEquals(items[2], a.subject)
    }

    @Test fun notDataQuestions() {
        // commands and app how-tos are left to the command parser
        for (s in listOf("Movies folder banao", "rename resume to cv", "sabse badi video delete karo", "volume 200% kaise karein", "folder kaise banaye",
                "dark theme kar do", "is video ko trim karo", "hello", "tum kaun ho", "ek joke sunao", "sort by size",
                "video kaise download kare", "photo kaise share karu", "subtitles kaise lagaye", "pip kya hai")) {
            assertNull(s, p(s))
        }
        assertTrue(DataQueryParser.isMore("aur dikhao"))
        assertTrue(DataQueryParser.isMore("more"))
        assertTrue(DataQueryParser.isShowAll("sab dikhao"))
        assertFalse(DataQueryParser.isMore("aur videos dikhao kal ki"))
    }

    @Test fun commandTargetsUseTheEngine() {
        val q = DataQueryParser.parseTarget("sabse badi video", names, now, zone)
        assertNotNull(q)
        assertEquals("m:1", eng().run(q!!).keys.first())
        assertNull(DataQueryParser.parseTarget("aadhar card", names, now, zone))
    }

    @Test fun pagingNeverCaps() {
        // v2.9.22: every match is listed at once (PAGE_SIZE 500); only a huge result pages.
        val many = (1..60L).map { item(100 + it, "clip$it.mp4", "VIDEO", it * MB, it.toDouble(), null, dur = it.toInt()) }
        val e = DriveQueryEngine(many, folders, emptyMap(), AppLang.HINGLISH, now, zone)
        val q = p("saari videos size ke hisaab se")!!.let { if (it.sort == null) it.copy(sort = QSort.SIZE) else it }
        val a0 = e.run(q)
        assertEquals(60, a0.total)
        assertEquals(60, a0.keys.size)
        assertFalse(a0.hasMore)
        assertEquals(60, e.run(q.copy(all = true)).keys.size)
        val huge = (1..520L).map { item(1000 + it, "v$it.mp4", "VIDEO", it * MB, it.toDouble(), null, dur = 1) }
        val e2 = DriveQueryEngine(huge, folders, emptyMap(), AppLang.HINGLISH, now, zone)
        val b0 = e2.run(q); val b1 = e2.run(q.copy(page = 1))
        assertEquals(500, b0.keys.size); assertTrue(b0.hasMore); assertTrue(b0.text.contains("aur dikhao"))
        assertEquals(20, b1.keys.size); assertFalse(b1.hasMore)
        assertEquals(520, (b0.keys + b1.keys).toSet().size)
    }

    @Test fun englishAndHindiAnswers() {
        assertTrue(ask("biggest file", AppLang.ENGLISH).text.startsWith("**Biggest file"))
        assertTrue(ask("सबसे बड़ी फाइल", AppLang.HINDI).text.contains("सबसे बड़ी"))
    }

    @Test fun morePhrasings() {
        assertEquals(5, ask("meri sabse badi 5 videos").keys.size)
        assertEquals("m:1", firstKey(ask("konsi video sabse jyada jagah le rahi hai")))
        val small = ask("sabse choti video")
        assertEquals("m:4", firstKey(small))
        val last5 = ask("last 5 uploads").keys
        assertEquals(5, last5.size)
        assertEquals("m:3", last5[0]); assertEquals(setOf("m:4", "m:5"), last5.subList(1, 3).toSet()); assertEquals(listOf("m:9", "m:8"), last5.subList(3, 5))
        assertEquals(setOf("m:1", "m:2", "m:9"), ask("2 GB se zyada wali videos").keys.toSet())
        assertEquals(listOf("m:5"), ask("photos jo 4k hai").keys)
        assertEquals(setOf("m:1", "m:2", "m:10", "m:8", "m:9", "m:4", "m:5"), ask("October mein kya upload kiya").keys.toSet())
        assertEquals("m:6", firstKey(ask("sabse purani photo")))
        val hol = ask("Hollywood folder ka total size")
        assertEquals(QOp.COUNT, hol.query.op)
        assertEquals(2, hol.total)
        assertEquals(QOp.TREE, p("kitne folders hain")!!.op)
        assertEquals(10, ask("drive mein kitni files hain").total)
        assertEquals(QOp.OVERVIEW, p("storage kitna use hua")!!.op)
        assertEquals(QOp.LIST, p("goa wali photos dikhao")!!.op)
        assertEquals(listOf("m:3"), ask("goa wali videos dikhao").keys)
    }

    @Test fun typoTolerance() {
        assertEquals(QSort.SIZE, p("sabse badi vedio")!!.sort)
        assertEquals(listOf("VIDEO"), p("sabse badi vedio")!!.kinds)
        assertEquals(listOf("IMAGE"), p("sbse chhoti fotos")!!.kinds)
        assertEquals(QOp.FOLDER_CONTENTS, p("Movies foldar me kya hai")!!.op)
    }
}
