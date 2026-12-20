package com.ghostsensei.drive.ui.web

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.FileProvider
import com.ghostsensei.drive.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** One row shown in the browser while a web download runs. */
data class WebDlRow(
    val id: Long,
    val name: String,
    val url: String,
    val done: Long = 0L,
    val total: Long = -1L,
    val phase: String = "Starting",
    val error: String? = null,
    val workName: String = "",
)

/**
 * Web downloads. The file is fetched inside the app with the page's own cookies and user agent,
 * streamed straight to app-private storage (never held in memory, so a large video works), and then
 * handed to the same upload pipeline the Drive screen uses, into My Drive of the active account.
 * The phone's public Downloads folder is used only when that upload cannot start, and the toast says
 * which one happened.
 *
 * Blocking is not involved: the fetch happens after the page decided to download, exactly where
 * Android's DownloadManager used to fetch, so GhostShield and its lists are untouched.
 */
object WebDownloads {
    val rows = mutableStateListOf<WebDlRow>()

    private var nextId = 1L
    @Volatile private var appCtx: Context? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Toasts come from a background coroutine, so they go through the main looper. */
    private fun say(toast: (String) -> Unit, msg: String) { main.post { runCatching { toast(msg) } } }
    private val cancelled = HashSet<Long>()
    private val conns = HashMap<Long, HttpURLConnection>()

    private fun update(id: Long, f: (WebDlRow) -> WebDlRow) {
        val i = rows.indexOfFirst { it.id == id }
        if (i >= 0) rows[i] = f(rows[i])
    }

    private fun isCancelled(id: Long): Boolean = synchronized(cancelled) { cancelled.contains(id) }

    /** Stops the fetch if it is still running, and stops the Ghost Drive upload if it already started. */
    fun cancel(id: Long) {
        synchronized(cancelled) { cancelled.add(id) }
        synchronized(conns) { conns[id] }.let { runCatching { it?.disconnect() } }
        val work = rows.firstOrNull { it.id == id }?.workName
        if (!work.isNullOrEmpty()) {
            val app = appCtx
            if (app != null) runCatching { androidx.work.WorkManager.getInstance(app).cancelUniqueWork(work) }
        }
        rows.removeAll { it.id == id }
    }

    /** Entry point for every download: page-started, link menu, and "Download video on this page". */
    fun start(ctx: Context, url: String, ua: String?, cd: String?, mime: String?, toast: (String) -> Unit) {
        if (!url.startsWith("http")) { toast("This download type is not supported"); return }
        val app = ctx.applicationContext
        appCtx = app
        val name = URLUtil.guessFileName(url, cd, mime).ifBlank { "download" }
        val id = nextId++
        rows.add(0, WebDlRow(id, name, url))
        Graph.scope.launch {
            val dir = File(app.cacheDir, "webdl").apply { runCatching { mkdirs() } }
            val out = File(dir, name)
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                        ?.takeIf { it.isNotEmpty() }?.let { setRequestProperty("Cookie", it) }
                    ua?.takeIf { it.isNotEmpty() }?.let { setRequestProperty("User-Agent", it) }
                    setRequestProperty("Accept", "*/*")
                }
                synchronized(conns) { conns[id] = conn }
                val code = conn.responseCode
                if (code !in 200..299) throw java.io.IOException("Server said HTTP $code")
                val total = runCatching { conn.contentLengthLong }.getOrDefault(-1L)
                update(id) { it.copy(total = total, phase = "Downloading") }
                var done = 0L
                conn.inputStream.use { input ->
                    out.outputStream().use { fos ->
                        val buf = ByteArray(64 * 1024)
                        var last = 0L
                        while (true) {
                            if (isCancelled(id)) { runCatching { out.delete() }; return@launch }
                            val n = input.read(buf)
                            if (n < 0) break
                            fos.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - last > 250) { last = now; update(id) { it.copy(done = done) } }
                        }
                        fos.flush()
                    }
                }
                if (isCancelled(id)) { runCatching { out.delete() }; return@launch }
                if (out.length() <= 0L) throw java.io.IOException("The server sent an empty file")
                update(id) { it.copy(done = done, phase = "Saving to Ghost Drive") }

                // Hand it to Ghost Drive's own upload pipeline (same Worker the Drive screen uses).
                val td = runCatching { Graph.readyTd(8_000) }.getOrNull()
                val repo = runCatching { Graph.repo }.getOrNull()
                if (td == null || repo == null) {
                    publicFallback(app, url, ua, mime, name, id, toast, "Ghost Drive is not connected")
                    return@launch
                }
                val uri = runCatching { FileProvider.getUriForFile(app, app.packageName + ".files", out) }.getOrNull()
                    ?: run {
                        publicFallback(app, url, ua, mime, name, id, toast, "Could not prepare the file")
                        return@launch
                    }
                val queued = runCatching { repo.enqueueUploads(listOf(uri), null) }.getOrNull()
                if (queued == null || queued <= 0) {
                    publicFallback(app, url, ua, mime, name, id, toast, "The Ghost Drive upload could not start")
                    return@launch
                }
                val workName = "up-" + uri.toString().hashCode() + "-root-0"
                update(id) { it.copy(phase = "Saving to Ghost Drive", workName = workName) }
                say(toast, "Saving $name to Ghost Drive")
                watchUpload(app, workName, out, id)
            } catch (e: Throwable) {
                if (isCancelled(id)) return@launch
                runCatching { out.delete() }
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Download failed"
                update(id) { it.copy(phase = "Failed", error = msg) }
                say(toast, "Download failed: $msg")
                delay(8_000)
                rows.removeAll { it.id == id }
            } finally {
                synchronized(conns) { conns.remove(id) }
            }
        }
    }

    /** Only when the Ghost Drive upload cannot start: the old public Downloads path, said out loud. */
    private fun publicFallback(
        app: Context, url: String, ua: String?, mime: String?, name: String, id: Long,
        toast: (String) -> Unit, why: String,
    ) {
        runCatching { File(app.cacheDir, "webdl/$name").delete() }
        val ok = runCatching {
            val req = DownloadManager.Request(Uri.parse(url))
            if (!mime.isNullOrEmpty()) req.setMimeType(mime)
            runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }?.let { req.addRequestHeader("cookie", it) }
            ua?.takeIf { it.isNotEmpty() }?.let { req.addRequestHeader("User-Agent", it) }
            req.setTitle(name)
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            (app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
        }.isSuccess
        if (ok) {
            update(id) { it.copy(phase = "Saved to Downloads", error = null) }
            say(toast, "$why, so $name was saved to Downloads instead")
        } else {
            update(id) { it.copy(phase = "Failed", error = "Could not start the download") }
            say(toast, "Could not start the download")
        }
    }

    /**
     * Follow the upload to its real end, so the row never claims "Saved" before the upload finished.
     * The Worker copies the file into its own folder, so our copy is dropped once its work is done.
     */
    private fun watchUpload(app: Context, workName: String, file: File, id: Long) {
        Graph.scope.launch(Dispatchers.IO) {
            val wm = runCatching { androidx.work.WorkManager.getInstance(app) }.getOrNull()
            var finished: androidx.work.WorkInfo? = null
            if (wm != null) {
                val deadline = System.currentTimeMillis() + 6L * 60L * 60L * 1000L
                while (System.currentTimeMillis() < deadline) {
                    delay(3_000)
                    val infos = runCatching { wm.getWorkInfosForUniqueWork(workName).get() }.getOrNull() ?: continue
                    val w = infos.firstOrNull() ?: continue
                    if (w.state.isFinished) { finished = w; break }
                }
            }
            runCatching { file.delete() }
            if (finished?.state == androidx.work.WorkInfo.State.SUCCEEDED) {
                update(id) { it.copy(phase = "Saved to Ghost Drive", error = null) }
                delay(4_000)
                rows.removeAll { it.id == id }
            } else {
                val why = finished?.outputData?.getString("error")?.takeIf { it.isNotBlank() } ?: "Upload did not finish"
                update(id) { it.copy(phase = "Upload failed", error = why) }
            }
        }
    }
}
