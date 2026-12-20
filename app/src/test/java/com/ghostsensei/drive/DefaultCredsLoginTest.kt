package com.ghostsensei.drive

import com.ghostsensei.drive.td.LoginAuth
import org.junit.Assert.*
import org.junit.Test

/**
 * v2.9.45: with built-in developer credentials available, the login flow must NOT show the manual
 * API ID/Hash step. DUMMY credentials only.
 */
class DefaultCredsLoginTest {
    private val dummyBuiltIn = 12345678 to "0123456789abcdef0123456789abcdef"

    @Test fun builtInCredsSkipApiStep() {
        val eff = LoginAuth.effective(null, dummyBuiltIn.first, dummyBuiltIn.second)
        assertNotNull(eff)
        assertEquals(dummyBuiltIn.first, eff!!.apiId)
        assertFalse("API fields must be hidden when built-in creds exist",
            LoginAuth.showApiFields(eff, hasBuiltIn = true, editRequested = false))
    }

    @Test fun noCredsShowsApiStep() {
        val eff = LoginAuth.effective(null, 0, null)
        assertNull(eff)
        assertTrue(LoginAuth.showApiFields(eff, hasBuiltIn = false, editRequested = false))
    }

    @Test fun validOverrideWinsOverBuiltIn() {
        val own = com.ghostsensei.drive.data.ApiCredentials(999, "fedcba9876543210fedcba9876543210")
        val eff = LoginAuth.effective(own, dummyBuiltIn.first, dummyBuiltIn.second)
        assertEquals(999, eff!!.apiId)
    }

    @Test fun editKeysWithBuiltInKeepsFieldsHidden() {
        // "Change keys" only re-shows fields when there is NO built-in to fall back to.
        val eff = LoginAuth.effective(null, dummyBuiltIn.first, dummyBuiltIn.second)
        assertFalse(LoginAuth.showApiFields(eff, hasBuiltIn = true, editRequested = true))
        assertTrue(LoginAuth.showApiFields(null, hasBuiltIn = false, editRequested = true))
    }
}
