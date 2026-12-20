package com.ghostsensei.drive
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.ghostsensei.drive.data.AppLang
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.core.FolderVideoBatch as B
import com.ghostsensei.drive.ui.*
import java.io.File
import org.junit.Test
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Assert.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class,qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FolderBatchLayoutTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @Before fun initializeNeutralFixture() {
  val context=ApplicationProvider.getApplicationContext<Context>()
  // Plain Application intentionally omits GhostApp side effects. Match its synchronous
  // dependency setup before rendering real translated UI, with no account/API fixture.
  WorkManagerTestInitHelper.initializeTestWorkManager(context)
  Graph.init(context)
  Graph.prefs.setLang(AppLang.ENGLISH)
  assertEquals(AppLang.ENGLISH,Graph.prefs.lang.value)
  assertNull("Neutral render fixture must not provide Telegram API credentials",Graph.prefs.api.value)
  assertNull("Neutral render fixture must not start a Telegram client",Graph.td.value)
 }
 @Test fun confirmationShowsExactAccountCountsAndRecipients() {
  var sent=0
  rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) {
   FolderBatchReview("Neutral account / fixture", "Neutral folder",listOf(B.Video(1048576,"A long neutral video filename requiring wrapping.mp4",listOf(1048576,2097152))),listOf(TgChat(34,"Neutral recipient","Bot","@fixturebot")),setOf(1048576),setOf(34),false,true,false,null,{},{},{},{},{sent++},{},{},{})
  } }
  rule.onNodeWithText("From: Neutral account / fixture").assertIsDisplayed()
  rule.onNodeWithText("Photos/videos: 1 | Messages/chat: 2 | Chats: 1").assertIsDisplayed()
  assertEquals(0,sent)
  rule.runOnIdle {
   val view=org.robolectric.shadows.ShadowDialog.getShownDialogs().last {it.isShowing}.window!!.decorView
   check(view.width>0 && view.height>0)
   val b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(android.graphics.Canvas(b))
   val dir=File(System.getProperty("gd.shots") ?: "/tmp/gd-batch-shots");dir.mkdirs();File(dir,"folderbatch-confirm-360.png").outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()
  }
  rule.onNodeWithText("Forward media (1) to chats (1)").performClick(); assertEquals(1,sent)
 }

 private fun stateShot(name: String, review: Boolean, busy: Boolean, status: String?) {
  rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) {
   FolderBatchReview("Neutral account / fixture", "Neutral folder",listOf(B.Video(1048576,"Long neutral title for checking video selection wrapping.mp4",listOf(1048576,2097152))),listOf(TgChat(34,"Neutral recipient long name","Bot","@fixturebot"),TgChat(56,"Second neutral recipient","Person","@neutral")),setOf(1048576),setOf(34,56),false,review,busy,status,{},{},{},{},{},{},{},{})
  } }
  rule.waitForIdle()
  rule.runOnIdle {
   val view=org.robolectric.shadows.ShadowDialog.getShownDialogs().last {it.isShowing}.window!!.decorView
   val b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(android.graphics.Canvas(b))
   val dir=File(System.getProperty("gd.shots") ?: "/tmp/gd-batch-shots");dir.mkdirs();File(dir,name).outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()
  }
 }
 @Test @Config(qualifiers="w300dp-h640dp-mdpi") fun compactPicker() {stateShot("folderbatch-picker-300.png",false,false,null);rule.onNodeWithText("Send 1 to 2 chats").assertIsDisplayed().assertHasClickAction()}
 @Test @Config(qualifiers="w600dp-h900dp-mdpi") fun largePicker() {stateShot("folderbatch-picker-600.png",false,false,null);rule.onNodeWithText("Send 1 to 2 chats").assertIsDisplayed().assertHasClickAction()}
 @Test fun progressHasStopNoForward() {stateShot("folderbatch-progress.png",true,true,"Telegram confirmed 1 of 4 messages");rule.onNodeWithText("Stop after current message").assertIsDisplayed()}
 @Test fun unknownNoRetryButton() {stateShot("folderbatch-unknown.png",true,false,"UNKNOWN: 1 confirmed. Last message outcome unknown. Do not blindly resend.");rule.onNodeWithText("Close").assertIsDisplayed();rule.onNodeWithText("Review selection").assertDoesNotExist()}
 @Test fun failureNoRetryButton() {stateShot("folderbatch-failure.png",true,false,"FAILED: 1 confirmed. 2 not attempted.");rule.onNodeWithText("Close").assertIsDisplayed()}
}
