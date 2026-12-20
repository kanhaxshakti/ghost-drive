package com.ghostsensei.drive.ui.web

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Each engine's own site icon, fetched once from the engine's own host and cached in app storage. A letter tile shows until it arrives or when offline. */
object EngineIcons {
    private val failed = ConcurrentHashMap.newKeySet<String>()
    /** A neutral letter tile is used for these hosts (no third-party logo in our UI). */
    private val NEUTRAL = setOf("search.brave.com")

    fun hostOf(searchUrl: String): String? = runCatching { android.net.Uri.parse(searchUrl).host }.getOrNull()

    fun load(host: String?): ImageBitmap? {
        if (host.isNullOrBlank() || host in NEUTRAL) return null
        val dir = File(Graph.app.filesDir, "engine_icons").apply { mkdirs() }
        val f = File(dir, host.replace(Regex("[^a-zA-Z0-9.-]"), "_") + ".img")
        if (f.exists() && f.length() > 0) return runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
        if (!failed.add(host)) return null
        val root = host.removePrefix("www.").removePrefix("search.").let { host }
        val tries = listOf("https://$root/favicon.ico", "https://www.${host.removePrefix("www.")}/favicon.ico")
        for (u in tries) {
            val bytes = runCatching {
                val c = URL(u).openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 5000; c.instanceFollowRedirects = true
                c.setRequestProperty("User-Agent", "Mozilla/5.0")
                try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() }.takeIf { it.size in 100..300_000 } else null } finally { c.disconnect() }
            }.getOrNull() ?: continue
            val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: continue
            runCatching { f.writeBytes(bytes) }
            failed.remove(host)
            return bmp.asImageBitmap()
        }
        return null
    }
}

@Composable
fun EngineIcon(name: String, searchUrl: String?, size: Dp = 28.dp) {
    val host = searchUrl?.let { EngineIcons.hostOf(it) }
    val img by produceState<ImageBitmap?>(null, host) { value = withContext(Dispatchers.IO) { EngineIcons.load(host) } }
    Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val i = img
        if (i != null) Image(i, name, Modifier.size(size * 0.72f), contentScale = ContentScale.Fit)
        else if (searchUrl == null) Icon(Icons.Filled.Search, name, Modifier.size(size * 0.6f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else Text(name.take(1).uppercase(), fontSize = (size.value * 0.5f).sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
