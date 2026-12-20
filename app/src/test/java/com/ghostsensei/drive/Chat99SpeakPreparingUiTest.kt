package com.ghostsensei.drive
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.ai.ui.AnswerActions
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

/** v2.9.63 read-aloud preparing state: while the offline voice is loading/generating (silent seconds on
 *  a phone) the action shows a progress indicator instead of a bare stop icon, and a tap still cancels. */
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Chat99SpeakPreparingUiTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 private fun setActions(speaking:Boolean,preparing:Boolean,onSpeak:()->Unit) {
  rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) {
   AnswerActions(false,false,listOf("Copy","Share","Report","Regenerate"),{},{},{},{},speaking=speaking,preparing=preparing,onSpeak=onSpeak,speakLabel="Read aloud") } }
 }
 @Test fun preparingShowsProgressNotStopIconAndTapStillCancels() {
  var taps=0
  setActions(speaking=true,preparing=true){ taps++ }
  rule.onNodeWithTag("read_aloud_preparing").assertIsDisplayed()
  rule.onNodeWithContentDescription("Read aloud").assertDoesNotExist()   // icon replaced while preparing
  rule.onNodeWithTag("read_aloud").assertIsDisplayed().performClick()    // cancel still works mid-preparation
  assertEquals(1,taps)
 }
 @Test fun startedShowsStopIconNoProgress() {
  setActions(speaking=true,preparing=false){}
  rule.onNodeWithTag("read_aloud_preparing").assertDoesNotExist()
  rule.onNodeWithTag("read_aloud").assertIsDisplayed().assertHasClickAction()
  rule.onNodeWithText("Read aloud").assertIsDisplayed()
 }
 @Test fun idleShowsSpeakerNoProgress() {
  setActions(speaking=false,preparing=false){}
  rule.onNodeWithTag("read_aloud_preparing").assertDoesNotExist()
  rule.onNodeWithTag("read_aloud").assertIsDisplayed().assertHasClickAction()
  rule.onNodeWithText("Read aloud").assertIsDisplayed()
 }
}
