package com.ghostsensei.drive

import com.ghostsensei.drive.data.OfflineCopies
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class OfflineCopiesTest {
    private fun scenario(run: (java.io.File, OfflineCopies) -> Unit) {
        val dir = Files.createTempDirectory("offline-test").toFile()
        try { run(dir, OfflineCopies(java.io.File(dir, "durable"))) } finally { dir.deleteRecursively() }
    }
    @Test fun pendingAndWrongLengthAreNotReady() = scenario { dir, copies ->
        assertNull(copies.ready(1, 3))
        copies.file(1).parentFile!!.mkdirs()
        copies.file(1).writeBytes(byteArrayOf(1))
        assertNull(copies.ready(1, 3))
        assertNull(copies.ready(1, -1))
        assertNull(copies.ready(0, 0))
    }
    @Test fun completedCopySurvivesSourceCacheDeletionAndRestart() = scenario { dir, copies ->
        val source = java.io.File(dir, "cache").apply { writeBytes(ByteArray(1000) { (it % 251).toByte() }) }
        val saved = copies.persist(7, source, 1000)
        val bytes = source.readBytes()
        source.delete()
        val reopened = OfflineCopies(java.io.File(dir, "durable"))
        assertArrayEquals(bytes, reopened.ready(7, 1000)!!.readBytes())
        assertEquals(saved, reopened.file(7))
    }
    @Test fun cancelledCopyNeverBecomesReadyAndCleansTemporaryFile() = scenario { dir, copies ->
        val source = java.io.File(dir, "source").apply { writeBytes(ByteArray(700000)) }
        var checks = 0
        try { copies.persist(8, source, source.length()) { if (++checks >= 3) throw java.util.concurrent.CancellationException() }; fail() }
        catch (_: java.util.concurrent.CancellationException) { }
        assertNull(copies.ready(8, source.length()))
        assertTrue(copies.file(8).parentFile!!.listFiles()!!.isEmpty())
    }
    @Test fun failedReplacementRetainsPreviousGoodCopy() = scenario { dir, copies ->
        val source = java.io.File(dir, "source").apply { writeText("good") }
        copies.persist(9, source, 4)
        source.writeText("broken")
        try { copies.persist(9, source, 99); fail() } catch (_: java.io.IOException) { }
        assertEquals("good", copies.ready(9, 4)!!.readText())
    }
    @Test fun sameLengthReplacementNeverReusesUnrelatedOldBytes() = scenario { dir, copies ->
        val source = java.io.File(dir, "source").apply { writeText("old!") }
        copies.persist(12, source, 4)
        source.writeText("new!")
        assertEquals("new!", copies.persist(12, source, 4).readText())
    }
    @Test fun sessionNamespacesDoNotShareMessageIds() = scenario { dir, old ->
        val source = java.io.File(dir, "source").apply { writeText("old!") }
        old.persist(13, source, 4)
        val next = OfflineCopies(java.io.File(dir, "next-session"))
        assertNull(next.ready(13, 4))
        source.writeText("new!")
        next.persist(13, source, 4)
        assertEquals("old!", old.ready(13, 4)!!.readText())
        assertEquals("new!", next.ready(13, 4)!!.readText())
    }
    @Test fun removalTouchesOnlySelectedLocalCopyNotSource() = scenario { dir, copies ->
        val source = java.io.File(dir, "cloud-cache").apply { writeText("safe") }
        copies.persist(10, source, 4)
        copies.persist(11, source, 4)
        copies.remove(10)
        assertNull(copies.ready(10, 4))
        assertNotNull(copies.ready(11, 4))
        assertEquals("safe", source.readText())
    }
}
