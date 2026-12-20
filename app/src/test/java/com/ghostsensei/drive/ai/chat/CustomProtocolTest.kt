package com.ghostsensei.drive.ai.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomProtocolTest {

    @Test fun `endpoint url appends completions path when missing`() {
        assertEquals("https://api.openai.com/v1/chat/completions", CustomProtocol.endpointUrl("https://api.openai.com/v1"))
    }
    @Test fun `endpoint url keeps full path and trims`() {
        assertEquals("https://api.groq.com/openai/v1/chat/completions", CustomProtocol.endpointUrl("  https://api.groq.com/openai/v1/chat/completions/ "))
    }
    @Test fun `endpoint url handles base with trailing slash`() {
        assertEquals("https://x.test/v1/chat/completions", CustomProtocol.endpointUrl("https://x.test/v1/"))
    }

    @Test fun `body carries system then turns with roles and stream flag`() {
        val s = CustomProtocol.body("SYS", listOf(true to "namaste", false to "namaste ji", true to "2+2?"), "test-model")
        assertTrue(s.contains("\"model\":\"test-model\""))
        assertTrue(s.contains("\"stream\":true"))
        val sys = s.indexOf("\"role\":\"system\""); val u1 = s.indexOf("\"role\":\"user\""); val a1 = s.indexOf("\"role\":\"assistant\"")
        assertTrue(sys >= 0 && sys < u1 && u1 < a1)
        assertTrue(s.contains("2+2?"))
    }
    @Test fun `body drops blank texts and blank system`() {
        val s = CustomProtocol.body("  ", listOf(true to "hi", false to "   "), "m")
        assertFalse(s.contains("\"role\":\"system\""))
        assertEquals(1, Regex("\"role\":").findAll(s).count())
    }

    @Test fun `isDone only on exact DONE marker`() {
        assertTrue(CustomProtocol.isDone(" [DONE] "))
        assertFalse(CustomProtocol.isDone("{\"choices\":[]}"))
        assertFalse(CustomProtocol.isDone(""))
    }

    @Test fun `textOf extracts streamed delta content`() {
        assertEquals("Hello", CustomProtocol.textOf("""{"choices":[{"delta":{"content":"Hello"}}]}"""))
    }
    @Test fun `textOf tolerates extra fields`() {
        assertEquals(" ji", CustomProtocol.textOf("""{"id":"x","model":"m","choices":[{"index":0,"delta":{"role":"assistant","content":" ji"},"finish_reason":null}],"usage":null}"""))
    }
    @Test fun `textOf returns empty for role-only, empty, and malformed chunks`() {
        assertEquals("", CustomProtocol.textOf("""{"choices":[{"delta":{"role":"assistant"}}]}"""))
        assertEquals("", CustomProtocol.textOf("[DONE]"))
        assertEquals("", CustomProtocol.textOf("not json"))
        assertEquals("", CustomProtocol.textOf(""))
    }
    @Test fun `textOf ignores non-stream full reply shape`() {
        assertEquals("", CustomProtocol.textOf("""{"choices":[{"message":{"role":"assistant","content":"full"}}]}"""))
    }
}
