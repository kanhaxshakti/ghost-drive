package com.ghostsensei.drive

import com.ghostsensei.drive.data.IconCrop
import org.junit.Assert.*
import org.junit.Test

class IconCropTest {
    @Test fun squareCropsWithoutStretching() {
        val p = IconCrop.placement(800, 400, 200f, IconCrop.Selection())
        assertEquals(400f, p.width, 0.01f); assertEquals(200f, p.height, 0.01f)
        assertEquals(-100f, p.left, 0.01f); assertEquals(0f, p.top, 0.01f)
    }
    @Test fun draggingReachesBothEdgesButNeverEmptyMargins() {
        val left = IconCrop.placement(800, 400, 200f, IconCrop.Selection(panX = 8f))
        val right = IconCrop.placement(800, 400, 200f, IconCrop.Selection(panX = -8f))
        assertEquals(0f, left.left, 0.01f)
        assertEquals(200f, right.left + right.width, 0.01f)
    }
    @Test fun zoomIsBoundedAndKeepsAspect() {
        val p = IconCrop.placement(400, 800, 200f, IconCrop.Selection(zoom = 90f))
        assertEquals(1000f, p.width, 0.01f); assertEquals(2000f, p.height, 0.01f)
        val a = IconCrop.placement(400, 800, 200f, IconCrop.Selection(zoom = -1f))
        assertEquals(200f, a.width, 0.01f)
    }
    @Test fun fullImageAlwaysFitsAllOriginalPixels() {
        val p = IconCrop.placement(800, 400, 200f, IconCrop.Selection(IconCrop.Mode.FULL, 5f, 1f, -1f))
        assertEquals(0f, p.left, 0.01f); assertEquals(50f, p.top, 0.01f)
        assertEquals(200f, p.width, 0.01f); assertEquals(100f, p.height, 0.01f)
    }
    @Test fun circleSharesTheSameFramingAsSquare() {
        val a = IconCrop.Selection(zoom = 2f, panX = 0.3f, panY = -0.2f)
        assertEquals(IconCrop.placement(300, 700, 240f, a), IconCrop.placement(300, 700, 240f, a.copy(mode = IconCrop.Mode.CIRCLE)))
    }
    @Test fun panTracksFingerAtEveryZoomAndAspectRatio() {
        for (dimensions in listOf(800 to 400, 1200 to 400, 400 to 800)) for (zoom in listOf(2f, 4f, 5f)) {
            val a = IconCrop.Selection(zoom = zoom)
            val before = IconCrop.placement(dimensions.first, dimensions.second, 200f, a)
            val transformed = IconCrop.transform(dimensions.first, dimensions.second, 200f, a, 100f, 100f, 13f, -9f, 1f)
            val after = IconCrop.placement(dimensions.first, dimensions.second, 200f, transformed)
            assertEquals(before.left + 13f, after.left, 0.001f)
            assertEquals(before.top - 9f, after.top, 0.001f)
        }
    }
    @Test fun pinchKeepsTheSameSourcePointUnderTheFingers() {
        val a = IconCrop.Selection()
        val before = IconCrop.placement(800, 400, 200f, a)
        val transformed = IconCrop.transform(800, 400, 200f, a, 75f, 120f, 0f, 0f, 2f)
        val after = IconCrop.placement(800, 400, 200f, transformed)
        assertEquals((75f-before.left)/before.width, (75f-after.left)/after.width, 0.0001f)
        assertEquals((120f-before.top)/before.height, (120f-after.top)/after.height, 0.0001f)
    }
    @Test fun gestureClampsEdgesAndCannotMoveFullImage() {
        val moved = IconCrop.transform(800, 400, 200f, IconCrop.Selection(), 100f, 100f, 900f, -900f, 1f)
        val p = IconCrop.placement(800, 400, 200f, moved)
        assertEquals(0f, p.left, 0.001f); assertEquals(0f, p.top, 0.001f)
        val full = IconCrop.Selection(IconCrop.Mode.FULL)
        assertEquals(full, IconCrop.transform(800, 400, 200f, full, 0f, 0f, 50f, 50f, 5f))
    }
}
