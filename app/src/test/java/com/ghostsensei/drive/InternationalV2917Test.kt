package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.UiLocale
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.SettingsScreen
import com.ghostsensei.drive.ui.settings.LanguagePage
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * v2.9.17 International languages: the picker's "International" group, right-to-left Arabic/Persian, and the real
 * Settings / Language / Drive screens rendered in Arabic, Persian, Japanese, Spanish, Thai and Chinese.
 * PNGs only when -Dgd.shots=<dir> (GD_SHOTS) is set.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InternationalV2917Test {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @After fun backToEnglish() { runCatching { rule.runOnUiThread { Graph.prefs.chooseLanguage(UiLocale.ENGLISH) } } }

    private val dir: File? = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    private fun seed(l: UiLocale) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        rule.runOnUiThread { Graph.prefs.chooseLanguage(l) }
        runBlocking {
            Graph.repo.dao.upsertFolders(listOf(FolderEntity("f1", "Travel", null, 1L), FolderEntity("f2", "Work", null, 2L)))
            Graph.repo.dao.upsertItems((1..10).map { i ->
                val kind = listOf("VIDEO", "IMAGE", "PDF", "AUDIO", "VIDEO")[i % 5]
                val ext = mapOf("VIDEO" to "mp4", "IMAGE" to "jpg", "PDF" to "pdf", "AUDIO" to "mp3")[kind]
                ItemEntity(i.toLong(), 1_700_000_000_000L + i * 1000L, kind, "%s_%02d.%s".format(if (kind == "VIDEO") "Video" else "File", i, ext), "video/mp4", i * 7_340_000L, "",
                    i, null, null, 1920, 1080, 60, false, folderId = null, starred = i % 4 == 0)
            })
        }
    }

    private fun shot(name: String) {
        val d = dir ?: return
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
            val out = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            File(d, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    /** Renders Language page, Settings and Drive in [l]; returns the Compose layout direction seen. */
    private fun renderAll(l: UiLocale): LayoutDirection {
        seed(l)
        var seen = LayoutDirection.Ltr
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface {
            seen = LocalLayoutDirection.current
            Column(Modifier.verticalScroll(rememberScrollState())) { LanguagePage() }
        } } } }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        shot("language_${l.tag}.png")
        // the same page scrolled to the bottom: the "International" group
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface {
            Column(Modifier.verticalScroll(rememberScrollState(1_000_000))) { LanguagePage() }
        } } } }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        shot("language_${l.tag}_international.png")
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface { SettingsScreen(vm) {} } } } }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        shot("settings_${l.tag}.png")
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface { DriveScreen(vm, onEvent = {}, onSettings = {}) } } } }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("drive_${l.tag}.png")
        return seen
    }

    private fun str(id: Int) = rule.activity.getString(id)

    @Test fun pickerListsInternationalAfterIndian() {
        seed(UiLocale.ENGLISH)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface {
            Column(Modifier.verticalScroll(rememberScrollState())) { LanguagePage() }
        } } } }
        rule.waitForIdle()
        val header = rule.onNodeWithText("🌍 International").assertExists().getUnclippedBoundsInRoot().top
        UiLocale.world.forEach { l -> assertTrue("${l.tag} under International", rule.onNodeWithTag("lang_" + l.tag).assertExists().getUnclippedBoundsInRoot().top > header) }
        UiLocale.indian.forEach { l -> assertTrue("${l.tag} above International", rule.onNodeWithTag("lang_" + l.tag).assertExists().getUnclippedBoundsInRoot().top < header) }
        rule.onNodeWithText("日本語").assertExists(); rule.onNodeWithText("العربية").assertExists(); rule.onNodeWithText("Español").assertExists()
        shot("language_picker_en.png")
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface {
            Column(Modifier.verticalScroll(rememberScrollState(1_000_000))) { LanguagePage() }
        } } } }
        rule.waitForIdle()
        shot("language_picker_en_international.png")
    }

    @Test @Config(qualifiers = "ar-w411dp-h891dp-xxhdpi") fun arabicIsRightToLeft() {
        val dirSeen = renderAll(UiLocale.ARABIC)
        assertEquals(View.LAYOUT_DIRECTION_RTL, rule.activity.resources.configuration.layoutDirection)
        assertEquals(LayoutDirection.Rtl, dirSeen)
        assertNotEquals("Settings", str(R.string.settings_title))
    }

    @Test @Config(qualifiers = "fa-w411dp-h891dp-xxhdpi") fun persianIsRightToLeft() {
        val dirSeen = renderAll(UiLocale.PERSIAN)
        assertEquals(View.LAYOUT_DIRECTION_RTL, rule.activity.resources.configuration.layoutDirection)
        assertEquals(LayoutDirection.Rtl, dirSeen)
        assertNotEquals("Settings", str(R.string.settings_title))
    }

    @Test @Config(qualifiers = "ja-w411dp-h891dp-xxhdpi") fun japaneseLeftToRight() {
        assertEquals(LayoutDirection.Ltr, renderAll(UiLocale.JAPANESE))
        assertNotEquals("Settings", str(R.string.settings_title))
    }

    @Test @Config(qualifiers = "es-w411dp-h891dp-xxhdpi") fun spanish() {
        assertEquals(LayoutDirection.Ltr, renderAll(UiLocale.SPANISH))
        assertNotEquals("Settings", str(R.string.settings_title))
    }

    @Test @Config(qualifiers = "th-w411dp-h891dp-xxhdpi") fun thai() { assertEquals(LayoutDirection.Ltr, renderAll(UiLocale.THAI)) }

    @Test @Config(qualifiers = "zh-rCN-w411dp-h891dp-xxhdpi") fun chinese() { assertEquals(LayoutDirection.Ltr, renderAll(UiLocale.CHINESE_SIMPLIFIED)) }
}
