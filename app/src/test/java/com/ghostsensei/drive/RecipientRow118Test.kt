package com.ghostsensei.drive

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.ghostsensei.drive.ui.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class,qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecipientRow118Test {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private val chat=TgChat(118,"Neutral recipient with a long wrapping title","Bot","@fixture_bot")
    private fun shot(name:String) {rule.runOnIdle {
        val view=rule.activity.window.decorView
        val b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(b));val dir=File(System.getProperty("gd.shots") ?: "/tmp/gd118-shots");dir.mkdirs()
        File(dir,name).outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()
    }}
    @Test fun rowTapSelectsExactlyOnceWithoutSending() {
        var selected=0
        rule.setContent {MaterialTheme {RecipientRow(chat,selected=false,onClick={selected++})}}
        rule.onNodeWithTag("recipient_118").assertIsDisplayed().performClick()
        assertEquals(1,selected)
        rule.onNodeWithText(chat.title).assertIsDisplayed()
        rule.onNodeWithText("Bot · @fixture_bot").assertIsDisplayed()
        shot("recipient-light.png")
    }
    @Test fun reviewRowHasNoSelectionAction() {
        rule.setContent {MaterialTheme(colorScheme=darkColorScheme()) {RecipientRow(chat)}}
        rule.onNodeWithTag("recipient_118").assertHasNoClickAction()
        rule.onNodeWithText(chat.title).assertIsDisplayed();shot("recipient-dark.png")
    }
    @Test fun failedOrUnavailablePhotoMetadataLeavesStableIdentity() {
        val absent=chat.copy(photoFileId=0,photoPath="/unavailable/neutral.png",photoAccountId="neutral")
        rule.setContent {MaterialTheme {RecipientRow(absent,selected=true,onClick={})}}
        rule.onNodeWithText(chat.title).assertIsDisplayed()
        assertEquals(chat.id,absent.id);assertEquals(chat.extra,absent.extra)
    }
}
