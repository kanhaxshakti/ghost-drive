package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.ui.settings.LocalVideoReportDialog
import java.io.File
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContainerReportVisual122Test {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    @Test fun localPickerCardShowsNoUploadOrPlayback() {
        rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) { com.ghostsensei.drive.ui.settings.LocalVideoReportCard() } }
        rule.onNodeWithText("Choose local video").assertExists()
        rule.onNodeWithText("Local video technical report").assertExists()
        rule.runOnIdle {
            val view=rule.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("/tmp/ghost122-container-card.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun reportIsTextOnlyAndCopyIsExplicit() {
        val report="Local technical report v1\nNeutral test fixture\nbytes=1024; boxes_scanned=12\nmoov=true; fragments=true; sidx=false\nHeader scan only. No video/audio decoded. No file modified or uploaded.\nAbsence of a listed box does not by itself explain every seek failure."
        rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) { LocalVideoReportDialog(report) {} } }
        rule.onNodeWithText("Copy text").assertExists()
        rule.onNodeWithText("Close").assertExists()
        rule.runOnIdle {
            val clazz=Class.forName("android.view.WindowManagerGlobal")
            val global=clazz.getMethod("getInstance").invoke(null)
            val windows=clazz.getMethod("getWindowViews").invoke(global) as java.util.ArrayList<*>
            val view=windows.filterIsInstance<View>().last()
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("/tmp/ghost122-container-report.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
}
