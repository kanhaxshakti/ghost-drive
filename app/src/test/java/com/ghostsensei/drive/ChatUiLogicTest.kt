package com.ghostsensei.drive

import com.ghostsensei.drive.ai.ui.ChatMarkdown
import com.ghostsensei.drive.ai.ui.ChatUiText
import com.ghostsensei.drive.ai.ui.ChatUiText.Choice
import com.ghostsensei.drive.ai.ui.MdBlock
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.ui.Markdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatUiLogicTest {
    @Test fun greetingPerLanguageAndName() {
        assertEquals("Bolo Kanha, kya karna hai?", ChatUiText.greeting(AppLang.HINGLISH, "kanha sample.user"))
        assertEquals("Hi Kanha, what can I do?", ChatUiText.greeting(AppLang.ENGLISH, "Kanha"))
        assertEquals("बोलिए Kanha, क्या करना है?", ChatUiText.greeting(AppLang.HINDI, " Kanha "))
        assertEquals("Bolo, kya karna hai?", ChatUiText.greeting(AppLang.HINGLISH, ""))
        assertEquals("Hi, what can I do for you?", ChatUiText.greeting(AppLang.ENGLISH, null))
    }

    @Test fun shortNameIgnoresEmailsAndGuest() {
        assertEquals("", ChatUiText.shortName("sample@example.com"))
        assertEquals("", ChatUiText.shortName("Guest"))
        assertEquals("Ravi", ChatUiText.shortName("ravi   kumar"))
        assertTrue(ChatUiText.shortName("a".repeat(50)).length <= 20)
    }

    @Test fun fourSuggestionsPerLanguage() {
        for (l in AppLang.entries) {
            val s = ChatUiText.suggestions(l)
            assertEquals(4, s.size)
            assertTrue(s.all { it.label.isNotBlank() && it.prompt == it.label })
        }
        assertEquals(listOf("Kuch likhne mein madad karo", "Koi topic samjhao", "Ek idea sochte hain", "Bas baat karte hain"),
            ChatUiText.suggestions(AppLang.HINGLISH).map { it.label })
    }

    @Test fun modelPillAndStatusTexts() {
        assertEquals("Ghost AI Smart", ChatUiText.pillLabel(Choice.SMART))
        assertEquals("Ghost AI Light", ChatUiText.pillLabel(Choice.LIGHT))
        assertEquals("Ghost AI Online", ChatUiText.pillLabel(Choice.ONLINE))
        val h = AppLang.HINGLISH
        assertEquals("Download ho gaya ✓", ChatUiText.status(h, Choice.SMART, true, false, 0, 0, null, false))
        assertEquals("Download ho raha hai 50%", ChatUiText.status(h, Choice.SMART, false, true, 50, 100, null, false))
        assertEquals("Ruka hua 25%", ChatUiText.status(h, Choice.LIGHT, false, false, 25, 100, null, false))
        assertEquals("Download nahi hua", ChatUiText.status(h, Choice.LIGHT, false, false, 0, 100, null, false))
        assertTrue(ChatUiText.status(h, Choice.SMART, false, false, 10, 100, "HTTP 500", false).contains("dobara"))
        assertEquals("Settings mein Ghost AI key daalo", ChatUiText.status(h, Choice.ONLINE, false, false, 0, 0, null, false))
        assertEquals("Ready ✓", ChatUiText.status(AppLang.ENGLISH, Choice.ONLINE, false, false, 0, 0, null, true))
        assertEquals(0, ChatUiText.percent(5, 0))
        assertEquals(100, ChatUiText.percent(200, 100))
    }

    @Test fun downloadCardTexts() {
        assertEquals("Smart download karo · 3.1 GB", ChatUiText.downloadTitle(AppLang.HINGLISH, Choice.SMART, 3_136_226_711L))
        assertEquals("Download Light · 1.6 GB", ChatUiText.downloadTitle(AppLang.ENGLISH, Choice.LIGHT, 1_598_556_720L))
        assertEquals("500 MB", ChatUiText.gb(500_000_000L))
        assertTrue(ChatUiText.slowNote(AppLang.HINGLISH, Choice.SMART, 4.0)!!.contains("Light"))
        assertNull(ChatUiText.slowNote(AppLang.HINGLISH, Choice.SMART, 8.0))
        assertNull(ChatUiText.slowNote(AppLang.HINGLISH, Choice.LIGHT, 3.0))
        assertNull(ChatUiText.slowNote(AppLang.HINGLISH, Choice.SMART, 0.0))
    }

    @Test fun voiceLanguageAndChatSearch() {
        assertEquals("hi-IN", ChatUiText.speechLang(AppLang.HINGLISH))
        assertEquals("hi-IN", ChatUiText.speechLang(AppLang.HINDI))
        assertEquals("en-IN", ChatUiText.speechLang(AppLang.ENGLISH))
        assertTrue(ChatUiText.matches("Sabse badi video", "BADI vid"))
        assertFalse(ChatUiText.matches("Sabse badi video", "photo"))
        assertTrue(ChatUiText.matches("anything", "  "))
    }

    @Test fun markdownListsStayAsText() {
        val b = ChatMarkdown.blocks("**Top 3:**\n1. Avengers\n2. Goa trip\n- one\n- two")
        assertEquals(1, b.size)
        val t = (b[0] as MdBlock.Text).md
        assertEquals("Top 3:\n1. Avengers\n2. Goa trip\n•  one\n•  two", Markdown.render(t).text)
    }

    @Test fun markdownCodeBlocks() {
        val b = ChatMarkdown.blocks("Ye lo:\n```kotlin\nval x = 1\n  println(x)\n```\nBas itna.")
        assertEquals(3, b.size)
        assertEquals(MdBlock.Text("Ye lo:"), b[0])
        assertEquals(MdBlock.Code("kotlin", "val x = 1\n  println(x)"), b[1])
        assertEquals(MdBlock.Text("Bas itna."), b[2])
    }

    @Test fun unclosedFenceWhileStreaming() {
        val b = ChatMarkdown.blocks("Code:\n```\nfor i in range(3):")
        assertEquals(2, b.size)
        assertEquals(MdBlock.Code("", "for i in range(3):"), b[1])
        assertTrue(ChatMarkdown.blocks("").isEmpty())
    }

    @Test fun plainTextForCopyAndShare() {
        val p = ChatMarkdown.plain("**Done** — saved [goa.jpg](gd:m:5)\n```\nx = 1\n```") { Markdown.strip(it) }
        assertEquals("Done — saved goa.jpg\n\nx = 1", p)
        assertFalse(p.contains("**") || p.contains("gd:"))
    }
}
