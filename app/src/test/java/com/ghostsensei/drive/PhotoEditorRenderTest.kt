package com.ghostsensei.drive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.edit.photo.Adjustments
import com.ghostsensei.drive.edit.photo.AspectPreset
import com.ghostsensei.drive.edit.photo.BgMode
import com.ghostsensei.drive.edit.photo.BoxTransform
import com.ghostsensei.drive.edit.photo.CropMath
import com.ghostsensei.drive.edit.photo.FrameMath
import com.ghostsensei.drive.edit.photo.FrameStyle
import com.ghostsensei.drive.edit.photo.NRect
import com.ghostsensei.drive.edit.photo.PhotoEditState
import com.ghostsensei.drive.edit.photo.PhotoEditorScreen
import com.ghostsensei.drive.edit.photo.PhotoFilter
import com.ghostsensei.drive.edit.photo.PhotoRenderer
import com.ghostsensei.drive.edit.photo.PhotoSource
import com.ghostsensei.drive.edit.photo.RegionLayer
import com.ghostsensei.drive.edit.photo.StrokeLayer
import com.ghostsensei.drive.edit.photo.TextLayer
import com.ghostsensei.drive.ui.theme.GhostTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The real android.graphics pipeline (Robolectric native graphics) + the editor screen composes with every tool. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoEditorRenderTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun photo(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) for (x in 0 until w) b.setPixel(x, y, Color.rgb(x * 255 / w, y * 255 / h, 128))
        return b
    }

    @Test fun everyStageRendersAtTheRightSize() {
        val src = photo(400, 300)
        val cut = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.TRANSPARENT); for (y in 50..100) for (x in 60..140) setPixel(x, y, Color.RED) }
        val crop = CropMath.fitAspect(AspectPreset.SQUARE.ratio, 400, 300)
        val st = PhotoEditState(
            rotation = 90, flipH = true, straighten = 12f, crop = CropMath.fitAspect(1f, 300, 400), aspect = AspectPreset.SQUARE,
            filter = PhotoFilter.VINTAGE, filterIntensity = 0.7f, autoEnhance = true,
            adjust = Adjustments(brightness = 0.2f, contrast = 0.3f, highlights = -0.5f, shadows = 0.6f, vignette = 0.5f, sharpen = 0.5f, blur = 0.2f),
            bg = BgMode.Solid(Color.BLUE),
            layers = listOf(
                RegionLayer(1, pixelate = true, rect = NRect(0.1f, 0.1f, 0.4f, 0.4f), points = emptyList(), width = 0f, strength = 0.7f),
                RegionLayer(2, pixelate = false, rect = null, points = listOf(0.5f, 0.5f, 0.7f, 0.6f, 0.9f, 0.9f), width = 0.08f, strength = 0.5f),
                StrokeLayer(3, listOf(0.1f, 0.9f, 0.5f, 0.8f), 0.03f, Color.YELLOW, 0.8f, eraser = false),
                StrokeLayer(4, listOf(0.3f, 0.85f, 0.35f, 0.85f), 0.05f, 0, 1f, eraser = true),
                TextLayer(5, "Cloud\nGhost", bold = true, italic = true, stroke = true, background = true, t = BoxTransform(0.5f, 0.3f, 0.1f, 20f)),
                TextLayer(6, "🔥", sticker = true, shadow = false, t = BoxTransform(0.8f, 0.2f, 0.15f)),
            ),
            frame = FrameStyle.POLAROID,
        )
        val enh = com.ghostsensei.drive.edit.photo.AutoLevels.matrix(PhotoRenderer.histogram(src))
        val phases = mutableListOf<Int>()
        val out = PhotoRenderer.renderFinal(src, cut, null, st, enh) { phases += it }
        assertEquals(listOf(0, 1, 2, 3), phases)
        // turned 90° → 300×400, square crop → 300×300, polaroid frame around it
        val lay = FrameMath.layout(FrameStyle.POLAROID, 300, 300)
        assertEquals(lay.outW, out.width); assertEquals(lay.outH, out.height)
        assertEquals(Color.WHITE, out.getPixel(1, 1))                     // frame colour
        assertEquals(Color.WHITE, out.getPixel(out.width / 2, out.height - 3))
        assertTrue(crop.w > 0)
        // every frame style and transparent background render too
        for (f in FrameStyle.entries) {
            val o = PhotoRenderer.renderFinal(src, cut, null, PhotoEditState(frame = f, bg = BgMode.Transparent), null)
            val l = FrameMath.layout(f, 400, 300); assertEquals(f.name, l.outW, o.width); assertEquals(f.name, l.outH, o.height)
        }
        // transparent background: a corner of the photo with no subject is see-through
        val t = PhotoRenderer.renderFinal(src, cut, null, PhotoEditState(bg = BgMode.Transparent), null)
        assertEquals(0, Color.alpha(t.getPixel(2, 2)))
        assertEquals(255, Color.alpha(t.getPixel(200, 150)))
        // blur-behind and picture backgrounds
        PhotoRenderer.renderFinal(src, cut, null, PhotoEditState(bg = BgMode.Blur(0.8f)), null)
        PhotoRenderer.renderFinal(src, cut, photo(90, 160), PhotoEditState(bg = BgMode.Picture("x")), null)
        // the untouched state is the photo itself
        val same = PhotoRenderer.renderFinal(src, null, null, PhotoEditState(), null)
        assertEquals(src.getPixel(10, 10), same.getPixel(10, 10))
        // masking a full-size photo with a small cut-out keeps full size
        val m = PhotoRenderer.maskWith(src, cut); assertEquals(400, m.width); assertEquals(0, Color.alpha(m.getPixel(0, 0)))
    }

    @Test fun loadsScaledAndEditorComposesEveryTool() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        // Synthetic ample-memory device. Robolectric defaults available system memory to zero.
        val am=app.getSystemService(android.app.ActivityManager::class.java)
        org.robolectric.Shadows.shadowOf(am).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply {
            availMem=2L*1024*1024*1024;threshold=64L*1024*1024;lowMemory=false
        })
        val f = File(app.cacheDir, "big.jpg")
        f.outputStream().use { photo(3000, 2000).compress(Bitmap.CompressFormat.JPEG, 80, it) }
        val b = PhotoRenderer.loadFile(f, 1600)!!
        assertEquals(1600, b.width); assertEquals(1067, b.height)
        assertEquals(3000 to 2000, PhotoRenderer.fileSize(f))
        val u = PhotoRenderer.loadUri(app, Uri.fromFile(f), 800)!!
        assertEquals(800, maxOf(u.width, u.height))
        assertEquals(null, PhotoRenderer.loadFile(File(app.cacheDir, "missing.jpg"), 100))

        runCatching { androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app) }
        Graph.init(app)
        var closed = false
        var resultMessage = ""
        rule.runOnUiThread {
            rule.activity.setContent {
                GhostTheme(com.ghostsensei.drive.data.ThemeMode.DARK) {
                    PhotoEditorScreen(PhotoSource.Phone(Uri.fromFile(f), "big.jpg"), onClose = { closed = true }, toast = { resultMessage=it })
                }
            }
        }
        rule.waitForIdle()
        Thread.sleep(500); rule.waitForIdle()
        val labels = listOf(
            listOf("Filters", "Filter"), listOf("Adjust"), listOf("Text"), listOf("Stickers", "Sticker"), listOf("Draw"),
            listOf("Blur"), listOf("Frames", "Frame"), listOf("Canvas"), listOf("Crop"),
        )
        var clicked = 0
        for (alts in labels) {
            val node = alts.firstNotNullOfOrNull { l -> rule.onAllNodesWithText(l).fetchSemanticsNodes().takeIf { it.isNotEmpty() }?.let { l } }
            if (node != null) { rule.onAllNodesWithText(node)[0].performClick(); rule.waitForIdle(); clicked++ }
        }
        assertEquals(9, clicked)
        // Current contract: one Export tap writes the full-size edited file, no size/upscale dialog.
        val outputs=com.ghostsensei.drive.edit.ImageOps.cacheDir(app)
        val previousOutputs=outputs.listFiles().orEmpty().map {it.name}.toSet()
        val originalBytes=f.readBytes()
        rule.onAllNodesWithText("Export")[0].performClick()
        // onClose runs only after render, compression, stream close and upload enqueue succeed.
        rule.waitUntil(30000) { closed || resultMessage.isNotBlank() }
        assertTrue("Actual editor save failed: $resultMessage",closed)
        val saved=outputs.listFiles()!!.single { it.name !in previousOutputs && it.name.startsWith("photo-session-") }
        assertEquals(3000 to 2000,PhotoRenderer.fileSize(saved))
        org.junit.Assert.assertArrayEquals(originalBytes,f.readBytes())
        assertEquals(0,rule.onAllNodesWithText("Normal resolution").fetchSemanticsNodes().size)
        assertEquals(0,rule.onAllNodesWithText("Upscale ×2 (Real-ESRGAN)").fetchSemanticsNodes().size)

    }
}
