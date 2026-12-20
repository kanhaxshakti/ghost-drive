package com.ghostsensei.drive
import com.ghostsensei.drive.ai.chat.*
import org.junit.Assert.*
import org.junit.Test
class LanguageDefaults120Test {
 private val hing=LangPick(ReplyLang.HINGLISH)
 @Test fun defaultHinglish() {assertEquals(hing,ChatLang.effective(null,"",emptyList(),hing))}
 @Test fun explicitDevanagariBeatsSavedHinglish() {assertEquals(ReplyLang.HINDI,ChatLang.effective(hing,"Please use Devanagari",emptyList(),hing).lang)}
 @Test fun explicitEnglishBeatsSavedHindi() {assertEquals(ReplyLang.ENGLISH,ChatLang.effective(LangPick(ReplyLang.HINDI),"Reply in English",emptyList(),hing).lang)}
 @Test fun laterLanguageChangeWins() {assertEquals(ReplyLang.HINGLISH,ChatLang.effective(LangPick(ReplyLang.ENGLISH),"reply in hinglish",emptyList(),hing).lang)}
 @Test fun allRulesAreDefaults() {ReplyLang.entries.forEach {assertTrue(ChatLang.rule(LangPick(it)).contains("defaults overridable"))}}
}
