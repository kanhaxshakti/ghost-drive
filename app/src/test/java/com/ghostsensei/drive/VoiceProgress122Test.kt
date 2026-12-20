package com.ghostsensei.drive
import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ai.voice.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import android.view.View
import android.graphics.*
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceProgress122Test {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @Test fun actualExtractionProgressAndPauseControlsAreVisible(){
  val ctx=ApplicationProvider.getApplicationContext<Context>();OfflineVoicePack.initialize(ctx)
  rule.waitUntil(5000){!OfflineVoicePack.state.value.busy}
  @Suppress("UNCHECKED_CAST") val flow=OfflineVoicePack::class.java.getDeclaredField("mutable").apply{isAccessible=true}.get(null) as MutableStateFlow<OfflineVoicePack.State>
  flow.value=OfflineVoicePack.State(busy=true,bytes=128774318,stage="Extracting vector_estimator.int8.onnx",detail="Download complete. Preparing voices on this phone; no new download.",stageBytes=39200000,stageTotal=78400833,checkedFiles=5)
  rule.setContent{MaterialTheme(colorScheme=darkColorScheme()){OfflineVoiceDialog({})}}
  rule.onNodeWithText("Extracting vector_estimator.int8.onnx").assertExists()
  rule.onNodeWithText("39.2 / 78.4 MB",substring=true).assertExists()
  rule.onNodeWithText("5/7 files checked",substring=true).assertExists()
  rule.onNodeWithText("Pause",useUnmergedTree=true).assertExists()
  rule.runOnIdle {val c=Class.forName("android.view.WindowManagerGlobal");val m=c.getMethod("getInstance").invoke(null);val views=c.getMethod("getWindowViews").invoke(m) as java.util.ArrayList<*>;val v=views.filterIsInstance<View>().last();val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(Canvas(b));File(System.getProperty("gd.shots").orEmpty().ifBlank { System.getProperty("java.io.tmpdir") },"ghost122-voice-real-progress.png").apply { parentFile?.mkdirs() }.outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)}}
 }
}
