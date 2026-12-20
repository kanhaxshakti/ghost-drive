package com.ghostsensei.drive

import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.ui.rootScreen
import org.junit.Assert.assertEquals
import org.junit.Test

class RootScreenTest {
    @Test fun nativeFailureEscapesSplashToExistingErrorCard() {
        assertEquals(3, rootScreen(AuthUi.Starting, true, true, false, "Native startup failed"))
        assertEquals(3, rootScreen(AuthUi.Starting, false, true, false, "Native startup failed"))
    }
    @Test fun healthyStartingStillUsesSplashWhileUnauthenticatedUsesLogin() {
        assertEquals(0, rootScreen(AuthUi.Starting, true, true, false, null))
        assertEquals(3, rootScreen(AuthUi.Starting, false, true, false, null))
        assertEquals(3, rootScreen(AuthUi.WaitPhone, true, true, false, null))
    }
    @Test fun loggedInTermsAndSettingsRoutingStayUnchanged() {
        assertEquals(4, rootScreen(AuthUi.Ready, true, false, true, null))
        assertEquals(1, rootScreen(AuthUi.Ready, true, true, false, null))
        assertEquals(2, rootScreen(AuthUi.Ready, true, true, true, null))
    }
}
