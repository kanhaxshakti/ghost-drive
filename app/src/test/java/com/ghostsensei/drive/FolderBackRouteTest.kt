package com.ghostsensei.drive
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.*
import com.ghostsensei.drive.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class,qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FolderBackRouteTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 private fun shot(name:String) { rule.runOnIdle {
  val v=rule.activity.window.decorView
  val b=android.graphics.Bitmap.createBitmap(v.width,v.height,android.graphics.Bitmap.Config.ARGB_8888)
  v.draw(android.graphics.Canvas(b))
  val d=java.io.File(System.getProperty("gd.shots") ?: "/tmp/folder-back-shots");d.mkdirs()
  java.io.File(d,name).outputStream().use {b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()
 } }
 // SharedTransition RenderNode layers cannot be copied with a software Canvas in this JVM
 // runner. Premium retains all real navigation/item/offset assertions below; its pixels need
 // native hardware capture, and are never substituted with a partial software image.
 private fun exercise(grid:Boolean,premium:Boolean=false) {
  val app=ApplicationProvider.getApplicationContext<Application>()
  androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app);Graph.init(app);Graph.prefs.setGrid(grid);Graph.prefs.setLang(AppLang.ENGLISH)
  val folders=(0..119).map{FolderEntity("neutral-$it","Neutral folder %03d".format(it),null,it.toLong())}
  runBlocking{Graph.repo.dao.upsertFolders(folders)}
  val vm=DriveViewModel(app);vm.tab.value=Tab.FILES;vm.selectSortBy(SortBy.NAME)
  rule.setContent{MaterialTheme{if(premium) com.ghostsensei.drive.ui.v3.PremiumDriveScreen(vm,{}, {}) else DriveScreen(vm,{}, {})}}
  val tag=if(premium)"premium_file_list" else "drive_route:files::kind=ALL:sort=NAME"
  val fixture=if(premium)"premium" else if(grid)"classic-grid" else "classic-list"
  rule.waitUntil(15000){vm.folderItems.value.size==120};rule.waitForIdle()
  rule.onNodeWithTag(tag).performScrollToIndex(75);rule.waitForIdle()
  val before=rule.onNodeWithText("Neutral folder 075").fetchSemanticsNode().boundsInRoot.top
  if(!premium) shot("folder-$fixture-before.png")
  rule.onNodeWithText("Neutral folder 075").performClick();rule.waitUntil(10000){vm.folderStack.value==listOf("neutral-75")};rule.waitForIdle()
  if(!premium) shot("folder-$fixture-empty-child.png")
  // Child is deliberately empty. Parent must retain its own 120 rows through the animation.
  rule.runOnIdle{assertTrue(vm.back())};rule.waitUntil(10000){vm.folderStack.value.isEmpty()};rule.waitForIdle()
  rule.onNodeWithText("Neutral folder 075").assertIsDisplayed()
  assertEquals(before,rule.onNodeWithText("Neutral folder 075").fetchSemanticsNode().boundsInRoot.top,1f)
  if(!premium) shot("folder-$fixture-returned.png")
 }
 @Test fun actualFilesListEmptyChildBackRestoresParentItemAndOffset(){exercise(false)}
 @Test fun actualFilesGridEmptyChildBackRestoresParentItemAndOffset(){exercise(true)}
 @Test fun actualPremiumEmptyChildBackRestoresParentItemAndOffset(){exercise(false,true)}
}
