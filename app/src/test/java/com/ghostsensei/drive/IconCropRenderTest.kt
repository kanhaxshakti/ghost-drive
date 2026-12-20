package com.ghostsensei.drive

import android.graphics.Bitmap
import android.graphics.Color
import com.ghostsensei.drive.data.IconCrop
import com.ghostsensei.drive.ui.settings.renderIconCrop
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconCropRenderTest {
    private fun source() = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.RED) }
    @Test fun circleHasTransparentCornersAndOpaqueCenter() {
        val b = renderIconCrop(source(), IconCrop.Selection(IconCrop.Mode.CIRCLE))
        assertEquals(0, Color.alpha(b.getPixel(0, 0)))
        assertEquals(Color.RED, b.getPixel(96, 96))
    }
    @Test fun fullImageIsNotCutOffOrStretched() {
        val b = renderIconCrop(source(), IconCrop.Selection(IconCrop.Mode.FULL))
        assertEquals(0, Color.alpha(b.getPixel(96, 0)))
        assertEquals(Color.RED, b.getPixel(0, 96))
        assertEquals(Color.RED, b.getPixel(191, 96))
    }
    @Test fun squareFillsEveryCorner() {
        val b = renderIconCrop(source(), IconCrop.Selection())
        assertEquals(Color.RED, b.getPixel(0, 0)); assertEquals(Color.RED, b.getPixel(191, 191))
    }
}
