package com.ghostsensei.drive.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Metadata only. A chosen cover belongs to this account and message, not the content editor. */
@Composable
fun ItemMetadataDialog(item: DriveItem.File, onRename: suspend (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val account = remember(item.f.messageId) { AccountsStore.currentActiveId() }
    val scope = rememberCoroutineScope()
    val repository = remember { Graph.repo }
    var pending by remember { mutableStateOf<File?>(null) }
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var framePicker by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun checkAccount() { check(AccountsStore.currentActiveId() == account) { "Account changed. Reopen Edit for this account." } }
    DisposableEffect(Unit) { onDispose { pending?.delete() } }
    fun stage(uri: Uri) {
        scope.launch {
            busy = true; error = null
            var staged: File? = null
            var adopted = false
            try {
                checkAccount()
                withContext(Dispatchers.IO) { staged = stageCoverImage(context, uri) }
                checkAccount()
                val decoded = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(staged!!.absolutePath) ?: throw IllegalStateException("Cannot read photo") }
                cropSource = decoded
                staged?.delete(); staged = null; adopted = true
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Cannot load image" }
            finally { if (!adopted) staged?.delete(); busy = false }
        }
    }
    cropSource?.let { source ->
        com.ghostsensei.drive.ui.settings.IconCropDialog(source,
            initial = com.ghostsensei.drive.data.IconCrop.Selection(mode = com.ghostsensei.drive.data.IconCrop.Mode.FULL),
            onCancel = { cropSource = null },
            onApply = { bitmap, _ ->
                scope.launch {
                    busy = true
                    var prepared: File? = null
                    try {
                        checkAccount()
                        prepared = withContext(Dispatchers.IO) {
                            File.createTempFile("cropped-cover-", ".png", context.cacheDir).also { out ->
                                try { out.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } }
                                catch(e: Throwable) { out.delete(); throw e }
                            }
                        }
                        checkAccount()
                        pending?.delete(); pending = prepared; prepared = null; cropSource = null
                    } catch(e: CancellationException) { throw e }
                    catch(e: Exception) { error = e.message ?: "Cannot prepare photo" }
                    finally { prepared?.delete(); busy = false }
                }
            }, title = "Crop thumbnail", note = "Only the local cover changes. Save confirms it.", outputSize = 1024, destination = "Item thumbnail")
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { stage(it) } }
    val revision by ItemCovers.revision.collectAsState()
    val existing = remember(account, item.f.messageId, revision) { ItemCovers.get(context, account, item.f.messageId) }
    MetadataEditForm(item.name, item.f.kind == FileKind.VIDEO.name, busy, error,
        pending ?: existing, onDismiss = onDismiss,
        onThumbnail = { choices = true },
        onSave = { name ->
            scope.launch {
                busy = true; error = null
                try {
                    checkAccount()
                    pending?.let { file -> withContext(Dispatchers.IO) { ItemCovers.put(context, account, item.f.messageId, file) } }
                    checkAccount()
                    onRename(name.trim())
                    onDismiss()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Cannot save changes" }
                finally { busy = false }
            }
        })
    if (choices) ThumbnailSourceDialog(onDismiss = { choices = false },
        onGallery = { choices = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })

}

@Composable
internal fun ThumbnailSourceDialog(onDismiss: () -> Unit, onGallery: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add thumbnail") },
        text = { Column {
            TextButton(onClick = onGallery, modifier = Modifier.testTag("cover_gallery")) { Text("Choose from gallery") }
        } }, confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** Separate form makes actual production dialog layout and both choices testable without Telegram. */
@Composable
internal fun MetadataEditForm(initialName: String, video: Boolean, busy: Boolean, error: String?, cover: File?,
    onDismiss: () -> Unit, onThumbnail: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val preview by produceState<Bitmap?>(null, cover?.absolutePath, cover?.lastModified()) {
        value = withContext(Dispatchers.IO) { cover?.let { BitmapFactory.decodeFile(it.absolutePath) } }
    }
    val previewToDispose = preview
    DisposableEffect(previewToDispose) { onDispose { previewToDispose?.recycle() } }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Edit") },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true,
                enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("metadata_name"))
            if (video) {
                preview?.let { Image(it.asImageBitmap(), "Selected thumbnail", Modifier.fillMaxWidth().height(132.dp), contentScale = ContentScale.Fit) }
                OutlinedButton(onClick = onThumbnail, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("metadata_thumbnail")) { Text("Add thumbnail") }
                Text("Thumbnail changes apply in Ghost Drive on this phone. Video bytes stay unchanged.", style = MaterialTheme.typography.bodySmall)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = !busy && name.isNotBlank(), modifier = Modifier.testTag("metadata_save")) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } })
}

/** Copies a bounded image; the photo-picker grant is used immediately, never retained broadly. */
internal fun stageCoverImage(context: Context, uri: Uri): File {
    val dir = File(context.cacheDir, "cover_edit").apply { check(isDirectory || mkdirs()) }
    val file = File.createTempFile("selected-", ".image", dir)
    try {
        context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { out ->
            val bytes = ByteArray(32768); var count = 0L
            while (true) { val n = input.read(bytes); if (n < 0) break; count += n
                require(count <= ItemCovers.MAX_INPUT_BYTES) { "Image must be smaller than 16 MB" }; out.write(bytes, 0, n) }
        } } ?: error("Image cannot be opened")
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        require(options.outWidth > 0 && options.outHeight > 0 && options.outWidth.toLong() * options.outHeight <= 100_000_000L) { "Unsupported image" }
        // Normalize now so corrupt image data is rejected before it is shown or saved.
        val normalized = File.createTempFile("preview-", ".jpg", dir)
        try {
            var sample = 1
            while (maxOf(options.outWidth, options.outHeight) / sample > 1024) sample *= 2
            val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("Cannot decode image")
            val matrix = android.graphics.Matrix()
            val orientation = runCatching { android.media.ExifInterface(file.absolutePath).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
            when (orientation) {
                2 -> matrix.setScale(-1f, 1f)
                3 -> matrix.setRotate(180f)
                4 -> matrix.setScale(1f, -1f)
                5 -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
                6 -> matrix.setRotate(90f)
                7 -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
                8 -> matrix.setRotate(-90f)
            }
            val bitmap = if (matrix.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            try { normalized.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) } }
            finally { bitmap.recycle(); if (decoded !== bitmap) decoded.recycle() }
            return normalized
        } catch (e: Throwable) { normalized.delete(); throw e }
    } finally { file.delete() }
}

@Composable
internal fun VideoCoverFrameDialog(item: ItemEntity, account: String, readyPath: suspend () -> String?,
    loadVideo: suspend ((Long, Long) -> Unit) -> String, onDismiss: () -> Unit, onSelected: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var duration by remember { mutableStateOf(0L) }
    var fraction by remember { mutableFloatStateOf(0.5f) }
    var requested by remember { mutableFloatStateOf(0.5f) }
    var requestRevision by remember { mutableIntStateOf(0) }
    var frame by remember { mutableStateOf<Bitmap?>(null) }
    var frameTime by remember { mutableStateOf(-1L) }
    var decoding by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    fun checkAccount() { check(AccountsStore.currentActiveId() == account) { "Account changed. Reopen Edit." } }
    LaunchedEffect(Unit) {
        try { checkAccount(); path = withContext(Dispatchers.IO) { readyPath() } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message }
        finally { checking = false }
    }
    LaunchedEffect(path, requested, requestRevision) {
        val source = path ?: return@LaunchedEffect
        decoding = true; error = null; frameTime = -1
        try {
            val result = withContext(Dispatchers.IO) {
                checkAccount()
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(source)
                    val length = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 } ?: error("Video duration unavailable")
                    val time = ((length - 1) * requested).toLong().coerceIn(0L, length - 1)
                    val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
                    val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 360
                    if (android.os.Build.VERSION.SDK_INT < 27) {
                        require(width.toLong() * height <= 16_000_000L) { "Frame selection for this resolution needs Android 8.1 or newer" }
                    }
                    val scale = minOf(1f, 640f / maxOf(width, height).coerceAtLeast(1))
                    val image = if (android.os.Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(time * 1000, MediaMetadataRetriever.OPTION_CLOSEST,
                            (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
                    } else {
                        retriever.getFrameAtTime(time * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { original ->
                            val factor = minOf(1f, 640f / maxOf(original.width, original.height))
                            Bitmap.createScaledBitmap(original, (original.width * factor).toInt().coerceAtLeast(1),
                                (original.height * factor).toInt().coerceAtLeast(1), true).also { if (it !== original) original.recycle() }
                        }
                    } ?: error("Cannot read this video frame")
                    Triple(image, length, time)
                } finally { retriever.release() }
            }
            checkAccount()
            frame = result.first; duration = result.second; frameTime = result.third
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Cannot read frame" }
        finally { decoding = false }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Choose a video frame") },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (checking || loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(if (checking) "Checking local video..." else "Loading video $progress") }
            if (!checking && !loading && path == null) {
                Text("Frame selection needs this video's bytes. Load ${formatBytes(item.size)} into app storage first. Your original video stays unchanged.")
                Button(onClick = { scope.launch {
                    loading = true; error = null
                    try { checkAccount(); path = withContext(Dispatchers.IO) { loadVideo { done, total ->
                        scope.launch { progress = "${formatBytes(done)} / ${formatBytes(total)}" }
                    } }; checkAccount() }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "Cannot load video" }
                    finally { loading = false }
                } }) { Text("Load video") }
            }
            frame?.let { Image(it.asImageBitmap(), "Video frame preview", Modifier.fillMaxWidth().height(145.dp), contentScale = ContentScale.Fit) }
            if (path != null) {
                Text("${frameClock((duration * fraction).toLong())} / ${frameClock(duration)}")
                Slider(value = fraction, onValueChange = { fraction = it; frameTime = -1 }, onValueChangeFinished = { requested = fraction; requestRevision++ }, modifier = Modifier.testTag("cover_frame_slider"))
                if (decoding) Text("Reading frame...")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(enabled = frame != null && frameTime >= 0 && !decoding && !loading && !selecting,
            onClick = { scope.launch {
                if (selecting) return@launch
                selecting = true
                var selected: File? = null
                var adopted = false
                try {
                    checkAccount()
                    val bitmap = frame ?: return@launch
                    withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "cover_edit").apply { check(isDirectory || mkdirs()) }
                        selected = File.createTempFile("frame-", ".jpg", dir).also { out ->
                            try { out.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) } }
                            catch (e: Throwable) { out.delete(); throw e }
                        }
                    }
                    checkAccount()
                    onSelected(checkNotNull(selected)); adopted = true
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Cannot select frame" }
                finally { if (!adopted) selected?.delete(); selecting = false }
            } }) { Text("Use this frame") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

internal fun frameClock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
