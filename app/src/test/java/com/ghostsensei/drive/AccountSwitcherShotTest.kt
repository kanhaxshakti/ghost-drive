package com.ghostsensei.drive

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.AccountInfo
import com.ghostsensei.drive.data.AccountsStore
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.theme.AppRootSurface
import com.ghostsensei.drive.ui.theme.GhostTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * v2.9.46 (main's review): the REAL Account settings page with the multi-account section - per-account rows with
 * the active one marked, "Restarts app" on the inactive row, and the "Add another account" entry. Visual evidence
 * for the multi-login feature; saves a shot when -Dgd.shots=<dir> is set (CI uploads it as ui-shots).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountSwitcherShotTest {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(dir: File?, name: String) {
        if (dir == null) return
        runCatching {
            val v = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
                ?: rule.activity.window.decorView
            val bmp = runCatching { Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) } }
                .getOrElse { rule.onRoot().captureToImage().asAndroidBitmap() }
            File(dir, name).outputStream().use { Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { System.err.println("SHOT FAILED $name: $it") }
    }

    @Test fun accountPageShowsSwitcherRowsAndAddAccount() {
        val dir = System.getProperty("gd.shots")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        app.getSharedPreferences("ghost_ui", android.content.Context.MODE_PRIVATE).edit().putString("theme", "DARK").commit()
        Graph.init(app)
        // Seed TWO stored accounts (the original active one + a second labeled one) so every switcher row renders.
        val sp = app.getSharedPreferences("ghost_accounts", android.content.Context.MODE_PRIVATE)
        val priorAccounts = sp.getStringSet("accounts", emptySet()) ?: emptySet()
        val priorActive = sp.getString("active_id", AccountsStore.DEFAULT_ID) ?: AccountsStore.DEFAULT_ID
        val now = System.currentTimeMillis()
        val seeded = listOf(
            AccountInfo(AccountsStore.DEFAULT_ID, "+91 90000 00001", now - 1_000),
            AccountInfo("acc_shottest2", "Shakti work", now),
        )
        sp.edit()
            .putStringSet("accounts", AccountsStore.encode(seeded))
            .putString("active_id", AccountsStore.DEFAULT_ID)
            .commit()
        val vm = DriveViewModel(app)
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(ThemeMode.DARK) {
                    AppRootSurface {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            com.ghostsensei.drive.ui.settings.AccountPage(vm, onLogout = {})
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Accounts on this phone", substring = true).assertExists()
        rule.onNodeWithText("+91 90000 00001", substring = true).assertExists()
        rule.onNodeWithText("Active now", substring = true).assertExists()
        rule.onNodeWithText("Shakti work", substring = true).assertExists()
        rule.onNodeWithText("Restarts app", substring = true).assertExists()
        rule.onNodeWithText("Add another account", substring = true).assertExists()
        shot(dir, "settings_accounts_switcher.png")
        // Restore whatever the store held before so later classes see their expected state.
        sp.edit().putStringSet("accounts", priorAccounts).putString("active_id", priorActive).commit()
    }
}
