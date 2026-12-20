package com.ghostsensei.drive

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.ui.RememberRoute
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavigationRestoreTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @Test fun settingsHomeAndSubpageRestoreSeparateOffsets() {
        val route = mutableStateOf("settings-home")
        lateinit var active: ScrollState
        rule.setContent {
            val holder = rememberSaveableStateHolder()
            RememberRoute(holder, route.value) {
                active = rememberScrollState()
                Column(Modifier.fillMaxSize().verticalScroll(active)) { repeat(60) { Text("Row $it", Modifier.height(48.dp)) } }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { runBlocking { active.scrollTo(720) } }
        rule.runOnIdle { route.value = "privacy" }; rule.waitForIdle()
        rule.runOnIdle { assertEquals(0, active.value); runBlocking { active.scrollTo(240) }; route.value = "settings-home" }
        rule.waitForIdle(); rule.runOnIdle { assertEquals(720, active.value); route.value = "privacy" }
        rule.waitForIdle(); rule.runOnIdle { assertEquals(240, active.value) }
    }
    @Test fun nestedFolderAndTabRoutesKeepSeparateLazyListPositions() {
        val route = mutableStateOf("files:root")
        lateinit var active: LazyListState
        rule.setContent {
            val holder = rememberSaveableStateHolder()
            RememberRoute(holder, route.value) {
                active = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize(), state = active) { items(100) { Text("Item $it", Modifier.height(60.dp)) } }
            }
        }
        rule.waitForIdle(); rule.runOnIdle { runBlocking { active.scrollToItem(25, 12) }; route.value = "files:child" }
        rule.waitForIdle(); rule.runOnIdle { assertEquals(0, active.firstVisibleItemIndex); runBlocking { active.scrollToItem(7, 4) }; route.value = "photos" }
        rule.waitForIdle(); rule.runOnIdle { assertEquals(0, active.firstVisibleItemIndex); route.value = "files:root" }
        rule.waitForIdle(); rule.runOnIdle { assertEquals(25, active.firstVisibleItemIndex); assertEquals(12, active.firstVisibleItemScrollOffset); route.value = "files:child" }
        rule.waitForIdle(); rule.runOnIdle { assertEquals(7, active.firstVisibleItemIndex); assertEquals(4, active.firstVisibleItemScrollOffset) }
    }
}
