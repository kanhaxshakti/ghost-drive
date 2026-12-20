package com.ghostsensei.drive

import com.ghostsensei.drive.core.UploadVisibility
import com.ghostsensei.drive.td.TdMapper
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadVisibilityTest {
    private fun file(id: Int, active: Boolean) = TdApi.File().apply {
        this.id = id; size = 8_500_000; expectedSize = size
        local = TdApi.LocalFile(); remote = TdApi.RemoteFile().apply { isUploadingActive = active }
    }
    private fun doc(f: TdApi.File) = TdApi.MessageDocument().apply {
        document = TdApi.Document().apply { fileName = "clip.mp4"; mimeType = "video/mp4"; document = f }
        caption = TdApi.FormattedText("", emptyArray())
    }
    private fun msg(id: Long, f: TdApi.File, pending: Boolean) = TdApi.Message().apply {
        this.id = id; chatId = 42; date = 1_761_955_200; content = doc(f)
        if (pending) sendingState = TdApi.MessageSendingStatePending(0)
    }

    @Test fun visibleOnlyOnceUploaded() {
        assertTrue(UploadVisibility.visible(sendingPending = false, uploadActive = false))
        assertFalse(UploadVisibility.visible(sendingPending = true, uploadActive = false))
        assertFalse(UploadVisibility.visible(sendingPending = false, uploadActive = true))
        assertFalse(UploadVisibility.visible(sendingPending = true, uploadActive = true))
    }

    @Test fun mapperMarksPendingUploadsAsSending() {
        assertTrue(TdMapper.map(msg(5, file(1, true), pending = true))!!.isSending)       // uploading, temp id
        assertTrue(TdMapper.map(msg(6, file(2, false), pending = true))!!.isSending)      // queued, temp id
        assertTrue(TdMapper.map(msg(7 shl 20, file(3, true), pending = false))!!.isSending)
        assertFalse(TdMapper.map(msg(8 shl 20, file(4, false), pending = false))!!.isSending) // sent → shows
    }

    @Test fun goneLocalCopyIsNotComplete() {
        assertTrue(UploadVisibility.localCopyGone(true, "/cache/up/x/clip.mp4") { false })
        assertFalse(UploadVisibility.localCopyGone(true, "/files/videos/clip.mp4") { true })
        assertFalse(UploadVisibility.localCopyGone(false, "/cache/up/x/clip.mp4") { false })
        assertFalse(UploadVisibility.localCopyGone(true, "") { false })
        assertFalse(UploadVisibility.localCopyGone(true, null) { false })
    }

    @Test fun playerTexts() {
        assertEquals("Load ho raha hai… 42%", UploadVisibility.loadingText(42))
        assertEquals("Load ho raha hai…", UploadVisibility.loadingText(0))
        assertEquals("Loading… 5%", UploadVisibility.loadingText(5, 0))
        assertTrue(UploadVisibility.loadingText(50, 2).startsWith("लोड हो रहा है"))
        assertTrue(UploadVisibility.playErrorText(2001, "ERROR_CODE_IO_UNSPECIFIED").contains("Internet"))
        assertTrue(UploadVisibility.playErrorText(4003, "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED", 0).contains("format"))
        assertEquals("Dobara try karo", UploadVisibility.retryText())
    }
}
