package com.ghostsensei.drive

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.compose.setContent
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.SettingsScreen
import com.ghostsensei.drive.ui.Tab
import com.ghostsensei.drive.ui.theme.GhostTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A phone that is already logged in (v2.0/v2.1 -> update): renders the real Drive screens with data,
 * every tab, and Settings. The first-run LaunchTest never reaches these.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LoggedInScreensTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun seed() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        // v2.1 left these in ghost_ui
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit()
            .putString("lang", "hi-Latn").putInt("cache_cap_mb", 300).putString("orders", "{\"root\":[\"m:1\"]}")
            .putString("playlists", "[]").putString("bookmarks", "{}").putInt("aspect", 1).putBoolean("bg_play", false)
            .putString("theme", "SYSTEM").commit()
        Graph.init(app)
        runBlocking {
            Graph.repo.dao.upsertFolders(listOf(FolderEntity("f1", "Anime", null, 1L), FolderEntity("f2", "Naruto", "f1", 2L, true)))
            Graph.repo.dao.upsertItems((1..30).map { i ->
                val kind = listOf("VIDEO", "IMAGE", "PDF", "AUDIO", "OTHER")[i % 5]
                ItemEntity(i.toLong(), 1_700_000_000_000L + i * 1000L, kind, "file_$i.bin", "video/mp4", i * 1_000_000L, "",
                    i, null, null, 1920, 1080, 60, false, folderId = if (i % 3 == 0) "f1" else null, starred = i % 4 == 0)
            })
        }
    }

    @Test fun driveTabsRender() {
        seed()
        val vm = DriveViewModel(ApplicationProvider.getApplicationContext())
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { DriveScreen(vm, onEvent = {}, onSettings = {}) } } }
        rule.waitForIdle()
        for (t in Tab.values()) { vm.tab.value = t; rule.waitForIdle() }
        vm.folderStack.value = listOf("f1"); rule.waitForIdle()
        vm.grid.value; Graph.prefs.setGrid(true); rule.waitForIdle()
    }

    @Test fun settingsRender() {
        seed()
        val vm = DriveViewModel(ApplicationProvider.getApplicationContext())
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.LIGHT) { SettingsScreen(vm) {} } } }
        rule.waitForIdle()
    }

    /** v2.4: the AI chat (history, suggestions, an instant how-to answer) and both editors render without crashing. */
    @Test fun aiSheetAndEditorsRender() {
        seed()
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { DriveScreen(vm, onEvent = {}, onSettings = {}) } } }
        rule.waitForIdle()
        vm.showAiSheet.value = true; rule.waitForIdle()
        // a how-to goes through the parser + guide only (no Telegram, no model) and lands in history
        val sid = runBlocking { com.ghostsensei.drive.ai.AiChat.send(app, null, "How do I boost volume to 200%?", com.ghostsensei.drive.ai.AiChat.Ctx()) }
        val msgs = runBlocking { com.ghostsensei.drive.ai.AiChat.dao.lastMessages(sid, 5) }
        org.junit.Assert.assertEquals(2, msgs.size)
        org.junit.Assert.assertTrue(msgs.first { !it.fromUser }.text.contains("200%"))
        rule.waitForIdle()
        vm.showAiSheet.value = false; rule.waitForIdle()
        com.ghostsensei.drive.ai.EditorBus.open.value = 1L   // file_1: IMAGE (i % 5 == 1)
        rule.waitForIdle()
        com.ghostsensei.drive.ai.EditorBus.open.value = null; rule.waitForIdle()
        com.ghostsensei.drive.ai.EditorBus.open.value = 5L   // file_5: VIDEO
        rule.waitForIdle()
        com.ghostsensei.drive.ai.EditorBus.open.value = null; rule.waitForIdle()
    }
}
