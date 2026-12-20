package com.ghostsensei.drive

import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.core.kindOf
import com.ghostsensei.drive.core.sanitizeFileName
import com.ghostsensei.drive.core.uniqueName
import org.junit.Assert.assertEquals
import org.junit.Test

class DriveFormatTest {
    @Test fun uniqueNames() {
        assertEquals("a.jpg", uniqueName("a.jpg", setOf("b.jpg")))
        assertEquals("a (1).jpg", uniqueName("a.jpg", setOf("a.jpg")))
        assertEquals("a (2).jpg", uniqueName("a.jpg", setOf("a.jpg", "a (1).jpg")))
        assertEquals("README (1)", uniqueName("README", setOf("README")))
    }

    @Test fun sanitize() {
        assertEquals("a_b_c.txt", sanitizeFileName("a/b\\c.txt"))
        assertEquals("file", sanitizeFileName("   "))
        assertEquals("what_.pdf", sanitizeFileName("what?.pdf"))
    }

    @Test fun bytes() {
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("2.0 GB", formatBytes(2L * 1024 * 1024 * 1024))
    }

    @Test fun kinds() {
        assertEquals(FileKind.IMAGE, kindOf("image/png", "x.png"))
        assertEquals(FileKind.APK, kindOf("application/octet-stream", "GhostAvatar.apk"))
        assertEquals(FileKind.PDF, kindOf("application/octet-stream", "Bill.PDF"))
        assertEquals(FileKind.ARCHIVE, kindOf("application/zip", "a.zip"))
        assertEquals(FileKind.OTHER, kindOf("application/octet-stream", "blob"))
    }
}
