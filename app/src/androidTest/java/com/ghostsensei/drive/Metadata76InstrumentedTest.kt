package com.ghostsensei.drive

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ghostsensei.drive.data.AccountsStore
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.VideoCoverFrameDialog
import com.ghostsensei.drive.ui.stageCoverImage
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Neutral generated red/blue movie. Exercises the actual production frame picker and native decoder. */
@RunWith(AndroidJUnit4::class)
class Metadata76InstrumentedTest {
    private val rule=createAndroidComposeRule<ComponentActivity>()
    @get:Rule val nativeDiagnostics: org.junit.rules.TestRule = org.junit.rules.RuleChain.outerRule(rule).around(
        object: org.junit.rules.TestWatcher() {
            override fun failed(failure: Throwable, description: org.junit.runner.Description) {
                // Inner watcher runs before the outer Compose rule tears down the live failure window.
                runCatching {
                val label="metadata76_failure_"+description.methodName.orEmpty().replace(Regex("[^A-Za-z0-9_]"),"_")
                val dir=ctx.getExternalFilesDir("evidence")!!.apply {mkdirs()}
                runCatching {
                    ins.uiAutomation.takeScreenshot()?.let {image ->
                        try {File(dir,"$label.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}}
                        finally {image.recycle()}
                    }
                }
                runCatching {androidx.test.uiautomator.UiDevice.getInstance(ins).dumpWindowHierarchy(File(dir,"$label.xml"))}
                runCatching {
                    val semantics=runCatching {rule.onRoot(useUnmergedTree=true).printToString()}.getOrElse {"Semantics unavailable: $it"}
                    File(dir,"$label.txt").writeText("Original failure: $failure\n$semantics")
                }
                }
            }
        }
    )
    private val ins get()=InstrumentationRegistry.getInstrumentation()
    private val ctx get()=ins.targetContext
    private fun hash(file: File)=MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toList()
    private fun fixture(name: String)=File(ctx.cacheDir,name).also {target ->
        ins.context.assets.open(name).use {input -> target.outputStream().use {input.copyTo(it)}}
    }
    private fun movie()=fixture("cover-neutral-red-blue.mp4")
    private fun item()=ItemEntity(7676L,1_700_000_000L,"VIDEO","Neutral red blue.mp4","video/mp4",65536L,"",1,null,null,320,180,4,false,folderId=null,starred=false)
    private fun waitForFrame() {rule.waitUntil(20_000) {runCatching {rule.onNodeWithText("Use this frame").assertIsEnabled()}.isSuccess}}
    private fun open(file: File,selected: AtomicReference<File?>,account: String=AccountsStore.currentActiveId()) {
        rule.setContent {MaterialTheme(colorScheme=darkColorScheme()) {
            VideoCoverFrameDialog(item(),account,readyPath={file.path},loadVideo={error("Local bytes must not trigger a download")},onDismiss={},onSelected={selected.set(it)})
        }}
        waitForFrame()
    }
    private fun shot(name: String) {
        val bitmap=ins.uiAutomation.takeScreenshot() ?: error("Actual frame-picker screenshot missing")
        try {File(ctx.getExternalFilesDir("evidence")!!.apply {mkdirs()},name).outputStream().use {assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}
        finally {bitmap.recycle()}
    }
    @Test fun actualSameVideoFrameSelectionChangesWithSliderAndPreservesMovie() {
        val file=movie();val original=hash(file);val selected=AtomicReference<File?>(null)
        try {
            open(file,selected)
            rule.onNodeWithTag("cover_frame_slider").performTouchInput {click(Offset(center.x*0.5f,center.y))}
            waitForFrame();shot("metadata76_android_video_frame_red.png")
            rule.onNodeWithText("Use this frame").performClick()
            rule.waitUntil(10_000) {selected.get()!=null}
            val output=selected.get()!!;val bitmap=BitmapFactory.decodeFile(output.path)!!
            try {
                assertTrue(bitmap.width<=640 && bitmap.height<=640)
                val pixel=bitmap.getPixel(bitmap.width/2,bitmap.height/2)
                assertTrue("First quarter must select the red half of this exact movie",android.graphics.Color.red(pixel)>150 && android.graphics.Color.blue(pixel)<70)
            } finally {bitmap.recycle();output.delete()}
            assertEquals(original,hash(file))
        } finally {file.delete()}
    }
    @Test fun laterPartSelectsTheBlueHalfOfTheSameMovie() {
        val file=movie();val original=hash(file);val selected=AtomicReference<File?>(null)
        try {
            open(file,selected)
            rule.onNodeWithTag("cover_frame_slider").performTouchInput {click(Offset(center.x*1.5f,center.y))}
            waitForFrame();shot("metadata76_android_video_frame_blue.png")
            rule.onNodeWithText("Use this frame").performClick()
            rule.waitUntil(10_000) {selected.get()!=null}
            val output=selected.get()!!;val bitmap=BitmapFactory.decodeFile(output.path)!!
            try {val pixel=bitmap.getPixel(bitmap.width/2,bitmap.height/2)
                assertTrue("Third quarter must select this movie's blue half",android.graphics.Color.blue(pixel)>150 && android.graphics.Color.red(pixel)<70)
            } finally {bitmap.recycle();output.delete()}
            assertEquals(original,hash(file))
        } finally {file.delete()}
    }
    @Test fun accountChangeRejectsAnAlreadyPreviewedFrameBeforeSaving() {
        val file=movie();val original=hash(file);val selected=AtomicReference<File?>(null)
        val provider=AccountsStore.activeIdProvider
        try {
            AccountsStore.activeIdProvider={"neutral-cover-account-a"}
            open(file,selected,"neutral-cover-account-a")
            AccountsStore.activeIdProvider={"neutral-cover-account-b"}
            rule.onNodeWithText("Use this frame").performClick()
            rule.waitUntil(10_000) {rule.onAllNodesWithText("Account changed. Reopen Edit.").fetchSemanticsNodes().isNotEmpty()}
            assertNull(selected.get());assertEquals(original,hash(file))
        } finally {AccountsStore.activeIdProvider=provider;file.delete();selected.get()?.delete()}
    }
    @Test fun nativeGalleryStagingIsBoundedAndRejectsCorruptImageWithoutChangingOriginal() {
        val input=fixture("web-file-neutral.png");val original=hash(input)
        try {
            val staged=stageCoverImage(ctx,Uri.fromFile(input))
            try {
                val bitmap=BitmapFactory.decodeFile(staged.path)!!
                try {assertTrue(bitmap.width in 1..1024 && bitmap.height in 1..1024)} finally {bitmap.recycle()}
                assertEquals(original,hash(input))
            } finally {staged.delete()}
            val bad=File(ctx.cacheDir,"neutral-bad-cover.image").apply {writeText("Neutral non-image fixture")}
            try {var failed=false;try {stageCoverImage(ctx,Uri.fromFile(bad)).delete()}catch(_: Exception){failed=true};assertTrue(failed)} finally {bad.delete()}
        } finally {input.delete()}
    }
}
