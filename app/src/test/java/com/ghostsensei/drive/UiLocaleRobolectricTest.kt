package com.ghostsensei.drive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The new Indian-language folders resolve (a translated string, not the Hinglish/English one). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiLocaleRobolectricTest {
    private fun s() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.login_continue)
    private fun f() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.storage_files_sub, 7)

    @Test @Config(qualifiers = "bn") fun bengali() { assertNotEquals("Continue", s()); assertNotEquals("Aage badho (Continue)", s()) }
    @Test @Config(qualifiers = "ta") fun tamil() { assertNotEquals("Continue", s()); assertTrue(f().contains("7")) }
    @Test @Config(qualifiers = "ur") fun urdu() { assertNotEquals("Continue", s()) }
    @Test @Config(qualifiers = "mr") fun marathi() { assertNotEquals("Continue", s()) }
}
