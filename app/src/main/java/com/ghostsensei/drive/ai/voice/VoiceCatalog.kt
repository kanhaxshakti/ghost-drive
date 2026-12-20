package com.ghostsensei.drive.ai.voice

import java.io.File
import java.security.MessageDigest

/** Fixed, audited release. Names are app aliases for presets, not real people's voices. */
object VoiceCatalog {
    const val URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2"
    const val SHA256 = "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427"
    const val BYTES = 128_774_318L
    const val EXPANDED = 145_316_356L
    const val VERSION = "supertonic3-int8-2026-05-11"
    const val LICENSE_VERSION = "supertonic3-openrail-m-2026-11-22"
    const val LICENSE_URL = "https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE"
    data class Preset(val id: Int, val name: String, val code: String, val gender: String)
    val presets = listOf(
        Preset(0, "Asha", "F1", "Female"), Preset(1, "Tara", "F2", "Female"),
        Preset(2, "Mira", "F3", "Female"), Preset(3, "Diya", "F4", "Female"),
        Preset(4, "Noor", "F5", "Female"), Preset(5, "Arjun", "M1", "Male"),
        Preset(6, "Kabir", "M2", "Male"), Preset(7, "Dev", "M3", "Male"),
        Preset(8, "Neel", "M4", "Male"), Preset(9, "Veer", "M5", "Male"),
    )
    val languages = linkedMapOf(
        "en" to "English", "hi" to "Hindi", "ar" to "Arabic", "bg" to "Bulgarian",
        "hr" to "Croatian", "cs" to "Czech", "da" to "Danish", "nl" to "Dutch",
        "et" to "Estonian", "fi" to "Finnish", "fr" to "French", "de" to "German",
        "el" to "Greek", "hu" to "Hungarian", "id" to "Indonesian", "it" to "Italian",
        "ja" to "Japanese", "ko" to "Korean", "lv" to "Latvian", "lt" to "Lithuanian",
        "pl" to "Polish", "pt" to "Portuguese", "ro" to "Romanian", "ru" to "Russian",
        "sk" to "Slovak", "sl" to "Slovenian", "es" to "Spanish", "sv" to "Swedish",
        "tr" to "Turkish", "uk" to "Ukrainian", "vi" to "Vietnamese",
    )
    /** Null means unsupported, never silently pronounce another language instead. */
    fun language(tag: String): String? = tag.substringBefore('-').lowercase().takeIf { it in languages }
    fun preview(lang: String) = if (lang == "hi") "नमस्ते। यह घोस्ट ड्राइव की मशीन से बनी आवाज़ का नमूना है।" else "Hello. This is a sample of Ghost Drive's machine-generated voice."
    fun enoughSpace(available: Long, partial: Long): Boolean = available >=
        (BYTES - partial.coerceIn(0, BYTES)) + EXPANDED + 32L * 1024 * 1024
    /** Canonical per-file fingerprint of the installed model folder: every member's name, exact length
     *  and mtime, sorted by name (pure, tested). A change to ANY member changes the fingerprint, unlike a
     *  total-size/newest-mtime aggregate, which misses same-size edits to a non-newest file. */
    fun fingerprint(entries: List<Triple<String, Long, Long>>): String =
        entries.sortedBy { it.first }.joinToString("\n") { (name, length, mtime) -> "$name=$length=$mtime" }
    /** True when a remembered fingerprint still describes the folder, so startup can skip re-hashing
     *  145 MB (pure, tested). Any mismatch falls back to full SHA-256 verification. */
    fun markerCurrent(saved: String, current: String): Boolean = saved.isNotEmpty() && saved == current
    fun hash(file: File, checkpoint: () -> Unit = {}, progress: (Long) -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            var bytes = 0L
            while (true) { checkpoint(); val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n); bytes += n; progress(bytes) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
