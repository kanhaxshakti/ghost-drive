package com.ghostsensei.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** v2.7 Kanha fix #4: Ghost Player (and Ghost Pop-up) are listed in Android's "Open with" for videos/audio. */
class ExternalPlayerManifestTest {
    private val ns = "http://schemas.android.com/apk/res/android"

    private fun manifest(): Element {
        val f = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map { File(it) }.first { it.exists() }
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return dbf.newDocumentBuilder().parse(f).documentElement
    }

    private fun Element.children(tag: String): List<Element> {
        val nl = getElementsByTagName(tag)
        return (0 until nl.length).map { nl.item(it) as Element }
    }

    private fun Element.a(name: String): String = getAttributeNS(ns, name)

    private fun component(tag: String, nameSuffix: String): Element =
        manifest().children(tag).firstOrNull { it.a("name").endsWith(nameSuffix) }
            ?: throw AssertionError("$tag $nameSuffix missing from the manifest")

    private data class Filter(val actions: Set<String>, val cats: Set<String>, val schemes: Set<String>, val mimes: Set<String>, val hosts: Set<String>, val patterns: Set<String>)

    private fun filters(e: Element): List<Filter> = e.children("intent-filter").map { f ->
        val data = f.children("data")
        Filter(
            f.children("action").map { it.a("name") }.toSet(),
            f.children("category").map { it.a("name") }.toSet(),
            data.map { it.a("scheme") }.filter { it.isNotEmpty() }.toSet(),
            data.map { it.a("mimeType") }.filter { it.isNotEmpty() }.toSet(),
            data.map { it.a("host") }.filter { it.isNotEmpty() }.toSet(),
            data.map { it.a("pathPattern") }.filter { it.isNotEmpty() }.toSet(),
        )
    }

    private val VIEW = "android.intent.action.VIEW"
    private val SEND = "android.intent.action.SEND"
    private val DEFAULT = "android.intent.category.DEFAULT"
    private val BROWSABLE = "android.intent.category.BROWSABLE"
    private val exts = listOf("mkv", "mp4", "avi", "webm", "mov", "flv", "3gp", "ts", "m3u8", "mp3", "m4a", "flac", "ogg", "wav", "opus")

    private fun checkOpenWith(e: Element) {
        assertEquals("true", e.a("exported"))
        val fs = filters(e)
        val mimeView = fs.first { VIEW in it.actions && "video/*" in it.mimes }
        assertTrue(DEFAULT in mimeView.cats && BROWSABLE in mimeView.cats)
        assertTrue(mimeView.mimes.containsAll(listOf("video/*", "audio/*", "application/x-mpegurl", "application/vnd.apple.mpegurl", "application/dash+xml")))
        assertTrue(mimeView.schemes.containsAll(listOf("content", "file", "http", "https")))

        val byExt = fs.first { VIEW in it.actions && it.patterns.isNotEmpty() && it.mimes.isEmpty() }
        assertTrue(DEFAULT in byExt.cats && BROWSABLE in byExt.cats)
        assertTrue(byExt.schemes.containsAll(listOf("file", "content")))
        assertEquals(setOf("*"), byExt.hosts)
        for (x in exts) {
            assertTrue("pattern for .$x", ".*\\\\.$x" in byExt.patterns)
            assertTrue("multi-dot pattern for .$x", ".*\\\\..*\\\\.$x" in byExt.patterns)
            assertTrue("upper-case pattern for .$x", ".*\\\\.${x.uppercase()}" in byExt.patterns)
        }
        // generic-mime file managers (application/octet-stream) are matched by extension too
        assertNotNull(fs.firstOrNull { VIEW in it.actions && "*/*" in it.mimes && ".*\\\\.mkv" in it.patterns })

        val send = fs.first { SEND in it.actions }
        assertTrue(DEFAULT in send.cats)
        assertTrue(send.mimes.containsAll(listOf("video/*", "audio/*")))
    }

    @Test fun ghostPlayerIsAnExportedOpenWithTarget() {
        val act = component("activity", ".player.external.ExternalPlayerActivity")
        assertEquals("\${ghostPlayerLabel}", act.a("label"))
        assertEquals("@mipmap/ic_ghost_player", act.a("icon"))
        assertEquals("true", act.a("supportsPictureInPicture"))
        checkOpenWith(act)
    }

    @Test fun ghostPopupAliasOpensTheSamePlayer() {
        val alias = component("activity-alias", "GhostPopupAlias")
        assertEquals(".player.external.ExternalPlayerActivity", alias.a("targetActivity"))
        assertEquals("\${ghostPopupLabel}", alias.a("label"))
        checkOpenWith(alias)
    }

    @Test fun ownIconIsAnAdaptiveVector() {
        val f = listOf("src/main/res/mipmap-anydpi-v26/ic_ghost_player.xml", "app/src/main/res/mipmap-anydpi-v26/ic_ghost_player.xml").map { File(it) }.first { it.exists() }
        val t = f.readText()
        assertTrue(t.contains("adaptive-icon") && t.contains("ic_ghost_player_foreground") && t.contains("ic_ghost_player_background"))
    }

    @Test fun mainLauncherIsUntouched() {
        val main = component("activity", ".MainActivity")
        assertTrue(filters(main).any { "android.intent.action.MAIN" in it.actions && "android.intent.category.LAUNCHER" in it.cats })
    }
}
