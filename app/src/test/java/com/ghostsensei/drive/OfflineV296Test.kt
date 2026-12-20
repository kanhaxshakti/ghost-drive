package com.ghostsensei.drive

import com.ghostsensei.drive.core.OfflineFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v2.9.6: Offline only on explicit Download; Remove from offline; Ghost Drive never deletes anything in Telegram. */
class OfflineV296Test {
    private fun src(): File = listOf(File("src/main/java/com/ghostsensei/drive"), File("app/src/main/java/com/ghostsensei/drive")).first { it.isDirectory }
    private fun allKt() = src().walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test fun fileIdMatchNoLongerPutsFilesInOffline() {
        // message 100 was downloaded (file id 7). Message 200 carries file id 7 too (same Telegram file, or a TDLib
        // database rebuilt after new api_id/hash renumbered ids). v2.9.5 showed 200 in Offline; v2.9.6 must not.
        val plan = OfflineFix.plan(setOf("100"), setOf("7", "9"), listOf(100L to 7, 200L to 7, 300L to 9, 400L to 11))
        assertEquals(setOf(100L), plan.keepMessages)
        assertEquals(setOf(7), plan.keepFiles)
        assertEquals(listOf(200L, 300L), plan.unmarked)
        assertTrue(OfflineFix.isOffline(100L, plan.keepMessages))
        assertFalse(OfflineFix.isOffline(200L, plan.keepMessages))
        assertFalse(OfflineFix.isOffline(300L, plan.keepMessages))
    }

    @Test fun zeroAndJunkIdsAreDropped() {
        val plan = OfflineFix.plan(setOf("0", "x", " 55 "), setOf("0"), listOf(55L to 0, 66L to 0))
        assertEquals(setOf(55L), plan.keepMessages)
        assertTrue(plan.keepFiles.isEmpty())
        assertEquals(listOf(66L), plan.unmarked)
        assertFalse(OfflineFix.isOffline(0L, setOf(0L)))
    }

    @Test fun onlySaveOfflineMarksAFileOffline() {
        // v2.9.33 (Kanha: "Save offline … Telegram jaisa"): the app keeps a file on the phone only when the person asks for
        // Save offline; that one call (DriveRepository.saveOffline) is the only place that marks a file. "Save to Gallery" is separate.
        val callers = allKt().filter { f -> Regex("(?<!un)markPermanentDownload\\(").containsMatchIn(f.readText()) }.map { it.name }.filter { it != "Prefs.kt" }.toSet()
        assertEquals(setOf("DriveRepository.kt"), callers)
        val repo = File(src(), "data/DriveRepository.kt").readText()
        val i = repo.indexOf("suspend fun saveOffline(")
        val end = repo.indexOf("suspend fun removeOfflineCopy(", i)
        assertTrue(i > 0 && end > i)
        val save = repo.substring(i, end)
        val intent = save.indexOf("markPermanentDownload(")
        val persist = save.indexOf("offlineCopies.persist(")
        val ready = save.indexOf("markOfflineReady(")
        assertTrue("save records intent before durable copy", intent >= 0 && persist > intent)
        assertTrue("only a persisted copy is advertised ready", ready > persist)
    }

    @Test fun deletesInTelegramOnlyFromDeletePermanently() {
        // DeleteMessages: replacing the app's own index file, a half-sent upload the user cancelled, and (v2.9.8, Kanha's
        // explicit ask) "Delete permanently" behind its red confirm — nothing else.
        val hits = allKt().flatMap { f -> f.readLines().mapIndexedNotNull { n, l -> if (l.contains("TdApi.DeleteMessages(")) "${f.name}:${n + 1}" else null } }
        assertEquals(hits.toString(), 3, hits.size)
        assertTrue(hits.all { it.startsWith("DriveRepository.kt:") })
        val repo = File(src(), "data/DriveRepository.kt").readText()
        val i = repo.indexOf("suspend fun deletePermanently(")
        assertTrue(i > 0)
        assertTrue(repo.indexOf("TdApi.DeleteMessages(chat, ids.toLongArray(), true)") > i)
        val vm = File(src(), "ui/DriveViewModel.kt").readText()
        assertTrue(vm.contains("repo.deletePermanently("))
        // Move to Bin stays a soft delete
        assertTrue(vm.contains("bin.add("))
        val screen = File(src(), "ui/DriveScreen.kt").readText()
        assertTrue(screen.contains("DeleteChoiceDialog("))
        assertTrue(File(src(), "ui/FolderLook.kt").readText().contains("PermanentDeleteConfirm"))
    }

    @Test fun removeFromOfflineIsInTheSheetAndStrings() {
        val screen = File(src(), "ui/DriveScreen.kt").readText()
        assertTrue(screen.contains("\"Offline se hatao\""))
        assertTrue(screen.contains("\"ऑफ़लाइन से हटाएँ\""))
        assertTrue(screen.contains("OfflineDeleteDialog("))
        val vm = File(src(), "ui/DriveViewModel.kt").readText()
        assertTrue(vm.contains("Offline se hata diya, file Drive me safe hai"))
    }
}
