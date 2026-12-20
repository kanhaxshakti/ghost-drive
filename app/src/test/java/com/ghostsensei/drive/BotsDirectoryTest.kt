package com.ghostsensei.drive

import com.ghostsensei.drive.bots.BotDirectoryParser
import com.ghostsensei.drive.bots.BotFilter
import com.ghostsensei.drive.bots.BotText
import com.ghostsensei.drive.bots.BotsRepository
import com.ghostsensei.drive.bots.FreeTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v2.9.9 Bots directory: parsing, language fallback, All/category chips, search, 18+ filtering, starred order. */
class BotsDirectoryTest {
    private val sample = """
    {"version":3,"updated":"2026-11-03","extra":{"x":1},"categories":[
      {"id":"ai","name":"AI assistants","icon":"ai","adult":false,"name_hinglish":"AI sahayak","bots":[
        {"username":"GrokAI","name":"Grok","desc_en":"Chat with Grok.","desc_hi":"Grok se baat karo.","free":"freemium","official":true,"tg_verified_badge":false,"notes":"Asks for phone number.","newfield":[1,2]},
        {"username":"@helperbot","name":"Helper","desc_en":"Helps.","free":true,"official":false,"tg_verified_badge":true},
        {"username":"bad name!","name":"x","desc_en":"x"},
        {"name":"no username"}
      ]},
      {"id":"x18","name":"Adult","adult":true,"bots":[{"username":"Spicy18Bot","name":"Spicy","desc_en":"18+ stuff","free":false}]},
      {"id":"tools","name":"Tools","adult":false,"bots":[
        {"username":"QRBot","name":"QR","desc_en":"Make QR codes.","desc_bn":"QR বানান","free":true},
        {"username":"grokai","name":"dup","desc_en":"duplicate of GrokAI"},
        {"username":"NsfwToolBot","name":"N","desc_en":"adult bot in a normal category","adult":true}
      ]},
      {"id":"empty","name":"Empty","bots":[]},
      "junk"
    ]}
    """.trimIndent()

    @Test fun parsesTolerantly() {
        val d = BotDirectoryParser.parse(sample)!!
        assertEquals(3, d.version)
        assertEquals(listOf("ai", "x18", "tools", "empty"), d.categories.map { it.id })
        val ai = d.categories[0]
        assertEquals(listOf("GrokAI", "helperbot"), ai.bots.map { it.username })
        assertEquals(FreeTag.FREEMIUM, ai.bots[0].free)
        assertEquals(FreeTag.FREE, ai.bots[1].free)
        assertEquals(FreeTag.PAID, d.categories[1].bots[0].free)
        assertTrue(ai.bots[0].badge)        // official
        assertTrue(ai.bots[1].badge)        // blue check
        assertEquals("Asks for phone number.", ai.bots[0].notes)
        // a bot sits in exactly one category: the later duplicate is dropped
        assertEquals(listOf("QRBot", "NsfwToolBot"), d.categories[2].bots.map { it.username })
        assertTrue(d.hasAdult)
        assertEquals("tg://resolve?domain=GrokAI", ai.bots[0].tgLink)
        assertEquals("https://t.me/GrokAI", ai.bots[0].webLink)
    }

    @Test fun rejectsGarbage() {
        assertNull(BotDirectoryParser.parse(null))
        assertNull(BotDirectoryParser.parse(""))
        assertNull(BotDirectoryParser.parse("<html>502 Bad Gateway</html>"))
        assertNull(BotDirectoryParser.parse("""{"ok":true}"""))
        assertNull(BotDirectoryParser.parse("""{"categories":[]}"""))
        assertNull(BotDirectoryParser.parse("{" + " ".repeat(BotDirectoryParser.MAX_BYTES) + "}"))
    }

    @Test fun descriptionFallsBackToEnglish() {
        val d = BotDirectoryParser.parse(sample)!!
        val grok = d.categories[0].bots[0]; val qr = d.categories[2].bots[0]
        assertEquals("Chat with Grok.", BotText.description(grok, "en"))
        assertEquals("Grok se baat karo.", BotText.description(grok, "hinglish"))
        assertEquals("Grok se baat karo.", BotText.description(grok, "hi"))
        assertEquals("Chat with Grok.", BotText.description(grok, "ta"))
        assertEquals("QR বানান", BotText.description(qr, "bn"))
        assertEquals("Make QR codes.", BotText.description(qr, "hinglish"))   // no desc_hi -> English
        assertEquals("AI sahayak", BotText.categoryName(d.categories[0], "hinglish"))
        assertEquals("AI assistants", BotText.categoryName(d.categories[0], "en"))
    }

    @Test fun adultGateHidesAdultCategoriesAndBots() {
        val d = BotDirectoryParser.parse(sample)!!
        val kid = BotFilter.visible(d, adultAllowed = false)
        assertEquals(listOf("ai", "tools"), kid.map { it.id })          // 18+ category and empty category hidden
        assertEquals(listOf("QRBot"), kid.first { it.id == "tools" }.bots.map { it.username })
        val adult = BotFilter.visible(d, adultAllowed = true)
        assertEquals(listOf("ai", "x18", "tools"), adult.map { it.id })
        assertEquals(2, adult.first { it.id == "tools" }.bots.size)
        assertTrue(BotFilter.isAdult(d, "Spicy18Bot"))
        assertTrue(BotFilter.isAdult(d, "nsfwtoolbot"))
        assertFalse(BotFilter.isAdult(d, "QRBot"))
        assertEquals(emptyList<Any>(), BotFilter.visible(null, true))
    }

    @Test fun allChipShowsEveryCategoryGroupedThenOneChipPerCategory() {
        val cats = BotFilter.visible(BotDirectoryParser.parse(sample)!!, false)
        assertEquals(cats, BotFilter.forChip(cats, BotFilter.ALL))
        assertEquals(listOf("tools"), BotFilter.forChip(cats, "tools").map { it.id })
        assertEquals(emptyList<Any>(), BotFilter.forChip(cats, "nope"))
    }

    @Test fun search() {
        val cats = BotFilter.visible(BotDirectoryParser.parse(sample)!!, false)
        assertEquals(listOf("GrokAI"), BotFilter.search(cats, "@grok", "en").flatMap { it.bots }.map { it.username })
        assertEquals(listOf("QRBot"), BotFilter.search(cats, "qr codes", "hinglish").flatMap { it.bots }.map { it.username })
        assertEquals(cats, BotFilter.search(cats, "  ", "en"))
        assertTrue(BotFilter.search(cats, "zzzz", "en").isEmpty())
    }

    @Test fun starredInDirectoryOrderAndHiddenOnesLeftOut() {
        val d = BotDirectoryParser.parse(sample)!!
        val s = setOf("qrbot", "grokai", "spicy18bot", "gone_bot")
        assertEquals(listOf("GrokAI", "QRBot"), BotFilter.starred(BotFilter.visible(d, false), s).map { it.username })
        assertEquals(listOf("GrokAI", "Spicy18Bot", "QRBot"), BotFilter.starred(BotFilter.visible(d, true), s).map { it.username })
    }

    @Test fun repositoryOrderBackendThenWebsiteThenCache() {
        val good = sample
        val calls = ArrayList<String>()
        var r = BotsRepository.load({ calls += it; if (it.contains("ghostdrive-share")) good else null }, { null })!!
        assertEquals(BotsRepository.Source.NETWORK, r.source); assertNotNull(r.bodyToCache)
        assertEquals(2, calls.size) // v2.9.22: both sources are read, the newer "updated" wins, a tie goes to the backend
        r = BotsRepository.load({ if (it.contains("ghostdrive-share")) "<html>oops</html>" else good }, { null })!!
        assertEquals(BotsRepository.Source.WEBSITE, r.source)
        r = BotsRepository.load({ throw java.io.IOException("offline") }, { good })!!
        assertEquals(BotsRepository.Source.CACHE, r.source); assertNull(r.bodyToCache)
        assertNull(BotsRepository.load({ null }, { "garbage" }))
    }

    @Test fun realDirectoryFileParses() {
        val f = listOf("src/test/resources/bots_sample.json", "app/src/test/resources/bots_sample.json").map(::File).firstOrNull { it.isFile } ?: return
        val d = BotDirectoryParser.parse(f.readText())!!
        assertEquals(13, d.categories.size)
        assertEquals(80, d.botCount)
        assertFalse(d.hasAdult)
        assertEquals(80, BotFilter.visible(d, false).sumOf { it.bots.size })
    }
}
