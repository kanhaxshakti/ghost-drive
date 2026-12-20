package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class,qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FolderLookExpandedTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @Before fun setup() {val c=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>();androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(c);Graph.init(c);Graph.prefs.setLang(com.ghostsensei.drive.data.AppLang.ENGLISH)}
 private fun shot(n:String) {rule.runOnIdle {val v=org.robolectric.shadows.ShadowDialog.getShownDialogs().last {it.isShowing}.window!!.decorView;val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(b));val d=File(System.getProperty("gd.shots")?:"/tmp/folder-look-shots");d.mkdirs();File(d,n).outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}}
 @Test fun wheelMoreIconsAndLocalPhotoControls() {rule.setContent{MaterialTheme{FolderLookDialog("neutral","Neutral folder",{})}};rule.onNodeWithText("Brightness").assertIsDisplayed();assertTrue(FolderLook.EMOJIS.size>16);shot("folder-look-top-360.png");rule.onNodeWithTag("folder_gallery_photo").assertIsDisplayed();rule.onNodeWithText("Only on this phone. Not uploaded or synced.").assertIsDisplayed();shot("folder-look-gallery-360.png");rule.onNodeWithTag("folder_remove_photo").assertIsDisplayed();rule.onNodeWithTag("folder_remove_photo").assertIsDisplayed()}
 @Test @Config(qualifiers="w300dp-h640dp-mdpi") fun narrowDarkButtonsRemainAccessible() {var dismissed=0;rule.setContent{MaterialTheme(colorScheme=darkColorScheme()){FolderLookDialog("neutral","Neutral folder",{dismissed++})}};rule.onNodeWithText("Save").assertIsDisplayed();rule.onNodeWithTag("folder_gallery_photo").assertIsDisplayed();shot("folder-look-gallery-300-dark.png");rule.onNodeWithTag("folder_remove_photo").assertIsDisplayed();rule.onNodeWithTag("folder_remove_photo").assertIsDisplayed();rule.onNodeWithText("Cancel").performClick();assertEquals(1,dismissed)}
 @Test fun colorStyleIsAccountBounded() {val m=mapOf("a:x" to FolderLook.Style(123,"x"));assertEquals(123L,FolderLook.style(m,"x","a")!!.color);assertNull(FolderLook.style(m,"x","b"));assertNull(FolderLook.style(m,"other","a"))}
 @Test fun presetAndBrightnessUseSingleSelectedColour() {
  rule.setContent{MaterialTheme{FolderLookDialog("neutral","Neutral folder",{})}}
  val red=0xFFFF1744L
  rule.onNodeWithTag("folder_preset_$red").performClick()
  rule.onNodeWithTag("folder_colour_wheel").assertContentDescriptionEquals("Selected colour $red")
  rule.onNodeWithTag("folder_brightness").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress){it(0.5f)}
  val hsv=FloatArray(3);android.graphics.Color.colorToHSV(red.toInt(),hsv);hsv[2]=0.5f
  val dim=android.graphics.Color.HSVToColor(hsv).toLong() and 0xffffffffL
  rule.onNodeWithTag("folder_colour_wheel").assertContentDescriptionEquals("Selected colour $dim")
  shot("folder-look-selected-red-dim.png")
 }
}
