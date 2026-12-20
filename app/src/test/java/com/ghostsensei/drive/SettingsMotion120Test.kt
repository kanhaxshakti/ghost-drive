package com.ghostsensei.drive

import com.ghostsensei.drive.ui.*
import org.junit.Assert.*
import org.junit.Test

class SettingsMotion120Test {
    @Test fun routeDepthTracksNavigationNotQuery() {
        assertEquals(0, settingsPageDepth(null, false))
        assertEquals(1, settingsPageDepth("APPEARANCE", false))
        assertEquals(2, settingsPageDepth("ABOUT", true))
        assertEquals("settings_root", settingsRootRoute(false, null))
    }
    @Test fun offHasNoTransitionsForEitherDirection() {
        for (style in AnimStyle.entries) for (forward in listOf(true, false)) {
            val transform = settingsPageTransition(forward, MotionCfg(AnimSpeed.OFF, style))
            assertEquals(androidx.compose.animation.EnterTransition.None, transform.targetContentEnter)
            assertEquals(androidx.compose.animation.ExitTransition.None, transform.initialContentExit)
        }
    }
    @Test fun allEnabledStylesHaveTransitions() {
        for (style in AnimStyle.entries) for (speed in AnimSpeed.entries.filter { it != AnimSpeed.OFF }) {
            val transform = settingsPageTransition(true, MotionCfg(speed, style))
            assertNotEquals(androidx.compose.animation.EnterTransition.None, transform.targetContentEnter)
            assertNotEquals(androidx.compose.animation.ExitTransition.None, transform.initialContentExit)
        }
    }
}
