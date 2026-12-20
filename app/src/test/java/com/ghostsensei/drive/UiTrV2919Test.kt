package com.ghostsensei.drive

import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.UiTr
import com.ghostsensei.drive.data.UiLocale
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v2.9.19 — translations of the inline tr() texts for the 31 languages beyond Hinglish / English / Hindi.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiTrV2919Test {
    private val dir = listOf(File("src/main/assets/i18n"), File("app/src/main/assets/i18n")).first { it.isDirectory }
    private val placeholder = Regex("""\{\d+\}""")

    @After fun backToEnglish() { runCatching { Graph.prefs.chooseLanguage(UiLocale.ENGLISH) } }

    private fun use(l: UiLocale) {
        ApplicationProvider.getApplicationContext<android.app.Application>()
        Graph.prefs.chooseLanguage(l)
    }

    @Test fun everyNonInlineLanguageHasATable() {
        val inline = setOf(UiLocale.HINGLISH, UiLocale.ENGLISH, UiLocale.HINDI)
        val need = UiLocale.entries.filter { it !in inline }
        assertEquals(31, need.size)
        need.forEach { l -> assertTrue("i18n/${l.tag}.json", File(dir, "${l.tag}.json").isFile) }
    }

    @Test fun tablesKeepPlaceholdersAndAreComplete() {
        val en = JSONObject(File(dir, "es.json").readText()).getJSONObject("s").keys().asSequence().toSet()
        dir.listFiles()!!.filter { it.name.endsWith(".json") }.forEach { f ->
            val root = JSONObject(f.readText())
            val s = root.getJSONObject("s")
            assertEquals("${f.name} same key count", en.size, s.length())
            s.keys().forEach { k -> assertTrue("${f.name}: $k", s.getString(k).isNotBlank()) }
            val t = root.getJSONArray("t")
            for (i in 0 until t.length()) {
                val p = t.getJSONArray(i)
                assertEquals("${f.name}: ${p.getString(0)}", placeholder.findAll(p.getString(0)).map { it.value }.sorted().toList(),
                    placeholder.findAll(p.getString(1)).map { it.value }.sorted().toList())
            }
        }
    }

    @Test fun spanishShowsSpanish() {
        use(UiLocale.SPANISH)
        val cancel = tr("Cancel", "Cancel", "रद्द करें")
        assertNotEquals("Cancel", cancel)
        assertEquals(cancel, UiTr.of("Cancel"))
    }

    @Test fun templatesFillTheChangingParts() {
        use(UiLocale.GERMAN)
        val out = tr("Delete 7 files?", "", "")
        // either a table template matched (number kept) or the text stayed as it was — never a lost number
        assertTrue(out, out.contains("7"))
        val c = UiTr.compile("{0} of {1} folders done", "{1} / {0} OK")!!
        val m = c.regex.matchEntire("3 of 9 folders done")!!
        assertEquals(listOf("3", "9"), m.groupValues.drop(1))
    }

    @Test fun hinglishEnglishHindiUnchanged() {
        use(UiLocale.ENGLISH); assertEquals("Cancel", tr("Cancel", "Cancel karo", "रद्द करें"))
        use(UiLocale.HINGLISH); assertEquals("Cancel karo", tr("Cancel", "Cancel karo", "रद्द करें"))
        use(UiLocale.HINDI); assertEquals("रद्द करें", tr("Cancel", "Cancel karo", "रद्द करें"))
    }

    @Test fun unknownTextStaysEnglish() {
        use(UiLocale.JAPANESE)
        assertEquals("zzq not a real app text 123", tr("zzq not a real app text 123", "x", "y"))
    }
}
