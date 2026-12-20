package com.ghostsensei.drive

import com.ghostsensei.drive.bots.BotDirectoryParser
import com.ghostsensei.drive.bots.BotsKv
import com.ghostsensei.drive.bots.BotsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.9 starred bots + 18+ answer, persisted and exposed as StateFlows. */
class BotsStoreTest {
    private class MemKv : BotsKv {
        val m = HashMap<String, String>()
        override fun getString(key: String) = m[key]
        override fun putString(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value }
    }

    @Test fun starToggleAndPersist() {
        val kv = MemKv()
        val s = BotsStore(kv)
        assertTrue(s.starred.value.isEmpty())
        assertTrue(s.toggleStar("@GrokAI"))
        assertTrue(s.toggleStar("QRBot"))
        assertEquals(setOf("grokai", "qrbot"), s.starred.value)
        assertTrue(s.isStarred("GROKAI"))
        assertFalse(s.toggleStar("grokai"))
        assertEquals(setOf("qrbot"), s.starred.value)
        assertEquals(setOf("qrbot"), BotsStore(kv).starred.value)          // survives a restart
        assertFalse(s.toggleStar("  "))
        s.toggleStar("qrbot")
        assertNull(kv.m[BotsStore.KEY_STARRED])
    }

    @Test fun adultAskedOnceRememberedAndChangeable() {
        val kv = MemKv()
        val s = BotsStore(kv)
        val withAdult = BotDirectoryParser.parse("""{"categories":[{"id":"a","name":"A","adult":true,"bots":[{"username":"abot","name":"a","desc_en":"a"}]}]}""")
        val clean = BotDirectoryParser.parse("""{"categories":[{"id":"a","name":"A","bots":[{"username":"abot","name":"a","desc_en":"a"}]}]}""")
        assertNull(s.adultAnswer.value)
        assertFalse(s.shouldAskAdult(clean))      // nothing 18+ -> never asked
        assertTrue(s.shouldAskAdult(withAdult))
        s.setAdult(false)
        assertFalse(s.shouldAskAdult(withAdult)); assertFalse(s.adultAllowed)
        assertEquals(false, BotsStore(kv).adultAnswer.value)
        s.setAdult(true)
        assertTrue(s.adultAllowed); assertEquals("yes", kv.m[BotsStore.KEY_ADULT])
        s.setAdult(null)
        assertTrue(s.shouldAskAdult(withAdult)); assertNull(kv.m[BotsStore.KEY_ADULT])
    }
}
