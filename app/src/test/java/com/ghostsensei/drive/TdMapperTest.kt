package com.ghostsensei.drive

import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.MetaIndex
import com.ghostsensei.drive.td.TdMapper
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Builds real TDLib objects (plain Java classes, no native code) and checks how they become drive items. */
class TdMapperTest {
    private fun file(id: Int, size: Long) = TdApi.File().apply {
        this.id = id; this.size = size; expectedSize = size
        local = TdApi.LocalFile(); remote = TdApi.RemoteFile()
    }

    private fun msg(id: Long, content: TdApi.MessageContent, forwarded: Boolean = false) = TdApi.Message().apply {
        this.id = id; chatId = 42; date = 1_761_955_200; this.content = content
        if (forwarded) forwardInfo = TdApi.MessageForwardInfo()
    }

    private fun caption(t: String) = TdApi.FormattedText(t, emptyArray())

    @Test fun uploadWarningNeverReachesTheApp() {
        for (w in com.ghostsensei.drive.core.UploadCaption.ALL) {
            val doc = TdApi.Document().apply { fileName = "a.pdf"; mimeType = "application/pdf"; document = file(70, 5) }
            val m = TdMapper.map(msg(70, TdApi.MessageDocument().apply { document = doc; this.caption = caption("notes\n$w") }))!!
            assertEquals("notes", m.caption)
            assertEquals("a.pdf", m.name)
            val m2 = TdMapper.map(msg(71, TdApi.MessageDocument().apply { document = doc; this.caption = caption(w) }))!!
            assertEquals("", m2.caption)
        }
    }

    @Test fun documentKeepsNameMimeSizeAndThumb() {
        val doc = TdApi.Document().apply {
            fileName = "Notes.pdf"; mimeType = "application/pdf"; document = file(7, 1234)
            thumbnail = TdApi.Thumbnail().apply { file = file(8, 10); width = 90; height = 120 }
        }
        val m = TdMapper.map(msg(1 shl 20, TdApi.MessageDocument().apply { document = doc; this.caption = caption("hi") }))!!
        assertEquals("Notes.pdf", m.name)
        assertEquals(FileKind.PDF, m.kind)
        assertEquals(1234L, m.size)
        assertEquals(7, m.fileId)
        assertEquals(8, m.thumbFileId)
        assertEquals("hi", m.caption)
        assertEquals(1_761_955_200_000L, m.date)
        assertFalse(m.isMetaIndex)
    }

    @Test fun photoUsesBiggestSizeAndSmallThumb() {
        val photo = TdApi.Photo().apply {
            sizes = arrayOf(
                TdApi.PhotoSize().apply { type = "s"; photo = file(1, 2_000); width = 90; height = 60 },
                TdApi.PhotoSize().apply { type = "m"; photo = file(2, 20_000); width = 320; height = 213 },
                TdApi.PhotoSize().apply { type = "y"; photo = file(3, 900_000); width = 1280; height = 853 },
            )
        }
        val m = TdMapper.map(msg(2 shl 20, TdApi.MessagePhoto().apply { this.photo = photo; this.caption = caption("") }), )!!
        assertEquals(FileKind.IMAGE, m.kind)
        assertEquals(3, m.fileId)
        assertEquals(2, m.thumbFileId)
        assertEquals(900_000L, m.size)
        assertTrue(m.name.startsWith("IMG_") && m.name.endsWith(".jpg"))
    }

    @Test fun videoAudioVoice() {
        val v = TdMapper.map(msg(3, TdApi.MessageVideo().apply {
            video = TdApi.Video().apply { fileName = ""; mimeType = "video/mp4"; duration = 61; width = 1920; height = 1080; video = file(9, 5_000_000) }
            this.caption = caption("")
        }))!!
        assertEquals(FileKind.VIDEO, v.kind); assertEquals(61, v.duration); assertTrue(v.name.startsWith("VID_"))

        val a = TdMapper.map(msg(4, TdApi.MessageAudio().apply {
            audio = TdApi.Audio().apply { fileName = ""; performer = "Arijit"; title = "Song"; mimeType = "audio/mpeg"; audio = file(10, 3_000_000) }
            this.caption = caption("")
        }))!!
        assertEquals("Arijit - Song.mp3", a.name); assertEquals(FileKind.AUDIO, a.kind)

        val vn = TdMapper.map(msg(5, TdApi.MessageVoiceNote().apply {
            voiceNote = TdApi.VoiceNote().apply { mimeType = "audio/ogg"; duration = 4; voice = file(11, 9_000) }
            this.caption = caption("")
        }))!!
        assertEquals(FileKind.AUDIO, vn.kind); assertTrue(vn.name.endsWith(".ogg"))
    }

    @Test fun textMessagesAreNotFiles() {
        assertNull(TdMapper.map(msg(6, TdApi.MessageText().apply { text = caption("hello") })))
    }

    @Test fun indexFileIsRecognisedAndForwardsFlagged() {
        val doc = TdApi.Document().apply { fileName = MetaIndex.FILE_NAME; mimeType = "application/gzip"; document = file(12, 300) }
        val m = TdMapper.map(msg(7, TdApi.MessageDocument().apply { document = doc; this.caption = caption(MetaIndex.CAPTION) }))!!
        assertTrue(m.isMetaIndex)

        val fwd = TdMapper.map(msg(8, TdApi.MessageDocument().apply {
            document = TdApi.Document().apply { fileName = "a.zip"; mimeType = "application/zip"; document = file(13, 1) }
            this.caption = caption("")
        }, forwarded = true))
        assertNotNull(fwd); assertTrue(fwd!!.isForward)
    }
}
