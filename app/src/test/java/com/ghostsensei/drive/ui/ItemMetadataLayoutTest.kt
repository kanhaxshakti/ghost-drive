package com.ghostsensei.drive.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w320dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ItemMetadataLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun screenshot(name: String) {
        val destination = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() } ?: return
        rule.runOnIdle {
            val view = org.robolectric.shadows.ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.window?.decorView
                ?: error("Metadata screenshot requires the actual showing dialog")
            check(view.width > 0 && view.height > 0)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val colors = mutableSetOf<Int>()
            for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) colors.add(bitmap.getPixel(x, y))
            assertTrue("Blank screenshots are not visual proof", colors.size > 8)
            val file = File(File(destination).apply { mkdirs() }, name)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
    }
    @Test fun videoEditKeepsNameAndThumbnailControlsAndSavesEditedName() {
        var saved: String? = null
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            MetadataEditForm("Neutral sample video.mp4", true, false, null, null, {}, {}, { saved = it })
        } }
        rule.onNodeWithText("Edit", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("metadata_name").assertIsDisplayed()
        rule.onNodeWithTag("metadata_thumbnail").assertIsDisplayed()
        rule.onNodeWithText("Thumbnail changes apply in Ghost Drive on this phone. Video bytes stay unchanged.").assertIsDisplayed()
        screenshot("metadata76_edit_video.png")
        rule.onNodeWithTag("metadata_name").performTextReplacement("Renamed neutral sample.mp4")
        rule.onNodeWithTag("metadata_save").performClick()
        assertEquals("Renamed neutral sample.mp4", saved)
    }
    @Test fun thumbnailSourceShowsOnlyGallery() {
        var gallery = false
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            ThumbnailSourceDialog({}, { gallery = true })
        } }
        rule.onNodeWithTag("cover_gallery").assertIsDisplayed()
        rule.onNodeWithTag("cover_video_frame").assertDoesNotExist()
        screenshot("metadata122_thumbnail_gallery.png")
        rule.onNodeWithTag("cover_gallery").performClick()
        assertTrue(gallery)
    }
    @Test fun busyFormCannotCommitAgainAndNonVideoDoesNotOfferVideoFrameCover() {
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            MetadataEditForm("Neutral document.pdf", false, true, null, null, {}, {}, {})
        } }
        rule.onNodeWithTag("metadata_save").assertIsNotEnabled()
        rule.onNodeWithTag("metadata_name").assertIsNotEnabled()
        rule.onNodeWithTag("metadata_thumbnail").assertDoesNotExist()
    }
    @Test fun blankNameCannotSave() {
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            MetadataEditForm("Neutral.mp4", true, false, null, null, {}, {}, {})
        } }
        rule.onNodeWithTag("metadata_name").performTextReplacement("  ")
        rule.onNodeWithTag("metadata_save").assertIsNotEnabled()
    }
    @Test fun timeLabelsHandleLongVideosAndNegativeInput() {
        assertEquals("0:00", frameClock(-1))
        assertEquals("1:01", frameClock(61_000))
        assertEquals("1:01:01", frameClock(3_661_000))
    }
}
