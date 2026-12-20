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
import com.ghostsensei.drive.core.DeleteProgress
import com.ghostsensei.drive.ui.BulkDeleteProgressDialog
import java.io.File
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BulkDeleteVisual122Test {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private fun capture(name: String) = rule.runOnIdle {
        val clazz=Class.forName("android.view.WindowManagerGlobal")
        val global=clazz.getMethod("getInstance").invoke(null)
        val windows=clazz.getMethod("getWindowViews").invoke(global) as java.util.ArrayList<*>
        val view=windows.filterIsInstance<View>().last()
        val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("/tmp/$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    @Test fun activeShowsItemCountWithoutCancelOrRetry() {
        rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) { BulkDeleteProgressDialog(DeleteProgress(total=100,completed=40,pending=60,phase="Waiting for Telegram acknowledgement")) {} } }
        rule.onNodeWithText("40 / 100 files acknowledged by Telegram").assertExists()
        rule.onNodeWithText("Close").assertDoesNotExist()
        capture("ghost122-delete-active")
    }
    @Test fun terminalDoesNotCallUnknownFailedOrOfferRetry() {
        rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) { BulkDeleteProgressDialog(DeleteProgress(total=100,completed=40,uncertain=20,pending=40,running=false,phase="Stopped: some deletion results are unconfirmed")) {} } }
        rule.onNodeWithText("20 unconfirmed. Check Telegram before trying again.").assertExists()
        rule.onNodeWithText("40 not completed").assertExists()
        rule.onNodeWithText("Close").assertExists()
        capture("ghost122-delete-terminal")
    }
}
