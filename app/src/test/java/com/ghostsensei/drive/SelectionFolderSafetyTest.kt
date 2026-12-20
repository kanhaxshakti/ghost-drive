package com.ghostsensei.drive

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class,qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectionFolderSafetyTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @Before fun setup() {
  val c=ApplicationProvider.getApplicationContext<Context>();WorkManagerTestInitHelper.initializeTestWorkManager(c);Graph.init(c);Graph.prefs.setLang(AppLang.ENGLISH)
  assertNull(Graph.td.value)
 }
 private fun shot(name:String) { rule.runOnIdle {
  val view=org.robolectric.shadows.ShadowDialog.getShownDialogs().lastOrNull {it.isShowing}?.window?.decorView ?: rule.activity.window.decorView
  val b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(android.graphics.Canvas(b));val d=File(System.getProperty("gd.shots") ?: "/tmp/gd-folder-safety-shots");d.mkdirs();File(d,name).outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()
 } }
 @Test fun distinctWordsAndActions() {
  var move=0;var remove=0;rule.setContent {MaterialTheme {SelectionFolderActions(true,{move++},{remove++})}}
  rule.onNodeWithText("Move to folder").assertIsDisplayed();rule.onNodeWithText("Take out of folder").assertIsDisplayed();shot("selection-folder-actions-360.png")
  rule.onNodeWithTag("selection_move_folder").performClick();assertEquals(1,move);assertEquals(0,remove)
  rule.onNodeWithTag("selection_remove_folder").performClick();assertEquals(1,remove)
 }
 @Test fun twoStagesBeforeAnyMutation() {
  var mutations=0;rule.setContent {MaterialTheme {RemoveFromFolderReview(listOf("Neutral one.mp4","Neutral two.mp4"),{true},{},{mutations++})}}
  rule.onNodeWithText("Only the folder placement changes. Files move to My Drive. Nothing is deleted from Ghost Drive or Telegram.").assertIsDisplayed();assertEquals(0,mutations);shot("remove-folder-explanation.png")
  rule.onNodeWithTag("remove_folder_next").performClick();assertEquals(0,mutations);shot("remove-folder-final.png")
  rule.onNodeWithTag("remove_folder_final").performClick();assertEquals(1,mutations)
 }
 @Test fun cancelFirstStageDoesNothing() {
  var mutations=0;var cancel=0;rule.setContent {MaterialTheme {RemoveFromFolderReview(listOf("Neutral.mp4"),{true},{cancel++},{mutations++})}}
  rule.onNodeWithTag("remove_folder_cancel").performClick();assertEquals(1,cancel);assertEquals(0,mutations)
 }
 @Test fun cancelFinalStageDoesNothing() {
  var mutations=0;var cancel=0;rule.setContent {MaterialTheme {RemoveFromFolderReview(listOf("Neutral.mp4"),{true},{cancel++},{mutations++})}}
  rule.onNodeWithTag("remove_folder_next").performClick();rule.onNodeWithTag("remove_folder_cancel").performClick();assertEquals(1,cancel);assertEquals(0,mutations)
 }
 @Test fun accountChangeRejectsFinalAction() {
  var valid=true;var mutations=0;rule.setContent {MaterialTheme {RemoveFromFolderReview(listOf("Neutral.mp4"),{valid},{},{mutations++})}}
  rule.onNodeWithTag("remove_folder_next").performClick();valid=false;rule.onNodeWithTag("remove_folder_final").performClick();assertEquals(0,mutations);rule.onNodeWithText("Account changed. Close and select the files again.").assertIsDisplayed()
 }
 @Test @Config(qualifiers="w300dp-h640dp-mdpi") fun compactLabelsWrap() {
  rule.setContent {MaterialTheme(colorScheme=darkColorScheme()) {SelectionFolderActions(true,{},{})}};rule.onNodeWithText("Move to folder").assertIsDisplayed();rule.onNodeWithText("Take out of folder").assertIsDisplayed();shot("selection-folder-actions-300.png")
 }
 /** Test-only settling of real Compose roots after a window attaches/detaches. */
 private fun settleDialogTraversal() {
  rule.mainClock.advanceTimeBy(500)
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
  rule.runOnUiThread {
   val field=rule.javaClass.getDeclaredField("environment").apply {isAccessible=true}
   val environment=field.get(rule)
   val rootsField=environment.javaClass.superclass!!.getDeclaredField("composeRootRegistry").apply {isAccessible=true}
   val registry=rootsField.get(environment)
   val roots=registry.javaClass.getMethod("getCreatedComposeRoots").invoke(registry) as Set<*>
   roots.forEach {root -> root!!.javaClass.getMethod("measureAndLayoutForTest").invoke(root)}
  }
 }
 @Test fun newFolderIsSelectedOnFirstConfirm() {
  var chosen:String?="not-picked"
  rule.setContent {MaterialTheme {FolderPickerDialog("Where to save?","Save here",null,{}, {chosen=it})}}
  rule.onNodeWithText("New folder").performClick()
  // Robolectric can leave a newly attached dialog's Android measure/layout pending.
  // Pump that traversal explicitly. Do not disable idling or skip text/create callbacks.
  rule.mainClock.autoAdvance=false
  settleDialogTraversal()
  rule.onNode(hasSetTextAction() and hasText("New folder")).performTextReplacement("Neutral new destination")
  rule.onNodeWithText("Create",useUnmergedTree=true).performClick()
  rule.waitUntil(5000) {
   rule.mainClock.advanceTimeBy(100)
   org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
   kotlinx.coroutines.runBlocking {Graph.repo.dao.allFolders().any {it.name=="Neutral new destination"}}
  }
  settleDialogTraversal()
  rule.onNodeWithText("Neutral new destination").assertIsDisplayed()
  rule.onNodeWithText("Save here").performClick()
  rule.runOnIdle {assertNotNull(chosen);assertNotEquals("not-picked",chosen)}
  rule.mainClock.autoAdvance=true
  kotlinx.coroutines.runBlocking {assertEquals("Neutral new destination",Graph.repo.dao.allFolders().single {it.id==chosen}.name)}
  val c=ApplicationProvider.getApplicationContext<Context>()
  val uri=android.net.Uri.fromFile(File(c.cacheDir,"neutral-placement.mp4").apply {writeText("Neutral fixture bytes, no network")})
  Graph.repo.enqueueUploads(listOf(uri),chosen,persist=false,expectedExternalAccount=com.ghostsensei.drive.data.Accounts.activeId(c))
  @Suppress("RestrictedApi")
  val wm=androidx.work.WorkManager.getInstance(c) as androidx.work.impl.WorkManagerImpl
  val name="up-"+uri.toString().hashCode()+"-"+chosen+"-0-external-"+com.ghostsensei.drive.data.Accounts.activeId(c)
  val workId=wm.workDatabase.workSpecDao().getWorkSpecIdAndStatesForName(name).single().id
  val input=wm.workDatabase.workSpecDao().getWorkSpec(workId)!!.input
  assertEquals(chosen,input.getString(com.ghostsensei.drive.work.UploadWorker.KEY_FOLDER))
  // Run the actual confirmed-message persistence boundary with neutral mapped data.
  // This is deterministic local evidence, not a real Telegram network/phone acceptance test.
  kotlinx.coroutines.runBlocking {
   val mapped=com.ghostsensei.drive.td.MappedItem(7001,1,com.ghostsensei.drive.core.FileKind.VIDEO,"Neutral.mp4","video/mp4",20,"",7,null,null,0,0,0,false,false,false)
   com.ghostsensei.drive.work.UploadPlacement.persist(Graph.repo,mapped,input.getString(com.ghostsensei.drive.work.UploadWorker.KEY_FOLDER))
   assertEquals(chosen,Graph.repo.dao.item(7001)!!.folderId)
   // Existing-folder controls: re-save the same video, then a different video.
   com.ghostsensei.drive.work.UploadPlacement.persist(Graph.repo,mapped,chosen)
   assertEquals(chosen,Graph.repo.dao.item(7001)!!.folderId)
   com.ghostsensei.drive.work.UploadPlacement.persist(Graph.repo,mapped.copy(messageId=7002,name="Neutral different.mp4"),chosen)
   assertEquals(chosen,Graph.repo.dao.item(7002)!!.folderId)
  }
  assertNull(Graph.td.value)
 }

}
