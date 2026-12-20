package com.ghostsensei.drive.ui

import android.content.Context
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.FolderStat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** v2.9.8 folder look: a colour + optional emoji per folder (kept on the phone), plus item count/size for cards. */
object FolderLook {
    val COLORS: List<Long> = listOf(0L, 0xFF7C5CFF, 0xFF2979FF, 0xFF00B8D4, 0xFF00C853, 0xFFFFC400, 0xFFFF6D00, 0xFFFF1744, 0xFFFF4FA3, 0xFF8D6E63)
    val EMOJIS: List<String> = listOf("", "📁", "🎬", "🎵", "📷", "📚", "💼", "🎮", "⭐", "🔒", "❤️", "👻", "📝", "🎓", "✈️", "🍿", "🏠", "🌄", "🐾", "🌸", "⚽", "🚗", "🎨", "🍔", "💻", "📦", "🎁", "🌍", "☁️", "🔧", "💎", "🧩")

    data class Style(val color: Long = 0L, val emoji: String = "")

    /** "id=color|emoji;id2=…" (pure, tested). */
    fun decode(s: String?): Map<String, Style> = s.orEmpty().split(';').mapNotNull { part ->
        val i = part.indexOf('='); if (i <= 0) return@mapNotNull null
        val v = part.substring(i + 1).split('|', limit = 2)
        part.substring(0, i) to Style(v.getOrNull(0)?.toLongOrNull() ?: 0L, v.getOrNull(1).orEmpty())
    }.toMap()

    fun encode(m: Map<String, Style>): String = m.filterValues { it.color != 0L || it.emoji.isNotEmpty() }
        .entries.joinToString(";") { (k, v) -> "${k.replace(";", "").replace("=", "")}=${v.color}|${v.emoji.replace(";", "").replace("|", "")}" }

    private fun prefs() = Graph.app.getSharedPreferences("folder_look", Context.MODE_PRIVATE)
    private val _styles by lazy { MutableStateFlow(runCatching { decode(prefs().getString("styles", "")) }.getOrDefault(emptyMap())) }
    val styles: StateFlow<Map<String, Style>> get() = _styles.asStateFlow()

    fun style(m: Map<String, Style>, id: String, account: String): Style? = m["$account:$id"]
        ?: if(account==com.ghostsensei.drive.data.AccountsStore.DEFAULT_ID)m[id] else null
    fun set(id: String, style: Style) {
        val account=com.ghostsensei.drive.data.Accounts.activeId(Graph.app)
        val m = _styles.value.toMutableMap().apply { put("$account:$id", style) }
        _styles.value = m
        runCatching { prefs().edit().putString("styles", encode(m)).apply() }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val stats: StateFlow<Map<String, FolderStat>> by lazy {
        Graph.repo.dao.folderStats().map { l -> l.mapNotNull { s -> s.folderId?.let { it to s } }.toMap() }
            .catch { emit(emptyMap()) }
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    }

    /**
     * v2.9.17: binned files per folder. Bin items are hidden from every list, so the folder card must not count them
     * (Kanha: "Trash · 4 items" over a folder that showed nothing).
     */
    val binnedStats: StateFlow<Map<String, FolderStat>> by lazy {
        val bin = com.ghostsensei.drive.ui.drawer.BinStore.get(Graph.app)
        kotlinx.coroutines.flow.combine(bin.entries, bin.removed, Graph.repo.dao.allItems("")) { e, r, items ->
            binnedPerFolder(e.keys + r.keys, items)
        }.catch { emit(emptyMap()) }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    }

    fun binnedPerFolder(keys: Set<String>, items: List<com.ghostsensei.drive.data.ItemEntity>): Map<String, FolderStat> {
        if (keys.isEmpty()) return emptyMap()
        return items.filter { it.folderId != null && "m:${it.messageId}" in keys }.groupBy { it.folderId!! }
            .mapValues { (fid, l) -> FolderStat(fid, l.size, l.sumOf { it.size }) }
    }

    /** What the folder really shows: all rows minus binned rows. */
    fun visibleStat(all: FolderStat?, binned: FolderStat?): Pair<Int, Long> =
        ((all?.n ?: 0) - (binned?.n ?: 0)).coerceAtLeast(0) to ((all?.bytes ?: 0L) - (binned?.bytes ?: 0L)).coerceAtLeast(0L)

    /** "12 items · 340 MB" / "3 folders · 5 items · 1.2 GB" (pure, tested). */
    fun summary(files: Int, bytes: Long, subFolders: Int): String {
        val parts = ArrayList<String>()
        if (subFolders > 0) parts += if (subFolders == 1) tr("1 folder", "1 folder", "1 फ़ोल्डर") else tr("$subFolders folders", "$subFolders folders", "$subFolders फ़ोल्डर")
        if (files > 0 || subFolders == 0) parts += if (files == 1) tr("1 item", "1 item", "1 आइटम") else tr("$files items", "$files items", "$files आइटम")
        if (bytes > 0) parts += formatBytes(bytes)
        return parts.joinToString(" · ")
    }
}

@Composable
fun rememberFolderSummary(f: FolderEntity): String {
    val stats by FolderLook.stats.collectAsState()
    val all by remember { runCatching { Graph.repo.dao.allFoldersFlow() }.getOrElse { kotlinx.coroutines.flow.flowOf(emptyList()) } }.collectAsState(initial = emptyList())
    val subs = remember(all, f.id) { all.count { it.parentId == f.id } }
    val binned by FolderLook.binnedStats.collectAsState()
    val (n, bytes) = FolderLook.visibleStat(stats[f.id], binned[f.id])
    return FolderLook.summary(n, bytes, subs)
}

/** The folder icon in its chosen colour (or the theme colour), with the emoji when set. */
@Composable
fun FolderBadge(folderId: String, size: Dp = 40.dp) {
    val styles by FolderLook.styles.collectAsState()
    val ctx=LocalContext.current
    val account=com.ghostsensei.drive.data.Accounts.activeId(ctx)
    val st=FolderLook.style(styles,folderId,account)
    val revision by FolderPhotos.revision.collectAsState()
    val loadedPhoto by produceState<Triple<String,String,android.graphics.Bitmap?>?>(null,account,folderId,revision) {
        value=Triple(account,folderId,withContext(Dispatchers.IO) {FolderPhotos.get(ctx,account,folderId)?.let {android.graphics.BitmapFactory.decodeFile(it.absolutePath)}})
    }
    val photo=loadedPhoto?.takeIf {it.first==account && it.second==folderId}?.third
    val tint = st?.color?.takeIf { it != 0L }?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        if(photo!=null) Image(photo!!.asImageBitmap(),null,modifier=Modifier.fillMaxSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
        else Icon(Icons.Filled.Folder, null, tint = tint, modifier = Modifier.size(size * 0.72f))
        if (photo==null && !st?.emoji.isNullOrEmpty()) Text(st!!.emoji, fontSize = (size.value * 0.30f).sp, modifier = Modifier.padding(top = size * 0.12f), textAlign = TextAlign.Center)
    }
}

@Composable
fun FolderLookDialog(folderId: String, name: String, onDismiss: () -> Unit) {
    val mode by Graph.prefs.theme.collectAsState()
    val actionAccent = MaterialTheme.colorScheme.primary
    com.ghostsensei.drive.ui.settings.SettingsFamilySurface(mode,fill=false) {FolderLookDialogContent(folderId,name,actionAccent,onDismiss)}
}

@Composable
private fun FolderLookDialogContent(folderId:String,name:String,actionAccent:Color,onDismiss:()->Unit) {
    val styles by FolderLook.styles.collectAsState()
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    val account=remember(folderId) {com.ghostsensei.drive.data.Accounts.activeId(ctx)}
    var color by remember(account,folderId) { mutableLongStateOf(FolderLook.style(styles,folderId,account)?.color ?: 0L) }
    var emoji by remember(account,folderId) { mutableStateOf(FolderLook.style(styles,folderId,account)?.emoji ?: "") }

    val repository=remember(folderId) {Graph.repo}
    fun valid()=account==com.ghostsensei.drive.data.Accounts.activeId(ctx) && repository===Graph.repo
    var picked by remember {mutableStateOf<android.graphics.Bitmap?>(null)}
    var cropSource by remember {mutableStateOf<android.graphics.Bitmap?>(null)}
    var removePhoto by remember {mutableStateOf(false)}
    val existingPhoto by produceState<android.graphics.Bitmap?>(null,account,folderId) {value=withContext(Dispatchers.IO) {FolderPhotos.get(ctx,account,folderId)?.let {android.graphics.BitmapFactory.decodeFile(it.absolutePath)}}}
    val preview= picked ?: existingPhoto.takeUnless {removePhoto}

    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {uri ->
        if(uri!=null && valid()) scope.launch {
            busy=true;val result=runCatching {FolderPhotos.readPicked(ctx,uri)};busy=false
            if(valid()) result.onSuccess {cropSource=it}.onFailure {error=it.message ?: "Could not read photo"}
        }
    }

    cropSource?.let { source ->
        com.ghostsensei.drive.ui.settings.IconCropDialog(source,
            onCancel = { cropSource = null },
            onApply = { bitmap, _ -> if(valid()) { picked = bitmap; removePhoto = false }; cropSource = null },
            title = "Crop folder photo", note = "Only this phone. Save confirms the folder change.", outputSize = 512, destination = "Folder photo")
    }
    androidx.compose.ui.window.Dialog(onDismissRequest={if(!busy)onDismiss()},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxWidth(0.98f).widthIn(max=460.dp),shape=RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(12.dp)) {

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Compact without a vertical scroll parent, so wheel drags cannot scroll the popup.
                val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 720
                val tile = 40.dp
                val columns=if(maxWidth>=320.dp)8 else 6
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        val tint=if(color!=0L)Color(color) else MaterialTheme.colorScheme.primary
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha=0.20f)),contentAlignment=Alignment.Center) {
                            if(preview!=null) Image(preview.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
                            else Icon(Icons.Filled.Folder,null,tint=tint,modifier=Modifier.size(28.dp))
                            if(preview==null && emoji.isNotEmpty())Text(emoji,fontSize=12.sp)
                        }
                        Spacer(Modifier.width(8.dp));Text(name,maxLines=1,style=MaterialTheme.typography.titleSmall)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                        FolderLook.COLORS.forEach { c ->
                            Box(Modifier.size(28.dp).clip(CircleShape).background(if(c==0L)MaterialTheme.colorScheme.primary else Color(c))
                                .border(if(c==color)3.dp else 0.dp,MaterialTheme.colorScheme.onSurface,CircleShape).testTag("folder_preset_$c").clickable {color=c})
                        }
                    }
                    FolderColourWheel(if(color!=0L)color else MaterialTheme.colorScheme.primary.toArgb().toLong() and 0xffffffffL,
                        wheelHeight=if(compact)72.dp else 112.dp) {color=it}
                    Text(tr("Icon", "Icon", "आइकन"),style=MaterialTheme.typography.labelLarge)
                    FolderLook.EMOJIS.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            row.forEach { e ->
                                Box(Modifier.size(tile).clip(RoundedCornerShape(8.dp)).background(if(e==emoji)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.onSurface.copy(alpha=0.04f))
                                    .then(if(e==emoji)Modifier.border(1.5.dp,MaterialTheme.colorScheme.primary,RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable {emoji=e;removePhoto=true;picked=null},contentAlignment=Alignment.Center) {
                                    Text(if(e.isEmpty())"∅" else e,fontSize=18.sp)
                                }
                            }
                        }
                    }
                    FolderPhotoActions(actionAccent, busy,
                        onGallery = { picker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        onRemove = { picked = null; removePhoto = true })
                    Text("Only on this phone. Not uploaded or synced.",style=MaterialTheme.typography.labelSmall)
                    if(error!=null)Text(error!!,color=MaterialTheme.colorScheme.error,maxLines=2)
                }
            }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
        TextButton(enabled=!busy,onClick=onDismiss){Text(tr("Cancel", "Cancel", "रद्द करें"))}
        Button(enabled=!busy,onClick = {
            if(!valid()){error="Account changed. Open this folder again.";return@Button}
            scope.launch {
                busy=true
                val result=runCatching {
                    if(picked!=null) FolderPhotos.put(ctx,account,folderId,picked!!)
                    else if(removePhoto) FolderPhotos.remove(ctx,account,folderId)
                    if(valid()) FolderLook.set(folderId,FolderLook.Style(color,emoji))
                }
                busy=false
                result.onSuccess {if(valid())onDismiss() else error="Account changed. Open this folder again."}.onFailure {error=it.message ?: "Could not save folder photo"}
            }
        }) { Text(tr("Save", "Save karo", "सेव करें")) }
        }
        }
        }
    }
}

/** v2.9.8: the red last step before a permanent delete. */
@Composable
fun PermanentDeleteConfirm(label: String, onDismiss: () -> Unit, count: Int = 0, what: Triple<String, String, String>? = null, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(androidx.compose.material.icons.Icons.Filled.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(tr("Delete $label permanently?", "$label hamesha ke liye delete?", "$label हमेशा के लिए डिलीट?"), maxLines = 3) },
        // v2.9.17: say plainly what happens, with the exact number
        text = { Text(if (what != null) tr(
            "${what.first} will be deleted from your Telegram too and cannot be recovered. Not from the Bin, not from Telegram.",
            "${what.second} tumhare Telegram se bhi delete ho jayenge aur wapas nahi aayenge. Na Bin se, na Telegram se.",
            "${what.third} आपके Telegram से भी डिलीट होंगे और वापस नहीं आएँगे। न बिन से, न Telegram से।")
            else if (count > 0) tr(
            "These $count file(s) will be deleted from your Telegram too and cannot be recovered. Not from the Bin, not from Telegram.",
            "Ye $count file(s) tumhare Telegram se bhi delete ho jayengi aur wapas nahi aayengi. Na Bin se, na Telegram se.",
            "ये $count फ़ाइलें आपके Telegram से भी डिलीट होंगी और वापस नहीं आएँगी। न बिन से, न Telegram से।")
            else tr("This can't be undone. The file(s) are deleted from your Telegram too.", "Ye wapas nahi hoga. File(s) tumhare Telegram se bhi delete ho jayengi.", "यह वापस नहीं होगा। फ़ाइलें आपके Telegram से भी डिलीट होंगी।")) },
        confirmButton = { Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(tr("Delete permanently", "Hamesha ke liye delete", "हमेशा के लिए डिलीट")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}

/** v2.9.8 (Kanha): Delete offers both — Move to Bin (restorable) or Delete permanently (red, confirmed). */
@Composable
fun DeleteChoiceDialog(
    label: String, onDismiss: () -> Unit, onBin: () -> Unit, onPermanent: () -> Unit, count: Int = 0,
    /** v2.9.17: what is inside the folder(s), e.g. "This folder has 4 items (4 photos)". */
    detail: String? = null,
    /** v2.9.17 "Dismantle folder": only for a single folder — the folder goes, its contents move to the parent. */
    onDismantle: (() -> Unit)? = null,
    what: Triple<String, String, String>? = null,
) {
    var confirm by remember { mutableStateOf(false) }
    if (confirm) { PermanentDeleteConfirm(label, onDismiss = onDismiss, count = count, what = what, onConfirm = onPermanent); return }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Delete $label?", "$label delete karein?", "$label डिलीट करें?"), maxLines = 3) },
        text = {
            Column {
                Text(tr("Recommended: Move to Bin — restore any time in the next 30 days from drawer › Bin.", "Sahi tareeka: Bin mein daalo — 30 din tak drawer › Bin se wapas la sakte ho.", "सही तरीका: बिन में डालो — 30 दिन तक ड्रॉअर › बिन से वापस ला सकते हो।"), style = MaterialTheme.typography.bodyMedium)
                if (detail != null) { Spacer(Modifier.height(8.dp)); Text(detail, style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) }
                Spacer(Modifier.height(16.dp))
                // v2.9.17: both buttons carry the exact number; Move to Bin is the big default
                val n = if (count > 0) " ($count)" else ""
                Button(onClick = onBin, modifier = Modifier.fillMaxWidth().testTag("delete_to_bin")) { Text(tr("Move to Bin", "Bin mein daalo", "बिन में डालो") + n) }
                if (onDismantle != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onDismantle, modifier = Modifier.fillMaxWidth().testTag("delete_dismantle")) {
                        Text(tr("Dismantle folder (keep files)", "Sirf folder hatao (files rahengi)", "सिर्फ़ फ़ोल्डर हटाओ (फ़ाइलें रहेंगी)"))
                    }
                    Text(tr("The folder disappears; everything inside moves out to the parent folder. Nothing is deleted.",
                        "Folder gayab hoga; andar ki sab files bahar parent folder mein aa jayengi. Kuch delete nahi hoga.",
                        "फ़ोल्डर हटेगा; अंदर की सब फ़ाइलें बाहर पैरेंट फ़ोल्डर में आ जाएँगी। कुछ डिलीट नहीं होगा।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth().testTag("delete_permanent"), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(tr("Delete permanently from Telegram", "Telegram se hamesha ke liye delete", "Telegram से हमेशा के लिए डिलीट") + n, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}
