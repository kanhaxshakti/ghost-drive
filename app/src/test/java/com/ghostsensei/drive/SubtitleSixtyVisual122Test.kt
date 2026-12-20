package com.ghostsensei.drive
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.player.SubtitleTimingMatch as T
import com.ghostsensei.drive.player.subs.*
import java.io.File
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w360dp-h740dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitleSixtyVisual122Test {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @Test fun parsedBoundaryGreenMismatchAndUnknownHaveTruthfulLabels() {
  val v=9_130_000L
  rule.setContent { MaterialTheme(colorScheme=darkColorScheme()) {Column(Modifier.fillMaxSize().background(Color(0xFF15151C)).padding(12.dp)) {
   Text("Neutral subtitle timing check",color=Color.White)
   Text("Video duration 2:32:10",color=Color.White)
   Spacer(Modifier.height(12.dp))
   listOf("Exactly one minute early.srt" to T.Evidence(T.Status.PARSED,v-60_000),"Exactly one minute late.srt" to T.Evidence(T.Status.PARSED,v+60_000),"Eighty-four second gap.srt" to T.Evidence(T.Status.PARSED,9_045_960),"Not checked.srt" to null).forEach { (name,e) ->
    SubtitleSourceRow(SubSource(name,false,best=T.matches(v,e),timingLabel=T.label(v,e,true)) {})
    Spacer(Modifier.height(8.dp))
   }
  }}}
  rule.onAllNodesWithTag("subtitle_timing_match",useUnmergedTree=true).assertCountEquals(2)
  rule.onNodeWithText("Last cue 2:30:45.960 · -0:01:24.040 from video end").assertExists()
  rule.onNodeWithText("Timing not checked yet").assertExists()
  rule.runOnIdle {val view=rule.activity.findViewById<View>(android.R.id.content);val b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(Canvas(b));File("/tmp/ghost122-subtitle-sixty.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
 }
}
