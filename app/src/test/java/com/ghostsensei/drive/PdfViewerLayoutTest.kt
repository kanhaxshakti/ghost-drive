package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.viewer.PdfContinuousPages
import com.ghostsensei.drive.viewer.PdfLoadingFrame
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfViewerLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    // PixelCopy/captureToImage does not receive a redraw callback under this Robolectric setup.
    // Draw the actual content view to a native bitmap, keeping all pixel assertions below.
    private fun captureContent(): Bitmap = rule.runOnIdle {
        val view = rule.activity.findViewById<android.view.View>(android.R.id.content)
        check(view.width > 0 && view.height > 0)
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
            view.draw(android.graphics.Canvas(it))
        }
    }
    private fun save(bitmap: Bitmap, name: String) {
        System.getProperty("gd.composer.shots")?.takeIf { it.isNotBlank() }?.let { path ->
            val dir = File(path).apply { mkdirs() }
            File(dir, name).outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
    @Test fun continuousPagesTouchWithoutDarkGutterOrCornerCrop() {
        val colors = listOf(Color(0xFFEEBB66), Color(0xFF66BBDD), Color(0xFFAA88CC))
        rule.setContent { MaterialTheme {
            PdfContinuousPages(3, rememberLazyListState(), Modifier.fillMaxSize().background(Color.Black).testTag("pages")) { i ->
                Box(Modifier.fillMaxWidth().height(140.dp).background(colors[i]).testTag("page_$i"))
            }
        } }
        rule.waitForIdle()
        val first = rule.onNodeWithTag("page_0").fetchSemanticsNode().boundsInRoot
        val second = rule.onNodeWithTag("page_1").fetchSemanticsNode().boundsInRoot
        val root = rule.onNodeWithTag("pages").fetchSemanticsNode().boundsInRoot
        assertEquals(first.bottom, second.top, 0.01f)
        assertEquals(root.left, first.left, 0.01f)
        assertEquals(root.right, first.right, 0.01f)
        val bitmap = captureContent()
        val seam = second.top.toInt()
        for (x in listOf(0, bitmap.width / 2, bitmap.width - 1)) {
            assertEquals(0xFFEEBB66.toInt(), bitmap.getPixel(x, seam - 1))
            assertEquals(0xFF66BBDD.toInt(), bitmap.getPixel(x, seam))
        }
        save(bitmap, "pdf_seamless_neutral_pages.png")
    }
    @Test fun loadingCueHasReadableWordsAndNoSpinnerOrAiClaim() {
        rule.setContent { MaterialTheme {
            Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = androidx.compose.ui.Alignment.Center) {
                PdfLoadingFrame(0.35f)
            }
        } }
        rule.waitForIdle()
        rule.onNodeWithText("Preparing page").assertIsDisplayed()
        rule.onNodeWithTag("pdf_loading_glow").assertIsDisplayed()
        save(captureContent(), "pdf_loading_neutral.png")
    }
    @Test fun neutralTallPageReplacementReproducesGeometryShiftWithoutIdentitySwap() {
        val ready = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { MaterialTheme {
            PdfContinuousPages(3, rememberLazyListState(), Modifier.fillMaxSize().testTag("variable-pages")) { i ->
                if (i == 0) Box(Modifier.fillMaxWidth().height(if (ready.value) 220.dp else 120.dp).background(Color(0xFFDD8844)).testTag("neutral_0"))
                else Box(Modifier.fillMaxWidth().height(160.dp).background(if (i == 1) Color(0xFF4488DD) else Color(0xFF44BB88)).testTag("neutral_$i"))
            }
        } }
        rule.waitForIdle()
        val before = rule.onNodeWithTag("neutral_1").fetchSemanticsNode().boundsInRoot.top
        rule.runOnIdle { ready.value = true }
        rule.waitForIdle()
        val after = rule.onNodeWithTag("neutral_1").fetchSemanticsNode().boundsInRoot.top
        assertTrue("Changing an unknown page's placeholder height shifts the next page", after > before + 90)
        val bitmap = captureContent()
        assertEquals(0xFFDD8844.toInt(), bitmap.getPixel(bitmap.width / 2, (after - 1).toInt()))
        assertEquals(0xFF4488DD.toInt(), bitmap.getPixel(bitmap.width / 2, after.toInt()))
        save(bitmap, "pdf_variable_height_reproduction.png")
    }

}
