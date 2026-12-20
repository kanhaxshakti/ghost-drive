package com.ghostsensei.drive
import android.app.Application
import android.graphics.*
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.additional.AdditionalScreen
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdditionalScreen122Test {
 @Before fun initGraph(){val c=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>();androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(c);Graph.init(c);Graph.prefs.setLang(com.ghostsensei.drive.data.AppLang.ENGLISH)}
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @Test fun toolsAndDestinationsAreVisibleAndNoEmptyCommit(){rule.setContent{MaterialTheme(colorScheme=darkColorScheme()){AdditionalScreen{}}};rule.onNodeWithText("Images to PDF").assertIsDisplayed();rule.onNodeWithText("From Drive").assertIsDisplayed();rule.onNodeWithText("Create new copy").assertIsNotEnabled();shot("images");rule.onNodeWithText("PDF to images").performClick();rule.onNodeWithText("144 DPI").assertIsDisplayed();rule.onNodeWithText("300 DPI").performClick();shot("pages");rule.onNodeWithText("Lock PDF").performClick();rule.onNode(hasSetTextAction()).performTextInput("dummy-test-only");rule.onNodeWithText("Create new copy").assertIsNotEnabled();shot("lock")}
 @Test fun helpAndPackagedLicensesOpen(){rule.setContent{MaterialTheme{AdditionalScreen{}}};rule.onNodeWithText("Info").performClick();rule.onNodeWithText("Open-source licenses").performScrollTo().performClick();rule.onNodeWithText("Document tool licenses").assertIsDisplayed();rule.onNodeWithText("Done").performClick();rule.onNodeWithText("Info").assertIsDisplayed()}
 private fun shot(name:String){rule.runOnIdle{val v=rule.activity.findViewById<android.view.View>(android.R.id.content);val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(Canvas(b));File(File(System.getProperty("gd.shots") ?: "/tmp/ghost122-additional").apply{mkdirs()},"ghost122-additional-$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}}
}
