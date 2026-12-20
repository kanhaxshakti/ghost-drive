package com.ghostsensei.drive

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The three app languages resolve to their own string folders (incl. the b+hi+Latn Hinglish folder). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocaleResourcesTest {
    private fun s() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.login_continue)

    @Test @Config(qualifiers = "b+hi+Latn") fun hinglish() = assertEquals("Aage badho (Continue)", s())
    @Test @Config(qualifiers = "en") fun english() = assertEquals("Continue", s())
    @Test @Config(qualifiers = "hi") fun hindi() = assertEquals("आगे बढ़ें", s())

    // ---- v2.9.17 International languages: each folder resolves to its own translation
    private fun files() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.storage_files_sub, 7)
    private fun translated() { val c = s(); org.junit.Assert.assertNotEquals("Continue", c); org.junit.Assert.assertNotEquals("Aage badho (Continue)", c); org.junit.Assert.assertTrue(files().let { it.contains("7") || it.contains("٧") || it.contains("۷") }) }   // Arabic/Persian show their own digits
    @Test @Config(qualifiers = "es") fun spanish() = translated()
    @Test @Config(qualifiers = "pt-rBR") fun portugueseBrazil() = translated()
    @Test @Config(qualifiers = "pt-rPT") fun portuguesePortugalFallsBackToPt() = translated()
    @Test @Config(qualifiers = "ar") fun arabic() = translated()
    @Test @Config(qualifiers = "in") fun indonesian() = translated()
    @Test @Config(qualifiers = "fr") fun french() = translated()
    @Test @Config(qualifiers = "de") fun german() = translated()
    @Test @Config(qualifiers = "ru") fun russian() = translated()
    @Test @Config(qualifiers = "tr") fun turkish() = translated()
    @Test @Config(qualifiers = "vi") fun vietnamese() = translated()
    @Test @Config(qualifiers = "ja") fun japanese() = translated()
    @Test @Config(qualifiers = "ko") fun korean() = translated()
    @Test @Config(qualifiers = "zh-rCN") fun chineseSimplified() = translated()
    @Test @Config(qualifiers = "b+zh+Hans") fun chineseHans() = translated()
    @Test @Config(qualifiers = "b+fil") fun filipino() = translated()
    @Test @Config(qualifiers = "tl") fun tagalog() = translated()
    @Test @Config(qualifiers = "th") fun thai() = translated()
    @Test @Config(qualifiers = "fa") fun persian() = translated()
    @Test @Config(qualifiers = "it") fun italian() = translated()

    /** v2.9.17: every international folder has EVERY translatable key of values/strings.xml, same format args, no forbidden words. */
    @Test fun internationalFoldersAreComplete() {
        val res = listOf(java.io.File("src/main/res"), java.io.File("app/src/main/res")).first { it.isDirectory }
        val stringRe = Regex("<string name=\"([^\"]+)\"([^>]*)>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        val argRe = Regex("%(\\d+\\$)?[sdf]")
        val base = stringRe.findAll(java.io.File(res, "values/strings.xml").readText()).filter { !it.groupValues[2].contains("translatable=\"false\"") }
            .associate { it.groupValues[1] to it.groupValues[3] }
        val folders = listOf("es", "pt-rBR", "pt", "ar", "in", "fr", "de", "ru", "tr", "vi", "ja", "ko", "zh-rCN", "b+zh+Hans", "b+fil", "tl", "th", "fa", "it")
        folders.forEach { f ->
            val file = java.io.File(res, "values-$f/strings.xml")
            org.junit.Assert.assertTrue("missing $file", file.isFile)
            javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val tr = stringRe.findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[3] }
            base.forEach { (k, v) ->
                org.junit.Assert.assertTrue("values-$f misses $k", tr.containsKey(k))
                assertEquals("values-$f/$k format args", argRe.findAll(v).map { it.value }.sorted().toList(), argRe.findAll(tr.getValue(k)).map { it.value }.sorted().toList())
            }
            tr.values.forEach { v ->
                val low = v.lowercase()
                listOf("4k", "open-source", "open source", "ghost sensei").forEach { bad -> org.junit.Assert.assertFalse("values-$f says $bad", low.contains(bad)) }
                org.junit.Assert.assertFalse("values-$f: Premium outside Telegram Premium", low.contains("premium") && !low.contains("telegram premium"))
            }
        }
    }
}
