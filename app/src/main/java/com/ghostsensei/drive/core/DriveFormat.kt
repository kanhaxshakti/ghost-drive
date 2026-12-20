package com.ghostsensei.drive.core

import java.security.MessageDigest
import java.util.Locale

/** Telegram Bot API limits: upload <= 50 MB, getFile download <= 20 MB. 19 MiB stays under both. */
const val DEFAULT_CHUNK_SIZE: Int = 19 * 1024 * 1024

fun sha256Hex(bytes: ByteArray, len: Int = bytes.size): String {
    val md = MessageDigest.getInstance("SHA-256")
    md.update(bytes, 0, len)
    return md.digest().toHex()
}

fun ByteArray.toHex(): String {
    val sb = StringBuilder(size * 2)
    for (b in this) {
        val v = b.toInt() and 0xff
        sb.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
    }
    return sb.toString()
}

private val HEX = "0123456789abcdef".toCharArray()

/** Number of chunks a file of [size] bytes is split into (0 for an empty file). */
fun chunkCount(size: Long, chunkSize: Int = DEFAULT_CHUNK_SIZE): Int {
    require(chunkSize > 0)
    if (size <= 0) return 0
    return ((size + chunkSize - 1) / chunkSize).toInt()
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB", "PB")
    var v = bytes.toDouble() / 1024.0
    var i = 0
    while (v >= 1024 && i < units.size - 1) {
        v /= 1024.0; i++
    }
    return if (v >= 100) String.format(Locale.US, "%.0f %s", v, units[i])
    else String.format(Locale.US, "%.1f %s", v, units[i])
}

/** Removes characters that are illegal in file names on Android/most file systems. */
fun sanitizeFileName(name: String): String {
    val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().trim('.')
    return cleaned.ifBlank { "file" }.take(180)
}

/** "photo.jpg" taken -> "photo (1).jpg", "photo (2).jpg" ... */
fun uniqueName(wanted: String, taken: Set<String>): String {
    if (wanted !in taken) return wanted
    val dot = wanted.lastIndexOf('.')
    val base = if (dot > 0) wanted.substring(0, dot) else wanted
    val ext = if (dot > 0) wanted.substring(dot) else ""
    var n = 1
    while (true) {
        val candidate = "$base ($n)$ext"
        if (candidate !in taken) return candidate
        n++
    }
}

fun extensionOf(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot in 1 until name.length - 1) name.substring(dot + 1).lowercase(Locale.ROOT) else ""
}

enum class FileKind { IMAGE, VIDEO, AUDIO, PDF, DOC, SHEET, SLIDES, ARCHIVE, APK, TEXT, CODE, OTHER }

fun kindOf(mime: String, name: String): FileKind {
    val m = mime.lowercase(Locale.ROOT)
    val ext = extensionOf(name)
    return when {
        m.startsWith("image/") -> FileKind.IMAGE
        m.startsWith("video/") -> FileKind.VIDEO
        m.startsWith("audio/") -> FileKind.AUDIO
        m == "application/pdf" || ext == "pdf" -> FileKind.PDF
        ext == "apk" || m == "application/vnd.android.package-archive" -> FileKind.APK
        ext in setOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2") -> FileKind.ARCHIVE
        ext in setOf("xls", "xlsx", "csv", "ods") -> FileKind.SHEET
        ext in setOf("ppt", "pptx", "odp", "key") -> FileKind.SLIDES
        ext in setOf("doc", "docx", "odt", "rtf") -> FileKind.DOC
        ext in setOf("kt", "java", "py", "js", "ts", "html", "css", "json", "xml", "c", "cpp", "sh") -> FileKind.CODE
        m.startsWith("text/") || ext in setOf("txt", "md", "log", "srt") -> FileKind.TEXT
        else -> FileKind.OTHER
    }
}
