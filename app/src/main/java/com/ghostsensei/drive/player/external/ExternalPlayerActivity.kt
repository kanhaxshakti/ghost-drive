package com.ghostsensei.drive.player.external

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.player.PlayerSystem
import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.ui.theme.GhostTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What another app handed us: the Uri plus what we could learn about it (never null-crashes). */
data class ExternalSource(
    val uri: Uri,
    val title: String,
    val mime: String?,
    val isAudio: Boolean,
    val sizeBytes: Long,
)

/**
 * v2.7 Kanha fix #4: Ghost Player in the system "Open with" chooser (and share sheet) for local videos/audio.
 * Plays the Uri directly with ExoPlayer — nothing is imported to Drive, no login, no Telegram engine needed.
 * The "Ghost Pop-up" alias (same class) opens straight into a small PiP window.
 */
class ExternalPlayerActivity : ComponentActivity() {
    companion object {
        /** v2.9.17: false = the full Ghost Player (PlayerScreen) plays the file; the old cut-down player is not used. */
        const val LEGACY_PLAYER = false
    }

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    internal val source = mutableStateOf<ExternalSource?>(null)
    internal val error = mutableStateOf<String?>(null)
    /** Start in PiP (Ghost Pop-up) — consumed once the video size is known. */
    internal val popupPending = mutableStateOf(false)
    /** v2.9.17: bumps when another file arrives (onNewIntent) so the full player starts fresh. */
    internal val playToken = androidx.compose.runtime.mutableIntStateOf(0)
    private val savePicker = mutableStateOf(false)
    private var saveAccount: String? = null
    private var saveRepository: com.ghostsensei.drive.data.DriveRepository? = null
    private var saveSource: ExternalSource? = null

    private fun beginSave() {
        if (!canSave()) return
        saveAccount = com.ghostsensei.drive.data.Accounts.activeId(this)
        saveRepository = Graph.repo
        saveSource = source.value
        savePicker.value = true
    }

    private fun saveDestinationUnchanged(): Boolean = ExternalSavePolicy.matches(
        saveAccount, com.ghostsensei.drive.data.Accounts.activeId(this),
        saveRepository === Graph.repo && saveSource == source.value,
    )

    private var pendingFileUri: Intent? = null

    private val storagePerm = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val i = pendingFileUri
        pendingFileUri = null
        if (i != null) openIntent(i, askPermission = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { Graph.init(this) }
        runCatching { WindowCompat.setDecorFitsSystemWindows(window, false) }
        // v2.9.17: the full Ghost Player (PlayerScreen) owns its ExoPlayer + media session; this one is no longer built.
        player = if (!LEGACY_PLAYER) null else runCatching {
            ExoPlayer.Builder(this).build().also { p ->
                p.playWhenReady = true
                p.addListener(object : androidx.media3.common.Player.Listener {
                    override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                        error.value = com.ghostsensei.drive.player.PlayerRecovery.errorText(e.errorCode)
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        runCatching {
                            if (isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    }
                })
            }
        }.getOrNull()
        player?.let { p -> session = PlayerSystem.createSession(this, p) }
        // (after a process restart the player is new, so the file is opened again either way)
        openIntent(intent, askPermission = savedInstanceState == null)

        setContent {
            val theme by Graph.prefs.theme.collectAsState()
            GhostTheme(theme, animatedBackdrop = false) {
                val src = source.value
                if (src != null && error.value == null) {
                    // v2.9.17 (Kanha): "Open with" Ghost Player AND Ghost Pop-up open the SAME full player as inside Drive
                    androidx.compose.runtime.key(src.uri, playToken.intValue) {
                        com.ghostsensei.drive.player.PlayerScreen(
                            initialItem = ExternalPlayback.itemFor(src),
                            queue = emptyList(),
                            vm = null,
                            onClose = { finish() },
                            onShare = { shareSource() },
                            onOpenAi = {},
                            external = ExternalPlayback(
                                uri = src.uri,
                                streamKind = ExternalMedia.streamKind(src.mime, src.title + "." + ExternalMedia.extensionOf(src.uri.toString())),
                                startInPopup = popupPending.value,
                                onSave = { beginSave() },
                                onOpenWith = { openWithOther() },
                            ),
                        )
                    }
                } else ExternalPlayerScreen(
                    activity = this,
                    player = player,
                    source = source.value,
                    error = error.value,
                    popupPending = popupPending.value,
                    onPopupConsumed = { popupPending.value = false },
                    onClose = { finish() },
                    onSave = { beginSave() },
                    onRotate = { rotate() },
                )
                // v2.9.4: "Save to Ghost Drive" asks where (with + New folder) before uploading
                if (savePicker.value) com.ghostsensei.drive.ui.FolderPickerDialog(
                    title = tr("Where to save?", "Kahan save karein?", "कहाँ सेव करें?"),
                    confirmLabel = tr("Save here", "Yahan save karo", "यहाँ सेव करो"),
                    startAt = null,
                    onDismiss = { savePicker.value = false },
                    onPick = { target -> savePicker.value = false; saveToDrive(target) },
                    subtitle = source.value?.title,
                    destinationRepository = saveRepository,
                    destinationValid = { saveDestinationUnchanged() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntent(intent, askPermission = true)
    }

    override fun onDestroy() {
        runCatching { session?.release() }
        session = null
        runCatching { player?.release() }
        player = null
        super.onDestroy()
    }

    /** Reads the Uri out of VIEW / SEND, takes the read grant, and starts playback. */
    @OptIn(UnstableApi::class)
    private fun openIntent(intent: Intent?, askPermission: Boolean, restart: Boolean = true) {
        if (intent == null) return
        val uri = uriFrom(intent)
        if (uri == null || !ExternalMedia.isPlayableScheme(uri.scheme)) {
            error.value = tr("No playable file was received.", "Koi chalne wali file nahi mili.", "चलाने लायक कोई फ़ाइल नहीं मिली।")
            return
        }
        popupPending.value = ExternalMedia.isPopupComponent(intent.component?.className)
        // A file:// path needs the storage permission on our side (content:// carries its own grant).
        if (uri.scheme.equals("file", true) && askPermission && !hasStorageRead()) {
            pendingFileUri = intent
            runCatching { storagePerm.launch(storagePermissions()) }.onFailure { pendingFileUri = null }
            return
        }
        // Keep access across restarts when the sender allows it (most don't; the grant then lasts while we are open).
        if (intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        val src = describe(uri, intent.type)
        source.value = src
        error.value = null
        if (!restart) return
        if (!LEGACY_PLAYER) {
            playToken.intValue++ // a new file restarts the full player
            if (!src.isAudio) hideSystemBars()
            return
        }
        val p = player ?: run {
            error.value = tr("The player could not start.", "Player start nahi hua.", "प्लेयर शुरू नहीं हुआ।"); return
        }
        runCatching {
            val b = MediaItem.Builder().setUri(uri)
            when (ExternalMedia.streamKind(src.mime, src.title + "." + ExternalMedia.extensionOf(uri.toString()))) {
                "hls" -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
                "dash" -> b.setMimeType(MimeTypes.APPLICATION_MPD)
            }
            p.setMediaItem(b.build())
            p.prepare()
            p.playWhenReady = true
        }.onFailure { e ->
            error.value = tr("Could not open: ${e.message}", "Khul nahi paayi: ${e.message}", "खुल नहीं पाई: ${e.message}")
        }
        if (!src.isAudio) hideSystemBars()
    }

    @Suppress("DEPRECATION")
    private fun uriFrom(intent: Intent): Uri? = runCatching {
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val s: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    else intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                s ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            }
            else -> intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        }
    }.getOrNull()

    private fun describe(uri: Uri, intentType: String?): ExternalSource {
        var name: String? = null
        var size = -1L
        if (uri.scheme.equals("content", true)) {
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
            }
        } else if (uri.scheme.equals("file", true)) {
            runCatching { uri.path?.let { File(it) }?.let { f -> name = f.name; size = f.length() } }
        }
        val resolverType = if (uri.scheme.equals("content", true)) runCatching { contentResolver.getType(uri) }.getOrNull() else null
        val nameForGuess = name ?: uri.toString()
        val mime = ExternalMedia.bestMime(intentType ?: resolverType, nameForGuess)
            ?: ExternalMedia.bestMime(resolverType, nameForGuess)
        val title = ExternalMedia.displayTitle(name, uri.toString(), tr("Video", "Video", "वीडियो"))
        return ExternalSource(uri, title, mime, ExternalMedia.isAudio(mime, nameForGuess), size)
    }

    private fun storagePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    private fun hasStorageRead(): Boolean = storagePermissions().any {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun hideSystemBars() = runCatching {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun rotate() {
        requestedOrientation = ExternalPlayerLogic.nextOrientation(requestedOrientation, resources.configuration.orientation)
    }

    private fun toast(s: String) = runCatching { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    /** v2.9.17: Share from the full player's ⋮ menu — the file itself, to any app. */
    private fun shareSource() {
        val src = source.value ?: return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).setType(src.mime ?: "video/*").putExtra(Intent.EXTRA_STREAM, src.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, src.title))
        }.onFailure { toast(tr("Could not share this file.", "Ye file share nahi ho paayi.", "यह फ़ाइल शेयर नहीं हो पाई।")) }
    }

    /** v2.9.17: "Open in another player" from the full player's error card. */
    private fun openWithOther() {
        val src = source.value ?: return
        runCatching {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(src.uri, src.mime ?: "video/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(view, src.title))
        }.onFailure { toast(tr("No other player found.", "Koi doosra player nahi mila.", "कोई दूसरा प्लेयर नहीं मिला।")) }
    }

    /** Checks before the folder picker opens: logged in, and a phone file (not a stream link). */
    private fun canSave(): Boolean {
        val src = source.value ?: return false
        val td = Graph.td.value
        if (td == null || td.closed || td.auth.value != AuthUi.Ready) {
            toast(tr("Log in to Ghost Drive first", "Pehle Ghost Drive mein login karo", "पहले Ghost Drive में लॉगिन करो"))
            return false
        }
        val scheme = src.uri.scheme?.lowercase()
        if (scheme == "http" || scheme == "https") {
            toast(tr("Stream links can't be saved — only files on the phone", "Stream link save nahi hota — sirf phone ki files", "स्ट्रीम लिंक सेव नहीं होता — सिर्फ़ फ़ोन की फ़ाइलें"))
            return false
        }
        return true
    }

    /** "Save to Ghost Drive": the same upload queue the Drive screen uses, into the picked folder (null = My Drive). */
    private fun saveToDrive(folderId: String?) {
        if (!canSave()) return
        if (!saveDestinationUnchanged()) { toast(ExternalSavePolicy.CHANGED); return }
        val src = saveSource ?: return
        val expectedAccount = saveAccount ?: return
        val expectedRepository = saveRepository ?: return
        val scheme = src.uri.scheme?.lowercase()
        val persisted = runCatching {
            contentResolver.persistedUriPermissions.any { it.uri == src.uri && it.isReadPermission }
        }.getOrDefault(false)
        if (scheme == "file" || persisted) {
            enqueue(src.uri, persist = scheme != "file", folderId = folderId, expectedAccount = expectedAccount, expectedRepository = expectedRepository)
            return
        }
        // The sender's grant ends when we close, so upload from a private copy (a background upload may run later).
        toast(tr("Preparing upload…", "Upload ki taiyari…", "अपलोड की तैयारी…"))
        Graph.scope.launch {
            val copy = withContext(Dispatchers.IO) { runCatching { copyToCache(src) }.getOrNull() }
            withContext(Dispatchers.Main) {
                if (copy == null) toast(tr("Could not read the file to upload it", "Upload ke liye file padh nahi paaye", "अपलोड के लिए फ़ाइल पढ़ नहीं पाए"))
                else if (!ExternalSavePolicy.matches(expectedAccount, com.ghostsensei.drive.data.Accounts.activeId(this@ExternalPlayerActivity), expectedRepository === Graph.repo)) {
                    runCatching { contentResolver.delete(copy, null, null) }
                    toast(ExternalSavePolicy.CHANGED)
                } else enqueue(copy, persist = false, folderId = folderId, expectedAccount = expectedAccount, expectedRepository = expectedRepository)
            }
        }
    }

    private fun enqueue(uri: Uri, persist: Boolean, folderId: String?, expectedAccount: String, expectedRepository: com.ghostsensei.drive.data.DriveRepository) {
        if (!ExternalSavePolicy.matches(expectedAccount, com.ghostsensei.drive.data.Accounts.activeId(this), expectedRepository === Graph.repo)) {
            toast(ExternalSavePolicy.CHANGED); return
        }
        runCatching { expectedRepository.enqueueUploads(listOf(uri), folderId, persist = persist, expectedExternalAccount = expectedAccount) }
            .onSuccess { toast(tr("Saving to Ghost Drive — see Uploads", "Ghost Drive mein save ho raha hai — Uploads mein dekho", "Ghost Drive में सेव हो रहा है — अपलोड में देखो")) }
            .onFailure { toast(tr("Upload could not start: ${it.message}", "Upload shuru nahi hua: ${it.message}", "अपलोड शुरू नहीं हुआ: ${it.message}")) }
    }

    private fun copyToCache(src: ExternalSource): Uri? {
        val dir = File(cacheDir, "external-save").apply { mkdirs() }
        val ext = ExternalMedia.extensionOf(src.title).ifEmpty {
            ExternalMedia.extensionOf(src.uri.toString()).ifEmpty { if (src.isAudio) "mp3" else "mp4" }
        }
        val base = ExternalPlayerLogic.safeFileName(src.title).ifEmpty { "video" }
        val out = File(dir, if (base.endsWith(".$ext", true)) base else "$base.$ext")
        if (src.sizeBytes > 0 && dir.usableSpace in 1 until src.sizeBytes + 50L * 1024 * 1024) return null
        contentResolver.openInputStream(src.uri)?.use { input -> out.outputStream().use { input.copyTo(it, 256 * 1024) } } ?: return null
        return FileProvider.getUriForFile(this, "$packageName.files", out)
    }
}

/** Small pure helpers for the activity (JVM-testable). */
object ExternalPlayerLogic {
    /** Rotate button: portrait ⇄ landscape, starting from what the screen shows now. */
    // v2.9.9: USER_* respects the phone's rotation lock (SENSOR_* ignored it)
    fun nextOrientation(requested: Int, currentConfigOrientation: Int): Int = when (requested) {
        ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        else -> if (currentConfigOrientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
            ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
    }

    /** A file name safe for the cache folder. */
    fun safeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').take(120)

    val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    fun speedLabel(s: Float): String = if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"
}
