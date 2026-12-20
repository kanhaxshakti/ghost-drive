package com.ghostsensei.drive

import android.content.Context
import androidx.activity.compose.setContent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import com.ghostsensei.drive.ui.v3.ThemeV3Prefs
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * v2.9.13: the REAL Drive / Files screen under each theme (not a mock), for root QC and to catch
 * "theme only changes colours" and unreadable file names. Shots only when -Dgd.shots=<dir> is set.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RealThemeShotsTest {
    /** Leave no theme behind for the next test class (the theme scene animates, which keeps the test clock busy). */
    @org.junit.After fun clearThemes() {
        val a = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { ThemeV3Prefs.setTheme(a, null) }; runCatching { Graph.prefs.setStoreTheme(null) }; ThemeV3Prefs.resetForTest()
        com.ghostsensei.drive.ui.v3.ThemeLibrary.resetForTest()
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun seed() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        runBlocking {
            Graph.repo.dao.upsertFolders(listOf(FolderEntity("f1", "Folder_A", null, 1L), FolderEntity("f2", "Folder_B", null, 2L, true)))
            Graph.repo.dao.upsertItems((1..14).map { i ->
                val kind = listOf("VIDEO", "IMAGE", "PDF", "AUDIO", "VIDEO")[i % 5]
                val ext = mapOf("VIDEO" to "mp4", "IMAGE" to "jpg", "PDF" to "pdf", "AUDIO" to "mp3")[kind]
                ItemEntity(i.toLong(), 1_700_000_000_000L + i * 1000L, kind, "%s_%02d.%s".format(if (kind == "VIDEO") "Video" else "File", i, ext), "video/mp4", i * 7_340_000L, "",
                    i, null, null, 1920, 1080, 60, false, folderId = null, starred = i % 4 == 0)
            })
        }
    }

    private fun shot(dir: File, name: String) {
        runCatching {
            val v = rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
            val out = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            File(dir, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    @Test fun realDriveScreenPerTheme() {
        val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        seed()
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        ThemeV3Prefs.resetForTest(); ThemeV3Prefs.load(app); ThemeV3Prefs.setTheme(app, null); Graph.prefs.setStoreTheme(null)
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface { DriveScreen(vm, onEvent = {}, onSettings = {}) } } } }
        rule.waitForIdle()
        val ids = (System.getProperty("gd.themes")?.takeIf { it.isNotBlank() }?.split(",")
            ?: listOf("", "neon-synth", "neon-rain", "neon-arcade", "prime-royal", "prime-pearl", "prime-sapphire"))
        for (id in ids) {
            rule.runOnUiThread { ThemeV3Prefs.setTheme(app, id.ifBlank { null }) }
            rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
            if (dir != null) {
                rule.runOnUiThread { vm.tab.value = com.ghostsensei.drive.ui.Tab.HOME }; rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
                shot(dir, "home_" + (id.ifBlank { "default" }) + ".png")
                rule.runOnUiThread { vm.tab.value = com.ghostsensei.drive.ui.Tab.FILES }; rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
                shot(dir, "files_" + (id.ifBlank { "default" }) + ".png")
            }
        }
    }

    /**
     * The merged theme screen end-to-end: list (still thumbnails) → built-in theme detail → Apply; then an ONLINE theme:
     * detail → Download (real file from the Ghost Drive site) → Downloaded ✓ + Apply → it becomes the one theme on.
     * Needs internet for the online part (skipped quietly when the site can't be reached).
     */
    @Test fun mergedThemeScreenDownloadAndApply() {
        val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        seed()
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        ThemeV3Prefs.resetForTest(); ThemeV3Prefs.load(app)
        com.ghostsensei.drive.ui.v3.ThemeLibrary.resetForTest()
        rule.runOnUiThread { ThemeV3Prefs.setTheme(app, "neon-synth") }
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface { com.ghostsensei.drive.ui.v3.ThemePickerV3Screen(onBack = {}) } } } }
        rule.waitForIdle()
        if (dir != null) shot(dir, "picker_list.png")
        rule.onNodeWithTag("theme_picker_v3").performScrollToNode(hasTestTag("theme_card_neon-rain"))
        rule.onNodeWithTag("theme_card_neon-rain").performClick(); rule.waitForIdle()
        if (dir != null) shot(dir, "picker_detail_builtin.png")
        // v2.9.15: a built-in theme is downloaded first, then applied
        rule.onNodeWithTag("download_btn").performClick()
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("apply_btn")).fetchSemanticsNodes().isNotEmpty() }
        org.junit.Assert.assertTrue(com.ghostsensei.drive.ui.v3.ThemeLibrary.installed.value.contains("neon-rain"))
        rule.onNodeWithTag("apply_btn").performClick(); rule.waitForIdle()
        org.junit.Assert.assertEquals("neon-rain", ThemeV3Prefs.themeId.value)
        // back to the list, then an online theme
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        val online = runCatching { rule.waitUntil(20_000) { runCatching { rule.onNodeWithTag("theme_picker_v3").performScrollToNode(hasTestTag("store_card_ghost-prime")); true }.getOrDefault(false) } }.isSuccess
        if (!online) { System.err.println("theme site not reachable: online part skipped"); return }
        if (dir != null) shot(dir, "picker_list_online.png")
        rule.onNodeWithTag("store_card_ghost-prime").performClick(); rule.waitForIdle()
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("download_btn")).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodes(hasTestTag("apply_btn")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1500); rule.waitForIdle()
        if (dir != null) shot(dir, "picker_detail_online.png")
        if (rule.onAllNodes(hasTestTag("download_btn")).fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag("download_btn").performClick()
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("apply_btn")).fetchSemanticsNodes().isNotEmpty() }
        if (dir != null) shot(dir, "picker_detail_downloaded.png")
        rule.onNodeWithTag("apply_btn").performClick(); rule.waitForIdle()
        org.junit.Assert.assertEquals("ghost-prime", Graph.prefs.storeTheme.value)
        org.junit.Assert.assertEquals(null, ThemeV3Prefs.themeId.value)   // the built-in theme no longer wins over the download
        org.junit.Assert.assertTrue(java.io.File(com.ghostsensei.drive.data.ThemeStore.dir(app), "ghost-prime/theme.json").isFile)
    }
}
