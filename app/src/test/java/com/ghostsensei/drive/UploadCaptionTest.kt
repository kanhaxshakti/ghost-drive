package com.ghostsensei.drive

import com.ghostsensei.drive.core.UploadCaption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadCaptionTest {
    private val hing = "📁 Ghost Drive file — ise delete mat karna. Yahan se delete kiya to Ghost Drive se bhi hat jayegi."

    @Test fun everyBuildCarriesTheWarning() {
        assertEquals(hing, UploadCaption.build())
        assertEquals(hing, UploadCaption.build(lang = 1))
        assertEquals(UploadCaption.ENGLISH, UploadCaption.build(lang = 0))
        assertEquals(UploadCaption.HINDI, UploadCaption.build(lang = 2))
        assertTrue(UploadCaption.build("my notes", "#tag1 #tag2").endsWith(hing))
        assertTrue(UploadCaption.ENGLISH.startsWith("📁 Ghost Drive file — don't delete this."))
        assertTrue(UploadCaption.HINDI.contains("डिलीट मत करना"))
        repeat(5) { assertTrue(UploadCaption.hasWarning(UploadCaption.build("x$it", lang = it % 3))) }
    }

    @Test fun roundTripKeepsMetadataAndText() {
        val meta = "#ghostdrive {\"tags\":[\"a\",\"b\"]}"
        for (lang in 0..2) {
            val c = UploadCaption.build("Trip photos", meta, lang)
            assertEquals("Trip photos\n$meta", UploadCaption.strip(c))
            assertEquals(meta, UploadCaption.strip(UploadCaption.build("", meta, lang)))
            assertEquals("", UploadCaption.strip(UploadCaption.build(lang = lang)))
        }
        // building again from a stripped caption never doubles the warning
        val again = UploadCaption.build(UploadCaption.build("hi"))
        assertEquals(1, again.split('\n').count { it.startsWith("📁 Ghost Drive") })
    }

    @Test fun stripsEveryLanguageVariant() {
        for (w in UploadCaption.ALL) {
            assertEquals("", UploadCaption.strip(w))
            assertEquals("hello", UploadCaption.strip("hello\n$w"))
            assertEquals("hello", UploadCaption.strip("  $w\nhello"))
            assertTrue(UploadCaption.hasWarning(w))
        }
        assertEquals("plain caption", UploadCaption.strip("plain caption"))
        assertEquals("", UploadCaption.strip(null))
        assertFalse(UploadCaption.hasWarning("Ghost Drive is nice"))
        assertEquals("Ghost Drive is nice", UploadCaption.strip("Ghost Drive is nice"))
    }

    @Test fun lengthLimitTrimsUserTextOnly() {
        val meta = "#ghostdrive " + "m".repeat(300)
        val long = "u".repeat(5000)
        for (lang in 0..2) {
            val c = UploadCaption.build(long, meta, lang)
            assertTrue(c.length <= UploadCaption.MAX)
            assertTrue(c.endsWith(meta + "\n" + UploadCaption.warning(lang)))
            assertTrue(c.startsWith("uuu"))
        }
        // metadata alone too long for any user text: user text dropped, metadata + warning intact
        val huge = "#ghostdrive " + "z".repeat(1000)
        val c2 = UploadCaption.build("drop me", huge)
        assertEquals(huge + "\n" + hing, c2)
        // emoji never split
        val emo = "😀".repeat(800)
        val c3 = UploadCaption.build(emo)
        assertTrue(c3.length <= UploadCaption.MAX)
        assertFalse(Character.isHighSurrogate(UploadCaption.strip(c3).trimEnd('…').last()))
    }
}
