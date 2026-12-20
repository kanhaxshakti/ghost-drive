package com.ghostsensei.drive.ai.voice

import java.io.File
import java.io.IOException
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/** No model becomes usable before archive AND extracted-member integrity checks pass. */
object VoicePackIO {
    fun download(client: OkHttpClient, url: String, part: File, total: Long,
                 checkpoint: () -> Unit, onCall: (Call) -> Unit, progress: (Long) -> Unit) {
        if (part.length() > total) part.delete()
        val offset = part.length()
        if (offset == total) return
        val req = Request.Builder().url(url).header("Accept-Encoding", "identity")
        if (offset > 0) req.header("Range", "bytes=$offset-")
        val call = client.newCall(req.build()); onCall(call)
        call.execute().use { response ->
            val append = response.code == 206 && offset > 0
            if (response.code != 200 && !append) throw IOException("Download failed (HTTP ${response.code}). Retry to resume.")
            if (append) {
                val range = response.header("Content-Range").orEmpty()
                val match = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(range)
                if (match == null || match.groupValues[1].toLongOrNull() != offset ||
                    match.groupValues[2].toLongOrNull() != total - 1 || match.groupValues[3].toLongOrNull() != total)
                    throw IOException("The server returned an invalid resume range. Nothing was appended.")
            }
            val body = response.body ?: throw IOException("Empty download response.")
            val start = if (append) offset else 0L
            if (body.contentLength() >= 0 && body.contentLength() != total - start)
                throw IOException("Unexpected download size. Nothing was saved.")
            var count = start
            body.byteStream().use { input ->
                java.io.FileOutputStream(part, append).buffered().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        checkpoint(); val n = input.read(buf); if (n < 0) break
                        if (count + n > total) throw IOException("Download exceeds the expected size.")
                        output.write(buf, 0, n); count += n; progress(count)
                    }
                }
            }
            if (count != total) throw IOException("Download interrupted. Retry to resume.")
        }
    }

    fun extract(archive: File, staging: File, expected: Map<String, VoiceFiles.Entry> = VoiceFiles.entries,
                checkpoint: () -> Unit = {}, progress: (String, Long, Long, Int) -> Unit = { _, _, _, _ -> }) {
        staging.deleteRecursively(); check(staging.mkdirs()) { "Cannot create voice installation folder." }
        val found = mutableSetOf<String>()
        var entries = 0
        TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
            while (true) {
                checkpoint()
                val entry = tar.nextTarEntry ?: break
                check(++entries <= 32) { "Unexpected archive contents." }
                check(!entry.isSymbolicLink && !entry.isLink) { "Archive links are not allowed." }
                check(!entry.name.startsWith('/') && entry.name.split('/').none { it == ".." }) { "Invalid archive path." }
                if (entry.isDirectory) continue
                val name = entry.name.substringAfterLast('/')
                val spec = expected[name] ?: continue
                check(entry.isFile && entry.size == spec.bytes && found.add(name)) { "Unexpected voice file: $name" }
                val file = File(staging, name)
                progress("Extracting $name", 0, spec.bytes, found.size - 1)
                file.outputStream().buffered().use { output ->
                    var copied = 0L; val buf = ByteArray(64 * 1024)
                    while (true) {
                        checkpoint(); val n = tar.read(buf); if (n < 0) break
                        copied += n; check(copied <= spec.bytes) { "Voice file is too large." }; output.write(buf, 0, n)
                        progress("Extracting $name", copied, spec.bytes, found.size - 1)
                    }
                    check(copied == spec.bytes) { "Incomplete voice file." }
                }
                progress("Checking $name", 0, spec.bytes, found.size - 1)
                check(VoiceCatalog.hash(file, checkpoint) { done -> progress("Checking $name", done, spec.bytes, found.size - 1) } == spec.sha256) { "Voice file integrity check failed." }
                progress("Checked $name", spec.bytes, spec.bytes, found.size)
            }
        }
        check(found == expected.keys) { "Voice archive is missing required files." }
    }

    fun verify(dir: File, checkpoint: () -> Unit = {}): Boolean = VoiceFiles.entries.all { (name, spec) ->
        val f = File(dir, name)
        f.isFile && f.length() == spec.bytes && VoiceCatalog.hash(f, checkpoint) == spec.sha256
    }
}
