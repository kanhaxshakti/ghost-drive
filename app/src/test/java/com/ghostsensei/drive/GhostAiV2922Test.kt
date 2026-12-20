package com.ghostsensei.drive

import com.ghostsensei.drive.ai.AiIntent
import com.ghostsensei.drive.ai.AiPlan
import com.ghostsensei.drive.ai.ChatRouter
import com.ghostsensei.drive.ai.ContentIndex
import com.ghostsensei.drive.ai.ContentWords
import com.ghostsensei.drive.ai.DataQuery
import com.ghostsensei.drive.ai.DataQueryParser
import com.ghostsensei.drive.ai.DriveQueryEngine
import com.ghostsensei.drive.ai.IntentParser
import com.ghostsensei.drive.ai.QOp
import com.ghostsensei.drive.ai.QSort
import com.ghostsensei.drive.ai.chat.ChatTools
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.9.22 smarter Ghost AI: complete lists, "Photo samjho" content search, plan → Confirm → done. Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GhostAiV2922Test {
    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val now = 1_793_000_000_000L
    private val day = 86_400_000L

    private fun item(id: Long, name: String, kind: String, ageDays: Double = 1.0, folder: String? = null) =
        ItemEntity(messageId = id, date = now - (ageDays * day).toLong(), kind = kind, tgName = name,
            mime = if (kind == "VIDEO") "video/mp4" else if (kind == "IMAGE") "image/jpeg" else "application/pdf",
            size = 5_000_000L + id, caption = "", fileId = id.toInt(), thumbFileId = null, mini = null, width = 1080, height = 1920,
            duration = if (kind == "VIDEO") 30 else 0, isForward = false, folderId = folder)

    // 41 videos of one kind + 30 other videos + 60 photos (12 of them inside a temple, by content only) + docs
    private val items: List<ItemEntity> = buildList {
        for (i in 1..41) add(item(i.toLong(), "dance_practice_$i.mp4", "VIDEO", i.toDouble()))
        for (i in 1..30) add(item(100L + i, "clip_$i.mp4", "VIDEO", i.toDouble()))
        for (i in 1..60) add(item(200L + i, "IMG_20261020_$i.jpg", "IMAGE", i.toDouble()))
        for (i in 1..5) add(item(300L + i, "notes_$i.pdf", "PDF", i.toDouble()))
    }
    private val folders = listOf(FolderEntity("f1", "Photos", null, 0))
    /** what "Photo samjho" found on the phone: 12 photos with Temple, 10 with Sky only */
    private val content: Map<Long, String> = buildMap {
        for (i in 1..12) put(200L + i, ContentIndex.Entry(200L + i, listOf("Temple", "Person"), faces = 1).hay())
        for (i in 13..22) put(200L + i, ContentIndex.Entry(200L + i, listOf("Sky", "Cloud")).hay())
    }
    private fun eng(c: Map<Long, String> = content) = DriveQueryEngine(items, folders, emptyMap(), AppLang.HINGLISH, now, zone, content = c)

    // ------------------------------------------------------------------ 1. all N matches, never "2 + want more?"
    @Test fun queryReturnsAll41Matches() {
        val a = eng().run(DataQuery(op = QOp.LIST, sort = QSort.DATE, words = listOf("dance"), kinds = listOf("VIDEO")))
        assertEquals(41, a.total)
        assertEquals("every match is a tappable item", 41, a.keys.size)
        assertEquals("one page, no 'aur dikhao'", 1, a.pages)
        assertTrue(a.text.contains("41"))
        for (i in 1..41) assertTrue("dance_practice_$i missing", a.text.contains("dance_practice_$i.mp4"))
    }

    @Test fun naturalAskListsEverything() {
        val q = "mere saare dance wale videos batao"
        assertTrue(AiPlan.wantsList(q))
        val words = ChatRouter.meaningfulWords(q)
        val dq = DataQueryParser.parse(q, folders.map { it.name }, now, zone) ?: DataQueryParser.parseLoose(words.joinToString(" "), folders.map { it.name })
        assertNotNull(dq)
        val a = eng().run(dq!!.copy(all = true))
        assertEquals(41, a.total); assertEquals(41, a.keys.size)
    }

    // ------------------------------------------------------------------ 2. content-label search ("mandir wali photos")
    @Test fun contentLabelSearchFindsTemplePhotosByHinglishWord() {
        assertTrue(ContentWords.expand("mandir").contains("temple"))
        assertTrue(ContentWords.expand("मंदिर").contains("temple"))
        val a = eng().run(DataQuery(op = QOp.LIST, sort = QSort.DATE, words = listOf("mandir"), kinds = listOf("IMAGE")))
        assertEquals(12, a.total)
        assertEquals((201L..212L).map { "m:$it" }.toSet(), a.keys.toSet())
        assertTrue("marked as found by content", a.text.contains("👁"))
        // without the index nothing matches (the names say nothing about a temple)
        assertEquals(0, eng(emptyMap()).run(DataQuery(op = QOp.LIST, words = listOf("mandir"), kinds = listOf("IMAGE"))).total)
    }

    @Test fun kanhasSentenceFindsAllTemplePictures() {
        val q = "jab main mandir gaya tha uski saari pictures ka naam batao"
        assertTrue(AiPlan.wantsList(q))
        val words = ChatRouter.meaningfulWords(q)
        assertTrue(words.toString(), words.any { it.contains("mandir") })
        val dq = DataQueryParser.parseLoose(words.joinToString(" "), folders.map { it.name })
        assertNotNull(dq)
        val a = eng().run(dq!!.copy(all = true))
        assertEquals(12, a.total)
        assertTrue(a.keys.all { it.removePrefix("m:").toLong() in 201L..212L })
    }

    @Test fun contentIndexRoundTripAndTodo() {
        val m = mapOf(5L to ContentIndex.Entry(5L, listOf("Temple"), "Shri Ram", 2, 1700000000000L, 23.1, 77.2))
        val back = ContentIndex.decode(ContentIndex.encode(m))
        assertEquals(m, back)
        assertTrue(back[5L]!!.hay().contains("mandir"))
        assertTrue(back[5L]!!.hay().contains("people"))
        val todo = ContentIndex.todo(items, setOf(201L, 202L))
        assertEquals(41 + 30 + 58, todo.size)   // photos + videos not yet looked at; never PDFs
        assertTrue(todo.none { it.kind == "PDF" })
    }

    // ------------------------------------------------------------------ 3. plan → Confirm → batch move
    private class FakeRunner : AiPlan.Runner {
        val moves = ArrayList<Pair<List<String>, String?>>(); val created = ArrayList<String>(); val bin = ArrayList<List<String>>()
        var stars = 0
        override suspend fun createFolder(name: String): String { created += name; return "new-" + name }
        override suspend fun move(items: List<DriveItem>, folderId: String?): Boolean { moves += items.map { it.key } to folderId; return true }
        override suspend fun rename(item: DriveItem, name: String) {}
        override suspend fun star(items: List<DriveItem>, on: Boolean) { stars++ }
        override fun toBin(keys: List<String>) { bin += keys }
        override fun fromBin(keys: List<String>) { bin += keys }
        override fun shareLink(messageId: Long) {}
    }

    @Test fun planAndConfirmMovesTheWholeBatchOnce() = runBlocking {
        val temple = eng().run(DataQuery(op = QOp.LIST, words = listOf("mandir"), kinds = listOf("IMAGE"))).keys
        val targets = items.filter { "m:${it.messageId}" in temple }.map { DriveItem.File(it) }
        val plan = AiPlan.build(AiPlan.Op.MOVE, targets, inBin = emptySet(), name = "Mandir", folders = folders)!!
        assertEquals(12, plan.count)
        assertTrue("folder doesn't exist yet → create it", plan.createFolder)
        assertTrue("bulk move needs Confirm", AiPlan.needsConfirm(plan))
        val qText = AiPlan.question(plan, AppLang.HINGLISH)
        assertTrue(qText, qText.contains("12 files") && qText.contains("Mandir"))
        // the chip survives the chat database
        val back = AiPlan.fromStored(AiPlan.toStored(plan))
        assertEquals(plan, back)
        // the user taps Confirm
        val r = FakeRunner()
        val res = AiPlan.run(back!!, targets, folders, r, AppLang.HINGLISH)
        assertEquals(listOf("Mandir"), r.created)
        assertEquals("ONE move call for all 12", 1, r.moves.size)
        assertEquals(12, r.moves[0].first.size)
        assertEquals("new-Mandir", r.moves[0].second)
        assertEquals(12, res.ok); assertEquals(0, res.failed)
        assertTrue(res.text.contains("Mandir"))
    }

    @Test fun confirmRules() {
        val five = items.take(5).map { DriveItem.File(it) }
        val six = items.take(6).map { DriveItem.File(it) }
        assertFalse("star ≤5 runs directly", AiPlan.needsConfirm(AiPlan.build(AiPlan.Op.STAR, five, emptySet())!!))
        assertTrue("star >5 needs Confirm", AiPlan.needsConfirm(AiPlan.build(AiPlan.Op.STAR, six, emptySet())!!))
        assertFalse("single rename direct", AiPlan.needsConfirm(AiPlan.build(AiPlan.Op.RENAME, five.take(1), emptySet(), "Holiday.mp4")!!))
        assertTrue("trash always asks", AiPlan.needsConfirm(AiPlan.build(AiPlan.Op.TRASH, five.take(1), emptySet())!!))
        assertTrue("anything the model proposes asks", AiPlan.needsConfirm(AiPlan.build(AiPlan.Op.STAR, five.take(1), emptySet(), fromModel = true)!!))
        // trash never touches what's already in the Bin; restore only what is in it
        val inBin = setOf(five[0].key, five[1].key)
        assertEquals(3, AiPlan.build(AiPlan.Op.TRASH, five, inBin)!!.count)
        assertEquals(2, AiPlan.build(AiPlan.Op.RESTORE, five, inBin)!!.count)
        assertNull(AiPlan.build(AiPlan.Op.RESTORE, five, emptySet()))
        // there is no permanent delete in a plan
        assertTrue(AiPlan.Op.values().none { it.name.contains("FOREVER") || it.name.contains("PERMANENT") })
    }

    @Test fun commandsAreUnderstood() {
        val mv = IntentParser.parse("mandir wali saari photos ko Mandir folder me move kar do")
        assertTrue(mv.toString(), mv is AiIntent.Move)
        assertEquals("Mandir", (mv as AiIntent.Move).folder.replaceFirstChar { it.uppercase() })
        assertTrue(IntentParser.parse("restore holiday.jpg") is AiIntent.Restore)
        assertTrue(IntentParser.parse("bin se holiday photos wapas lao") is AiIntent.Restore)
        assertTrue(IntentParser.parse("resume.pdf ka share link banao") is AiIntent.ShareLink)
        // still never a delete for a background edit
        assertFalse(IntentParser.parse("Remove this photo's background") is AiIntent.Delete)
    }

    @Test fun modelCanOnlyProposeAPlan() {
        val ids = ChatTools.ALL.map { it.id }.toSet()
        assertTrue("plan" in ids)
        for (w in ChatTools.WRITE_IDS) assertFalse(w in ids)
        val call = ChatTools.parse("""{"tool":"plan","args":{"action":"move","files":"temple photos","folder":"Mandir"}}""")
        assertTrue(call.toString(), call is com.ghostsensei.drive.ai.chat.ToolParse.Call)
        assertTrue(ChatTools.parse("""{"tool":"plan","args":{"action":"delete_forever","files":"x"}}""") !is com.ghostsensei.drive.ai.chat.ToolParse.Call)
    }
}
