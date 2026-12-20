package com.ghostsensei.drive

import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.ghostsensei.drive.ui.Markdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    @Test fun boldItalicNoAsterisks() {
        val a = Markdown.render("Found **3 files** in *My Drive*")
        assertEquals("Found 3 files in My Drive", a.text)
        assertTrue(a.spanStyles.any { it.item.fontWeight == FontWeight.Bold && a.text.substring(it.start, it.end) == "3 files" })
        assertTrue(a.spanStyles.any { it.item.fontStyle == FontStyle.Italic && a.text.substring(it.start, it.end) == "My Drive" })
    }

    @Test fun listsAndHeadings() {
        val a = Markdown.render("# Steps\n1. Open video\n2. Swipe **up**\n- one\n* two")
        assertEquals("Steps\n1. Open video\n2. Swipe up\n•  one\n•  two", a.text)
    }

    @Test fun fileNamesWithUnderscoresStay() {
        assertEquals("my_file_name.pdf", Markdown.strip("my_file_name.pdf"))
        assertEquals("2 * 3 = 6", Markdown.strip("2 * 3 = 6"))
    }

    @Test fun tappableFileLinks() {
        assertEquals(listOf("m:42", "f:abc"), Markdown.linkKeys("1. [Avengers](gd:m:42) — 4.2 GB\n• 📁 [Movies](gd:f:abc)"))
        val b = Markdown.render("1. [Avengers](gd:m:42) — 4.2 GB")
        assertEquals("1. Avengers — 4.2 GB", b.text)
        val off = b.text.indexOf("Avengers") + 2
        assertEquals("m:42", Markdown.linkAt(b, off))
        assertEquals(null, Markdown.linkAt(b, b.text.indexOf("GB")))
        assertTrue(!Markdown.strip("[x_y_z.mp4](gd:m:1)").contains("gd:"))
    }
}
