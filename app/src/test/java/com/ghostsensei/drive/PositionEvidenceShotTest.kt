package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.down
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.player.PlayerPrefs
import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.subs.SubStyle
import com.ghostsensei.drive.player.subs.SubtitleClock
import com.ghostsensei.drive.player.subs.SubtitleController
import com.ghostsensei.drive.player.subs.SubtitleOverlay
import com.ghostsensei.drive.player.subs.SubtitlePanel
import com.ghostsensei.drive.player.subs.SubtitleStore
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * v2.9.49 visual evidence (Shakti, Nov 20): the subtitle Position (up/down) slider on the main subtitle
 * page, with the subtitle actually moved up; and the Videos grid three-dot tile menu + section search.
 * Shots only when GD_SHOTS=<dir> is set; never fails on capture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubsPositionShotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        val dir = System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val v = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
                ?: rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    @Test fun positionSliderActuallyMovesTheSubtitle() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        val c = SubtitleController(SubtitleStore.of(app), PlayerPrefs(app), SubtitleClock())
        c.loadFor(7L)
        // start from the real default margin, not a preset: the interaction itself must move things
        c.update { it.copy(bottomMarginDp = SubStyle().bottomMarginDp) }
        val cues = listOf(SubtitleCue(0, 5_000, "Kya haal hai bhai?"))
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                SubtitleOverlay(
                    text = "Kya haal hai bhai?", style = c.style, pip = false, bottomInset = 300.dp,
                    pictureRatio = 16f / 9f, pictureScale = 1f, draggable = true,
                    onMarginChange = { m -> c.update { it.copy(bottomMarginDp = m) } },
                )
                SubtitlePanel(
                    c = c, onDone = {}, onHeightChanged = {}, sources = emptyList(), externalName = "movie.srt",
                    externalCues = cues, onOpenDrive = {}, onOpenPhone = {}, onRemoveExternal = {}, positionMs = 1_000,
                    onSeek = {}, modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        rule.waitForIdle()
        val defaultMargin = c.style.bottomMarginDp
        val beforeTop = rule.onAllNodesWithText("Kya haal hai bhai?", useUnmergedTree = true)[0].getUnclippedBoundsInRoot().top
        // bring the new Position (up/down) section into view and move ITS slider through the real semantics action.
        // The main page has exactly two sliders: Size first, Position second.
        rule.onNodeWithText("Position (up/down)").performScrollTo()
        rule.waitForIdle()
        val sliders = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        org.junit.Assert.assertEquals(2, sliders.fetchSemanticsNodes().size)
        // Slider's SetProgress takes a value in the slider's own range space (0..MARGIN_MAX), not a 0..1 fraction
        sliders[1].performSemanticsAction(SemanticsActions.SetProgress) { it(SubStyle.MARGIN_MAX * 0.7f) }
        rule.waitForIdle()
        // the style value actually changed from the default to ~70% of the range
        val moved = c.style.bottomMarginDp
        org.junit.Assert.assertTrue("margin $moved should exceed default $defaultMargin", moved > defaultMargin + 20f)
        org.junit.Assert.assertEquals(SubStyle.MARGIN_MAX * 0.7f, moved, 2f)
        // the slider row shows the live value
        rule.onNodeWithText("${moved.roundToInt()}").assertExists()
        // the subtitle itself moved up on the video
        val afterTop = rule.onAllNodesWithText("Kya haal hai bhai?", useUnmergedTree = true)[0].getUnclippedBoundsInRoot().top
        org.junit.Assert.assertTrue("subtitle moved up ($beforeTop -> $afterTop)", afterTop < beforeTop)
        // the new value persists, not just in memory
        c.saveStyle()
        val c2 = SubtitleController(SubtitleStore.of(app), PlayerPrefs(app), SubtitleClock())
        org.junit.Assert.assertEquals(moved, c2.style.bottomMarginDp, 0.5f)
        // scroll the Position slider itself into the captured viewport for the evidence shot
        sliders[1].performScrollTo()
        rule.waitForIdle()
        shot("subs_position_slider_360dp")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideosGridShotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        val dir = System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val v = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
                ?: rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    @Test fun videosGridTileMenuAndSectionSearch() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        val items = (1..9).map { i ->
            ItemEntity(i.toLong(), 1_700_000_000_000L + i * 1000L, "VIDEO", "Video_%02d.mp4".format(i), "video/mp4", i * 7_340_000L, "",
                i, null, null, 1920, 1080, 60, false, folderId = null, starred = false)
        }
        runBlocking { Graph.repo.dao.upsertItems(items) }
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(ThemeMode.DARK) { AppRootSurface { DriveScreen(vm, onEvent = {}, onSettings = {}) } } } }
        rule.waitForIdle()
        rule.runOnUiThread { vm.tab.value = com.ghostsensei.drive.ui.Tab.PHOTOS }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        rule.runOnUiThread { vm.setPhotosSubTab(true) }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        // grid tiles with the new three-dot on every tile
        shot("videos_grid_tiles_411dp")
        // section search: open the field, type a name, grid filters
        rule.onNodeWithContentDescription("Search this section").performClick()
        rule.waitForIdle()
        // the empty field with the section-search placeholder
        rule.onNodeWithText("Search videos by name or keyword", substring = true).assertExists()
        shot("videos_search_open_411dp")
        // exactly one editable field exists in this state (the top bar is text-only while inactive)
        rule.onNode(hasSetTextAction()).performTextInput("Video_05")
        rule.waitForIdle()
        shot("videos_search_411dp")
        // the filter itself keeps only the matching video
        val kept = com.ghostsensei.drive.core.MediaSearch.filter(items, "Video_05")
        org.junit.Assert.assertEquals(1, kept.size)
        org.junit.Assert.assertEquals("Video_05.mp4", kept[0].name)
        // close search, back to the full grid
        rule.onNodeWithContentDescription("Close search").performClick()
        rule.waitForIdle()
        // the three-dot opens the same action sheet the list view has (last step: sheet stays open for the shot)
        rule.onAllNodesWithContentDescription("Options")[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Share in Telegram").assertExists()
        shot("videos_grid_menu_411dp")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideosTubeShotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        val dir = System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val v = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
                ?: rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    /** v2.9.52 (Shakti, Nov 20): the YouTube-style third layout is REMOVED — the toolbar toggles grid <-> list only. */
    @Test fun layoutToggleSwitchesGridAndListOnly() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        val items = (1..9).map { i ->
            ItemEntity(i.toLong(), 1_700_000_000_000L + i * 1000L, "VIDEO", "Video_%02d.mp4".format(i), "video/mp4", i * 7_340_000L, "",
                i, null, null, 1920, 1080, 60, false, folderId = null, starred = false)
        }
        runBlocking { Graph.repo.dao.upsertItems(items) }
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(ThemeMode.DARK) { AppRootSurface { DriveScreen(vm, onEvent = {}, onSettings = {}) } } } }
        rule.waitForIdle()
        rule.runOnUiThread { vm.tab.value = com.ghostsensei.drive.ui.Tab.PHOTOS }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        rule.runOnUiThread { vm.setPhotosSubTab(true) }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        // the toolbar button toggles the real layout state: GRID -> LIST -> GRID (no third view)
        rule.runOnUiThread { vm.cyclePhotosLayout() }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        org.junit.Assert.assertEquals(com.ghostsensei.drive.ui.PhotosLayout.LIST, vm.photosLayout.value)
        // the list shows names under the thumbnails (the grid shows no names)
        // (newest-first: the top row is the newest fixture, so match any Video_NN name rather than one index)
        org.junit.Assert.assertTrue(rule.onAllNodes(hasText("Video_", substring = true)).fetchSemanticsNodes().isNotEmpty())
        shot("photos_list_view_411dp")
        // one more toggle returns to the grid with state intact
        rule.runOnUiThread { vm.cyclePhotosLayout() }
        rule.mainClock.advanceTimeBy(200); rule.waitForIdle()
        org.junit.Assert.assertEquals(com.ghostsensei.drive.ui.PhotosLayout.GRID, vm.photosLayout.value)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OriginalPlayerShotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    // Never captureToImage() here: it hangs this project. The watch page + miniplayer live in the ACTIVITY
    // window, so draw that decorView first; a player surface host can fail a Robolectric software draw,
    // so retry once with surface-hosting views hidden, and always log the real stack on failure.
    private fun shot(name: String) {
        val dir = System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        val candidates = listOfNotNull(
            rule.activity.window.decorView,
            ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView,
        ).distinct()
        var err: Throwable? = IllegalStateException("no candidate views")
        for (v in candidates) {
            if (v.width <= 0 || v.height <= 0) { err = IllegalStateException("view not laid out: " + v.width + "x" + v.height); continue }
            try {
                val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
                File(dir).mkdirs()
                val f = File(dir, "$name.png")
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                assertRealImage(f)
                return
            } catch (t: Throwable) { err = t }
            try {
                val hidden = java.util.ArrayList<android.view.View>()
                fun walk(x: android.view.View) {
                    if (x is android.view.SurfaceView || x is android.view.TextureView || x.javaClass.name.contains("PlayerView")) {
                        if (x.visibility == android.view.View.VISIBLE) { x.visibility = android.view.View.INVISIBLE; hidden.add(x) }
                    }
                    if (x is android.view.ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
                }
                walk(v)
                var ok = false
                try {
                    val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
                    File(dir).mkdirs()
                    val f = File(dir, "$name.png")
                    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    assertRealImage(f)
                    File(dir, "$name.NOTE.txt").writeText("captured with surface-hosting views hidden (Robolectric software draw cannot render the player surface); layout and all non-surface UI are real")
                    ok = true
                } finally { hidden.forEach { it.visibility = android.view.View.VISIBLE } }
                if (ok) return
            } catch (t: Throwable) { err = t }
        }
        System.err.println("SHOT FAILED $name")
        err?.printStackTrace()
        throw AssertionError("SHOT FAILED $name: $err")
    }

    // A captured PNG is evidence only if it is a real render: big enough and not a flat single colour.
    private fun assertRealImage(f: File) {
        val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath)
            ?: throw AssertionError("shot did not decode: ${f.name}")
        val w = bmp.width; val h = bmp.height
        if (w < 100 || h < 100) throw AssertionError("shot too small: " + w + "x" + h + " " + f.name)
        var min = Int.MAX_VALUE; var max = Int.MIN_VALUE
        var x = 0; while (x < w) { var y = 0; while (y < h) { val p = bmp.getPixel(x, y); val lum = (p ushr 16 and 0xFF) + (p ushr 8 and 0xFF) + (p and 0xFF); if (lum < min) min = lum; if (lum > max) max = lum; y += 37 }; x += 37 }
        // A thin edge-only timeline can sit entirely between the sparse samples above.
        // Before rejecting a render as blank, inspect exact pixels without weakening the threshold.
        if (max - min < 24) {
            val row = IntArray(w)
            var rowIndex = 0
            while (rowIndex < h && max - min < 24) {
                bmp.getPixels(row, 0, w, 0, rowIndex, w, 1)
                for (pixel in row) {
                    val lum = (pixel ushr 16 and 0xFF) + (pixel ushr 8 and 0xFF) + (pixel and 0xFF)
                    if (lum < min) min = lum
                    if (lum > max) max = lum
                }
                rowIndex++
            }
        }
        if (max - min < 24) throw AssertionError("shot looks blank (lum spread " + (max - min) + "): " + f.name)
    }

    @Test fun visualVerifierStillRejectsAnActuallyBlankImage() {
        val file = File.createTempFile("watch-blank-", ".png")
        val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(android.graphics.Color.BLACK)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            var rejected = false
            try { assertRealImage(file) } catch (expected: AssertionError) { rejected = true }
            org.junit.Assert.assertTrue("Uniform black must still fail visual validation", rejected)
        } finally { bitmap.recycle(); file.delete() }
    }

    @Test fun visualVerifierAcceptsARealThinBottomTimelineBetweenSamples() {
        val file = File.createTempFile("watch-edge-", ".png")
        val bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(android.graphics.Color.BLACK)
            for (x in 0 until bitmap.width) bitmap.setPixel(x, bitmap.height - 1, android.graphics.Color.WHITE)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertRealImage(file)
        } finally { bitmap.recycle(); file.delete() }
    }

    @Test @Config(sdk = [34], qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun landscapeBackKeepsOpenPlayer() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        val item = ItemEntity(31L, 1_700_000_000_000L, "VIDEO", "Rotation_fixture.mp4", "video/mp4", 1024L, "",
            31, null, null, 1920, 1080, 60, false, folderId = null, starred = false)
        runBlocking { Graph.repo.dao.upsertItems(listOf(item)) }
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(ThemeMode.DARK) { AppRootSurface {
            DriveScreen(vm, onEvent = {}, onSettings = {})
        } } } }
        rule.runOnUiThread { vm.tab.value = com.ghostsensei.drive.ui.Tab.PHOTOS; vm.open(item) }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.onNodeWithTag("expanded_video_body").assertExists()
        rule.onNodeWithTag("player_back").performClick()
        rule.waitForIdle()
        org.junit.Assert.assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, rule.activity.requestedOrientation)
        rule.onNodeWithTag("expanded_video_body").assertExists()
        rule.onNodeWithTag("in_app_mini_card").assertDoesNotExist()
        shot("landscape_back_preserves_player")
    }

    /** Original full-player restoration, elapsed/total and independent mini/PiP regression evidence. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun landscapeOriginalTimelineAndReadableTimes() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        val item = ItemEntity(7601L, 1_700_000_000_000L, "VIDEO", "Neutral_landscape.mp4", "video/mp4", 7_340_000L, "", 1, null, null, 1920, 1080, 916, false, folderId = null, starred = false)
        runBlocking { Graph.repo.dao.upsertItems(listOf(item)) }
        val vm = DriveViewModel(app)
        rule.runOnUiThread {
            vm.tab.value = com.ghostsensei.drive.ui.Tab.PHOTOS
            vm.open(item)
            rule.activity.setContent { GhostTheme(ThemeMode.DARK) { AppRootSurface { DriveScreen(vm, onEvent = {}, onSettings = {}) } } }
        }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.onNodeWithTag("player_overlay_timeline").assertExists()
        rule.onNodeWithTag("player_elapsed_time").assertTextEquals("00:00")
        rule.onNodeWithTag("player_total_time").assertTextEquals("15:16")
        rule.onNodeWithTag("player_original_actions").assertExists()
        rule.onNodeWithTag("watch_edge_timeline").assertDoesNotExist()
        rule.onNodeWithText("Latest videos").assertDoesNotExist()
        rule.onNodeWithTag("watch_video_box").assertDoesNotExist()
        shot("player76_landscape_elapsed_total")
    }

    private fun preservePlayerReturnFailure(vm: DriveViewModel, original: Throwable) {
        val dir = System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } } ?: return
        runCatching {
            File(dir, "player76_return_failure_state.txt").writeText(
                "failure=$original\nclockMs=${rule.mainClock.currentTime} autoAdvance=${rule.mainClock.autoAdvance}\nviewer=${vm.activeViewer.value}\n")
        }
        runCatching { File(dir, "player76_return_failure_semantics.txt").writeText(rule.onRoot(useUnmergedTree = true).printToString()) }
        runCatching { shot("player76_return_failure") }.onFailure { System.err.println("Player failure screenshot could not be verified: $it") }
    }

    @Test fun originalPlayerGesturesAndIndependentMiniplayerAndSystemPip() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        val item = ItemEntity(7602L, 1_700_000_000_000L, "VIDEO", "Neutral_original.mp4", "video/mp4", 7_340_000L, "",
            1, null, null, 1920, 1080, 60, false, folderId = null, starred = false)
        runBlocking { Graph.repo.dao.upsertItems(listOf(item)) }
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(ThemeMode.DARK) { AppRootSurface {
            DriveScreen(vm, onEvent = {}, onSettings = {})
        } } } }
        rule.waitForIdle()
        rule.runOnUiThread { vm.tab.value = com.ghostsensei.drive.ui.Tab.PHOTOS; vm.open(item) }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.onNodeWithTag("original_video_box").assertExists()
        rule.onNodeWithTag("player_original_top").assertExists()
        rule.onNodeWithTag("player_original_actions").assertExists()
        rule.onNodeWithTag("player_original_buffer").assertExists()
        rule.onNodeWithTag("player_overlay_timeline").assertExists()
        rule.onNodeWithTag("player_elapsed_time").assertTextEquals("00:00")
        rule.onNodeWithTag("player_total_time").assertTextEquals("01:00")
        rule.onNodeWithText("Latest videos").assertDoesNotExist()
        rule.onNodeWithTag("watch_video_box").assertDoesNotExist()
        rule.onNodeWithTag("watch_edge_timeline").assertDoesNotExist()
        shot("player76_original_portrait")

        // A centre vertical swipe must not enter the removed watch/dock/letterbox system.
        val before = rule.onNodeWithTag("original_video_box").getBoundsInRoot()
        val dens = rule.density.density
        val startX = (before.left + before.right).value * dens / 2f
        val startY = (before.top + (before.bottom-before.top)*0.18f).value * dens
        rule.onRoot().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(startX,startY))
            repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(0f,5f*dens),delayMillis=16) }
            up()
        }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        val after = rule.onNodeWithTag("original_video_box").getBoundsInRoot()
        org.junit.Assert.assertTrue(kotlin.math.abs((after.bottom-before.bottom).value)<2f)
        org.junit.Assert.assertTrue(kotlin.math.abs((after.top-before.top).value)<2f)
        rule.onNodeWithText("Latest videos").assertDoesNotExist()
        rule.onNodeWithTag("in_app_mini_card").assertDoesNotExist()

        rule.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(startX,startY));up() }
        rule.mainClock.advanceTimeBy(350);rule.waitForIdle()
        rule.onNodeWithTag("player_original_actions").assertDoesNotExist()
        rule.onNodeWithTag("player_overlay_timeline").assertDoesNotExist()
        rule.onNodeWithTag("watch_edge_timeline").assertDoesNotExist()
        // No black screenshot is accepted: decoded video surfaces are unavailable in this renderer.
        rule.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(startX,startY));up() }
        rule.mainClock.advanceTimeBy(350);rule.waitForIdle()
        rule.onNodeWithTag("player_original_actions").assertExists()

        // Latest Back contract closes the player. It must never create an automatic mini card.
        rule.onNodeWithTag("player_back").performClick()
        rule.mainClock.advanceTimeBy(350);rule.waitForIdle()
        org.junit.Assert.assertNull(vm.activeViewer.value)
        rule.onNodeWithTag("original_video_box").assertDoesNotExist()
        rule.onNodeWithTag("in_app_mini_card").assertDoesNotExist()
        rule.onNodeWithTag("pip_video_body").assertDoesNotExist()
        shot("player77_back_closed_without_mini")

        // A separate deliberate reopen/minimize retains all independent mini drag/expand coverage.
        rule.runOnUiThread { vm.open(item) }
        rule.mainClock.advanceTimeBy(600);rule.waitForIdle()
        rule.onNodeWithTag("original_video_box").assertExists()
        rule.runOnUiThread { vm.minimizeViewer() }
        rule.mainClock.advanceTimeBy(350);rule.waitForIdle()
        org.junit.Assert.assertTrue((vm.activeViewer.value as? com.ghostsensei.drive.ui.ActiveViewer.Player)?.minimized == true)
        rule.onNodeWithTag("in_app_mini_card").assertExists()
        rule.onNodeWithTag("pip_video_body").assertDoesNotExist()
        val navTop = rule.onNodeWithText("Player").getBoundsInRoot().top
        val cardBottom = rule.onNodeWithTag("in_app_mini_card").getBoundsInRoot().bottom
        org.junit.Assert.assertTrue("mini title overlaps bottom navigation", cardBottom<=navTop+1.dp)
        shot("player76_independent_mini")
        val miniBefore=rule.onNodeWithTag("in_app_mini_card").getBoundsInRoot()
        rule.onNodeWithTag("in_app_mini_card").performTouchInput {
            down(center)
            repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(-5f*dens,-10f*dens),delayMillis=16) }
            up()
        }
        rule.mainClock.advanceTimeBy(200);rule.waitForIdle()
        val miniAfter=rule.onNodeWithTag("in_app_mini_card").getBoundsInRoot()
        org.junit.Assert.assertTrue("independent mini did not move left", miniAfter.left<miniBefore.left-20.dp)
        org.junit.Assert.assertTrue("independent mini did not move up", miniAfter.top<miniBefore.top-40.dp)
        shot("player76_independent_mini_dragged")

        rule.runOnUiThread { rule.activity.onPictureInPictureModeChanged(true, android.content.res.Configuration()) }
        rule.mainClock.advanceTimeBy(300);rule.waitForIdle()
        rule.onNodeWithTag("pip_video_body").assertExists()
        rule.onNodeWithTag("in_app_mini_card").assertDoesNotExist()
        val pip=rule.onNodeWithTag("pip_video_body").getBoundsInRoot()
        val root=rule.onRoot().getBoundsInRoot()
        org.junit.Assert.assertTrue("PiP body must cover app",pip.right-pip.left>=root.right-root.left-1.dp && pip.bottom-pip.top>=root.bottom-root.top-1.dp)
        org.junit.Assert.assertTrue((vm.activeViewer.value as? com.ghostsensei.drive.ui.ActiveViewer.Player)?.minimized==true)
        rule.runOnUiThread { rule.activity.onPictureInPictureModeChanged(false,android.content.res.Configuration()) }
        rule.mainClock.advanceTimeBy(300);rule.waitForIdle()
        rule.onNodeWithTag("in_app_mini_card").assertExists()
        rule.runOnUiThread {vm.expandViewer()}
        rule.mainClock.advanceTimeBy(400);rule.waitForIdle()
        try {
            rule.onNodeWithTag("player_original_top").assertExists()
            rule.onNodeWithTag("player_overlay_timeline").assertExists()
        } catch (failure: Throwable) {
            preservePlayerReturnFailure(vm, failure)
            throw failure
        }
        rule.onNodeWithText("Latest videos").assertDoesNotExist()
        rule.onNodeWithTag("watch_edge_timeline").assertDoesNotExist()
        shot("player76_original_restored_after_mini")
    }

}

/** v2.9.52 review: the floating miniplayer card must also clear the bottom nav and FAB on a
 *  small-height LANDSCAPE screen (w891dp-h411dp) without being pushed into unusable space. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w891dp-h411dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MiniplayerLandscapeShotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        val dir = System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        val v = rule.activity.window.decorView
        if (v.width <= 0 || v.height <= 0) throw AssertionError("view not laid out")
        val hidden = java.util.ArrayList<android.view.View>()
        fun walk(x: android.view.View) {
            if (x is android.view.SurfaceView || x is android.view.TextureView || x.javaClass.name.contains("PlayerView")) {
                if (x.visibility == android.view.View.VISIBLE) { x.visibility = android.view.View.INVISIBLE; hidden.add(x) }
            }
            if (x is android.view.ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
        try {
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            File(dir).mkdirs()
            val f = File(dir, "$name.png")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val chk = android.graphics.BitmapFactory.decodeFile(f.absolutePath) ?: throw AssertionError("shot did not decode")
            var min = Int.MAX_VALUE; var max = Int.MIN_VALUE
            var x = 0; while (x < chk.width) { var y = 0; while (y < chk.height) { val p = chk.getPixel(x, y); val lum = (p ushr 16 and 0xFF) + (p ushr 8 and 0xFF) + (p and 0xFF); if (lum < min) min = lum; if (lum > max) max = lum; y += 37 }; x += 37 }
            if (max - min < 24) throw AssertionError("shot looks blank: " + f.name)
            File(dir, "$name.NOTE.txt").writeText("captured with surface-hosting views hidden (Robolectric software draw cannot render the player surface); layout and all non-surface UI are real")
        } finally { hidden.forEach { it.visibility = android.view.View.VISIBLE } }
    }

    @Test fun miniplayerCardClearsNavAndFabInLandscape() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        val items = (1..9).map { i ->
            ItemEntity(i.toLong(), 1_700_000_000_000L + i * 1000L, "VIDEO", "Video_%02d.mp4".format(i), "video/mp4", i * 7_340_000L, "",
                i, null, null, 1920, 1080, 60, false, folderId = null, starred = false)
        }
        runBlocking { Graph.repo.dao.upsertItems(items) }
        val vm = DriveViewModel(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(ThemeMode.DARK) { AppRootSurface { DriveScreen(vm, onEvent = {}, onSettings = {}) } } } }
        rule.waitForIdle()
        rule.runOnUiThread { vm.tab.value = com.ghostsensei.drive.ui.Tab.PHOTOS; vm.open(items[0]) }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.runOnUiThread { vm.minimizeViewer() }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        org.junit.Assert.assertTrue((vm.activeViewer.value as? com.ghostsensei.drive.ui.ActiveViewer.Player)?.minimized == true)
        val names = rule.onAllNodesWithText("Video_01.mp4")
        org.junit.Assert.assertTrue(names.fetchSemanticsNodes().isNotEmpty())
        val cardB = names[0].getBoundsInRoot()
        val navTop = rule.onNodeWithText("Player").getBoundsInRoot().top
        org.junit.Assert.assertTrue("landscape: miniplayer card covers the bottom navigation (card bottom " + cardB.bottom + " vs nav top " + navTop + ")", cardB.bottom <= navTop + 1.dp)
        // and the card must not be pushed off the top of the small screen either
        org.junit.Assert.assertTrue("landscape: miniplayer card pushed off-screen (card top " + cardB.top + ")", cardB.top >= 0.dp)
        shot("miniplayer_card_landscape_891dp")
    }
}
