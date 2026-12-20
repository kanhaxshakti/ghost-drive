package com.ghostsensei.drive

import com.ghostsensei.drive.player.subs.SubLayout
import org.junit.Assert.*
import org.junit.Test

class SubtitleTimingGeometryTest {
    @Test fun portraitPanelUsesSpaceBelowNaturalWidePicture() {
        assertEquals(1f - (360f / (16f / 9f) / 740f), SubLayout.panelHeightFraction(360f, 740f, 16f / 9f), 0.0001f)
    }
    @Test fun landscapePreservesAtLeastFortyPercentForList() {
        assertEquals(0.4f, SubLayout.panelHeightFraction(740f, 360f, 16f / 9f), 0.0001f)
    }
    @Test fun tallVideoDoesNotConsumeWholeScreenAbovePanel() {
        assertEquals(0.4f, SubLayout.panelHeightFraction(360f, 740f, 9f / 16f), 0.0001f)
    }
    @Test fun malformedRatioUsesOldSafeDefault() {
        assertEquals(0.4f, SubLayout.panelHeightFraction(360f, 740f, Float.NaN), 0f)
        assertEquals(0.4f, SubLayout.panelHeightFraction(0f, 0f, 0f), 0f)
    }
    @Test fun topAlignedOverlayTracksTheSamePictureInsteadOfCenteredPicture() {
        val center = SubLayout.pictureBottomGapPx(360f, 400f, 16f / 9f)
        val top = SubLayout.pictureBottomGapPx(360f, 400f, 16f / 9f, topAligned = true)
        assertEquals(center * 2f, top, 0.01f)
        assertEquals(400f - 360f / (16f / 9f), top, 0.01f)
    }
    @Test fun originalScaleIsIncludedInTopAlignedOverlayGeometry() {
        assertEquals(400f - 360f / (16f / 9f) * 0.85f,
            SubLayout.pictureBottomGapPx(360f, 400f, 16f / 9f, 0.85f, true), 0.01f)
    }
    @Test fun tallOrZoomedPictureNeverCreatesNegativeGap() {
        assertEquals(0f, SubLayout.pictureBottomGapPx(740f, 360f, 9f / 16f, 2f, true), 0f)
    }
}
