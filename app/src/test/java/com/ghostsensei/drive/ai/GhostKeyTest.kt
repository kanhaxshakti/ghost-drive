package com.ghostsensei.drive.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.11: one key logic — prefix detection, cleaning a pasted key, error reasons, (v2.9.15: speech/subtitle parts removed with AI subtitles). */
class GhostKeyTest {
    private val g = "AIzaSyA" + "x".repeat(32) // 39 chars, the usual length (not a real key)

    @Test fun detectsTheServiceFromThePrefix() {
        assertEquals(GhostKey.Kind.GOOGLE, GhostKey.detect(g))
        assertEquals(GhostKey.Kind.GROQ, GhostKey.detect("gsk_" + "a".repeat(48)))
        assertEquals(GhostKey.Kind.OPENAI, GhostKey.detect("sk-proj-" + "a".repeat(40)))
        assertEquals(GhostKey.Kind.OTHER, GhostKey.detect("abcdefghijklmnopqrstuvwxyz"))
        assertEquals(GhostKey.Kind.NONE, GhostKey.detect("   \n"))
    }

    @Test fun cleansWhatAPasteBrings() {
        assertEquals(g, GhostKey.clean("  $g\n"))
        assertEquals(g, GhostKey.clean("\"$g\""))
        assertEquals(g, GhostKey.clean("API key: $g"))
        assertEquals(g, GhostKey.clean("GEMINI_API_KEY=$g"))
        assertEquals(g, GhostKey.clean(g.substring(0, 20) + "\n" + g.substring(20)))   // a line break inside the key
        assertEquals(g, GhostKey.clean("\u200B$g\uFEFF"))
        assertEquals("", GhostKey.clean(null))
        assertTrue(GhostKey.looksComplete(g))
        assertFalse(GhostKey.looksComplete(g.substring(0, 25)))   // cut off while copying
        assertEquals(GhostKey.Kind.GOOGLE, GhostKey.detect(" $g "))
    }

    @Test fun mapsErrorsToRealReasons() {
        assertEquals("bad_key", GhostKey.reason(400, """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}"""))
        assertEquals("bad_key", GhostKey.reason(401, "{}"))
        assertEquals("bad_key", GhostKey.reason(403, """{"error":{"message":"Method doesn't allow unregistered callers"}}"""))
        assertEquals("region", GhostKey.reason(400, """{"error":{"message":"User location is not supported for the API use.","status":"FAILED_PRECONDITION"}}"""))
        assertEquals("quota", GhostKey.reason(429, """{"error":{"status":"RESOURCE_EXHAUSTED"}}"""))
        assertEquals("model_missing", GhostKey.reason(404, """{"error":{"message":"models/x is not found for API version v1beta"}}"""))
        assertEquals("busy", GhostKey.reason(503, "overloaded"))
        assertEquals("bad_request", GhostKey.reason(400, "{}"))
    }

    // v2.9.12: the new key format ("AQ." + ~50 chars with dots, dashes, underscores) — not a real key
    private val aq = "AQ.Ab8RN6Lx-q_Z3.kP9vT2-wY_aB4cD5.eF6gH7iJ8kL9mN0pQrS"

    @Test fun newFormatKeyIsTheSameServiceAsAIza() {
        assertEquals(53, aq.length)
        assertEquals(GhostKey.Kind.GOOGLE, GhostKey.detect(aq))
        assertTrue(GhostKey.isGoogle(aq))
        assertTrue(GhostKey.looksComplete(aq))
        assertFalse(GhostKey.looksComplete(aq.substring(0, 30)))          // cut off while copying
        assertFalse(GhostKey.looksComplete("AQ." + "a/b".repeat(20)))      // only letters, digits, . - _
    }

    @Test fun cleanKeepsTheDots() {
        assertEquals(aq, GhostKey.clean(aq))
        assertEquals(aq, GhostKey.clean("  \"$aq\"\n"))
        assertEquals(aq, GhostKey.clean("API key: $aq"))
        assertEquals(aq, GhostKey.clean(aq.substring(0, 20) + "\n" + aq.substring(20)))
        assertEquals(GhostKey.Kind.GOOGLE, GhostKey.detect(" $aq "))
        assertEquals(GhostKey.Kind.GOOGLE, GhostKey.detect("XY.abc-def_ghi.jkl-mno_pqr.stu-vwx"))  // any dotted key: generative service first
        assertEquals(GhostKey.Kind.GROQ, GhostKey.detect("gsk_a.b" + "c".repeat(40)))            // known prefixes still win
    }

    @Test fun requestBuilderPutsTheKeyInTheHeaderNeverTheUrl() {
        for (k in listOf(aq, g)) {
            val r = GhostKey.googleModelsRequest(" $k\n")
            assertEquals(k, r.header("x-goog-api-key"))
            assertFalse(r.url.toString().contains("key="))
            assertFalse(r.url.toString().contains(k))
            assertEquals("GET", r.method)
            assertTrue(r.url.toString().startsWith(GhostKey.GOOGLE_BASE + "models"))
            val post = GhostKey.googleRequest(GhostKey.GOOGLE_BASE + "models/gemini-2.5-flash:generateContent", k).build()
            assertEquals(k, post.header("x-goog-api-key"))
            assertFalse(post.url.toString().contains("key="))
        }
    }

    @Test fun unknownPrefixConfirmedByTheModelListBecomesGoogle() {
        val odd = "zz" + "Q".repeat(30)
        assertEquals(GhostKey.Kind.OTHER, GhostKey.detect(odd))
        GhostKey.markGoogle(odd)
        assertEquals(GhostKey.Kind.GOOGLE, GhostKey.detect(odd))
    }

    @Test fun keyGuideAcceptsBothFormats() {
        assertTrue(com.ghostsensei.drive.ai.ui.NoKeyGuide.looksLikeKey(aq))
        assertTrue(com.ghostsensei.drive.ai.ui.NoKeyGuide.looksLikeKey(g))
        assertFalse(com.ghostsensei.drive.ai.ui.NoKeyGuide.looksLikeKey("AQ.short"))
        assertFalse(com.ghostsensei.drive.ai.ui.NoKeyGuide.looksLikeKey("AQ. bad key with spaces 1234567890123456789012345"))
    }
}
