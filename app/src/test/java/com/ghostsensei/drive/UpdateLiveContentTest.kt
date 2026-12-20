package com.ghostsensei.drive

import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.update.LiveContent
import com.ghostsensei.drive.update.LiveData
import com.ghostsensei.drive.update.LiveManifestJson
import com.ghostsensei.drive.update.LiveState
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

class UpdateLiveManifestTest {
    private val h = "a".repeat(64)

    @Test fun parsesAndResolves() {
        val m = LiveManifestJson.parse("""{"seq":"3","id":"2026-11-03-a","minVersionCode":24,
            "files":[{"path":"config.json","sha256":"$h","size":10},{"path":"bots/bots.json","url":"https://cdn.example/b.json","sha256":"${h.uppercase()}"}],"extra":1}""")!!
        assertEquals(3, m.seq); assertEquals("2026-11-03-a", m.id); assertEquals(24, m.minVersionCode); assertNull(m.maxVersionCode)
        assertEquals("https://ghostdrive.sites.tab.bot/live/config.json", m.files[0].url)   // relative to the manifest
        assertEquals("https://cdn.example/b.json", m.files[1].url)
        assertEquals(h, m.files[1].sha256)
        assertTrue(LiveManifestJson.appliesTo(m, 24)); assertFalse(LiveManifestJson.appliesTo(m, 23))
        assertFalse(LiveManifestJson.appliesTo(m.copy(maxVersionCode = 24), 25))
    }

    @Test fun oneBadEntryRejectsTheWholeSet() {
        fun one(f: String) = LiveManifestJson.parse("""{"seq":2,"files":[{"path":"ok.json","sha256":"$h"},$f]}""")
        assertNull(one("""{"path":"../escape","sha256":"$h"}"""))
        assertNull(one("""{"path":"/abs","sha256":"$h"}"""))
        assertNull(one("""{"path":".hidden","sha256":"$h"}"""))
        assertNull(one("""{"path":"a//b","sha256":"$h"}"""))
        assertNull(one("""{"path":"x.json","url":"http://plain.example/x","sha256":"$h"}"""))
        assertNull(one("""{"path":"x.json"}"""))
        assertNull(one("""{"path":"x.json","sha256":"1234"}"""))
        assertNull(one("""{"path":"ok.json","sha256":"$h"}"""))            // duplicate path
        assertNull(one("""{"path":"big.zip","sha256":"$h","size":${LiveManifestJson.MAX_FILE + 1}}"""))
        assertNull(LiveManifestJson.parse("""{"files":[]}"""))               // no seq
        assertNull(LiveManifestJson.parse("garbage"))
        assertNotNull(one("""{"path":"themes/prime.zip","sha256":"$h"}"""))
    }

    @Test fun switchAndRollbackRules() {
        var s = LiveState()
        assertEquals(s, s.onBoot().first)                       // nothing to do with built-in content
        assertTrue(s.accepts(1))
        s = s.activated(1)                                        // downloaded during this run
        assertEquals(1, s.current); assertEquals(1, s.trial); assertEquals(1, s.strikes)
        s = s.healthy()                                           // ran 20 s fine
        assertEquals(LiveState(current = 1, lastGood = 1), s)
        assertFalse(s.accepts(1)); assertTrue(s.accepts(2))

        // set 2 crashes the app twice in a row → back to set 1, and set 2 is never taken again
        s = s.activated(2)
        var (b1, rb1) = s.onBoot()                                // process killed early once (could be a swipe)
        assertFalse(rb1); assertEquals(2, b1.current); assertEquals(2, b1.strikes)
        val (b2, rb2) = b1.onBoot()
        assertTrue(rb2); assertEquals(1, b2.current); assertEquals(0, b2.trial); assertTrue(2 in b2.bad)
        assertFalse(b2.accepts(2)); assertTrue(b2.accepts(3))

        // a healthy run clears the trial
        val ok = LiveState(current = 1, lastGood = 1).activated(3).onBoot().first.healthy()
        assertEquals(LiveState(current = 3, lastGood = 3), ok)
        assertEquals(setOf(3), ok.keep())
        assertEquals(setOf(1, 2), LiveState(current = 2, lastGood = 1, trial = 2, strikes = 1).keep())
    }

    @Test fun stateRoundTrip() {
        val s = LiveState(5, 4, 5, 1, setOf(2, 3))
        assertEquals(s, LiveState.decode(s.encode()))
        assertEquals(LiveState(), LiveState.decode(null))
        assertEquals(LiveState(), LiveState.decode("junk"))
    }

    @Test fun liveDataParsing() {
        val d = LiveData.parse(7,
            """{"flags":{"bots_section":true,"live_share":false,"bad":"x"},"values":{"popup_ms":4000,"bots_url":"https://x/b.json"}}""",
            """{"bots.title":{"en":"Bots","hinglish":"Bots","hi":"बॉट्स"},"only.en":{"en":"Hello"}}""",
            """{"en":["a"],"hing":["b"]}""")
        assertTrue(d.flag("bots_section", false)); assertFalse(d.flag("live_share", true)); assertTrue(d.flag("missing", true))
        assertFalse(d.flag("bad", false))
        assertEquals(4000, d.int("popup_ms")); assertEquals("https://x/b.json", d.string("bots_url"))
        assertEquals("बॉट्स", d.text("bots.title", "hi")); assertEquals("Bots", d.text("bots.title", "hing"))
        assertEquals("Hello", d.text("only.en", "hi")); assertNull(d.text("nope", "en"))
        assertEquals(listOf("b"), d.notes["hing"])
        val empty = LiveData.parse(1, null, "not json", null)
        assertTrue(empty.flags.isEmpty()); assertTrue(empty.texts.isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateLiveContentTest {
    private lateinit var server: MockWebServer
    private val files = HashMap<String, String>()
    private val hits = ArrayList<String>()
    private lateinit var dir: File
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path!!.substringBefore('?')
                synchronized(hits) { hits += p }
                return files[p]?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
        LiveContent.allowHttpForTest = true   // local test server is plain http; real builds accept https only
        dir = File(ctx.filesDir, "live-test").apply { deleteRecursively() }
        ctx.getSharedPreferences("ghost_live", 0).edit().clear().commit()
        LiveContent.resetForTest(dir, server.url("/live/manifest.json").toString(), 24)
    }

    @After fun tearDown() { LiveContent.allowHttpForTest = false; server.shutdown(); dir.deleteRecursively() }

    private fun publish(seq: Int, content: Map<String, String>, badSha: String? = null) {
        val entries = content.entries.joinToString(",") { (p, body) ->
            files["/live/$p"] = body
            val h = if (p == badSha) "b".repeat(64) else sha(body)
            """{"path":"$p","size":${body.toByteArray().size},"sha256":"$h"}"""
        }
        files["/live/manifest.json"] = """{"seq":$seq,"id":"t$seq","minVersionCode":24,"files":[$entries]}"""
    }

    @Test fun downloadsVerifiesAndSwitches() = runBlocking {
        publish(1, mapOf("config.json" to """{"flags":{"bots_section":true}}""", "bots/bots.json" to """{"bots":[1]}"""))
        assertTrue(LiveContent.refresh(ctx))
        assertEquals(1, LiveContent.data.value.seq)
        assertTrue(LiveContent.flag("bots_section", false))
        assertEquals("""{"bots":[1]}""", LiveContent.file("bots/bots.json")!!.readText())
        assertNull(LiveContent.file("../x"))
        // same seq again: nothing happens
        assertFalse(LiveContent.refresh(ctx))

        // set 2 changes only config.json: bots.json is copied from set 1, not downloaded again
        hits.clear()
        publish(2, mapOf("config.json" to """{"flags":{"bots_section":false}}""", "bots/bots.json" to """{"bots":[1]}"""))
        assertTrue(LiveContent.refresh(ctx))
        assertFalse(LiveContent.flag("bots_section", true))
        assertFalse("/live/bots/bots.json" in hits)
        assertTrue("/live/config.json" in hits)
    }

    @Test fun aWrongHashKeepsTheOldSet() = runBlocking {
        publish(1, mapOf("config.json" to """{"flags":{"a":true}}"""))
        assertTrue(LiveContent.refresh(ctx))
        publish(2, mapOf("config.json" to """{"flags":{"a":false}}""", "texts.json" to "{}"), badSha = "texts.json")
        assertFalse(LiveContent.refresh(ctx))
        assertEquals(1, LiveContent.data.value.seq)
        assertTrue(LiveContent.flag("a", false))
        assertFalse(File(dir, "sets/2").exists()); assertFalse(File(dir, "sets/2.tmp").exists())
    }

    @Test fun missingFileOrOldAppIsIgnored() = runBlocking {
        publish(1, mapOf("config.json" to "{}"))
        files.remove("/live/config.json")
        assertFalse(LiveContent.refresh(ctx))
        assertEquals(0, LiveContent.data.value.seq)
        files["/live/manifest.json"] = """{"seq":5,"minVersionCode":30,"files":[]}"""   // needs a newer APK
        assertFalse(LiveContent.refresh(ctx))
        files.remove("/live/manifest.json")                                          // offline / 404
        assertFalse(LiveContent.refresh(ctx))
    }
}
