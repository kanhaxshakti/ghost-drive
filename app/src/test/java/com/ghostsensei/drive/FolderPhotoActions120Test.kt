package com.ghostsensei.drive
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ui.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w400dp-h300dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FolderPhotoActions120Test {
 @Before fun initializeLanguageFixture() {
  val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
  androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
  Graph.init(app)
  Graph.prefs.setLang(com.ghostsensei.drive.data.AppLang.ENGLISH)
 }
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 private fun render(accent:Color,name:String,busy:Boolean=false){var picked=0;var removed=0
 rule.setContent{MaterialTheme(colorScheme=lightColorScheme(primary=accent)){Surface{Column(Modifier.fillMaxSize().padding(20.dp)){Text("Folder photo actions",style=MaterialTheme.typography.titleLarge);Spacer(Modifier.height(16.dp));FolderPhotoActions(accent,busy,{picked++},{removed++});Text("Design component preview. Local-only photo.")}}}}
 if(!busy){rule.onNodeWithTag("folder_gallery_photo").performClick();rule.onNodeWithTag("folder_remove_photo").performClick();Assert.assertEquals(1,picked);Assert.assertEquals(1,removed)}else{rule.onNodeWithTag("folder_gallery_photo").assertIsNotEnabled();rule.onNodeWithTag("folder_remove_photo").assertIsNotEnabled()}
 rule.runOnIdle{val v=rule.activity.findViewById<View>(android.R.id.content);val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(Canvas(b));File(File(System.getProperty("gd.shots")?.takeIf { it.isNotBlank() } ?: "/tmp/ghost120-folder-actions").apply { mkdirs() }, "ghost120-folder-actions-$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
 }
 @Test fun blackActions()=render(Color.Black,"black")
 @Test fun purpleActions()=render(Color(0xff7749ef),"purple")
 @Test fun busyCannotChangePhoto()=render(Color.Black,"busy",true)
 @Test fun inkContrastAtLeast4point5(){for(c in listOf(Color.Black,Color.White,Color(0xff7749ef),Color.Yellow,Color(0xff808080))){val a=c.luminance();val b=folderActionInk(c).luminance();Assert.assertTrue((maxOf(a,b)+.05f)/(minOf(a,b)+.05f)>=4.5f)}}
}
