package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ui.*
import com.ghostsensei.drive.ui.v3.PremiumLibraryHost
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
class PlayerReturnScrollTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @org.junit.Before fun initializeRealApp() {
  val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
  androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
  Graph.init(app)
 }

 private fun shot(name:String) {rule.runOnIdle {val v=rule.activity.window.decorView;val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(b));val d=File(System.getProperty("gd.shots")?:"/tmp/scroll-return-shots");d.mkdirs();File(d,name).outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}}
 @Test fun fullAndFloatingPlayerKeepSameLibraryItemAndOffset() {
  var viewer by mutableStateOf(false);var mini by mutableStateOf(false);var enters=0;var leaves=0
  lateinit var state:androidx.compose.foundation.lazy.LazyListState
  rule.setContent {MaterialTheme {PremiumLibraryHost(viewer,true,otherViewer={Text("Other viewer")},playerOverlay={if(viewer) Text(if(mini) "Neutral floating player" else "Neutral full player")}) {
   DisposableEffect(Unit){enters++;onDispose{leaves++}}
   state=rememberRestorableLazyListState("neutral-player-origin")
   LazyColumn(Modifier.fillMaxSize().testTag("list"),state=state){items(120,key={"neutral-$it"}){Text("Neutral item $it",Modifier.fillMaxWidth().height(64.dp).then(Modifier),color=androidx.compose.ui.graphics.Color.White)}}
  }}}
  rule.onNodeWithTag("list").performScrollToIndex(73);rule.onNodeWithTag("list").performTouchInput{swipeUp(startY=centerY,endY=centerY-29f,durationMillis=300)}
  var before=0 to 0;rule.runOnIdle{before=state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset;assertTrue(before.first>50)};shot("scroll-origin.png")
  rule.runOnIdle{viewer=true};rule.waitForIdle();rule.runOnIdle{mini=true};rule.waitForIdle();shot("scroll-floating.png")
  rule.runOnIdle{assertEquals(before,state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset);assertEquals(1,enters);assertEquals(0,leaves);viewer=false}
  rule.waitForIdle();rule.runOnIdle{assertEquals(before,state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset);assertEquals(1,enters);assertEquals(0,leaves)};shot("scroll-return.png")
 }
 @Test fun independentFolderRoutesRestoreTheirOwnOffsets() {
  var route by mutableStateOf("neutral-folder-a");lateinit var state:androidx.compose.foundation.lazy.LazyListState
  rule.setContent{MaterialTheme{val h=rememberSaveableStateHolder();RememberRoute(h,route){state=rememberRestorableLazyListState(route);LazyColumn(Modifier.testTag("list"),state=state){items(120,key={"$route-$it"}){Text("Neutral $it",Modifier.height(64.dp))}}}}}
  rule.onNodeWithTag("list").performScrollToIndex(68);var a=0 to 0
  rule.runOnIdle{a=state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset;route="neutral-folder-b"};rule.waitForIdle();rule.runOnIdle{assertEquals(0,state.firstVisibleItemIndex)}
  rule.onNodeWithTag("list").performScrollToIndex(35);rule.runOnIdle{route="neutral-folder-a"};rule.waitForIdle();rule.runOnIdle{assertEquals(a,state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)}
 }
 @Test fun nonPlayerViewerRestoresSavedLibraryWithoutJump() {
  var viewer by mutableStateOf(false);lateinit var state:androidx.compose.foundation.lazy.LazyListState
  rule.setContent{MaterialTheme{val h=rememberSaveableStateHolder();PremiumLibraryHost(viewer,false,{Text("Neutral photo viewer")},{}){RememberRoute(h,"neutral-recreate"){state=rememberRestorableLazyListState("neutral-recreate");LazyColumn(Modifier.testTag("list"),state=state){items(100){Text("Neutral $it",Modifier.height(64.dp))}}}}}}
  rule.onNodeWithTag("list").performScrollToIndex(58);var before=0 to 0;rule.runOnIdle{before=state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset;viewer=true};rule.onNodeWithText("Neutral photo viewer").assertIsDisplayed();rule.runOnIdle{viewer=false};rule.waitForIdle();rule.runOnIdle{assertEquals(before,state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)}
 }
 @Test fun classicGridStateDoesNotMoveWhenPlayerAppears() {
  var viewer by mutableStateOf(false);lateinit var state:LazyGridState
  rule.setContent{MaterialTheme{Box{state=rememberRestorableLazyGridState("neutral-classic-grid");LazyVerticalGrid(GridCells.Fixed(2),Modifier.testTag("grid"),state=state){items(140){Text("Neutral $it",Modifier.height(80.dp))}};if(viewer)Text("Neutral player")}}}
  rule.onNodeWithTag("grid").performScrollToIndex(86);var before=0 to 0;rule.runOnIdle{before=state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset;viewer=true};rule.waitForIdle();rule.runOnIdle{viewer=false};rule.waitForIdle();rule.runOnIdle{assertEquals(before,state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)}
 }
 @Test fun animatedParentChildBackNeverShowsChildDataInParentState() {
  var route by mutableStateOf("neutral-parent");var childReady by mutableStateOf(false)
  val positions=mutableMapOf<String,androidx.compose.foundation.lazy.grid.LazyGridState>()
  rule.setContent{MaterialTheme{val holder=rememberSaveableStateHolder()
   androidx.compose.animation.AnimatedContent(route,label="folder-route") { shown ->
    RememberRoute(holder,shown) {
     val ownItems=if(shown=="neutral-parent") 120 else if(childReady) 2 else 0
     val state=rememberRestorableLazyGridState("animated-$shown");positions[shown]=state
     LazyVerticalGrid(GridCells.Fixed(1),Modifier.fillMaxSize().testTag(shown),state=state) {
      items(ownItems,key={"$shown-$it"}){Text("$shown item $it",Modifier.height(64.dp))}
     }
    }
   }
  }}
  rule.onNodeWithTag("neutral-parent").performScrollToIndex(75)
  var before=0 to 0;rule.runOnIdle{val p=positions.getValue("neutral-parent");before=p.firstVisibleItemIndex to p.firstVisibleItemScrollOffset;route="neutral-child"}
  rule.waitForIdle();rule.runOnIdle{childReady=true};rule.waitForIdle();rule.runOnIdle{route="neutral-parent"}
  rule.waitForIdle();rule.runOnIdle{val p=positions.getValue("neutral-parent");assertEquals(before,p.firstVisibleItemIndex to p.firstVisibleItemScrollOffset)}
 }

}
