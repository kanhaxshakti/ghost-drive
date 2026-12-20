package com.ghostsensei.drive

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import android.view.KeyEvent
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.data.OfflineCopies
import com.ghostsensei.drive.data.ThemeMode
import com.ghostsensei.drive.debugtools.Playback77HarnessActivity
import com.ghostsensei.drive.player.PlayerPrefs
import com.ghostsensei.drive.ui.ActiveViewer
import com.ghostsensei.drive.ui.DriveScreen
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.Tab
import com.ghostsensei.drive.ui.theme.GhostTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real production host/player with generated solid-colour movies and offline bytes only. */
@RunWith(AndroidJUnit4::class)
class Playback77InstrumentedTest {
    private val rule = createAndroidComposeRule<Playback77HarnessActivity>()
    @get:Rule val nativeDiagnostics: org.junit.rules.TestRule = org.junit.rules.RuleChain.outerRule(rule).around(
        object: org.junit.rules.TestWatcher() {
            override fun failed(failure: Throwable, description: org.junit.runner.Description) {
                runCatching { diagnosticState("failed_"+description.methodName.orEmpty(),failure) }
            }
        }
    )
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = ins.targetContext
    private val device get() = UiDevice.getInstance(ins)
    private lateinit var vm: DriveViewModel
    private lateinit var red: ItemEntity
    private lateinit var blue: ItemEntity
    private val timingName = "000.Neutral.Documentary.Extended.English.Accessibility.Subtitles.srt"

    private fun diagnosticState(label: String, failure: Throwable) {
        val name=label.replace(Regex("[^A-Za-z0-9_]"),"_")
        val dir=ctx.getExternalFilesDir("evidence")!!.apply {mkdirs()}
        runCatching {rule.waitForIdle()}
        runCatching {shot(name)}
        runCatching {device.dumpWindowHierarchy(File(dir,"$name.xml"))}
        val info=ctx.packageManager.getActivityInfo(android.content.ComponentName(ctx,Playback77HarnessActivity::class.java),0)
        val state=buildString {
            appendLine("Original failure: $failure")
            appendLine("Activity=${rule.activity.javaClass.name}; lifecycle=${rule.activity.lifecycle.currentState}; taskRoot=${rule.activity.isTaskRoot}; taskId=${rule.activity.taskId}")
            appendLine("PiP=${rule.activity.isInPictureInPictureMode}; PiPfeature=${ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)}; activityFlags=0x${info.flags.toString(16)}; exported=${info.exported}")
            appendLine("Actual orientation=${rule.activity.resources.configuration.orientation}; requested=${rule.activity.requestedOrientation}")
            appendLine("Current accessibility package="+runCatching {device.currentPackageName}.getOrElse {it.toString()})
            appendLine(runCatching {rule.onRoot(useUnmergedTree=true).printToString()}.getOrElse {it.toString()})
        }
        File(dir,"$name.txt").writeText(state)
        for((suffix,command) in listOf("window" to "dumpsys window windows","activity" to "dumpsys activity activities","features" to "pm list features")) {
            runCatching {
                val output=android.os.ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(command))
                    .bufferedReader().use {it.readText()}
                File(dir,"${name}_$suffix.txt").writeText(output)
            }
        }
    }

    private fun seed() {
        Graph.init(ctx)
        Graph.prefs.setLang(AppLang.ENGLISH)
        PlayerPrefs(ctx).apply { autoPip=true; backgroundPlay=false; controlsTimeoutSec=8 }
        fun movie(id: Long, colour: String): ItemEntity {
            val source=File(ctx.cacheDir,"player77-$colour.mp4")
            ins.context.assets.open(source.name).use {input -> source.outputStream().use {input.copyTo(it)}}
            Graph.prefs.markPermanentDownload(id,0)
            OfflineCopies(File(ctx.filesDir,Graph.prefs.offlineSessionDirName())).persist(id,source,source.length())
            Graph.prefs.markOfflineReady(id,source.length())
            val item=ItemEntity(id,1_700_000_000L,"VIDEO","Neutral $colour 77.mp4","video/mp4",source.length(),"",0,null,null,320,180,90,false,folderId=null,starred=false)
            source.delete()
            return item
        }
        red=movie(77001L,"red");blue=movie(77002L,"blue")
        fun subtitle(id: Long, name: String, lastCue: String): ItemEntity {
            val source=File(ctx.cacheDir,"neutral-$id.srt")
            source.writeText("1\n00:00:00,000 --> $lastCue\nNeutral live subtitle\n")
            Graph.prefs.markPermanentDownload(id,0)
            OfflineCopies(File(ctx.filesDir,Graph.prefs.offlineSessionDirName())).persist(id,source,source.length())
            Graph.prefs.markOfflineReady(id,source.length())
            val item=red.copy(messageId=id,kind="TEXT",tgName=name,mime="application/x-subrip",size=source.length(),duration=0)
            source.delete()
            return item
        }
        val matching=subtitle(77101L,timingName,"00:01:00,000")
        val other=subtitle(77102L,"000.Neutral.Other.Edition.srt","00:00:30,000")
        runBlocking {Graph.repo.dao.upsertItems(listOf(red,blue,matching,other))}
        vm=DriveViewModel(ctx.applicationContext as Application)
        vm.tab.value=Tab.PHOTOS
        vm.setPhotosSubTab(true)
        rule.setContent {GhostTheme(ThemeMode.DARK) {DriveScreen(vm,onEvent={},onSettings={})}}
        rule.waitForIdle()
    }
    private fun settleNativeFrames() {
        ins.waitForIdleSync()
        if (!rule.activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
        val committed=java.util.concurrent.CountDownLatch(1)
        ins.runOnMainSync {
            android.view.Choreographer.getInstance().postFrameCallback {
                android.view.Choreographer.getInstance().postFrameCallback {committed.countDown()}
            }
        }
        assertTrue("Actual native capture frames must commit",committed.await(5,java.util.concurrent.TimeUnit.SECONDS))
        ins.waitForIdleSync()
    }
    private fun dismissObservedFullscreenEducation() {
        // The OS cling is posted after configuration reports landscape. Its observed resource ID
        // is more stable than an immediate text lookup, and it may arrive several frames later.
        val title=By.res("android","immersive_cling_title")
        val deadline=SystemClock.elapsedRealtime()+12_000L
        var appReadySince=0L
        while(SystemClock.elapsedRealtime()<deadline) {
            val overlay=device.findObject(title)
            if(overlay!=null) {
                val button=device.findObject(By.res("android","ok")) ?: error("Fullscreen education has no acknowledgement")
                button.click()
                assertTrue("Observed OS fullscreen education must close",device.wait(Until.gone(title),5_000L))
                appReadySince=0L
            }
            val appReady=device.currentPackageName==ctx.packageName && rule.activity.hasWindowFocus() && !device.hasObject(title)
            if(appReady) {
                if(appReadySince==0L)appReadySince=SystemClock.elapsedRealtime()
                if(SystemClock.elapsedRealtime()-appReadySince>=4_000L) {settleNativeFrames();return}
            } else appReadySince=0L
            SystemClock.sleep(100L)
        }
        assertEquals("App, not OS fullscreen education, must own foreground",ctx.packageName,device.currentPackageName)
        assertFalse("Fullscreen education must not cover app input",device.hasObject(title))
        assertTrue("App window must own input",rule.activity.hasWindowFocus())
        settleNativeFrames()
    }
    private fun backInput() {
        dismissObservedFullscreenEducation()
        assertTrue("Android must accept the actual BACK key",device.pressKeyCode(KeyEvent.KEYCODE_BACK))
        // pressBack() reports an accessibility content-change event, not input delivery.
    }
    private fun shot(name: String) {
        settleNativeFrames()
        val bitmap=ins.uiAutomation.takeScreenshot() ?: error("Native screenshot unavailable")
        try {File(ctx.getExternalFilesDir("evidence")!!.apply {mkdirs()},"playback77_$name.png").outputStream().use {assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}
        finally {bitmap.recycle()}
    }
    private fun awaitColour(colour: String,name: String) {
        rule.waitForIdle()
        val deadline=SystemClock.elapsedRealtime()+20_000L
        var samples=0
        var fullFrame=false
        while(SystemClock.elapsedRealtime()<deadline) {
            val image=ins.uiAutomation.takeScreenshot() ?: error("Native colour observation missing")
            try {
                samples=0
                for(y in 0 until image.height step 12)for(x in 0 until image.width step 12) {
                    val pixel=image.getPixel(x,y)
                    val r=android.graphics.Color.red(pixel);val g=android.graphics.Color.green(pixel);val b=android.graphics.Color.blue(pixel)
                    if(if(colour=="red") r>160 && g<90 && b<90 else b>160 && r<90 && g<120)samples++
                }
                fullFrame=samples*144L>image.width.toLong()*image.height*0.12
            } finally {image.recycle()}
            if(samples>300 && fullFrame) {shot(name);return}
            SystemClock.sleep(150L)
        }
        shot("failed_$name")
        fail("Actual $colour decoded movie frame not visible: $samples sampled pixels")
    }
    private fun open(item: ItemEntity,colour: String,name: String) {
        rule.runOnIdle {vm.open(item)}
        rule.onNodeWithTag("expanded_video_body").assertExists()
        rule.onNodeWithTag("in_app_mini_card").assertDoesNotExist()
        awaitColour(colour,name)
    }
    private fun expectLibrary(name: String) {
        rule.waitUntil(10_000L) {vm.activeViewer.value==null}
        rule.onNodeWithTag("expanded_video_body").assertDoesNotExist()
        rule.onNodeWithTag("in_app_mini_card").assertDoesNotExist()
        assertFalse("Back must retain the library activity",rule.activity.isFinishing)
        assertFalse("Back inside app must not enter Android PiP",rule.activity.isInPictureInPictureMode)
        shot(name)
    }
    private fun awaitPip(expected: Boolean) {
        val deadline=SystemClock.elapsedRealtime()+10_000L
        while(SystemClock.elapsedRealtime()<deadline && rule.activity.isInPictureInPictureMode!=expected)SystemClock.sleep(100L)
        assertEquals("Actual Android PiP state",expected,rule.activity.isInPictureInPictureMode)
    }
    private fun returnFromPip() {
        ctx.startActivity(Intent(ctx,Playback77HarnessActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        awaitPip(false)
        rule.waitUntil(10_000L) {rule.activity.lifecycle.currentState==androidx.lifecycle.Lifecycle.State.RESUMED && rule.activity.hasWindowFocus()}
        rule.onNodeWithTag("expanded_video_body").assertExists()
    }

    @Test fun portraitBackClosesAndLandscapeBackFirstReturnsToPortrait() {
        seed();open(red,"red","red_open")
        ins.runOnMainSync {rule.activity.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
        rule.waitUntil(10_000L) {rule.activity.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE}
        dismissObservedFullscreenEducation()
        awaitColour("red","landscape_red")
        backInput()
        rule.waitUntil(10_000L) {rule.activity.resources.configuration.orientation==Configuration.ORIENTATION_PORTRAIT}
        rule.onNodeWithTag("expanded_video_body").assertExists()
        rule.onNodeWithTag("in_app_mini_card").assertDoesNotExist()
        assertTrue(vm.activeViewer.value is ActiveViewer.Player)
        awaitColour("red","back_portrait_still_red")
        backInput();expectLibrary("back_library_no_popup")
        open(blue,"blue","blue_after_back")
        backInput();expectLibrary("second_back_library_no_popup")
    }

    @Test fun openingAnotherVideoDiscardsHiddenMiniAndCloseCannotResurrectIt() {
        seed();open(red,"red","mini_old_red")
        rule.runOnIdle {vm.minimizeViewer()}
        rule.onNodeWithTag("in_app_mini_card").assertExists()
        val old=(vm.activeViewer.value as ActiveViewer.Player).openSessionId
        shot("deliberate_mini_red")
        open(blue,"blue","replacement_blue")
        assertNotEquals(old,(vm.activeViewer.value as ActiveViewer.Player).openSessionId)
        backInput();expectLibrary("replacement_closed_no_old_popup")
    }

    @Test fun playlistChangesKeepSessionButExplicitReopenLoadsRequestedOriginal() {
        seed()
        rule.runOnIdle {vm.showViewer(ActiveViewer.Player(red,listOf(red,blue)))}
        awaitColour("red","playlist_red")
        val session=(vm.activeViewer.value as ActiveViewer.Player).openSessionId
        rule.onNodeWithContentDescription("Next").performClick()
        awaitColour("blue","playlist_next_blue")
        assertEquals(session,(vm.activeViewer.value as ActiveViewer.Player).openSessionId)
        rule.runOnIdle {vm.minimizeViewer()}
        rule.onNodeWithTag("in_app_mini_card").assertExists()
        rule.runOnIdle {vm.expandViewer()}
        awaitColour("blue","manual_expand_preserves_blue")
        assertEquals(session,(vm.activeViewer.value as ActiveViewer.Player).openSessionId)
        rule.runOnIdle {vm.minimizeViewer()}
        open(red,"red","explicit_original_reopen_red")
        assertNotEquals(session,(vm.activeViewer.value as ActiveViewer.Player).openSessionId)
        backInput();expectLibrary("explicit_reopen_close_library")
    }

    private fun extraMovie(asset: String, id: Long): ItemEntity {
        val source=File(ctx.cacheDir,asset)
        ins.context.assets.open(asset).use {input -> source.outputStream().use {input.copyTo(it)}}
        Graph.prefs.markPermanentDownload(id,0)
        OfflineCopies(File(ctx.filesDir,Graph.prefs.offlineSessionDirName())).persist(id,source,source.length())
        Graph.prefs.markOfflineReady(id,source.length())
        val item=red.copy(messageId=id,tgName=asset,size=source.length(),kind="VIDEO",mime="video/mp4")
        source.delete()
        runBlocking {Graph.repo.dao.upsertItems(listOf(item))}
        return item
    }
    private fun tapSeek(forward: Boolean) {
        rule.onNodeWithTag("original_video_box").performTouchInput {
            doubleClick(androidx.compose.ui.geometry.Offset(width*(if(forward)0.84f else 0.16f),height*0.35f))
        }
    }
    private fun elapsedSeconds(): Long {
        val text=rule.onNodeWithTag("player_elapsed_time").fetchSemanticsNode().config[
            androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") {it.text}
        return text.split(':').fold(0L) {value,part -> value*60L+part.toLong()}
    }
    @Test fun actualPlayerDoubleTapSeeksForwardAndBackwardToDifferentDecodedColours() {
        seed()
        open(extraMovie("player77-seek.mp4",77003L),"red","seek_before_red")
        repeat(5) {tapSeek(true)}
        awaitColour("blue","seek_forward_actual_blue")
        var attempts=0
        do {
            // Separate reversed native gestures from the prior burst by actual wall time.
            // Compose touch event time alone does not advance production's wall-clock window.
            rule.waitForIdle()
            SystemClock.sleep(com.ghostsensei.drive.player.BurstSeek.WINDOW_MS+150L)
            rule.waitForIdle()
            // Production progress polling uses Compose delay, distinct from native playback time.
            // Advance that observer before reading a clock and on each observation, never seek the player.
            rule.mainClock.advanceTimeBy(300L)
            rule.waitForIdle()
            fun nativeState():String {
                var state="Native session unavailable"
                ins.runOnMainSync {
                    val player=com.ghostsensei.drive.player.PlaybackHolder.session?.player
                    state=if(player==null)"Native session unavailable" else "nativeMs=${player.currentPosition} playing=${player.isPlaying} ready=${player.playWhenReady} state=${player.playbackState}"
                }
                return state
            }
            val before=elapsedSeconds()
            val trace=StringBuilder("before=$before attempt=$attempts at=${SystemClock.elapsedRealtime()} ${nativeState()}\n")
            tapSeek(false)
            val deadline=SystemClock.elapsedRealtime()+10_000L
            var moved=false
            while(SystemClock.elapsedRealtime()<deadline) {
                rule.mainClock.advanceTimeBy(300L)
                rule.waitForIdle()
                val current=elapsedSeconds()
                trace.appendLine("at=${SystemClock.elapsedRealtime()} elapsed=$current required<=${before-5} ${nativeState()}")
                File(ctx.getExternalFilesDir("evidence"),"playback77_backward_seek_attempt${attempts}_trace.txt").writeText(trace.toString())
                if(current<=before-5) {moved=true;break}
                SystemClock.sleep(100L)
            }
            assertTrue("Actual backward gesture must move playback clock by at least5seconds",moved)
            shot("seek_backward_attempt${attempts}_clock_${elapsedSeconds()}")
            attempts++
        } while(elapsedSeconds()>=35 && attempts<5)
        assertTrue("Backward requests must cross below the actual 45-second fixture boundary",elapsedSeconds()<40)
        awaitColour("red","seek_backward_actual_red")
    }
    @Test fun rejectedUnindexedSeeksNeverPublishFalseCountersAndPlaybackContinues() {
        seed()
        open(extraMovie("player77-unindexed.mp4",77004L),"red","unindexed_playing_red")
        val before=elapsedSeconds()
        repeat(3) {
            tapSeek(true)
            rule.onNodeWithText(com.ghostsensei.drive.player.LoadHelp.unseekableText(0)).assertExists()
            rule.onNodeWithText("+10s").assertDoesNotExist()
            rule.onNodeWithText("+20s").assertDoesNotExist()
            rule.onNodeWithText("+30s").assertDoesNotExist()
        }
        SystemClock.sleep(1_300L)
        assertTrue("Rejected seeks must not restart or stop actual playback",elapsedSeconds()>before)
        awaitColour("red","unindexed_rejected_no_false_burst_still_red")
    }

    private fun assertPictureAboveSubtitlePanel(name: String) {
        rule.onNodeWithTag("subtitle_panel").assertExists()
        val panel=rule.onNodeWithTag("subtitle_panel").fetchSemanticsNode().boundsInRoot
        val origin=IntArray(2)
        ins.runOnMainSync {rule.activity.findViewById<android.view.View>(android.R.id.content).getLocationOnScreen(origin)}
        settleNativeFrames()
        val image=ins.uiAutomation.takeScreenshot() ?: error("Actual player pixels unavailable")
        try {
            var first=-1;var last=-1
            for(y in 0 until image.height) {
                var redPixels=0
                for(x in 0 until image.width step 4) {
                    val p=image.getPixel(x,y)
                    if(android.graphics.Color.red(p)>160 && android.graphics.Color.green(p)<90 && android.graphics.Color.blue(p)<90)redPixels++
                }
                if(redPixels>image.width/40) {if(first<0)first=y;last=y}
            }
            assertTrue("Real decoded video remains above panel",first>=0 && last>first)
            assertTrue("Picture is top aligned, not floating in the middle",first<=origin[1]+24)
            val panelTop=panel.top+origin[1]
            assertTrue("Subtitle list cannot cover the decoded picture",last<=panelTop+4f)
            assertTrue("No large dead gap between picture and list",panelTop-last<image.height*0.06f+8f)
        } finally {image.recycle()}
        shot(name)
    }

    @Test fun actualDecodedVideoStaysAboveTimingListInPortraitAndLandscape() {
        seed();open(red,"red","subtitle_before_red")
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Subtitles").performScrollTo().performClick()
        rule.waitUntil(15_000L) {rule.onAllNodesWithTag("subtitle_timing_match",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText(timingName).assertIsDisplayed().performClick()
        rule.waitUntil(10_000L) {rule.onAllNodesWithTag("subtitle_selected",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithTag("subtitle_timing_match",useUnmergedTree=true).assertIsDisplayed()
        rule.onNodeWithTag("subtitle_selected",useUnmergedTree=true).assertIsDisplayed()
        assertPictureAboveSubtitlePanel("subtitle_portrait_actual_red")
        ins.runOnMainSync {rule.activity.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
        rule.waitUntil(10_000L) {rule.activity.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE}
        dismissObservedFullscreenEducation()
        rule.onNodeWithTag("subtitle_source_list").performScrollTo()
        rule.onNodeWithText(timingName).assertIsDisplayed()
        assertPictureAboveSubtitlePanel("subtitle_landscape_actual_red")
        backInput()
        rule.waitUntil(10_000L) {rule.onAllNodesWithTag("subtitle_panel").fetchSemanticsNodes().isEmpty()}
        rule.onNodeWithTag("subtitle_panel").assertDoesNotExist()
        awaitColour("red","subtitle_panel_closed_still_red")
    }

    private fun awaitActualPipPixels(name: String) {
        awaitPip(true)
        // Mode flags precede the Compose frame that removes More. The test clock must run
        // that work before a native-only screenshot loop, as diagnostic waitForIdle proved.
        rule.waitForIdle()
        val sampleTrace=StringBuilder()
        // App package visibility may resolve HOME to Settings instead of the actual launcher.
        // Use Android's shell resolver, also used by fail-closed emulator readiness.
        val resolvedHome=android.os.ParcelFileDescriptor.AutoCloseInputStream(
            ins.uiAutomation.executeShellCommand("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"))
            .bufferedReader().use {it.readText()}.lineSequence().map {it.trim()}.lastOrNull {it.contains('/')}
            ?: error("Actual Android HOME component unavailable")
        val home=resolvedHome.substringBefore('/')
        check(home.isNotBlank() && home!="android" && home!="com.android.settings") {"Unresolved Android HOME: $resolvedHome"}
        val deadline=SystemClock.elapsedRealtime()+15_000L
        var stable=0
        while(SystemClock.elapsedRealtime()<deadline) {
            val image=ins.uiAutomation.takeScreenshot() ?: error("Native PiP pixels unavailable")
            var redPixels=0;var total=0
            try {
                for(y in 0 until image.height step 12)for(x in 0 until image.width step 12) {
                    val p=image.getPixel(x,y);total++
                    if(android.graphics.Color.red(p)>160 && android.graphics.Color.green(p)<90 && android.graphics.Color.blue(p)<90)redPixels++
                }
            } finally {image.recycle()}
            val ratio=redPixels.toDouble()/total
            sampleTrace.appendLine("at=${SystemClock.elapsedRealtime()} pip=${rule.activity.isInPictureInPictureMode} foreground=${device.currentPackageName} expectedHome=$home red=$redPixels/$total ratio=$ratio")
            File(ctx.getExternalFilesDir("evidence"),"playback77_${name}_sample-trace.txt").writeText(sampleTrace.toString())
            if(rule.activity.isInPictureInPictureMode && device.currentPackageName==home && ratio in 0.005..0.12)stable++ else stable=0
            if(stable>=2) {
                File(ctx.getExternalFilesDir("evidence"),"playback77_${name}_pixels.txt").writeText("Actual Home=$home; foreground=${device.currentPackageName}; PiP=true; red samples=$redPixels/$total; consecutive=$stable")
                shot(name);return
            }
            SystemClock.sleep(150L)
        }
        shot("failed_${name}_unsettled")
        fail("Actual Home plus small decoded-red Android PiP rectangle did not settle")
    }

    @Test fun explicitPipAndHomePipRemainAvailableSeparatelyFromBack() {
        seed();open(red,"red","pip_before")
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Pop-up (PiP)").performScrollTo().performClick()
        awaitActualPipPixels("explicit_android_pip")
        returnFromPip();awaitColour("red","explicit_pip_return_red")
        assertTrue("Android must accept the actual HOME key",device.pressKeyCode(KeyEvent.KEYCODE_HOME))
        awaitActualPipPixels("home_android_pip")
        returnFromPip();awaitColour("red","home_pip_return_red")
        backInput();expectLibrary("pip_return_back_library_no_popup")
    }
}
