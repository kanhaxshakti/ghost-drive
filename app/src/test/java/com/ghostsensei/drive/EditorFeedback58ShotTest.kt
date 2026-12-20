package com.ghostsensei.drive

import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.edit.photo.PhotoEditorScreen
import com.ghostsensei.drive.edit.photo.PhotoSource
import com.ghostsensei.drive.ui.theme.GhostTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Actual editor with synthetic media: stable canvas, preserved normal tools, and no AI launch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorFeedback58ShotTest {
    // The two real-window dialog interaction tests are now Dialog58InstrumentedTest under
    // androidTest. Robolectric returns an empty secondary-window composition here; this is
    // a relocation to Android integration coverage, not a skipped test or a fake passing host.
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

    /** Synthetic fixture photo: unmistakable color blocks + circle, no user media. */
    private fun syntheticPhoto(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val p = Paint()
        val cols = intArrayOf(0xFF3F51B5.toInt(), 0xFFE91E63.toInt(), 0xFF4CAF50.toInt(), 0xFFFFC107.toInt())
        p.color = cols[0]; c.drawRect(0f, 0f, w / 2f, h / 2f, p)
        p.color = cols[1]; c.drawRect(w / 2f, 0f, w.toFloat(), h / 2f, p)
        p.color = cols[2]; c.drawRect(0f, h / 2f, w / 2f, h.toFloat(), p)
        p.color = cols[3]; c.drawRect(w / 2f, h / 2f, w.toFloat(), h.toFloat(), p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(w / 2f, h / 2f, minOf(w, h) / 5f, p)
        return b
    }

    private fun waitFor(name: String, timeoutMs: Long, probe: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var ok = false
        while (System.currentTimeMillis() < deadline && !ok) {
            // Pump the (paused) compose main clock so main-dispatcher coroutine steps progress under Robolectric.
            runCatching { rule.mainClock.advanceTimeBy(500) }
            ok = runCatching { probe() }.getOrDefault(false)
            if (!ok) Thread.sleep(400)
        }
        if (!ok) shot("waitfor_timeout_${name.filter { it.isLetterOrDigit() }.take(24)}")
        assertTrue("timed out waiting for $name", ok)
    }

    @Test fun launcherIconAndroidVectorRender() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val icon=androidx.core.content.ContextCompat.getDrawable(ctx,R.mipmap.ic_launcher)!!
        val bitmap=Bitmap.createBitmap(216,216,Bitmap.Config.ARGB_8888)
        icon.setBounds(0,0,216,216);icon.draw(android.graphics.Canvas(bitmap))
        assertTrue((0 until 216).any { bitmap.getPixel(108,it) != 0 })
        System.getenv("GD_SHOTS")?.takeIf { it.isNotBlank() }?.let { dir ->
            File(dir).mkdirs();File(dir,"launcher_android_adaptive.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
    }

    @Test fun newThemeSettingsAndEditorTokens() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val old=com.ghostsensei.drive.ui.v3.ThemeV3Prefs.themeId.value
        try {
            for(id in listOf("studio-paper","studio-relief")) {
                com.ghostsensei.drive.ui.v3.ThemeV3Prefs.setTheme(ctx,id)
                rule.runOnUiThread { rule.activity.setContent { GhostTheme(ThemeMode.DARK, animatedBackdrop=false) {
                    com.ghostsensei.drive.ui.theme.AppRootSurface {
                        androidx.compose.foundation.layout.Column {
                            com.ghostsensei.drive.ui.settings.AnimationGroup()
                            com.ghostsensei.drive.ui.settings.EditingPage()
                        }
                    }
                } } }
                rule.waitForIdle();rule.mainClock.advanceTimeBy(400)
                shot("theme_"+id)
                val fixture = File(ctx.cacheDir, "theme_editor_fixture.png").also { file ->
                    file.outputStream().use { syntheticPhoto(720,960).compress(Bitmap.CompressFormat.PNG,100,it) }
                }
                rule.runOnUiThread { rule.activity.setContent { GhostTheme(ThemeMode.DARK,animatedBackdrop=false) {
                    PhotoEditorScreen(PhotoSource.Phone(Uri.fromFile(fixture),"theme_editor_fixture.png"),onClose={},toast={})
                } } }
                waitFor("themed editor load",30000) { rule.onNode(hasText("Export") and hasClickAction()).assertIsEnabled();true }
                rule.mainClock.advanceTimeBy(400);rule.waitForIdle()
                shot("theme_editor_"+id)
            }
        } finally { com.ghostsensei.drive.ui.v3.ThemeV3Prefs.setTheme(ctx,old) }
    }

    @Test
    fun fullEditorShowsExportBarAndToolRow() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val photoFile = File(ctx.cacheDir, "editor_full_fixture.png").also { f ->
            f.outputStream().use { syntheticPhoto(720, 960).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(ThemeMode.DARK, animatedBackdrop = false) {
                    PhotoEditorScreen(
                        source = PhotoSource.Phone(Uri.fromFile(photoFile), "editor_full_fixture.png"),
                        onClose = {},
                        toast = {},
                    )
                }
            }
        }
        // Export stays disabled until the photo load coroutine lands (srcPrev != null).
        waitFor("photo load (Export enabled)", 30000) {
            rule.onNode(hasText("Export") and hasClickAction()).assertIsEnabled(); true
        }
        Thread.sleep(800); rule.waitForIdle()
        shot("editor_full_exportbar_toolrow")
        val cropBounds=rule.onNodeWithTag("editor_preview").getBoundsInRoot()
        rule.onNodeWithText("Stickers").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(350); rule.waitForIdle()
        val stickerBounds=rule.onNodeWithTag("editor_preview").getBoundsInRoot()
        org.junit.Assert.assertEquals(cropBounds,stickerBounds)
        shot("editor_stickers_stable")
        rule.onNodeWithText("Canvas").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(350); rule.waitForIdle()
        org.junit.Assert.assertEquals(cropBounds,rule.onNodeWithTag("editor_preview").getBoundsInRoot())
        rule.onNodeWithText("AI ✦").assertDoesNotExist()
        rule.onNodeWithTag("ai_start").assertDoesNotExist()
        rule.onNode(hasText("Export") and hasClickAction()).assertIsEnabled()
        shot("editor_canvas_no_ai")
    }

    @Test
    fun actualEditorHasOnlyNormalToolsAndNoHiddenAiLaunch() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val photoFile=File(ctx.cacheDir,"editor_no_ai_fixture.png").also { file ->
            file.outputStream().use { syntheticPhoto(320,240).compress(Bitmap.CompressFormat.PNG,100,it) }
        }
        rule.runOnUiThread {rule.activity.setContent {GhostTheme(ThemeMode.DARK,animatedBackdrop=false) {
            PhotoEditorScreen(PhotoSource.Phone(Uri.fromFile(photoFile),photoFile.name),onClose={},toast={})
        }}}
        waitFor("normal editor loaded",30000) {rule.onNode(hasText("Export") and hasClickAction()).assertIsEnabled();true}
        for(label in listOf("Crop","Adjust","Filters","Text","Stickers","Draw","Blur","Frames","Canvas","Watermark","Collage")) {
            rule.onNodeWithText(label).performScrollTo().assertExists()
        }
        rule.onNodeWithText("AI ✦").assertDoesNotExist()
        rule.onNodeWithTag("expand_custom").assertDoesNotExist()
        rule.onNodeWithTag("ai_start").assertDoesNotExist()
        rule.onNodeWithTag("ai_apply").assertDoesNotExist()
        shot("editor_normal_tools_only")
    }
}
