package com.ghostsensei.drive.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Explicit offline copies live outside both TDLib's optimizer and Android's disposable cache. */
class OfflineCopies(private val root: File) {
    fun file(messageId: Long): File = File(root, "$messageId.bin")

    fun ready(messageId: Long, expectedBytes: Long): File? {
        if (messageId == 0L || expectedBytes < 0L) return null
        return file(messageId).takeIf { it.isFile && it.canRead() && it.length() == expectedBytes }
    }

    /** A partial copy never replaces the previous good copy. checkActive also makes disk copying cancellable. */
    fun persist(messageId: Long, source: File, expectedBytes: Long, checkActive: () -> Unit = {}): File {
        require(messageId != 0L)
        if (!source.isFile || !source.canRead() || expectedBytes < 0 || source.length() != expectedBytes)
            throw IOException("Offline source is incomplete or unavailable")
        checkActive()
        if (!root.exists() && !root.mkdirs()) throw IOException("Cannot create offline storage")
        if (root.usableSpace < expectedBytes) throw IOException("Not enough space for offline copy")
        val tmp = File.createTempFile("offline-$messageId-", ".part", root)
        try {
            source.inputStream().use { input -> FileOutputStream(tmp).use { output ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    checkActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                }
                output.fd.sync()
            } }
            checkActive()
            if (tmp.length() != expectedBytes) throw IOException("Offline copy verification failed")
            if (!tmp.renameTo(file(messageId))) throw IOException("Cannot finish offline copy")
            return file(messageId)
        } finally { tmp.delete() }
    }

    fun remove(messageId: Long) {
        val f = file(messageId)
        if (f.exists() && !f.delete()) throw IOException("Cannot remove local offline copy")
    }
}
