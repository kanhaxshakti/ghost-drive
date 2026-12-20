package com.ghostsensei.drive

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Launches the real MainActivity (first run, nothing saved) and checks the setup screen renders. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun firstRunShowsApiStep() {
        // v2.7: only without built-in API credentials (BuildConfig.GD_API_ID = 0) does the login ask for api_id/api_hash.
        assumeTrue(BuildConfig.GD_API_ID == 0)
        rule.onNodeWithText("Ghost Drive").assertIsDisplayed()
        // v2.9.8: the first screen asks for the app language (English default); this test reads the Hinglish texts
        rule.runOnUiThread { com.ghostsensei.drive.Graph.prefs.chooseLanguage(com.ghostsensei.drive.data.UiLocale.HINGLISH) }
        rule.waitForIdle()
        // v2.9.7: the terms card comes first
        rule.onNodeWithTag("terms_checkbox_row").performScrollTo().performClick()
        rule.onNodeWithTag("terms_continue").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Step 1 · API ID aur API Hash").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("my.telegram.org kholo").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Aage badho (Continue)").assertIsNotEnabled()
        rule.onNodeWithText("api_id").performTextInput("12345")
    }

    /** v2.7: with built-in API credentials there are no api_id/api_hash fields at all. */
    @Test fun builtInKeysHideApiStep() {
        assumeTrue(BuildConfig.GD_API_ID > 0)
        rule.waitForIdle()
        rule.onAllNodesWithText("api_id").assertCountEquals(0)
        rule.onAllNodesWithText("Step 1 · API ID aur API Hash").assertCountEquals(0)
    }
}
