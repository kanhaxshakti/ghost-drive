package com.ghostsensei.drive

import com.ghostsensei.drive.ui.Credit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreditTest {
    @Test fun creditIsIntactAndEditsAreCaught() {
        assertTrue(Credit.intact())
        assertTrue(Credit.TEXT == "© 2026 Cloud Ghost · @offical_ghost_drive")
        assertTrue(Credit.URL == "https://instagram.com/offical_ghost_drive")
        assertFalse(Credit.TEXT.lowercase().contains("sensei"))
        assertFalse(Credit.sum("© 2026 GHOST SENSEI · @ghost_x_sensei", "https://instagram.com/ghost_x_sensei") == Credit.sum(Credit.TEXT, Credit.URL))
        assertTrue(Credit.URL.startsWith("https://instagram.com/"))
        assertFalse(Credit.sum("© 2026 SOMEONE ELSE", Credit.URL) == Credit.sum(Credit.TEXT, Credit.URL))
    }
}
