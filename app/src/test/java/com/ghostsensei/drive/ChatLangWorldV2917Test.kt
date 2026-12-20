package com.ghostsensei.drive

import com.ghostsensei.drive.ai.chat.ChatLang
import com.ghostsensei.drive.ai.chat.LangPick
import com.ghostsensei.drive.ai.chat.ReplyLang
import com.ghostsensei.drive.ai.ui.ChatUiText
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.UiLocale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.17: Ghost AI answers in the chosen international app language (pure JVM). */
class ChatLangWorldV2917Test {
    private fun app(name: String) = LangPick(ReplyLang.OTHER, name)
    private val EN = LangPick(ReplyLang.ENGLISH)
    private fun eff(msg: String, appDefault: LangPick) = ChatLang.effective(null, msg, emptyList(), appDefault)

    @Test fun everyInternationalUiLocaleHasAnAiLanguage() {
        UiLocale.world.forEach { u ->
            val l = ChatLang.worldForUiTag(u.tag)
            assertNotNull("no AI language for ${u.tag}", l)
            val rule = ChatLang.rule(app(l!!.name))
            assertTrue("Missing selected-language directive for ${u.tag}", rule.contains("LANGUAGE: Reply in ${l.name}"))
            assertTrue(ChatLang.strongerRule(app(l.name)).contains("ONLY in ${l.name}"))
            assertEquals(l.confirm, ChatLang.confirm(app(l.name), ""))
        }
        UiLocale.indian.forEach { assertEquals(null, ChatLang.worldForUiTag(it.tag)) }
    }

    @Test fun appLanguageIsTheDefault() {
        assertEquals(app("Japanese"), eff("👍", app("Japanese")))
        assertEquals(app("Japanese"), ChatLang.effective(null, "ok", emptyList(), app("Japanese")))
    }

    @Test fun nonLatinScripts() {
        assertEquals(app("Japanese"), eff("動画は何本ありますか？", EN))
        assertEquals(app("Chinese"), eff("我有多少个视频", EN))
        assertEquals(app("Japanese"), eff("一番大きい動画", app("Japanese")))         // kanji only → app language
        assertEquals(app("Korean"), eff("내 동영상은 몇 개야?", EN))
        assertEquals(app("Russian"), eff("Сколько у меня видео?", EN))
        assertEquals(app("Thai"), eff("ฉันมีวิดีโอกี่ไฟล์", EN))
        assertEquals(app("Arabic"), eff("كم عدد الفيديوهات لدي؟", EN))                // not Urdu
        assertEquals(app("Persian"), eff("چند تا ویدیو دارم؟", EN))
        assertEquals(app("Urdu"), eff("میرے پاس کتنی ویڈیوز ہیں؟", EN))
        assertEquals(app("Persian"), eff("سلام", app("Persian")))                     // ambiguous Arabic script → app language
    }

    @Test fun latinScriptLanguages() {
        assertEquals(app("Spanish"), eff("¿Cuántos videos tengo?", EN))
        assertEquals(app("Spanish"), eff("¿Cuántos videos tengo?", app("Spanish")))
        assertEquals(app("Spanish"), eff("videos grandes", app("Spanish")))           // looks English, too weak → Spanish
        assertEquals(EN, eff("What are the biggest videos in my drive?", app("Spanish")))   // a clear English question → English
        assertEquals(app("Portuguese"), eff("Quantos arquivos eu tenho?", EN))
        assertEquals(app("French"), eff("Combien de vidéos est-ce que j'ai ?", EN))
        assertEquals(app("German"), eff("Wie viele Dateien habe ich?", EN))
        assertEquals(app("Italian"), eff("Quanti file sono nella cartella?", EN))
        assertEquals(app("Turkish"), eff("Benim kaç dosyam var?", EN))
        assertEquals(app("Indonesian"), eff("Berapa video yang saya punya?", EN))
        assertEquals(app("Vietnamese"), eff("Tôi có bao nhiêu video?", EN))
        assertEquals(app("Filipino"), eff("Ilan ang mga video ko?", EN))
    }

    @Test fun hinglishAndHindiUnchanged() {
        assertEquals(LangPick(ReplyLang.HINGLISH), eff("mujhe sabse badi video batao", EN))
        assertEquals(LangPick(ReplyLang.HINGLISH), eff("isko blur karo bhai", EN))
        assertEquals(LangPick(ReplyLang.HINDI), eff("सबसे बड़ी वीडियो कौन सी है", app("Japanese")))
        assertEquals(EN, eff("show me the biggest videos", EN))
    }

    @Test fun stickyRequests() {
        assertEquals(app("Japanese"), ChatLang.stickyFrom("reply in japanese"))
        assertEquals(app("Spanish"), ChatLang.stickyFrom("spanish mein bolo"))
        assertEquals(app("Arabic"), ChatLang.stickyFrom("arabic me baat karo"))
        assertTrue(ChatLang.isOnlyPreference("reply in french"))
        assertEquals(LangPick(ReplyLang.HINDI), ChatLang.stickyFrom("Hindi main bol"))
    }

    @Test fun replyPostCheck() {
        assertTrue(ChatLang.matches("はい、動画は3本あります。Camera フォルダにあります。", app("Japanese")))
        assertFalse(ChatLang.matches("Yes, you have three videos in your Camera folder right now.", app("Japanese")))
        assertTrue(ChatLang.matches("مرحبًا، لديك ثلاثة مقاطع فيديو في مجلد الكاميرا.", app("Arabic")))
        assertFalse(ChatLang.matches("Yes, you have three videos in your Camera folder right now.", app("Arabic")))
        assertTrue(ChatLang.matches("Sí, tienes tres vídeos en la carpeta Camera.", app("Spanish")))
        assertTrue(ChatLang.matches("你在相机文件夹里有三个视频。", app("Chinese")))
    }

    @Test fun voiceUsesTheAppLanguage() {
        assertEquals("ja-JP", ChatUiText.speechLang(AppLang.ENGLISH, UiLocale.JAPANESE))
        assertEquals("ar", ChatUiText.speechLang(AppLang.ENGLISH, UiLocale.ARABIC))
        assertEquals("en-IN", ChatUiText.speechLang(AppLang.ENGLISH, UiLocale.TAMIL))
        assertEquals("hi-IN", ChatUiText.speechLang(AppLang.HINGLISH, UiLocale.HINGLISH))
        assertEquals("en-IN", ChatUiText.speechLang(AppLang.ENGLISH, null))
    }
}
