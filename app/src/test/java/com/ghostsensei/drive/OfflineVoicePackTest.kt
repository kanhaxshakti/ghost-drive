package com.ghostsensei.drive

import com.ghostsensei.drive.ai.voice.*
import com.ghostsensei.drive.ai.ui.VoiceOutput
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException

class OfflineVoicePackTest {
    private fun temp() = Files.createTempDirectory("voice-test").toFile()
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    @Test fun catalogHasExactTenUniquePresetIdsAndFiveOfEachGender() {
        assertEquals((0..9).toList(), VoiceCatalog.presets.map { it.id })
        assertEquals((1..5).map { "F$it" } + (1..5).map { "M$it" }, VoiceCatalog.presets.map { it.code })
        assertEquals(10, VoiceCatalog.presets.map { it.name }.toSet().size)
        assertEquals(5, VoiceCatalog.presets.count { it.gender == "Female" })
        assertEquals(5, VoiceCatalog.presets.count { it.gender == "Male" })
    }
    @Test fun languagesAreExplicitNotAnAllLanguagesPromise() {
        assertEquals(31, VoiceCatalog.languages.size)
        assertEquals("hi", VoiceCatalog.language("hi-Latn")); assertEquals("en", VoiceCatalog.language("en-IN"))
        assertEquals("ja", VoiceCatalog.language("ja-JP")); assertNull(VoiceCatalog.language("or-IN"))
        assertNull(VoiceCatalog.language("")); assertNull(VoiceCatalog.language("bn"))
    }
    @Test fun storageAccountsForBothArchiveAndExpandedModelAndSafetyMargin() {
        val need = VoiceCatalog.BYTES + VoiceCatalog.EXPANDED + 32L * 1024 * 1024
        assertTrue(VoiceCatalog.enoughSpace(need, 0)); assertFalse(VoiceCatalog.enoughSpace(need - 1, 0))
        assertTrue(VoiceCatalog.enoughSpace(need - 100, 100)); assertFalse(VoiceCatalog.enoughSpace(0, Long.MAX_VALUE))
        assertFalse(VoiceCatalog.enoughSpace(need - 1, -100))
    }
    @Test fun exactRuntimeManifestAndHashing() {
        assertEquals(7, VoiceFiles.entries.size)
        assertTrue(VoiceFiles.entries.values.all { it.sha256.matches(Regex("[a-f0-9]{64}")) && it.bytes > 0 })
        val f = File(temp(), "data").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", VoiceCatalog.hash(f))
        assertFalse(VoicePackIO.verify(f.parentFile))
    }
    private fun download(body: String, code: Int = 200, range: String? = null, initial: String = "", total: Long = 6,
                         check: (File, MockWebServer) -> Unit) {
        MockWebServer().use { server ->
            val response = MockResponse().setResponseCode(code).setBody(body)
            range?.let { response.setHeader("Content-Range", it) }
            server.enqueue(response); server.start()
            val f = File(temp(), "download.part").apply { writeText(initial) }
            VoicePackIO.download(OkHttpClient(), server.url("/model").toString(), f, total, {}, {}, {})
            check(f, server)
        }
    }
    @Test fun freshDownloadUsesIdentityAndExactLength() = download("abcdef") { f, server ->
        assertEquals("abcdef", f.readText()); val req = server.takeRequest()
        assertEquals("identity", req.getHeader("Accept-Encoding")); assertNull(req.getHeader("Range"))
    }
    @Test fun validRangeResumesWithoutDuplicatingBytes() = download("def", 206, "bytes 3-5/6", "abc") { f, server ->
        assertEquals("abcdef", f.readText()); assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
    }
    @Test fun ignoredRangeRestartsInsteadOfAppendingFullFile() = download("abcdef", initial = "abc") { f, _ -> assertEquals("abcdef", f.readText()) }
    @Test fun wrongResumeOffsetIsRejectedBeforeWriting() {
        try { download("def", 206, "bytes 0-2/6", "abc") { _, _ -> fail() }; fail() } catch (_: java.io.IOException) {}
    }
    @Test fun wrongResumeTotalIsRejected() {
        try { download("def", 206, "bytes 3-5/9", "abc") { _, _ -> fail() }; fail() } catch (_: java.io.IOException) {}
    }
    @Test fun shortOrOversizeServerLengthIsRejected() {
        for (body in listOf("abc", "abcdefg")) try { download(body) { _, _ -> fail() }; fail() } catch (_: java.io.IOException) {}
    }
    @Test fun httpFailureIsNotAnInstalledModel() {
        try { download("denied", 403) { _, _ -> fail() }; fail() } catch (_: java.io.IOException) {}
    }
    @Test fun completePartialDoesNotStartANewDownload() {
        val f = File(temp(), "part").apply { writeText("abcdef") }
        VoicePackIO.download(OkHttpClient(), "https://invalid.invalid", f, 6, {}, { fail() }, {})
        assertEquals("abcdef", f.readText())
    }
    @Test fun cancellationKeepsAResumablePartial() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdef")); server.start()
            val f = File(temp(), "part")
            try { VoicePackIO.download(OkHttpClient(), server.url("/model").toString(), f, 6,
                { throw CancellationException() }, {}, {}); fail() } catch (_: CancellationException) {}
            assertEquals(0L, f.length())
        }
    }
    private fun archive(entries: List<Pair<String, String>>): File {
        val archive = File(temp(), "test.tar.bz2")
        TarArchiveOutputStream(BZip2CompressorOutputStream(archive.outputStream())).use { tar ->
            entries.forEach { (name, data) ->
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = data.toByteArray().size.toLong() })
                tar.write(data.toByteArray()); tar.closeArchiveEntry()
            }
        }; return archive
    }
    @Test fun extractionVerifiesEachMemberAndUsesOnlyTheAllowlist() {
        val a = archive(listOf("root/voice.bin" to "test", "root/README.md" to "not executable"))
        val d = File(temp(), "staging")
        VoicePackIO.extract(a, d, mapOf("voice.bin" to VoiceFiles.Entry(4, hash("test".toByteArray()))))
        assertEquals("test", File(d, "voice.bin").readText()); assertFalse(File(d, "README.md").exists())
    }
    @Test fun extractionRejectsTraversal() {
        try { VoicePackIO.extract(archive(listOf("../voice.bin" to "test")), File(temp(), "staging")); fail() } catch (_: IllegalStateException) {}
    }
    @Test fun extractionRejectsDuplicateRuntimeMembers() {
        val a = archive(listOf("root/voice.bin" to "test", "other/voice.bin" to "test"))
        try { VoicePackIO.extract(a, File(temp(), "staging"), mapOf("voice.bin" to VoiceFiles.Entry(4, hash("test".toByteArray())))); fail() } catch (_: IllegalStateException) {}
    }
    @Test fun extractionRejectsCorruptRuntimeMember() {
        try { VoicePackIO.extract(archive(listOf("root/voice.bin" to "test")), File(temp(), "staging"),
            mapOf("voice.bin" to VoiceFiles.Entry(4, "0".repeat(64)))); fail() } catch (_: IllegalStateException) {}
    }
    @Test fun extractionRejectsMissingRuntimeMember() {
        try { VoicePackIO.extract(archive(listOf("root/README" to "test")), File(temp(), "staging")); fail() } catch (_: IllegalStateException) {}
    }
    @Test fun fingerprintIsOrderIndependentAndDetectsAnySingleMemberChange() {
        val a = VoiceCatalog.fingerprint(listOf(Triple("a.bin", 5L, 100L), Triple("b.bin", 7L, 50L)))
        val same = VoiceCatalog.fingerprint(listOf(Triple("b.bin", 7L, 50L), Triple("a.bin", 5L, 100L)))
        assertEquals(a, same)
        // Same total size and same newest mtime as `a`, but one non-newest member changed: an aggregate
        // marker would miss this; the per-file fingerprint must not.
        assertNotEquals(a, VoiceCatalog.fingerprint(listOf(Triple("a.bin", 5L, 90L), Triple("b.bin", 7L, 60L))))
        assertNotEquals(a, VoiceCatalog.fingerprint(listOf(Triple("a.bin", 4L, 100L), Triple("b.bin", 8L, 50L))))
        assertNotEquals(a, VoiceCatalog.fingerprint(listOf(Triple("a.bin", 5L, 100L))))
    }
    @Test fun markerCurrentRequiresNonEmptyExactFingerprint() {
        assertTrue(VoiceCatalog.markerCurrent("a.bin=5=100", "a.bin=5=100"))
        assertFalse(VoiceCatalog.markerCurrent("", ""))
        assertFalse(VoiceCatalog.markerCurrent("", "a.bin=5=100"))
        assertFalse(VoiceCatalog.markerCurrent("a.bin=5=100", "a.bin=5=101"))
    }
    @Test fun speechChunkingKeepsAllTextWithinSmallMemoryBound() {
        val text = "Hello there. ".repeat(500)
        val chunks = VoiceOutput.chunks(text, 400)
        assertTrue(chunks.all { it.length <= 401 }); assertTrue(chunks.size > 1)
        assertEquals(text.trim().replace(" ", ""), chunks.joinToString("").replace(" ", ""))
    }
}
