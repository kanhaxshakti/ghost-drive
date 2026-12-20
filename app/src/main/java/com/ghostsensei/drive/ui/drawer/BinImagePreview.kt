package com.ghostsensei.drive.ui.drawer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.AccountsStore
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.work.Thumbs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Read-only Bin image inspection. Does not mark opened, star, restore or delete. */
@Composable
internal fun BinImagePreview(item: ItemEntity, onClose: () -> Unit, onRestore: () -> Unit, onDelete: () -> Unit) {
    val account = remember(item.messageId) { AccountsStore.currentActiveId() }
    val repository = remember(item.messageId) { Graph.repo }
    var image by remember(item.messageId) { mutableStateOf<Bitmap?>(null) }
    var error by remember(item.messageId) { mutableStateOf<String?>(null) }
    var scale by remember(item.messageId) { mutableFloatStateOf(1f) }
    var pan by remember(item.messageId) { mutableStateOf(Offset.Zero) }
    fun valid() = account == AccountsStore.currentActiveId() && repository === Graph.repo
    LaunchedEffect(account,item.messageId) {
        try {
            check(valid()) { "Account changed. Reopen Bin." }
            val decoded = withContext(Dispatchers.IO) {
                val path = repository.readyLocalPath(item) ?: repository.downloadLocal(item,onProgress={_,_->}).absolutePath
                Thumbs.decodeSampled(path,2048) ?: throw IllegalStateException("Could not read image")
            }
            if(valid()) image=decoded else { decoded.recycle(); error="Account changed. Reopen Bin." }
        } catch(e: kotlinx.coroutines.CancellationException) { throw e }
        catch(e: Exception) { error=e.message ?: "Could not load image" }
    }
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background,contentColor=MaterialTheme.colorScheme.onBackground) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick=onClose){Icon(Icons.Filled.Close,"Close")}
                    Column(Modifier.weight(1f)) {
                        Text(item.name,maxLines=1,style=MaterialTheme.typography.titleSmall,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(com.ghostsensei.drive.core.formatBytes(item.size),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(enabled=valid(),onClick={if(valid())onRestore()},modifier=Modifier.heightIn(min=40.dp),contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp)){Text("Restore",style=MaterialTheme.typography.labelMedium)}
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(enabled=valid(),onClick={if(valid())onDelete()},modifier=Modifier.heightIn(min=40.dp),contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp),border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.error)){Text("Delete",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelMedium)}
                }
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().pointerInput(item.messageId){
                    detectTransformGestures { _,delta,zoom,_ ->
                        scale=(scale*zoom).coerceIn(1f,5f);pan=if(scale==1f)Offset.Zero else pan+delta
                    }
                },contentAlignment=Alignment.Center) {
                    image?.let { bitmap -> Image(bitmap.asImageBitmap(),item.name,Modifier.fillMaxSize().graphicsLayer {
                        scaleX=scale;scaleY=scale;translationX=pan.x;translationY=pan.y
                    },contentScale=ContentScale.Fit) }
                    if(image==null && error==null) CircularProgressIndicator()
                    error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                }

            }
        }
    }
}
