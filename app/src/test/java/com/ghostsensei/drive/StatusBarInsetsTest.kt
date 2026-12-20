package com.ghostsensei.drive

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.SettingsScreen
import com.ghostsensei.drive.ui.theme.GhostTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.9.14: with edge-to-edge on, the main screens' top bars sit BELOW the status bar (a 120 px status bar is
 * dispatched to the window; every screen's first control must start at or under it).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatusBarInsetsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bar = 120

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        rule.runOnUiThread { rule.activity.setContent { GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) { content() } } }
        rule.waitForIdle()
        rule.runOnUiThread {
            val ins = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, bar, 0, 0))
                .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(rule.activity.window.decorView, ins)
        }
        rule.waitForIdle()
    }

    private fun topOf(desc: String): Float =
        rule.onAllNodesWithContentDescription(desc, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }

    @Test fun insetsReachCompose() {
        show {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.statusBarsPadding().size(10.dp).testTag("padded"))
            }
        }
        assertEquals(bar.toFloat(), rule.onNodeWithTag("padded").fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test fun driveTopBarBelowStatusBar() {
        val vm = DriveViewModel(ApplicationProvider.getApplicationContext())
        show { DriveScreen(vm, onEvent = {}, onSettings = {}) }
        val top = topOf("Menu")
        assertTrue("Drive top bar at $top px, status bar $bar px", top >= bar)
    }

    @Test fun settingsTopBarBelowStatusBar() {
        val vm = DriveViewModel(ApplicationProvider.getApplicationContext())
        show { SettingsScreen(vm) {} }
        val top = topOf("Back")
        assertTrue("Settings top bar at $top px", top >= bar)
    }

    // Each destination gets a fresh Activity/Compose rule. Repeated setContent in one
    // test can retain overlapping lifecycle/flow work and prevent Robolectric idling.
    private fun assertDrawerPageBelowStatusBar(page: com.ghostsensei.drive.ui.drawer.DrawerPage) {
        val vm = DriveViewModel(ApplicationProvider.getApplicationContext())
        show { com.ghostsensei.drive.ui.drawer.DrawerPageHost(page = page, vm = vm, onBack = {}, onMore = {}) }
        val top = topOf("Back")
        assertTrue("$page top bar at $top px", top >= bar)
    }

    @Test fun recentPageBelowStatusBar() = assertDrawerPageBelowStatusBar(com.ghostsensei.drive.ui.drawer.DrawerPage.RECENT)
    @Test fun storagePageBelowStatusBar() = assertDrawerPageBelowStatusBar(com.ghostsensei.drive.ui.drawer.DrawerPage.STORAGE)
    @Test fun binPageBelowStatusBar() = assertDrawerPageBelowStatusBar(com.ghostsensei.drive.ui.drawer.DrawerPage.BIN)

    @Test fun themesScreenBelowStatusBar() {
        show { com.ghostsensei.drive.ui.v3.ThemePickerV3Screen(onBack = {}) }
        val top = rule.onNodeWithTag("theme_picker_v3").fetchSemanticsNode().boundsInRoot.top
        assertTrue("Themes screen at $top px", top >= bar)
    }
}
