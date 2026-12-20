package com.ghostsensei.drive

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.player.PlayerPrefs
import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.subs.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Component geometry only: neutral painted video placeholder, real panel/rows/overlay and real controls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h740dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitleTimingPanelLayoutTest {
    @get:Rule(order = 0) val register = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context) }
            Graph.init(context)
            Graph.prefs.setLang(com.ghostsensei.drive.data.AppLang.ENGLISH)
            Shadows.shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context.packageName, ComponentActivity::class.java.name))
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var controller: SubtitleController
    private val fileName = "Neutral.Documentary.2026.Extended.Edition.English.Accessibility.Subtitles.srt"

    private fun mount() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val values = mutableMapOf<String, String>()
        controller = SubtitleController(SubtitleStore(object : SubKv {
            override fun get(key: String) = values[key]
            override fun put(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
        }), PlayerPrefs(context), SubtitleClock()).also { it.loadFor(42L) }
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var panelHeight by remember { mutableStateOf(0.dp) }
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = panelHeight), contentAlignment = Alignment.TopCenter) {
                        val density = LocalDensity.current
                        val width = constraints.maxWidth.toFloat()
                        val height = constraints.maxHeight.toFloat()
                        val fitH = minOf(height, width / (16f / 9f))
                        val fitW = fitH * 16f / 9f
                        Box(Modifier.size(with(density) { fitW.toDp() }, with(density) { fitH.toDp() })
                            .background(Color(0xFF164B79)).testTag("neutral_video_picture"), contentAlignment = Alignment.TopCenter) {
                            Text("Neutral video placeholder", color = Color.White)
                        }
                    }
                    SubtitleOverlay("Neutral subtitle preview", controller.style, false, panelHeight, 16f / 9f, 1f, true,
                        { margin -> controller.update { it.copy(bottomMarginDp = margin) } }, pictureTopAligned = true)
                    SubtitlePanel(controller, {}, { panelHeight = it },
                        listOf(
                            SubSource(fileName, true, best = true, timingLabel = "Last cue 1:59:30 · -0:00:30 from video end") {},
                            SubSource("Neutral.Other.Edition.srt", false, timingLabel = "Last cue 1:45:00 · -0:15:00 from video end") {},
                        ), fileName, listOf(SubtitleCue(1_000, 2_000, "Neutral cue")), {}, {}, {}, 1_000, {},
                        Modifier.align(Alignment.BottomCenter).testTag("subtitle_panel"), timingStatus = "Checked 2 / 2")
                }
            }
        }
        rule.waitForIdle()
    }
    private fun shot(name: String) {
        val directory = System.getenv("GD_SUBSHOTS")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("gd.shots")?.takeIf { it.isNotBlank() } ?: return
        rule.runOnIdle {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val colors = mutableSetOf<Int>()
            for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) colors.add(bitmap.getPixel(x, y))
            assertTrue("Blank screenshot is not evidence", colors.size > 16)
            File(directory).mkdirs()
            File(directory, name).outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
    }
    @Test fun portraitShowsReadableNameSeparateSelectionAndTimingAndKeepsControls() {
        mount()
        rule.onNodeWithText(fileName).assertIsDisplayed()
        rule.onNodeWithTag("subtitle_timing_match", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("subtitle_selected", useUnmergedTree = true).assertIsDisplayed()
        val picture = rule.onNodeWithTag("neutral_video_picture").getUnclippedBoundsInRoot()
        val line = rule.onNodeWithText("Neutral subtitle preview").getUnclippedBoundsInRoot()
        val panel = rule.onNodeWithTag("subtitle_panel").getUnclippedBoundsInRoot()
        assertEquals(rule.onRoot().getUnclippedBoundsInRoot().top.value, picture.top.value, 1f)
        assertTrue("subtitle stays on its picture", line.bottom <= picture.bottom)
        assertTrue("list is below video", panel.top >= picture.bottom)
        val margin = controller.style.bottomMarginDp
        rule.onNodeWithText("Neutral subtitle preview").performTouchInput {
            down(center); moveBy(Offset(0f, -48f)); up()
        }
        rule.runOnIdle { assertTrue("drag changes the live position", controller.style.bottomMarginDp > margin) }
        shot("subtitle_timing_portrait.png")
        val before = controller.offsetMs
        rule.onAllNodesWithText("+")[0].performScrollTo().performClick()
        rule.runOnIdle { assertEquals(before + 100L, controller.offsetMs) }
        rule.onNodeWithText("Position (up/down)").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Customization").performScrollTo().assertIsDisplayed()
    }
    @Test @Config(qualifiers = "w740dp-h360dp-land-mdpi")
    fun landscapeKeepsVideoAboveScrollableReadableSources() {
        mount()
        val picture = rule.onNodeWithTag("neutral_video_picture").getUnclippedBoundsInRoot()
        val panel = rule.onNodeWithTag("subtitle_panel").getUnclippedBoundsInRoot()
        assertEquals(rule.onRoot().getUnclippedBoundsInRoot().top.value, picture.top.value, 1f)
        assertTrue(panel.top >= picture.bottom)
        rule.onNodeWithTag("subtitle_source_list").performScrollTo()
        rule.onNodeWithText(fileName).assertIsDisplayed()
        rule.onNodeWithTag("subtitle_timing_match", useUnmergedTree = true).assertIsDisplayed()
        shot("subtitle_timing_landscape.png")
    }
}
