package com.ghostsensei.drive
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.ui.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class SettingsMotion120UiTest {
 @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
 @Test fun navigationAndTitleUseProductionTransitionAndBackWorks(){
  rule.setContent { MaterialTheme {var page by remember{mutableStateOf(false)}
   Column {Button(onClick={page=!page},modifier=Modifier.testTag("navigate")){Text("Go")}
    AnimatedContent(page,transitionSpec={settingsPageTransition(targetState,MotionCfg(AnimSpeed.SMOOTH,AnimStyle.SLIDE)).using(null)},label="test") { shown ->
      Text(if(shown)"Storage and cache" else "Settings",modifier=Modifier.testTag(if(shown)"detail" else "root"))
    }
   }
  }}
  rule.onNodeWithTag("root").assertExists();rule.onNodeWithTag("navigate").performClick();rule.waitForIdle();rule.onNodeWithTag("detail").assertExists()
  rule.onNodeWithTag("navigate").performClick();rule.waitForIdle();rule.onNodeWithTag("root").assertExists();rule.onNodeWithTag("detail").assertDoesNotExist()
 }
}
