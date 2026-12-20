package com.ghostsensei.drive

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.9.49 (Shakti: "English chun karu to proper English aaye"): the ENGLISH slot of every tr()/Text()/Topic()
 * string in the app source must be real English - Hinglish belongs to the Hinglish slot only. This scans the
 * source tree so a future Hinglish leak into English mode fails the build.
 */
class LanguageHygieneTest {

    /** Distinctive Hinglish words (multi-char, never ordinary English) that must not appear in English slots. */
    private val hinglish = setOf(
        "karo", "karna", "karke", "karega", "nahi", "hain", "wapas", "chuno", "samjho", "dabao", "badlo",
        "lagao", "dobara", "pehle", "abhi", "hoga", "hogi", "sakte", "sakta", "dikhe", "dikhega", "kholo",
        "upar", "neeche", "wala", "wali", "wale", "teri", "tera", "tere", "mera", "mere", "apna", "apne",
        "apni", "rakho", "dikhao", "banao", "hatao", "gaya", "gayegi", "jaata", "aata", "liye", "mein",
        "bhi", "sirf", "agar", "toh", "phir", "aur", "jab", "kab", "kaise", "kitna", "kitni", "bahut",
        "zyada", "woh", "yeh", "isme", "usme", "raha", "rahe", "rahi", "chahiye", "padega", "milega",
        "socho", "batao", "daalo", "nikalo", "jodo", "chalu", "deta", "deti", "leta", "leti", "jaaye",
        "aaye", "jaao", "dekho", "suno", "bolo", "rakha", "rakhi", "hua", "hui", "jaana", "aana", "dena",
        "lena", "rakhna", "khulna", "theek", "galat", "naya", "nayi", "purana", "chhota", "khatam", "shuru",
        "poora", "jaldi", "dheere", "accha", "achha", "yaar", "haan", "nahin", "samjhe", "bhej", "jayega",
    )

    private val wordRe = Regex("[A-Za-z']+")
    private val trFirstArg = Regex("\\btr\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val textLiteral = Regex("\\bText\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val topicEnglish = Regex("\\bTopic\\(\\s*\"[^\"]*\",\\s*listOf\\([^)]*\\),\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    private fun leaks(label: String, file: File, s: String): List<String> =
        wordRe.findAll(s.lowercase()).map { it.value }.filter { it in hinglish }
            .map { "$label ${file.name}: \"$s\" contains \"$it\"" }.toList()

    @Test fun englishSlotsAreRealEnglish() {
        val root = File("src/main/java")
        assertTrue("test must run from the app module dir", root.isDirectory)
        val problems = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            val src = f.readText()
            trFirstArg.findAll(src).forEach { problems += leaks("tr-en", f, it.groupValues[1]) }
            textLiteral.findAll(src).forEach { problems += leaks("text", f, it.groupValues[1]) }
            topicEnglish.findAll(src).forEach { problems += leaks("topic-en", f, it.groupValues[1]) }
        }
        assertTrue("Hinglish leaked into English-mode strings:\n" + problems.joinToString("\n"), problems.isEmpty())
    }
}
