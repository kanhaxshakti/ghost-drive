package com.ghostsensei.drive
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class RouteCollectorIsolationTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 private fun observe(keyed:Boolean):List<Pair<Boolean,List<Int>>> {
  val parent=MutableStateFlow((0..119).toList());val child=MutableStateFlow(emptyList<Int>())
  var atParent by mutableStateOf(true);val seen=mutableListOf<Pair<Boolean,List<Int>>>()
  rule.setContent {
   val flow=if(atParent)parent else child
   val items by if(keyed)key(flow){flow.collectAsState()} else flow.collectAsState()
   val route=atParent;SideEffect {seen.add(route to items)}
  }
  rule.runOnIdle {atParent=false};rule.waitForIdle()
  rule.runOnIdle {seen.clear();atParent=true};rule.waitForIdle()
  return seen.toList()
 }
 @Test fun priorUnkeyedCollectorShowsChildDataOnParentReturn(){assertTrue(observe(false).any{it.first&&it.second.isEmpty()})}
 @Test fun keyedTargetCollectorNeverPublishesChildDataIntoParentSnapshot(){val seen=observe(true);assertTrue(seen.isNotEmpty());assertTrue(seen.all{!it.first||it.second.size==120})}
}
