package com.ghostsensei.drive.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import java.security.MessageDigest

/** v2.7.1: the creator credit (Kanha). v2.9.8: Ghost Drive's own Instagram @offical_ghost_drive. Shown on About, Settings, Help and Login; checked by Integrity like the signing key. */
object Credit {
    const val TEXT = "© 2026 Cloud Ghost · @offical_ghost_drive"
    const val URL = "https://instagram.com/offical_ghost_drive"
    private const val SUM = "5fc2a882f96d88699961fd2fb6b7d9b2466678e5c81c07cb06ba2ed09ee75297"
    fun sum(text: String, url: String): String =
        MessageDigest.getInstance("SHA-256").digest("$text|$url".toByteArray()).joinToString("") { "%02x".format(it) }
    /** false when someone edited the name/handle in a re-built copy */
    fun intact(): Boolean = sum(TEXT, URL) == SUM
    const val HANDLE = "offical_ghost_drive"
    /** v2.7.1: opens the credit's Instagram (v2.9.8: @offical_ghost_drive) in the Instagram app when installed, else in the browser. */
    fun open(ctx: android.content.Context) {
        val app = Intent(Intent.ACTION_VIEW, Uri.parse("https://instagram.com/_u/$HANDLE"))
            .setPackage("com.instagram.android").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { ctx.startActivity(app) }.isSuccess
        if (!ok) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
fun CreditFooter(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Text(
        Credit.TEXT,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.clickable { Credit.open(ctx) },
    )
}
