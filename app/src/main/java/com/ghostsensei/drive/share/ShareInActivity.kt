package com.ghostsensei.drive.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.sanitizeFileName
import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.ui.FolderPickerDialog
import com.ghostsensei.drive.ui.theme.GhostTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * v2.9.24: "Ghost Drive" in the Android share sheet for any file.
 * v2.9.25: Share → Ghost Drive opens the folder picker straight away (no extra choice dialog). The bottom button
 * uploads into the folder you stand in (My Drive root = no folder).
 * v2.9.26: New folder opens the new folder and waits for "Upload here" (no upload on create). A cold start
 * (share sheet opened before TDLib is Ready) waits up to [READY_WAIT_MS] for login before showing the login toast.
 * The shared files are copied into the app's cache first, so the upload does not depend on the sharing app's grant.
 */
class ShareInActivity : ComponentActivity() {
    private companion object {
        /** v2.9.26: how long a cold-started share waits for the Telegram login to become Ready. */
        const val READY_WAIT_MS = 8_000L
    }

    private var uris: List<Uri> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { Graph.init(this) }
        uris = collectUris(intent)
        if (uris.isEmpty()) {
            Toast.makeText(this, tr("This file can't go to Ghost Drive", "Ye file Ghost Drive mein nahi ja sakti", "यह फ़ाइल Ghost Drive में नहीं जा सकती"), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (isLoggedInNow()) {
            showPicker()
            return
        }
        // v2.9.26: a cold start has TDLib still connecting (auth = Starting). Show a loading state and wait for Ready
        // before deciding "not logged in"; the login toast only shows if Ready never comes.
        setContent {
            GhostTheme(Graph.prefs.theme.collectAsState().value) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
        Graph.scope.launch {
            val ready = withTimeoutOrNull(READY_WAIT_MS) {
                Graph.td.filterNotNull().first().auth.first { it == AuthUi.Ready }
            } != null
            withContext(Dispatchers.Main) {
                if (ready) showPicker()
                else {
                    Toast.makeText(this@ShareInActivity, tr("Log in to Ghost Drive first", "Pehle Ghost Drive mein login karo", "पहले Ghost Drive में लॉगिन करें"), Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
    }

    private fun isLoggedInNow(): Boolean =
        runCatching { Graph.td.value?.auth?.value == AuthUi.Ready }.getOrDefault(false)

    private fun showPicker() {
        setContent {
            GhostTheme(Graph.prefs.theme.collectAsState().value) {
                FolderPickerDialog(
                    title = tr("Upload to which folder?", "Kis folder mein upload karein?", "किस फ़ोल्डर में अपलोड करें?"),
                    confirmLabel = tr("Upload here", "Yahan upload karo", "यहाँ अपलोड करें"),
                    startAt = null,
                    onDismiss = { finish() },
                    onPick = { folderId -> upload(folderId) },
                    // v2.9.26: no onCreated — the picker opens the new folder itself and waits for "Upload here".
                )
            }
        }
    }

    private fun collectUris(i: Intent): List<Uri> {
        val out = ArrayList<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> streamExtra(i)?.let { out += it }
            Intent.ACTION_SEND_MULTIPLE -> out += multiExtra(i)
        }
        if (out.isEmpty()) i.clipData?.let { cd -> for (k in 0 until cd.itemCount) cd.getItemAt(k).uri?.let { out += it } }
        return out.distinct()
    }

    @Suppress("DEPRECATION")
    private fun streamExtra(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri

    @Suppress("DEPRECATION")
    private fun multiExtra(i: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)) ?: emptyList()

    /** Copies the shared files into the cache (each in its own folder, so names never clash) and queues the uploads. */
    private fun upload(folderId: String?) {
        val list = uris
        Graph.scope.launch(Dispatchers.IO) {
            val dir = File(cacheDir, "share-in/${System.currentTimeMillis()}").apply { mkdirs() }
            val staged = list.mapIndexedNotNull { i, u ->
                runCatching {
                    val sub = File(dir, i.toString()).apply { mkdirs() }
                    val f = File(sub, sanitizeFileName(displayName(u) ?: "shared_${i + 1}"))
                    contentResolver.openInputStream(u)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                    Uri.fromFile(f)
                }.getOrNull()
            }
            val n = if (staged.isEmpty()) 0 else Graph.repo.enqueueUploads(staged, folderId, persist = false)
            withContext(Dispatchers.Main) {
                val msg = if (n > 0) tr("Uploading $n file(s) to Ghost Drive", "$n file Ghost Drive mein upload shuru", "$n फ़ाइल Ghost Drive में अपलोड शुरू")
                else tr("Couldn't read the file", "File nahi padh paaye", "फ़ाइल नहीं पढ़ पाए")
                Toast.makeText(this@ShareInActivity, msg, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun displayName(u: Uri): String? = runCatching {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getString(it) } else null
        }
    }.getOrNull() ?: u.lastPathSegment
}
