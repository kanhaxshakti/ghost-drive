package com.ghostsensei.drive

import com.ghostsensei.drive.bots.BotDirectoryParser
import com.ghostsensei.drive.bots.BotFilter
import com.ghostsensei.drive.bots.BotSmartSearch
import com.ghostsensei.drive.bots.BotUpdated
import com.ghostsensei.drive.bots.BotsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

/** v2.9.22 Bots: "Updated:" time, freshest list wins, 18+ shown only with the switch, smart bot search. Synthetic list. */
class BotsV2922Test {
    private fun bot(u: String, name: String, desc: String, adult: Boolean = false) =
        """{"username":"$u","name":"$name","desc_en":"$desc","desc_hi":"","free":"free"${if (adult) ",\"adult\":true" else ""}}"""

    private fun json(updated: String, withAdultFlag: Boolean = true) = """
        {"version":3,"updated":"$updated","categories":[
          {"id":"image_edit","name":"Image editing","names":{"hi":"फ़ोटो एडिट"},"bots":[
            ${bot("PhotoFixBot", "Photo Fix", "Edit photos: filters, crop, retouch")},
            ${bot("BgEraseBot", "BG Erase", "Remove background from any image")},
            ${bot("CollageMakerBot", "Collage Maker", "Make a photo collage")}]},
          {"id":"ai","name":"AI assistants","bots":[
            ${bot("SmartChatHelperBot", "Smart Chat", "AI assistant chat that can also generate an image")},
            ${bot("CodeHelpBot", "Code Help", "Programming answers")}]},
          {"id":"music","name":"Music","bots":[
            ${bot("SongFinderBot", "Song Finder", "Find any song and lyrics")}]},
          {"id":"adult","name":"18+",${if (withAdultFlag) "\"adult\":true," else ""}"bots":[
            ${bot("AdultChatOneBot", "Companion One", "18+ chat", adult = withAdultFlag)},
            ${bot("AdultPicEditBot", "Companion Pics", "18+ image edit companion", adult = withAdultFlag)}]}
        ]}""".trimIndent()

    @Test fun updatedParsesDateAndIso() {
        assertEquals(java.time.LocalDate.of(2026, 11, 4).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), BotUpdated.parse("2026-11-04"))
        assertEquals(java.time.Instant.parse("2026-11-05T03:12:00Z").toEpochMilli(), BotUpdated.parse("2026-11-05T03:12:00Z"))
        assertEquals(java.time.Instant.parse("2026-11-05T03:12:00Z").toEpochMilli(), BotUpdated.parse("2026-11-05T08:42:00+05:30"))
        assertNotNull(BotUpdated.parse("2026-11-05T03:12:00.123Z"))
        assertNull(BotUpdated.parse("")); assertNull(BotUpdated.parse("yesterday")); assertNull(BotUpdated.parse(null))
        assertEquals("5 Nov, 8:42 AM", BotUpdated.label("2026-11-05T03:12:00Z", ZoneId.of("Asia/Kolkata"), Locale.US))
        assertEquals("4 Nov 2026", BotUpdated.label("2026-11-04", ZoneId.of("Asia/Kolkata"), Locale.US))
    }

    @Test fun freshestSourceWins() {
        val old = json("2026-11-04"); val new = json("2026-11-05T03:12:00Z")
        val a = BotsRepository.load({ u -> if (u.contains("ghostdrive-share")) old else new }, { null })!!
        assertEquals("the website copy is newer → it wins", "2026-11-05T03:12:00Z", a.dir.updated)
        assertEquals(BotsRepository.Source.WEBSITE, a.source)
        val b = BotsRepository.load({ u -> if (u.contains("ghostdrive-share")) new else old }, { null })!!
        assertEquals(BotsRepository.Source.NETWORK, b.source)
        val tie = BotsRepository.load({ old }, { null })!!
        assertEquals("tie → backend first", BotsRepository.Source.NETWORK, tie.source)
        val offline = BotsRepository.load({ null }, { old })!!
        assertEquals(BotsRepository.Source.CACHE, offline.source)
    }

    @Test fun adultCategoryEndToEnd() {
        for (flag in listOf(true, false)) {   // "adult" id counts as 18+ even if a list forgets the flag
            val dir = BotDirectoryParser.parse(json("2026-11-05T03:12:00Z", withAdultFlag = flag))!!
            assertEquals(8, dir.botCount)
            assertTrue(dir.hasAdult)
            val off = BotFilter.visible(dir, adultAllowed = false)
            assertFalse(off.any { it.id == "adult" })
            assertEquals(6, off.sumOf { it.bots.size })
            val on = BotFilter.visible(dir, adultAllowed = true)
            assertTrue(on.any { it.id == "adult" && it.adult })
            assertEquals(8, on.sumOf { it.bots.size })
            assertTrue(BotFilter.isAdult(dir, "AdultChatOneBot"))
        }
        val dir = BotDirectoryParser.parse(json("2026-11-05"))!!
        assertEquals("फ़ोटो एडिट", dir.categories.first().names["hi"])
    }

    @Test fun smartSearchRanksImageEditBotsAndRespects18Switch() {
        val dir = BotDirectoryParser.parse(json("2026-11-05"))!!
        val q = "image edit karne ke liye bot batao"
        assertTrue(BotSmartSearch.isNaturalQuery(q))
        val off = BotSmartSearch.local(BotFilter.visible(dir, false), q).map { it.bot.username }
        assertTrue(off.toString(), off.containsAll(listOf("PhotoFixBot", "BgEraseBot")))
        assertEquals("best match first", "PhotoFixBot", off.first())
        assertFalse("18+ hidden when the switch is off", off.any { it.startsWith("Adult") })
        assertFalse("music bot is not an image editor", "SongFinderBot" in off)
        val on = BotSmartSearch.local(BotFilter.visible(dir, true), q).map { it.bot.username }
        assertTrue("18+ edit bot shows when the switch is on", "AdultPicEditBot" in on)
        // gaana → music
        assertEquals(listOf("SongFinderBot"), BotSmartSearch.local(BotFilter.visible(dir, false), "gaana dhundne ke liye bot").map { it.bot.username })
        assertFalse(BotSmartSearch.isNaturalQuery("photofix"))
    }

    @Test fun onlineAnswerIsParsedSafely() {
        val dir = BotDirectoryParser.parse(json("2026-11-05"))!!
        val cats = BotFilter.visible(dir, false)
        val (list, flat) = BotSmartSearch.compactList(cats)
        assertEquals(6, flat.size)
        assertFalse("18+ never sent when off", list.contains("Adult"))
        val hits = BotSmartSearch.parseAnswer("2, 1, 99, 2, 0", flat)
        assertEquals(listOf("BgEraseBot", "PhotoFixBot"), hits.map { it.bot.username })
        val merged = BotSmartSearch.merge(hits, BotSmartSearch.local(cats, "photo edit bot"))
        assertEquals("BgEraseBot", merged.first().bot.username)
        assertEquals(merged.size, merged.map { it.bot.username }.toSet().size)
        assertTrue(BotSmartSearch.prompt("photo edit", list).contains("Never invent"))
    }
}
