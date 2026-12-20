package com.ghostsensei.drive.player

import java.io.IOException
import java.io.RandomAccessFile

/**
 * Reads only a range already confirmed contiguous by FileStreamGateway.availableFrom.
 * File length is NOT an availability check: a TDLib partial file can contain sparse holes.
 * A fresh descriptor per chunk avoids stale handles when TDLib replaces or removes its cache file.
 */
object LocalRangeRead {
    fun readConfirmed(path: String?, offset: Long, count: Int): ByteArray? {
        if (path.isNullOrBlank() || offset < 0 || count <= 0) return null
        return try {
            RandomAccessFile(path, "r").use { file ->
                if (offset > file.length() || count.toLong() > file.length() - offset) return null
                val bytes = ByteArray(count)
                file.seek(offset)
                file.readFully(bytes)
                bytes
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}
