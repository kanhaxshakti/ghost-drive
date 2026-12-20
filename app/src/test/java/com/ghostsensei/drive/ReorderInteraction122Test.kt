package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34],qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReorderInteraction122Test {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private lateinit var drag: ReorderState
    private lateinit var grid: LazyGridState
    private var committed: Pair<Int,Int>? = null
    private val keys=(0 until 40).map {"Folder $it"}
    @Composable private fun Fixture() {
        grid=rememberLazyGridState(); drag=remember {ReorderState()}
        drag.count=keys.size;drag.cols=1;drag.onDrop={committed=it}
        MaterialTheme(colorScheme=darkColorScheme()) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize().background(Color(0xFF15151C))) {
                Text("Edit order",Modifier.padding(16.dp))
                Box(Modifier.height(400.dp).fillMaxWidth()) {
                    LazyVerticalGrid(columns=GridCells.Fixed(1),state=grid,userScrollEnabled=!drag.active,
                        modifier=Modifier.fillMaxSize().testTag("viewport").then(gridReorderInput(drag,grid,keys))) {
                        itemsIndexed(keys,key={_,key->key}) { index,key ->
                            Box(Modifier.fillMaxWidth().height(64.dp).reorderVisual(drag,key,index).graphicsLayer {if(drag.draggingKey==key) alpha=0f}.background(if(index%2==0)Color(0xFF343344) else Color(0xFF292838)).padding(16.dp)) {Text(key)}
                        }
                    }
                    if(drag.active) Text("${drag.draggingKey}", Modifier.offset { androidx.compose.ui.unit.IntOffset(0,(drag.startWindow.y+drag.dy-drag.scrollDelta).toInt()) }.fillMaxWidth().height(64.dp).background(Color(0xFF665577)).padding(16.dp))
                }
                Text("Only reorder controls are enabled",Modifier.padding(16.dp))
            }
        }
    }
    }
    private fun frame(name:String) = rule.runOnIdle {
        val view=rule.activity.findViewById<View>(android.R.id.content)
        val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap));File("/tmp/$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun heldAtBottomContinuesScrollingWithoutNewFingerMoves() {
        rule.setContent {Fixture()}
        rule.runOnIdle {drag.w=360f;drag.h=64f;drag.start(keys[4],4,Offset(0f,256f),Offset(20f,20f));drag.pointerY=395f}
        rule.mainClock.autoAdvance=false
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        frame("ghost122-reorder-frame1")
        val initial=grid.firstVisibleItemIndex
        rule.mainClock.advanceTimeBy(1200)
        rule.waitForIdle()
        frame("ghost122-reorder-frame2")
        val middle=grid.firstVisibleItemIndex
        rule.mainClock.advanceTimeBy(1200)
        rule.waitForIdle()
        frame("ghost122-reorder-frame3")
        assertTrue("continuous edge scroll",middle>initial)
        assertTrue("continues while finger stationary",grid.firstVisibleItemIndex>middle)
        assertTrue(drag.target>4)
        rule.runOnIdle {drag.reset()}
    }
    @Test fun longPressDragCommitsOneMoveWithoutSelectionGesture() {
        rule.setContent {Fixture()}
        rule.onNodeWithTag("viewport").performTouchInput {
            down(Offset(25f,100f));advanceEventTime(700);moveTo(Offset(25f,240f),delayMillis=100);up()
        }
        rule.waitForIdle()
        assertNotNull("long press drag committed",committed)
        assertEquals(1,committed!!.first)
        assertTrue(committed!!.second>committed!!.first)
    }
    @Test fun rowBodyLongPressDoesNotStartReorder() {
        rule.setContent {Fixture()}
        rule.onNodeWithTag("viewport").performTouchInput {
            down(Offset(180f,100f));advanceEventTime(700);moveTo(Offset(180f,240f),delayMillis=100);up()
        }
        rule.waitForIdle();assertNull(committed);assertFalse(drag.active)
    }
    @Test fun bottomFolderMovesContinuouslyUpAtTopEdge() {
        rule.setContent {Fixture()}
        rule.runOnIdle {runBlocking {grid.scrollToItem(24)}}
        rule.runOnIdle {drag.w=360f;drag.h=64f;drag.start(keys[27],27,Offset(0f,192f),Offset(20f,20f));drag.drag(Offset(0f,-180f));drag.pointerY=12f}
        rule.mainClock.autoAdvance=false
        rule.mainClock.advanceTimeBy(400);rule.waitForIdle()
        val before=grid.firstVisibleItemIndex
        for(i in 0 until 24) {
            rule.mainClock.advanceTimeBy(64);rule.waitForIdle();frame("ghost122-reorder-up-%02d".format(i))
        }
        assertTrue(grid.firstVisibleItemIndex<before)
        assertTrue(drag.target<27)
        rule.runOnIdle {committed=drag.drop()}
        assertEquals(27,committed!!.first)
        assertTrue(committed!!.second<27)
    }
    @Test fun neighborsShiftBackSmoothlyAndCancelDoesNotCommit() {
        rule.setContent {Fixture()}
        rule.runOnIdle {drag.w=360f;drag.h=64f;drag.start(keys[3],3,Offset(0f,192f),Offset(20f,20f));drag.drag(Offset(0f,-130f));drag.pointerY=180f}
        rule.mainClock.autoAdvance=false
        rule.mainClock.advanceTimeBy(120);rule.waitForIdle();frame("ghost122-reorder-neighbor-mid")
        rule.mainClock.advanceTimeBy(180);rule.waitForIdle();frame("ghost122-reorder-neighbor-end")
        assertEquals(1,drag.target)
        rule.runOnIdle {drag.reset()};rule.mainClock.advanceTimeBy(200)
        assertNull(committed)
    }
}
