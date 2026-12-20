package com.ghostsensei.drive

import com.ghostsensei.drive.data.AppFonts
import com.ghostsensei.drive.data.ThemeEntry
import com.ghostsensei.drive.data.ThemeIndex
import com.ghostsensei.drive.ui.v3.MotionV3
import com.ghostsensei.drive.ui.v3.PickerFilter
import com.ghostsensei.drive.ui.v3.PreviewPage
import com.ghostsensei.drive.ui.v3.StorePicker
import com.ghostsensei.drive.ui.v3.ThemeButton
import com.ghostsensei.drive.ui.v3.ThemeCardState
import com.ghostsensei.drive.ui.v3.ThemeCatalogV3
import com.ghostsensei.drive.ui.v3.ThemeFamily
import com.ghostsensei.drive.ui.v3.ThemeLibrary
import com.ghostsensei.drive.ui.v3.TiltFilter
import com.ghostsensei.drive.ui.v3.previewPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** v2.9.15/16: one download flow for every theme, 3 tabs, nothing Premium (2.9.16), tilt filter, fonts, Find bots. */
class V2915ThemesFontsTest {

    @Test fun everyBuiltInThemeStartsNotDownloadedExceptTheAppliedOne() {
        assertEquals(emptySet<String>(), ThemeLibrary.migrate(emptySet(), null))
        assertEquals(setOf("neon-synth"), ThemeLibrary.migrate(emptySet(), "neon-synth"))   // update: the theme that is on stays
        assertEquals(emptySet<String>(), ThemeLibrary.migrate(emptySet(), "not-a-theme"))
        // card for a not-downloaded built-in = Download, never "Downloaded ✓"
        val st = ThemeCardState.of(applied = false, installed = false, downloading = false)
        assertEquals(ThemeCardState.S.NOT_DOWNLOADED, st)
        assertTrue(ThemeCardState.label(st).startsWith("⬇"))
        assertFalse(ThemeCardState.label(st).contains("built in"))
    }

    @Test fun buttonFlowDownloadThenApplyThenApplied() {
        assertEquals(ThemeButton.S.DOWNLOAD, ThemeButton.of(installed = false, downloading = false, applied = false))
        assertEquals(ThemeButton.S.DOWNLOADING, ThemeButton.of(installed = false, downloading = true, applied = false))
        assertEquals(ThemeButton.S.APPLY, ThemeButton.of(installed = true, downloading = false, applied = false))
        assertEquals(ThemeButton.S.APPLIED, ThemeButton.of(installed = true, downloading = false, applied = true))
        // v2.9.16: no locked state at all
        assertEquals(4, ThemeButton.S.entries.size)
        assertTrue(ThemeButton.S.entries.none { ThemeButton.label(it).contains("Premium") || ThemeButton.label(it).contains("👑") })
        assertTrue(ThemeButton.label(ThemeButton.S.DOWNLOADING, 0.42f).endsWith("42%"))
    }

    @Test fun downloadedTabShowsOnlyDownloads() {
        val e1 = ThemeEntry(id = "a", name = "A", preview = "p/a", file = "t/a")
        val e2 = ThemeEntry(id = "b", name = "B", preview = "p/b", file = "t/b")
        // nothing downloaded → empty (the 58 built-ins and Original are NOT there)
        assertTrue(ThemeLibrary.downloadedKeys(emptySet(), emptySet(), listOf("a", "b")).isEmpty())
        // 2 downloaded → exactly those 2
        val two = ThemeLibrary.downloadedKeys(setOf("neon-rain"), setOf("b"), listOf("a", "b"))
        assertEquals(listOf("v3:neon-rain", "store:b"), two)
        val sp = StorePicker(ThemeIndex(themes = listOf(e1, e2)), null, installed = setOf("b"), applied = null, favourites = setOf("store:a"))
        assertEquals(listOf("b"), sp.visible(PickerFilter.DOWNLOADED).map { it.id })
        assertEquals(listOf("a"), sp.visible(PickerFilter.FAVOURITES).map { it.id })
        assertEquals(3, PickerFilter.entries.size)
    }

    @Test fun favouritesToggleAndOrder() {
        var favs = ThemeLibrary.toggled(emptySet(), "v3:neon-rain")
        favs = ThemeLibrary.toggled(favs, "original")
        favs = ThemeLibrary.toggled(favs, "store:b")
        assertEquals(listOf("original", "v3:neon-rain", "store:b"), ThemeLibrary.favouriteKeys(favs, listOf("a", "b")))
        favs = ThemeLibrary.toggled(favs, "v3:neon-rain")
        assertFalse("v3:neon-rain" in favs)
    }

    @Test fun v2916NothingIsPremium() {
        // Prime + 3D themes are still in the catalog, just free; card states carry no Premium word or crown
        assertTrue(ThemeCatalogV3.ALL.count { it.family == ThemeFamily.GHOST_PRIME || it.family == ThemeFamily.THREE_D } >= 10)
        assertTrue(ThemeCardState.S.entries.none { ThemeCardState.label(it).contains("Premium") || ThemeCardState.label(it).contains("👑") })
        assertTrue(AppFonts.S.entries.none { it.name.contains("PREMIUM") })
    }

    @Test fun packRoundTripAndPageContent() {
        val t = ThemeCatalogV3.get("neon-rain")!!
        assertTrue(ThemeLibrary.packValid(t, ThemeLibrary.packJson(t)))
        assertFalse(ThemeLibrary.packValid(t, ThemeLibrary.packJson(t).dropLast(3)))
        assertFalse(ThemeLibrary.packValid(t, null))
        assertEquals(5, previewPages(false).size); assertEquals(PreviewPage.HOME, previewPages(false).first())
        assertEquals(PreviewPage.PICTURE, previewPages(true).first())
        assertTrue(ThemeLibrary.tags(t).contains("Neon"))
        val like = ThemeLibrary.similar(t)
        assertTrue(like.isNotEmpty() && like.none { it.id == t.id } && like.size <= 6)
    }

    @Test fun tiltIsSmoothNoJitterAndCentred() {
        val f = TiltFilter()
        val rnd = java.util.Random(7)
        // phone held still at an angle, sensor noise ±0.05 m/s² → stays at the centre (dead-zone + baseline)
        var maxAbs = 0f
        repeat(400) { val (x, y) = f.step(2.0f + (rnd.nextFloat() - 0.5f) * 0.1f, 6.5f + (rnd.nextFloat() - 0.5f) * 0.1f); maxAbs = maxOf(maxAbs, abs(x), abs(y)) }
        assertTrue("jitter $maxAbs", maxAbs < 0.02f)
        // a real tilt moves smoothly: every step is small, and it gets there
        var last = f.x; var maxStep = 0f; var reached = 0f
        repeat(60) { val (x, _) = f.step(2.0f - 2.0f, 6.5f); maxStep = maxOf(maxStep, abs(x - last)); last = x; reached = x }
        assertTrue("moved $reached", abs(reached) > 0.25f)
        assertTrue("step $maxStep", maxStep < 0.15f)
        // held there, the rest point slowly follows the hand back towards the middle
        repeat(1500) { f.step(0f, 6.5f) }
        assertTrue(abs(f.x) < abs(reached))
        f.reset(); assertEquals(0f, f.x, 0f)
    }

    @Test fun fontsCatalogStatesAndFileCheck() {
        assertTrue(AppFonts.ALL.size in 6..10)
        assertTrue(AppFonts.ALL.all { f -> f.files.all { it.first.endsWith(".ttf") } && f.bytes in 100_000..1_000_000 })
        assertTrue(AppFonts.looksLikeFont(byteArrayOf(0, 1, 0, 0, 9)))
        assertTrue(AppFonts.looksLikeFont("OTTO".toByteArray()))
        assertFalse(AppFonts.looksLikeFont("<html>".toByteArray()))
        val kalam = AppFonts.BY_ID["kalam"]!!; val pop = AppFonts.BY_ID["poppins"]!!
        assertEquals(AppFonts.S.APPLIED, AppFonts.state(null, emptySet(), AppFonts.DEFAULT, false))
        assertEquals(AppFonts.S.DOWNLOAD, AppFonts.state(pop, emptySet(), AppFonts.DEFAULT, false))
        assertEquals(AppFonts.S.APPLY, AppFonts.state(pop, setOf("poppins"), AppFonts.DEFAULT, false))
        assertEquals(AppFonts.S.APPLIED, AppFonts.state(pop, setOf("poppins"), "poppins", false))
        assertEquals(AppFonts.S.DOWNLOAD, AppFonts.state(kalam, emptySet(), AppFonts.DEFAULT, false)) // v2.9.16: free
        assertEquals(AppFonts.S.DOWNLOADING, AppFonts.state(pop, emptySet(), AppFonts.DEFAULT, true))
        assertTrue(com.ghostsensei.drive.ui.settings.Licences.LIBRARIES.any { it.second.contains("Open Font License") && it.first.contains("Poppins") })
    }
}
