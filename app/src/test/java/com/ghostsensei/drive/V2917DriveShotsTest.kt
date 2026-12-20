package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.DeleteChoiceDialog
import com.ghostsensei.drive.ui.FolderOps
import com.ghostsensei.drive.ui.SelectionLogic
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v2.9.17 Drive dialogs + Bots screen without the server search. Shots only when -Dgd.shots=<dir> is set. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V2917DriveShotsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    private fun save(bmp: Bitmap, name: String) {
        val d = dir ?: return
        File(d, name).outputStream().use { Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun shotDialog(name: String) {
        if (dir == null) return
        runCatching {
            val v = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            save(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { b ->
                android.graphics.Canvas(b).let { c -> c.drawColor(android.graphics.Color.rgb(18, 18, 24)); v.draw(c) }
            }, name)
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }
    private fun shotScreen(name: String) {
        if (dir == null) return
        runCatching {
            val v = rule.activity.window.decorView
            save(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }, name)
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }
    private fun idle() { rule.mainClock.advanceTimeBy(600); rule.waitForIdle() }
    private fun has(text: String) = rule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun open(screen: @androidx.compose.runtime.Composable () -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        runCatching { Graph.prefs.setLang(AppLang.ENGLISH) }
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { AppRootSurface { screen() } } } }
        idle()
    }

    private fun item(id: Long, kind: String, folder: String? = null) = ItemEntity(id, id, kind, "clip$id.mp4", "", 1000, "", 0, null, null, 0, 0, 0, false, folderId = folder)

    @Test fun deleteDialogsShowExactCounts() {
        val vids = listOf(DriveItem.File(item(1, "VIDEO")), DriveItem.File(item(2, "VIDEO")), DriveItem.File(item(3, "VIDEO")))
        val label = SelectionLogic.deleteLabel(vids).first
        open { DeleteChoiceDialog(label = label, onDismiss = {}, onBin = {}, onPermanent = {}, count = 3) }
        assertTrue(has("Delete 3 videos?"))
        assertTrue(has("Move to Bin (3)"))
        shotDialog("delete_3_videos.png")
        rule.onNodeWithTag("delete_permanent").performClick(); idle()
        assertTrue(has("These 3 file(s) will be deleted from your Telegram too and cannot be recovered"))
        shotDialog("delete_3_videos_permanent_confirm.png")
    }

    @Test fun folderDeleteOffersDismantleAndCounts() {
        val f = FolderEntity("T", "Trash", null, 0)
        val inside = listOf(item(1, "IMAGE", "T"), item(2, "IMAGE", "T"), item(3, "IMAGE", "T"), item(4, "IMAGE", "T"))
        val sc = FolderOps.scope(listOf(DriveItem.Folder(f)), listOf(f), inside)
        val what = FolderOps.label(sc)
        var dismantled = false
        open {
            DeleteChoiceDialog(label = SelectionLogic.deleteLabel(listOf(DriveItem.Folder(f))).first, onDismiss = {}, onBin = {}, onPermanent = {},
                count = sc.fileCount, detail = "Inside: 4 item(s) — ${what.first}", onDismantle = { dismantled = true }, what = what)
        }
        assertTrue(has("Inside: 4 item(s) — 1 folder with 4 photos"))
        assertTrue(has("Dismantle folder"))
        shotDialog("delete_folder_choices.png")
        rule.onNodeWithTag("delete_permanent").performClick(); idle()
        assertTrue(has("1 folder with 4 photos will be deleted from your Telegram too"))
        shotDialog("delete_folder_permanent_confirm.png")
        assertFalse(dismantled)
    }

    @Test fun botsScreenHasNoServerSearch() {
        open { com.ghostsensei.drive.ui.bots.BotsScreen(onBack = {}) }
        assertFalse(rule.onAllNodes(hasTestTag("open_find_bots")).fetchSemanticsNodes().isNotEmpty())
        assertFalse(has("Find bots & channels"))
        shotScreen("bots_no_find_search.png")
    }
}
