package com.ghostsensei.drive

import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.UiLocale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v2.7 UI languages: mapping, legacy migration, resource folders and translated strings stay valid. */
class UiLocaleTest {
    private fun res(): File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun folderFor(tag: String): String = when {
        tag == "hi-Latn" -> "values-b+hi+Latn"
        tag.length == 2 -> "values-$tag"
        Regex("[a-z]{2}-[A-Z]{2}").matches(tag) -> "values-${tag.substring(0, 2)}-r${tag.substring(3)}"   // v2.9.17: pt-BR, zh-CN
        else -> "values-b+$tag"
    }

    private val stringRe = Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
    private val argRe = Regex("%(\\d+\\$)?[sdf]")
    private fun strings(f: File): Map<String, String> = stringRe.findAll(f.readText()).associate { it.groupValues[1] to it.groupValues[2] }

    @Test fun atLeastFourteenLanguagesWithUniqueTags() {
        assertTrue(UiLocale.entries.size >= 14)
        assertEquals(UiLocale.entries.size, UiLocale.entries.map { it.tag }.toSet().size)
    }

    @Test fun everyLocaleHasAStyle() {
        UiLocale.entries.forEach { assertNotNull(it.style) }
        assertEquals(AppLang.HINGLISH, UiLocale.HINGLISH.style)
        assertEquals(AppLang.ENGLISH, UiLocale.ENGLISH.style)
        assertEquals(AppLang.HINDI, UiLocale.HINDI.style)
        assertEquals(AppLang.ENGLISH, UiLocale.TAMIL.style)
        assertEquals(AppLang.ENGLISH, UiLocale.BENGALI.style)
    }

    @Test fun legacyValuesMap() {
        assertEquals(UiLocale.HINGLISH, UiLocale.fromStored(null, null))
        assertEquals(UiLocale.HINDI, UiLocale.fromStored(null, "HINDI"))
        assertEquals(UiLocale.ENGLISH, UiLocale.fromStored(null, "ENGLISH"))
        assertEquals(UiLocale.HINGLISH, UiLocale.fromStored(null, "HINGLISH"))
        assertEquals(UiLocale.HINGLISH, UiLocale.fromStored(null, "garbage"))
        assertEquals(UiLocale.TAMIL, UiLocale.fromStored("TAMIL", "HINDI"))
        assertEquals(UiLocale.HINDI, UiLocale.fromStored("NOPE", "HINDI"))
        AppLang.entries.forEach { assertEquals(it, UiLocale.fromLegacy(it).style); assertEquals(it.tag, UiLocale.fromLegacy(it).tag) }
    }

    @Test fun internationalGroupV2917() {
        val want = listOf("es", "pt-BR", "ar", "in", "fr", "de", "ru", "tr", "vi", "ja", "ko", "zh-CN", "fil", "th", "fa", "it")
        assertEquals(want, UiLocale.world.map { it.tag })
        assertEquals(UiLocale.entries.size, UiLocale.indian.size + UiLocale.world.size)
        // Indian group first (Hinglish, English, Hindi on top), International after
        assertEquals(listOf(UiLocale.HINGLISH, UiLocale.ENGLISH, UiLocale.HINDI), UiLocale.indian.take(3))
        assertTrue(UiLocale.indian.none { it.international })
        assertTrue(UiLocale.entries.indexOf(UiLocale.world.first()) > UiLocale.entries.indexOf(UiLocale.indian.last()))
        UiLocale.world.forEach { assertEquals(AppLang.ENGLISH, it.style); assertNotNull(it.speechTag); assertTrue(it.nativeName.isNotBlank()) }
        assertTrue(UiLocale.ARABIC.rtl); assertTrue(UiLocale.PERSIAN.rtl); assertTrue(!UiLocale.JAPANESE.rtl)
        assertEquals(UiLocale.INDONESIAN, UiLocale.fromTag("id-ID")); assertEquals(UiLocale.INDONESIAN, UiLocale.fromTag("in"))
        assertEquals(UiLocale.FILIPINO, UiLocale.fromTag("tl-PH")); assertEquals(UiLocale.PORTUGUESE_BR, UiLocale.fromTag("pt-PT"))
        assertEquals(UiLocale.CHINESE_SIMPLIFIED, UiLocale.fromTag("zh-Hans-CN")); assertEquals(null, UiLocale.fromTag("zh-Hant-TW"))
        assertEquals(UiLocale.JAPANESE, UiLocale.fromTag("ja")); assertEquals(UiLocale.SPANISH, UiLocale.fromStored("SPANISH", "ENGLISH"))
    }

    @Test fun internationalExtraFoldersV2917() {
        // the same translation also under the folders other phones resolve to
        listOf("values-pt", "values-tl", "values-b+fil", "values-b+zh+Hans").forEach { assertTrue("missing $it", File(res(), "$it/strings.xml").isFile) }
    }

    @Test fun fromTag() {
        assertEquals(UiLocale.BENGALI, UiLocale.fromTag("bn"))
        assertEquals(UiLocale.HINGLISH, UiLocale.fromTag("hi-Latn"))
        assertEquals(null, UiLocale.fromTag("xx"))
        assertEquals(null, UiLocale.fromTag(null))
    }

    @Test fun localesConfigListsEveryTag() {
        val cfg = File(res(), "xml/locales_config.xml").readText()
        UiLocale.entries.forEach { assertTrue("locales_config misses ${it.tag}", cfg.contains("android:name=\"${it.tag}\"")) }
    }

    @Test fun everyLocaleHasItsStringsFolder() {
        UiLocale.entries.forEach { l ->
            val f = File(res(), folderFor(l.tag) + "/strings.xml")
            assertTrue("missing ${f.path}", f.isFile)
        }
    }

    @Test fun translationsParseAndKeepKeysAndFormatArgs() {
        val base = strings(File(res(), "values/strings.xml"))
        assertTrue(base.size > 100)
        val dirs = res().listFiles { f -> f.isDirectory && f.name.startsWith("values-") && File(f, "strings.xml").isFile }.orEmpty()
        assertTrue(dirs.size >= 17)
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        dirs.forEach { d ->
            val file = File(d, "strings.xml")
            factory.newDocumentBuilder().parse(file)   // well-formed XML
            val tr = strings(file)
            assertTrue("${d.name} is nearly empty", tr.size >= base.size * 9 / 10)
            tr.forEach { (k, v) ->
                assertTrue("${d.name}: extra key $k", base.containsKey(k))
                val want = argRe.findAll(base.getValue(k)).map { it.value }.sorted().toList()
                val got = argRe.findAll(v).map { it.value }.sorted().toList()
                assertEquals("${d.name}/$k format args", want, got)
                assertTrue("${d.name}/$k has an unescaped apostrophe", !Regex("(?<!\\\\)'").containsMatchIn(v))
            }
        }
    }
}
