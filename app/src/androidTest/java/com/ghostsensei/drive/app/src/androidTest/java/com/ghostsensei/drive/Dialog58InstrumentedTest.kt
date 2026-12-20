package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.ui.theme.GhostTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android window integration, moved from Robolectric's empty secondary-window host.
 * This emulator build contains no account, signing secrets, user media or downloaded AI models.
 */
@RunWith(AndroidJUnit4::class)
class Dialog58InstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun shot(name:String) {
        val ins=InstrumentationRegistry.getInstrumentation()
        val dir=InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("evidence")!!
        dir.mkdirs()
        rule.waitForIdle()
        ins.waitForIdleSync()
        val settled=java.util.concurrent.CountDownLatch(1)
        ins.runOnMainSync {
            android.view.Choreographer.getInstance().postFrameCallback {
                android.view.Choreographer.getInstance().postFrameCallback { settled.countDown() }
            }
        }
        assertTrue("Android frames must settle before native capture",settled.await(5,java.util.concurrent.TimeUnit.SECONDS))
        ins.waitForIdleSync()
        val bmp=ins.uiAutomation.takeScreenshot()!!
        File(dir,"$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
        bmp.recycle()
    }
    @Test fun colourWheelTouchBrightnessAndHexSave() {
        var saved:Long?=null
        rule.setContent { GhostTheme(ThemeMode.DARK,animatedBackdrop=false) {
            com.ghostsensei.drive.ui.settings.CustomAccentDialog(0xFFA996FFL,{}, { saved=it })
        } }
        rule.onNodeWithTag("accent_colour_wheel").assertExists()
        shot("colour_wheel_initial_android")
        rule.onNodeWithTag("accent_colour_wheel").performTouchInput { click(Offset(width*.85f,height*.5f)) }
        rule.onNodeWithTag("accent_brightness").performTouchInput { click(Offset(width*.7f,height*.5f)) }
        rule.waitForIdle();shot("colour_wheel_touch_brightness_android")
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertTrue(saved!=null && saved!=0xFFA996FFL) }
    }
    @Test fun iconCropShapeFitZoomAndSavedPixels() {
        val source=Bitmap.createBitmap(400,200,Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.CYAN) }
        var bitmap:Bitmap?=null
        var selection:com.ghostsensei.drive.data.IconCrop.Selection?=null
        rule.setContent { GhostTheme(ThemeMode.DARK,animatedBackdrop=false) {
            com.ghostsensei.drive.ui.settings.IconCropDialog(source,onCancel={},onApply={ b,s -> bitmap=b;selection=s })
        } }
        rule.onNodeWithTag("icon_crop_preview").assertExists()
        val previewBounds=rule.onNodeWithTag("icon_crop_preview").getUnclippedBoundsInRoot()
        assertEquals((previewBounds.right-previewBounds.left).value,(previewBounds.bottom-previewBounds.top).value,0.5f)
        shot("icon_crop_square_android")
        rule.onNodeWithTag("icon_mode_FULL").performClick()
        rule.onNodeWithTag("icon_mode_FULL").assertIsSelected()
        rule.onNodeWithTag("icon_mode_SQUARE").assertIsNotSelected()
        rule.onNodeWithTag("icon_mode_CIRCLE").assertIsNotSelected()
        rule.onNodeWithText("Full image. Nothing cropped.").assertIsDisplayed()
        rule.onNodeWithTag("icon_crop_zoom").assertDoesNotExist()
        rule.onNodeWithText("Use photo").assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertNotNull(bitmap)
            assertEquals(com.ghostsensei.drive.data.IconCrop.Mode.FULL,selection!!.mode)
            assertEquals(0,android.graphics.Color.alpha(bitmap!!.getPixel(96,0)))
            assertEquals(android.graphics.Color.CYAN,bitmap!!.getPixel(0,96))
            assertEquals(android.graphics.Color.CYAN,bitmap!!.getPixel(191,96))
            assertEquals(0,android.graphics.Color.alpha(bitmap!!.getPixel(96,191)))
        }
        shot("icon_crop_full_image_android")
        rule.onNodeWithTag("icon_mode_CIRCLE").performClick()
        rule.onNodeWithTag("icon_crop_zoom").assertIsDisplayed().performTouchInput { click(Offset(width*.7f,height*.5f)) }
        rule.onNodeWithTag("icon_crop_preview").assertIsDisplayed().performTouchInput {
            swipe(center,center+Offset(width*.15f,0f),300)
        }
        rule.waitForIdle();shot("icon_crop_circle_drag_zoom_android")
        rule.onNodeWithText("Use photo").assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertNotNull(bitmap)
            assertEquals(com.ghostsensei.drive.data.IconCrop.Mode.CIRCLE,selection!!.mode)
            assertTrue(selection!!.zoom>1f)
            assertTrue(selection!!.panX>0f)
            assertEquals(0,android.graphics.Color.alpha(bitmap!!.getPixel(0,0)))
            assertEquals(android.graphics.Color.CYAN,bitmap!!.getPixel(96,96))
        }
    }
    @Test fun shortcutDialogExplainsInputAndLauncherResult() {
        val ins=InstrumentationRegistry.getInstrumentation()
        val device=androidx.test.uiautomator.UiDevice.getInstance(ins)
        val host=rule.activity
        val hostPackage=host.packageName
        // Instrumentation runs in the target process. Resolve actual system HOME with shell identity,
        // independently of the library's package-visibility-filtered PackageManager lookup.
        val shellHome=android.os.ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(
            "cmd package resolve-activity --components -a android.intent.action.MAIN -c android.intent.category.HOME"
        )).bufferedReader().use { it.readText().trim() }
        check(Regex("^[A-Za-z][A-Za-z0-9_.]*/[A-Za-z0-9_.$]+$").matches(shellHome)) {
            "Actual default HOME component must resolve unambiguously: $shellHome"
        }
        val launcher=shellHome.substringBefore('/')
        check(launcher !in setOf("android","com.android.settings","com.android.sdksetup","com.android.provision") &&
            !shellHome.contains("FallbackHome") && !shellHome.contains("ResolverActivity") &&
            !launcher.contains("setupwizard",ignoreCase=true)) { "A real HOME launcher is required: $shellHome" }
        val libraryHome=runCatching {device.launcherPackageName}.getOrElse {"lookup-failed:${it.javaClass.simpleName}"}
        android.util.Log.i("GhostHomeProbe","systemHome=$shellHome libraryHome=$libraryHome processUid=${android.os.Process.myUid()} testContext=${ins.context.packageName} targetContext=${ins.targetContext.packageName}")
        val returnIntent=android.content.Intent(host.intent).setComponent(host.componentName).setFlags(
            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        check((returnIntent.flags and android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)==0) {"A fixture return must not destroy its own host"}
        android.util.Log.i("GhostShortcutReturn","originalFlags=0x${host.intent.flags.toString(16)} returnFlags=0x${returnIntent.flags.toString(16)} hostBefore=${host.lifecycle.currentState}")
        val manager=host.getSystemService(android.content.pm.ShortcutManager::class.java)
        // Native confirmation coverage requires a known capable, clean fixture. Never pass by skipping it.
        assertTrue("Native pin confirmation requires a supported launcher ($launcher)",manager!=null && manager.isRequestPinShortcutSupported)
        assertFalse("Native pin confirmation requires a clean launcher, not an already-pinned fixture",
            manager!!.pinnedShortcuts.any {it.id==com.ghostsensei.drive.data.LauncherIdentity.CUSTOM_SHORTCUT_ID})
        rule.setContent { GhostTheme(ThemeMode.DARK,animatedBackdrop=false) {
            com.ghostsensei.drive.ui.settings.LauncherIdentityDialog {}
        } }
        rule.onNodeWithText("Pin on home screen").assertIsNotEnabled()
        shot("shortcut_initial_android")
        rule.onNodeWithText("Shortcut name").performTextInput("My Drive")
        var originalFailure:Throwable?=null
        try {
            rule.onNodeWithText("Pin on home screen").assertIsEnabled().performClick()
            assertTrue("Pin confirmation must belong to resolved HOME launcher $launcher, foreground=${device.currentPackageName}",
                device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.pkg(launcher)),10000))
            val cancel=device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.pkg(launcher).text(java.util.regex.Pattern.compile("(?i)cancel"))),10000)
            assertNotNull("Resolved launcher confirmation must expose Cancel",cancel)
            // This is a foreign window. The paused Compose host cannot settle its rendering for it.
            val dir=ins.targetContext.getExternalFilesDir("evidence")!!.apply {mkdirs()}
            val image=ins.uiAutomation.takeScreenshot() ?: error("Launcher screenshot unavailable")
            File(dir,"shortcut_launcher_confirmation_android.png").outputStream().use {assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))};image.recycle()
            cancel.click()
            assertTrue("Launcher Cancel must dismiss its actual foreign confirmation",
                device.wait(androidx.test.uiautomator.Until.gone(androidx.test.uiautomator.By.pkg(launcher).text(java.util.regex.Pattern.compile("(?i)cancel"))),10000))
        } catch(t:Throwable) {
            originalFailure=t
            android.util.Log.e("GhostShortcutFailure","launcher=$launcher foreground=${device.currentPackageName}",t)
            runCatching {
                val dir=ins.targetContext.getExternalFilesDir("evidence")!!.apply {mkdirs()}
                File(dir,"shortcut_failure.txt").writeText("launcher=$launcher foreground=${device.currentPackageName} failure=$t")
                device.dumpWindowHierarchy(File(dir,"shortcut_failure.xml"))
                ins.uiAutomation.takeScreenshot()?.let {image ->File(dir,"shortcut_failure.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()}
            }
            throw t
        } finally {
            // This test owns the external request. Always return its captured host, even on assertion failure.
            try {
                // A successful Cancel above owns dismissal. Never race it with a second click.
                // Only failed test cleanup may dismiss a confirmation still observed afterward.
                if(originalFailure!=null && device.currentPackageName!=hostPackage) {
                    assertTrue("Failed request cleanup must accept BACK",device.pressBack())
                }
                ins.runOnMainSync {host.startActivity(returnIntent)}
                rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                rule.waitUntil(10000) {
                    var resumed=false
                    ins.runOnMainSync {resumed=host.lifecycle.currentState==androidx.lifecycle.Lifecycle.State.RESUMED}
                    // The app's own AlertDialog owns focus, not its underlying Activity window.
                    resumed && device.currentPackageName==hostPackage
                }
            } catch(cleanup:Throwable) {
                val failure=originalFailure
                if(failure!=null)failure.addSuppressed(cleanup) else throw cleanup
            }
        }
        val status=rule.onNodeWithTag("shortcut_status").assertIsDisplayed().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString(" "){it.text}
        assertTrue("Accepted request must remain request-sent, not falsely report shortcut added: $status",status.startsWith("Request sent to your launcher."))
        rule.waitForIdle();shot("shortcut_request_result_android")
    }
}
