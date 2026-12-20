package com.ghostsensei.drive.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Native-width coverage retained because Robolectric issue8460 affects wide dialog text-field tests. */
@RunWith(AndroidJUnit4::class)
class MetadataForm76InstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun shot(name: String) {
        rule.waitForIdle()
        val ins = InstrumentationRegistry.getInstrumentation()
        ins.waitForIdleSync()
        val width = ins.targetContext.resources.configuration.screenWidthDp
        assertTrue("Use a native viewport >=340dp to retain coverage beyond the Robolectric width bug", width >= 340)
        val bitmap = ins.uiAutomation.takeScreenshot() ?: error("Native metadata screenshot unavailable")
        val colors = mutableSetOf<Int>()
        for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) colors.add(bitmap.getPixel(x, y))
        assertTrue("Blank capture is not acceptance evidence", colors.size > 8)
        val dir = File(ins.targetContext.getExternalFilesDir(null), "metadata-acceptance").apply { check(isDirectory || mkdirs()) }
        val file = File(dir, name)
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        println("METADATA_NATIVE_SHOT=${file.absolutePath}; widthDp=$width")
    }
    @Test fun realEditFormSettlesAtPhoneWidthAndSavesEditedName() {
        var saved: String? = null
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            MetadataEditForm("Neutral sample video.mp4", true, false, null, null, {}, {}, { saved = it })
        } }
        rule.onNodeWithTag("metadata_name").assertIsDisplayed()
        rule.onNodeWithTag("metadata_thumbnail").assertIsDisplayed()
        rule.onNodeWithText("Thumbnail changes apply in Ghost Drive on this phone. Video bytes stay unchanged.").assertIsDisplayed()
        shot("metadata76_native_edit_form.png")
        rule.onNodeWithTag("metadata_name").performTextReplacement("Renamed neutral sample.mp4")
        rule.onNodeWithTag("metadata_save").performClick()
        assertEquals("Renamed neutral sample.mp4", saved)
    }
    @Test fun realEditFormRejectsBlankName() {
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            MetadataEditForm("Neutral.mp4", true, false, null, null, {}, {}, {})
        } }
        rule.onNodeWithTag("metadata_name").performTextReplacement("  ")
        rule.onNodeWithTag("metadata_save").assertIsNotEnabled()
    }
    @Test fun realBusyFormDoesNotAllowDuplicateSaveOrVideoCoverForDocument() {
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            MetadataEditForm("Neutral document.pdf", false, true, null, null, {}, {}, {})
        } }
        rule.onNodeWithTag("metadata_name").assertIsNotEnabled()
        rule.onNodeWithTag("metadata_save").assertIsNotEnabled()
        rule.onNodeWithTag("metadata_thumbnail").assertDoesNotExist()
    }
}
