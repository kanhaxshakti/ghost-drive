package com.ghostsensei.drive

import com.ghostsensei.drive.ai.AiChat
import com.ghostsensei.drive.ai.AiIntent
import com.ghostsensei.drive.ai.ChatRouter
import com.ghostsensei.drive.ai.DataQueryParser
import com.ghostsensei.drive.ai.IntentParser
import com.ghostsensei.drive.ai.OnlineAi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.6: chatbot routing with Kanha's exact phrasings, the name feature, the Online request format, the signing hash. */
class ChatRoutingTest {
    @Test fun kanhaExactPhrasesNeverSearchForFiller() {
        // 2:11 PM: "in image main kya je" answered "I couldn't find "je""; now it's a content question about the shown images
        for (q in listOf("in image main kya je", "in image mage main kya he", "is photo mein kya hai", "is video me kya hai", "isme kya likha hai is photo mein")) {
            assertTrue(q, ChatRouter.isContentAsk(q))
        }
        // the data parser no longer takes "je" / "mage" as a file name
        val dq = DataQueryParser.parse("in image main kya je")
        assertTrue("target must not be a filler word: $dq", dq == null || dq.target == null || dq.target == "this")
        assertTrue(ChatRouter.meaningfulWords("in image mage main kya he").none { it in setOf("je", "he", "mage", "main", "kya", "in") })
    }

    @Test fun chatVsCommand() {
        // clear commands stay instant
        assertTrue(IntentParser.parse("folder banao Trips") is AiIntent.CreateFolder)
        assertTrue(IntentParser.parse("is photo ka background hata do") is AiIntent.Edit)
        assertTrue(DataQueryParser.parse("sabse bada file") != null)
        assertTrue(DataQueryParser.parse("kal kya upload kiya") != null)
        // conversation / any topic → chat (no data parse, or untrusted)
        for (q in listOf("hello", "kaise ho bhai", "thank you", "tum kaun ho")) assertTrue(q, ChatRouter.isSmallTalk(q))
        for (q in listOf("AI kya hota hai", "mujhe ek joke sunao", "India ki capital kya hai", "python seekhne ka best tarika")) {
            assertFalse(q, ChatRouter.isContentAsk(q))
        }
        // a data parse whose search word matched nothing is not trusted → the model answers
        assertFalse(ChatRouter.trustData(com.ghostsensei.drive.ai.QOp.LIST, listOf("joke", "sunao"), null, 0))
    }

    @Test fun nameFeature() {
        assertEquals("Kanha", AiChat.nameFrom("mera naam Kanha hai"))
        assertEquals("Kanha", AiChat.nameFrom("Mera naam kanha h"))
        assertEquals("Cloud Ghost", AiChat.nameFrom("mujhe cloud ghost bulao"))
        assertEquals("Kanha", AiChat.nameFrom("my name is Kanha"))
        assertEquals("Kanha", AiChat.nameFrom("call me kanha"))
        assertEquals("कान्हा", AiChat.nameFrom("मेरा नाम कान्हा है"))
        assertNull(AiChat.nameFrom("sabse bada file"))
        assertNull(AiChat.nameFrom("mera naam kya hai"))
        assertNull(AiChat.nameFrom("what is my name"))
    }

    @Test fun onlineRequestFormat() {
        val body = OnlineAi.body("rules", listOf(OnlineAi.Turn(false, "hi earlier"), OnlineAi.Turn(true, "a"), OnlineAi.Turn(true, "b"), OnlineAi.Turn(false, "ok"), OnlineAi.Turn(true, "c")))
        // starts with the user, same-role neighbours merged, safety off, system instruction set
        assertTrue(body.contains("\"systemInstruction\""))
        assertTrue(body.contains("\"text\":\"a\\nb\""))
        assertFalse(body.contains("hi earlier"))
        assertTrue(body.contains("BLOCK_NONE"))
        assertEquals("Hello", OnlineAi.textOf("""{"candidates":[{"content":{"parts":[{"text":"Hel"},{"text":"lo"}]}}]}"""))
        assertEquals("", OnlineAi.textOf("not json"))
    }

    @Test fun signingHashMatchesTheOfficialKey() {
        assertEquals("1cae75f84b8bb371b0ce9b2b982fa037467392ef020df365c58e271efff3a54c", Integrity.expectedHex())
    }
}
