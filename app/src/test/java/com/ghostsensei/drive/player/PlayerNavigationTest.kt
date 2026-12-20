package com.ghostsensei.drive.player

import org.junit.Assert.*
import org.junit.Test

class PlayerNavigationTest {
    @Test fun landscapeBackLeavesFullscreenWithoutPopup() {
        assertEquals(PlayerNavigation.Back.PORTRAIT, PlayerNavigation.back(true, false, false))
    }
    @Test fun landscapeNormalBackKeepsPlayer() {
        assertEquals(PlayerNavigation.Back.PORTRAIT, PlayerNavigation.back(true, false, false))
    }
    @Test fun portraitBackClosesWithoutAutomaticMini() {
        assertEquals(PlayerNavigation.Back.CLOSE, PlayerNavigation.back(false, false, false))
    }
    @Test fun portraitNormalAndMiniBackStillClose() {
        assertEquals(PlayerNavigation.Back.CLOSE, PlayerNavigation.back(false, false, false))
        assertEquals(PlayerNavigation.Back.CLOSE, PlayerNavigation.back(true, true, false))
    }
    @Test fun audioDoesNotRotateOnBack() {
        assertEquals(PlayerNavigation.Back.CLOSE, PlayerNavigation.back(true, false, true))
    }
    @Test fun rotateUsesActualConfigurationInBothDirections() {
        assertFalse(PlayerNavigation.rotateToLandscape(true))
        assertTrue(PlayerNavigation.rotateToLandscape(false))
    }
}
