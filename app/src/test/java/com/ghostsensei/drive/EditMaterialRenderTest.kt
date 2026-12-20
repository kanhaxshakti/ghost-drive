package com.ghostsensei.drive

import android.graphics.Bitmap
import android.graphics.Color
import com.ghostsensei.drive.edit.photo.BoxTransform
import com.ghostsensei.drive.edit.photo.CollageMath
import com.ghostsensei.drive.edit.photo.CollageRender
import com.ghostsensei.drive.edit.photo.FrameStyle
import com.ghostsensei.drive.edit.photo.PhotoEditState
import com.ghostsensei.drive.edit.photo.PhotoRenderer
import com.ghostsensei.drive.edit.photo.ShapeKind
import com.ghostsensei.drive.edit.photo.TextEffect
import com.ghostsensei.drive.edit.photo.TextLayer
import com.ghostsensei.drive.edit.photo.WatermarkSpec
import com.ghostsensei.drive.edit.photo.memeLayers
import com.ghostsensei.drive.edit.photo.watermarkLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** v2.7 material through the real android.graphics pipeline (Robolectric native graphics). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditMaterialRenderTest {
    private fun solid(w: Int, h: Int, c: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }

    @Test fun textEffectsShapesAndOpacityRender() {
        val src = solid(300, 200, Color.rgb(40, 60, 80))
        val layers = TextEffect.entries.mapIndexed { i, fx -> TextLayer(i + 1L, "Ghost", effect = fx, t = BoxTransform(0.5f, 0.1f + i * 0.08f, 0.06f)) } +
            ShapeKind.entries.mapIndexed { i, s -> TextLayer(100L + i, s.text, sticker = true, color = Color.YELLOW, t = BoxTransform(0.05f + i * 0.065f, 0.9f, 0.05f)) }
        val out = PhotoRenderer.renderFinal(src, null, null, PhotoEditState(layers = layers), null)
        assertEquals(300, out.width)
        // a heart sticker really paints yellow at its centre
        val heart = PhotoRenderer.renderFinal(src, null, null, PhotoEditState(layers = listOf(TextLayer(1, ShapeKind.HEART.text, sticker = true, color = Color.YELLOW, t = BoxTransform(0.5f, 0.5f, 0.3f)))), null)
        assertEquals(Color.YELLOW, heart.getPixel(150, 100))
        // opacity: a half-transparent white box is between the background and white
        val box = PhotoRenderer.renderFinal(src, null, null, PhotoEditState(layers = listOf(TextLayer(1, "██████", effect = TextEffect.BOX, color2 = Color.WHITE, color = Color.WHITE, shadow = false, alpha = 0.5f, t = BoxTransform(0.5f, 0.5f, 0.2f)))), null)
        val p = box.getPixel(150, 100)
        assertTrue(Color.red(p) in 90..200)
        // every frame including the vignette overlay renders at its layout size
        for (f in FrameStyle.entries) PhotoRenderer.renderFinal(src, null, null, PhotoEditState(frame = f), null)
        val vig = PhotoRenderer.renderFinal(solid(200, 200, Color.WHITE), null, null, PhotoEditState(frame = FrameStyle.VIGNETTE), null)
        assertTrue(Color.red(vig.getPixel(1, 1)) < Color.red(vig.getPixel(100, 100)))
    }

    @Test fun watermarkMemeAndCollage() {
        val l = watermarkLayer(WatermarkSpec("CLOUD GHOST", cell = 8, opacity = 0.6f), 1000, 500)
        assertTrue(l.t.cx > 0.6f && l.t.cy > 0.8f); assertEquals(0.6f, l.alpha, 1e-5f)
        val tl = watermarkLayer(WatermarkSpec("x", cell = 0), 1000, 500); assertTrue(tl.t.cx < 0.2f && tl.t.cy < 0.2f)
        val memes = memeLayers("top", "bottom"); assertEquals(2, memes.size); assertEquals("TOP", memes[0].text); assertNotEquals(memes[0].id, memes[1].id)
        assertEquals(1, memeLayers("", "only").size)
        val photos = listOf(solid(100, 100, Color.RED), solid(80, 120, Color.GREEN), solid(120, 60, Color.BLUE))
        val cells = CollageMath.layouts(3)[0]
        val out = CollageRender.render(photos, cells, 1f, 0.02f, 0.03f, Color.WHITE, long = 300)
        assertEquals(300, out.width); assertEquals(300, out.height)
        assertEquals(Color.WHITE, out.getPixel(1, 150))                // edge spacing shows the background
        assertEquals(Color.RED, out.getPixel(50, 150)); assertEquals(Color.GREEN, out.getPixel(150, 150)); assertEquals(Color.BLUE, out.getPixel(250, 150))
    }
}
