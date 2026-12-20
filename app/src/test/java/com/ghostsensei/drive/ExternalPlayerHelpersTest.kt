package com.ghostsensei.drive

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import com.ghostsensei.drive.player.external.ExternalMedia
import com.ghostsensei.drive.player.external.ExternalPlayerLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.7 Kanha fix #4: titles and mime guesses for files other apps hand to Ghost Player. */
class ExternalPlayerHelpersTest {
    @Test fun extensions() {
        assertEquals("mkv", ExternalMedia.extensionOf("/sdcard/Movies/My.Film.2024.MKV"))
        assertEquals("mp4", ExternalMedia.extensionOf("https://x.com/a/b.mp4?token=1#t=3"))
        assertEquals("", ExternalMedia.extensionOf("content://media/external/video/media/123"))
        assertEquals("", ExternalMedia.extensionOf(null))
        assertEquals("", ExternalMedia.extensionOf("file."))
    }

    @Test fun mimeGuess() {
        assertEquals("video/x-matroska", ExternalMedia.mimeFromName("a.mkv"))
        assertEquals("video/mp4", ExternalMedia.mimeFromName("WhatsApp Video 2026.mp4"))
        assertEquals("audio/mpeg", ExternalMedia.mimeFromName("song.MP3"))
        assertEquals("audio/opus", ExternalMedia.mimeFromName("PTT-2026.opus"))
        assertEquals("application/x-mpegurl", ExternalMedia.mimeFromName("live/index.m3u8"))
        assertNull(ExternalMedia.mimeFromName("notes.txt"))
    }

    @Test fun bestMimePrefersSenderUnlessGeneric() {
        assertEquals("video/webm", ExternalMedia.bestMime("video/webm", "x.mkv"))
        assertEquals("video/x-matroska", ExternalMedia.bestMime("application/octet-stream", "x.mkv"))
        assertEquals("audio/flac", ExternalMedia.bestMime("*/*", "x.flac"))
        assertEquals("video/mp4", ExternalMedia.bestMime(null, "x.mp4"))
        assertEquals("video/x-matroska", ExternalMedia.bestMime("video/*", "x.mkv"))
        assertNull(ExternalMedia.bestMime(null, "content://media/123"))
    }

    @Test fun audioDetection() {
        assertTrue(ExternalMedia.isAudio("audio/mpeg", "x"))
        assertFalse(ExternalMedia.isAudio("video/mp4", "x.mp3"))
        assertTrue(ExternalMedia.isAudio(null, "voice.opus"))
        assertTrue(ExternalMedia.isAudio("application/ogg", null))
        assertFalse(ExternalMedia.isAudio(null, "movie.mkv"))
    }

    @Test fun streams() {
        assertEquals("hls", ExternalMedia.streamKind("application/vnd.apple.mpegurl", null))
        assertEquals("hls", ExternalMedia.streamKind(null, "https://a/b/master.m3u8?x=1"))
        assertEquals("dash", ExternalMedia.streamKind("application/dash+xml", null))
        assertNull(ExternalMedia.streamKind("video/mp4", "a.mp4"))
    }

    @Test fun titles() {
        assertEquals("My.Film.2024", ExternalMedia.titleFromUri("content://com.android.externalstorage.documents/document/primary%3AMovies%2FMy.Film.2024.mkv"))
        assertEquals("song", ExternalMedia.titleFromUri("file:///storage/emulated/0/Music/song.mp3"))
        assertEquals("", ExternalMedia.titleFromUri("content://media/external/video/media/12345"))
        assertEquals("", ExternalMedia.titleFromUri("content://com.android.providers.downloads.documents/document/msf%3A31"))
        assertEquals("Trip Video", ExternalMedia.titleFromName("Trip Video.mp4"))
        assertEquals("archive.v2", ExternalMedia.titleFromName("archive.v2"))
        assertEquals("Trip Video", ExternalMedia.displayTitle("Trip Video.mp4", "content://x/1", "Video"))
        assertEquals("clip", ExternalMedia.displayTitle(null, "file:///a/clip.webm", "Video"))
        assertEquals("Video", ExternalMedia.displayTitle(null, "content://media/external/video/media/9", "Video"))
        assertEquals("a+b", ExternalMedia.titleFromUri("file:///a/a+b.mp4"))
    }

    @Test fun popupAndSchemes() {
        assertTrue(ExternalMedia.isPopupComponent("com.ghostsensei.drive.player.external.GhostPopupAlias"))
        assertFalse(ExternalMedia.isPopupComponent("com.ghostsensei.drive.player.external.ExternalPlayerActivity"))
        assertFalse(ExternalMedia.isPopupComponent(null))
        assertTrue(ExternalMedia.isPlayableScheme("CONTENT"))
        assertTrue(ExternalMedia.isPlayableScheme("https"))
        assertFalse(ExternalMedia.isPlayableScheme("javascript"))
        assertFalse(ExternalMedia.isPlayableScheme(null))
    }

    @Test fun rotateAndNames() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE,
            ExternalPlayerLogic.nextOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, Configuration.ORIENTATION_PORTRAIT))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT,
            ExternalPlayerLogic.nextOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE))
        assertEquals("a_b_c.mp4", ExternalPlayerLogic.safeFileName("a/b:c.mp4"))
        assertEquals("hidden", ExternalPlayerLogic.safeFileName("..hidden"))
        assertEquals("1.5x", ExternalPlayerLogic.speedLabel(1.5f))
        assertEquals("2x", ExternalPlayerLogic.speedLabel(2f))
    }
}
