package com.ghostsensei.drive

import android.app.Application
import android.net.Uri
import com.ghostsensei.drive.player.LocalVideoReport
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class, sdk=[34])
class LocalVideoReport122Test {
    @Test fun networkAndCloudUrisAreRejectedBeforeOpeningAProvider() {
        val context = object : android.content.ContextWrapper(null) {
            override fun getContentResolver(): android.content.ContentResolver = error("Provider must not open")
        }
        for (value in listOf("https://example.invalid/video.mp4", "content://com.google.android.apps.docs.storage/document/neutral", "content://unrecognized.provider/video")) {
            val result = runCatching { LocalVideoReport.read(context, Uri.parse(value)) }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
