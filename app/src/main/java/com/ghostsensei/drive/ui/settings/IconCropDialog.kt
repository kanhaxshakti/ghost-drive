package com.ghostsensei.drive.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.exifinterface.media.ExifInterface
import com.ghostsensei.drive.data.IconCrop
import kotlin.math.roundToInt

/** Bounded, uncropped decode. The original gallery file is never edited. */
internal fun decodeIconSource(ctx: Context, uri: Uri): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = 1536f / maxOf(info.size.width, info.size.height).coerceAtLeast(1536)
            decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1536) sample *= 2
        val bitmap = ctx.contentResolver.openInputStream(uri).use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val orientation = ctx.contentResolver.openInputStream(uri).use {
            if (it == null) ExifInterface.ORIENTATION_NORMAL
            else ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }
}.getOrNull()

private fun drawIcon(canvas: Canvas, source: Bitmap, size: Float, selection: IconCrop.Selection, paint: Paint) {
    val p = IconCrop.placement(source.width, source.height, size, selection)
    val save = canvas.save()
    if (selection.mode == IconCrop.Mode.CIRCLE) canvas.clipPath(Path().apply {
        addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW)
    }) else canvas.clipRect(0f, 0f, size, size)
    canvas.drawBitmap(source, null, RectF(p.left, p.top, p.left + p.width, p.top + p.height), paint)
    canvas.restoreToCount(save)
}

internal fun renderIconCrop(source: Bitmap, selection: IconCrop.Selection, size: Int = 192): Bitmap {
    require(size in 32..1536)
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
        it.eraseColor(android.graphics.Color.TRANSPARENT)
        drawIcon(Canvas(it), source, size.toFloat(), selection, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
}

@Composable
internal fun IconCropDialog(source: Bitmap, initial: IconCrop.Selection = IconCrop.Selection(),
    onCancel: () -> Unit, onApply: (Bitmap, IconCrop.Selection) -> Unit,
    title: String = "Crop icon", note: String = "Preview. Confirm to use this photo.", outputSize: Int = 192, destination: String = "App icon") {
    var selection by remember(source) { mutableStateOf(initial) }
    var error by remember(source) { mutableStateOf<String?>(null) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val compact = LocalConfiguration.current.screenHeightDp < 500
    val dialogMaxHeight = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(0.94f)) {
            Column((if (compact) Modifier.heightIn(max = dialogMaxHeight).verticalScroll(rememberScrollState()) else Modifier.height(dialogMaxHeight)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconCrop.Mode.entries.forEach { mode ->
                        FilterChip(selected = selection.mode == mode, onClick = { selection = selection.copy(mode = mode) },
                            label = { Text(mode.label, fontSize = 12.sp) }, modifier = Modifier.weight(1f).testTag("icon_mode_${mode.name}"))
                    }
                }
                BoxWithConstraints(if (compact) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center) {
                val previewSide = minOf(maxWidth, maxHeight)
                ComposeCanvas(Modifier.size(previewSide).clipToBounds().testTag("icon_crop_preview")
                    .pointerInput(source, selection.mode) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            selection = IconCrop.transform(source.width, source.height, size.width.toFloat(), selection,
                                centroid.x, centroid.y, pan.x, pan.y, zoom)
                        }
                    }) {
                    val cell = size.width / 12f
                    for (x in 0 until 12) for (y in 0 until 12) drawRect(
                        if ((x + y) % 2 == 0) Color(0xFF29272F) else Color(0xFF37343F),
                        topLeft = androidx.compose.ui.geometry.Offset(x * cell, y * cell),
                        size = androidx.compose.ui.geometry.Size(cell + 1f, cell + 1f))
                    drawIcon(drawContext.canvas.nativeCanvas, source, size.width, selection, paint)
                }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(destination,style=MaterialTheme.typography.labelMedium)
                    // Exactly the same source/selection geometry as the main preview and confirmed output.
                    val miniature=remember(source,selection){renderIconCrop(source,selection,96)}
                    Image(miniature.asImageBitmap(),"$destination preview",Modifier.size(40.dp).clip(RoundedCornerShape(if(destination=="App icon")12.dp else 8.dp)))
                    if(destination=="App icon") Image(miniature.asImageBitmap(),"Round launcher preview",Modifier.size(40.dp).clip(CircleShape))
                }
                if (selection.mode != IconCrop.Mode.FULL) {
                    Text("Drag to frame. Pinch or use Zoom.", style = MaterialTheme.typography.bodySmall)
                    Slider(value = selection.zoom, onValueChange = { selection = selection.copy(zoom = it) }, valueRange = 1f..5f,
                        modifier = Modifier.testTag("icon_crop_zoom"))
                } else Text("Full image. Nothing cropped.", style = MaterialTheme.typography.bodySmall)
                Text(note, style = MaterialTheme.typography.labelSmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { selection = IconCrop.Selection(mode = selection.mode) }) { Text("Reset") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onCancel) { Text("Cancel") }
                    Button(onClick = {
                        runCatching { renderIconCrop(source, selection, outputSize) }
                            .onSuccess { onApply(it, selection) }
                            .onFailure { error = "Couldn't prepare this icon. Choose another photo." }
                    }) { Text("Use photo") }
                }
            }
        }
    }
}
