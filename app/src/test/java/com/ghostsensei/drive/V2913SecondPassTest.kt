package com.ghostsensei.drive

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.ghostsensei.drive.ai.GoogleModels
import com.ghostsensei.drive.ai.OnlineAi
import com.ghostsensei.drive.data.ThemeStore
import com.ghostsensei.drive.ui.v3.PickerFilter
import com.ghostsensei.drive.ui.v3.StorePicker
import com.ghostsensei.drive.ui.v3.ThemeCardState
import com.ghostsensei.drive.ui.v3.ThemeCatalogV3
import com.ghostsensei.drive.ui.v3.ThemeThumbs
import com.ghostsensei.drive.ui.v3.ThemeV3Engine
import com.ghostsensei.drive.ui.v3.ThemeV3Prefs
import com.ghostsensei.drive.ui.v3.UiModeV3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v2.9.13 second pass: Live model walk, friendly errors, Speak gone, one UI, theme picker state, readable text on every theme. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V2913SecondPassTest {
    /** Leave no theme behind for the next test class (the theme scene animates, which keeps the test clock busy). */
    @org.junit.After fun clearThemes() {
        val a = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { ThemeV3Prefs.setTheme(a, null) }; runCatching { Graph.prefs.setStoreTheme(null) }; ThemeV3Prefs.resetForTest()
    }

    private val app get() = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun workingModelOrder() {
        assertEquals(listOf("gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-flash-lite-latest"), OnlineAi.MODELS.take(3))
        assertTrue(GoogleModels.thinkingOff("gemini-2.5-flash")); assertFalse(GoogleModels.thinkingOff("gemini-flash-lite-latest"))
    }

    @Test fun everyModelRefusalMovesOnButABadKeyStops() {
        val invalidArg = """{"error":{"code":400,"message":"Request contains an invalid argument.","status":"INVALID_ARGUMENT"}}"""
        assertTrue(OnlineAi.nextModelOn(400, invalidArg))
        assertTrue(OnlineAi.nextModelOn(404, """{"error":{"message":"no longer available to new users"}}"""))
        assertTrue(OnlineAi.nextModelOn(429, """{"error":{"status":"RESOURCE_EXHAUSTED"}}"""))
        assertTrue(OnlineAi.nextModelOn(503, """{"error":{"message":"high demand"}}"""))
        assertFalse(OnlineAi.nextModelOn(400, """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}"""))
    }

    @Test fun errorsNeverShowTheServicesRawWords() {
        val raw = "Request contains an invalid argument."
        for (code in listOf(400, 404, 429, 500, 503)) {
            val t = OnlineAi.errorText(code, """{"error":{"code":$code,"message":"$raw"}}""")
            assertFalse("code $code leaked: $t", t.contains(raw) || t.contains("invalid argument", ignoreCase = true))
            assertTrue(t.isNotBlank())
        }
    }

    @Test fun liveScreenShareIsGone() {
        // v2.9.17: Ghost AI Live (screen share) removed completely; read-aloud (phone TTS) stays
        assertTrue(runCatching { Class.forName("com.ghostsensei.drive.ai.live.LiveShare") }.isFailure)
        assertTrue(runCatching { Class.forName("com.ghostsensei.drive.ai.ui.VoiceOutput") }.isSuccess)
    }

    @Test fun oneUiForEveryone() {
        app.getSharedPreferences(ThemeV3Prefs.FILE, 0).edit().putString(ThemeV3Prefs.KEY_UI, "PREMIUM").commit()
        ThemeV3Prefs.resetForTest(); ThemeV3Prefs.load(app)
        assertEquals(UiModeV3.CLASSIC, ThemeV3Prefs.uiMode.value)
        assertFalse(app.getSharedPreferences(ThemeV3Prefs.FILE, 0).contains(ThemeV3Prefs.KEY_UI))
        ThemeV3Prefs.setUiMode(app, UiModeV3.PREMIUM)
        assertEquals(UiModeV3.CLASSIC, ThemeV3Prefs.uiMode.value)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05; val lb = b.luminance() + 0.05
        return (maxOf(la, lb) / minOf(la, lb)).toDouble()
    }

    /** Root/Kanha: file names were near-black on Synth Sunset. Primary text must be WCAG AA (≥ 4.5:1) on every theme. */
    @Test fun primaryTextIsReadableOnEveryTheme() {
        val bad = ArrayList<String>()
        for (t in ThemeCatalogV3.ALL) {
            val s = ThemeV3Engine.scheme(t, backdropBehind = false)
            val pairs = listOf(
                "onBackground/bg" to contrast(s.onBackground, Color(t.bg)), "onBackground/bg2" to contrast(s.onBackground, Color(t.bg2)),
                "onSurface/surface" to contrast(s.onSurface, s.surface), "onSurface/surfaceContainerHigh" to contrast(s.onSurface, s.surfaceContainerHigh),
            )
            pairs.filter { it.second < 4.5 }.forEach { bad += "${t.id} ${it.first} %.2f".format(it.second) }
        }
        assertTrue("low contrast: $bad", bad.isEmpty())
    }

    @Test fun themeStoreErrorsAreFriendly() {
        assertTrue(ThemeStore.errorText(ThemeStore.HttpError(404)).contains("server", ignoreCase = true))
        assertTrue(ThemeStore.errorText(java.net.UnknownHostException("x")).contains("internet", ignoreCase = true))
        assertTrue(ThemeStore.errorText(RuntimeException("boom")).isNotBlank())
        assertFalse(ThemeStore.errorText(RuntimeException("boom")).contains("boom"))
    }

    @Test fun pickerStateAndFilter() {
        val e1 = com.ghostsensei.drive.data.ThemeEntry(id = "a", name = "A", preview = "p/a.webp", file = "t/a.json", bytes = 43_000)
        val e2 = com.ghostsensei.drive.data.ThemeEntry(id = "b", name = "B", preview = "p/b.webp", file = "t/b.json")
        val sp = StorePicker(com.ghostsensei.drive.data.ThemeIndex(themes = listOf(e1, e2)), null, installed = setOf("b"), applied = null)
        assertEquals(listOf("a", "b"), sp.visible(PickerFilter.ALL).map { it.id })
        assertEquals(listOf("b"), sp.visible(PickerFilter.DOWNLOADED).map { it.id })
        assertEquals(ThemeCardState.S.APPLIED, ThemeCardState.of(applied = true, installed = true, downloading = false))
        assertEquals(ThemeCardState.S.DOWNLOADING, ThemeCardState.of(false, false, true))
        assertEquals(ThemeCardState.S.DOWNLOADED, ThemeCardState.of(false, true, false))
        assertEquals(ThemeCardState.S.NOT_DOWNLOADED, ThemeCardState.of(false, false, false))
        assertTrue(ThemeCardState.label(ThemeCardState.S.NOT_DOWNLOADED, 43_000).startsWith("⬇"))
    }

    @Test fun thumbnailsAreDownsampled() {
        assertEquals(1, ThemeThumbs.sampleSize(240, 427, 360))
        assertEquals(2, ThemeThumbs.sampleSize(1080, 1920, 600))
        assertEquals(4, ThemeThumbs.sampleSize(1080, 1920, 360))
    }

    @Test fun sceneStaysVisibleOnMainScreens() {
        for (t in ThemeCatalogV3.ALL.filter { it.isAnimated }) assertTrue(t.id, ThemeV3Engine.veilAlpha(t) <= 0.3f)
    }
}
