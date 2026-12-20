package com.ghostsensei.drive.player

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material3.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class,qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerMorePositionTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 private val rest=listOf(
  MoreAction(Icons.Filled.AudioFile,"Audio track",{}),MoreAction(Icons.Filled.Subtitles,"Subtitles",{}),
  MoreAction(Icons.AutoMirrored.Filled.QueueMusic,"Playing queue",{}),MoreAction(Icons.Filled.AspectRatio,"Aspect ratio",{}),
  MoreAction(Icons.Filled.Tune,"Display",{}),MoreAction(Icons.Filled.Headphones,"Background play",{}),
  MoreAction(Icons.Filled.PictureInPicture,"Pop-up (PiP)",{}),MoreAction(Icons.Filled.Bookmark,"Bookmarks",{}),
  MoreAction(Icons.Filled.Info,"Information",{}),MoreAction(Icons.Filled.CameraAlt,"Screenshot",{}),
  MoreAction(Icons.Filled.Speed,"Speed",{}),MoreAction(Icons.Filled.Timer,"Sleep timer",{}),MoreAction(Icons.AutoMirrored.Filled.HelpOutline,"Gestures help",{})
 )

 private fun shot(n:String) {rule.runOnIdle {val v=org.robolectric.shadows.ShadowDialog.getShownDialogs().lastOrNull {it.isShowing}?.window?.decorView ?: rule.activity.window.decorView;val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(b));val d=File(System.getProperty("gd.shots")?:"/tmp/player-position-shots");d.mkdirs();File(d,n).outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}}
 @Test fun saveInFirstRowInvokesSameActionOnce() {
  var saved=0;val actions=playerMoreActions(MoreAction(Icons.Filled.CloudUpload,"Save to Ghost Drive",{saved++}),rest)
  rule.setContent {MaterialTheme {Surface {PlayerMoreSheet(actions,{},{})}}}
  val save=rule.onNodeWithText("Save to Ghost Drive");save.assertIsDisplayed();val top=save.fetchSemanticsNode().boundsInRoot.top;val audio=rule.onNodeWithText("Audio track").fetchSemanticsNode().boundsInRoot.top;assertEquals(audio,top,1f);shot("player-save-first-row-360.png");save.performClick();assertEquals(1,saved);rule.onNodeWithTag("player_more_grid").performScrollToNode(hasText("Gestures help"));rule.onNodeWithText("Sleep timer").assertIsDisplayed();shot("player-more-bottom-360.png");assertEquals(rest.map{it.label},actions.drop(1).map{it.label})
 }
 @Test fun noSaveForInternalMenuDoesNotShiftControls() {assertEquals(rest,playerMoreActions(null,rest));rule.setContent {MaterialTheme {Surface {PlayerMoreSheet(playerMoreActions(null,rest),{},{})}}};rule.onNodeWithText("Save to Ghost Drive").assertDoesNotExist();rule.onNodeWithText("Audio track").assertIsDisplayed()}
 @Test @Config(qualifiers="w300dp-h640dp-mdpi") fun compactDarkFirstRowReadable() {rule.setContent {MaterialTheme(colorScheme=darkColorScheme()){Surface {PlayerMoreSheet(playerMoreActions(MoreAction(Icons.Filled.CloudUpload,"Save to Ghost Drive",{}),rest),{},{})}}};rule.onNodeWithText("Save to Ghost Drive").assertIsDisplayed();shot("player-save-first-row-300-dark.png");rule.onNodeWithTag("player_more_grid").performScrollToNode(hasText("Gestures help"));rule.onNodeWithText("Sleep timer").assertIsDisplayed();shot("player-more-bottom-300-dark.png")}
}
