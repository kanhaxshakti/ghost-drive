package com.ghostsensei.drive.ai

import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.OutlinedButton
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.ui.AnswerActions
import com.ghostsensei.drive.ai.ui.ChatColors
import com.ghostsensei.drive.ai.ui.ChatMarkdown
import com.ghostsensei.drive.ai.ui.ChatUiText
import com.ghostsensei.drive.ai.ui.DownloadCard
import com.ghostsensei.drive.ai.ui.DrawerLabels
import com.ghostsensei.drive.ai.ui.EmptyState
import com.ghostsensei.drive.ai.ui.GhostMark
import com.ghostsensei.drive.ai.ui.HistoryDrawer
import com.ghostsensei.drive.ai.ui.InputPill
import com.ghostsensei.drive.ai.ui.MarkdownBody
import com.ghostsensei.drive.ai.ui.ModelPill
import com.ghostsensei.drive.ai.ui.ModelRow
import com.ghostsensei.drive.ai.ui.TypingDots
import com.ghostsensei.drive.ai.ui.VoiceInput
import com.ghostsensei.drive.ai.ui.copyText
import com.ghostsensei.drive.ai.ui.shareText
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.ui.DriveViewModel
import com.ghostsensei.drive.ui.Markdown
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val currentSession = MutableStateFlow<Long?>(null)

@Composable
fun AiAssistantSheet(
    vm: DriveViewModel,
    currentPlayingItem: ItemEntity?,
    onDismiss: () -> Unit,
    onOpenItem: (DriveItem) -> Unit,
    initialAttachments: List<ChatAttachment> = emptyList(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessionId by currentSession.collectAsState()
    val model by GhostAiEngine.modelState.collectAsState()
    val modelStates by GhostAiEngine.modelStates.collectAsState()
    val choice by Graph.prefs.aiModel.collectAsState()
    val onlineOn by Graph.prefs.online.collectAsState()
    val onlineKey by Graph.prefs.onlineKey.collectAsState()
    // v2.9.63: a configured+custom-chosen endpoint also makes the Online row available
    val aiProviderSel by Graph.prefs.aiProvider.collectAsState()
    val customEndpointSel by Graph.prefs.customAiEndpoint.collectAsState()
    val customModelSel by Graph.prefs.customAiModel.collectAsState()
    val customKeySel by Graph.prefs.customAiKey.collectAsState()
    val onlineReadyAny = onlineKey.isNotBlank() ||
        (aiProviderSel == "custom" && customEndpointSel.isNotBlank() && customModelSel.isNotBlank() && customKeySel.isNotBlank())
    val lang by Graph.prefs.lang.collectAsState()
    val userName by Graph.prefs.userName.collectAsState()
    val live by AiChat.live.collectAsState()
    var input by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        AiChat.visibleScreens.incrementAndGet()
        onDispose { AiChat.visibleScreens.decrementAndGet() }
    }
    LaunchedEffect(choice) { runCatching { GhostAiEngine.checkModel(context) } }

    val messages by remember(sessionId) { sessionId?.let { AiChat.dao.messages(it) } ?: flowOf(emptyList()) }.collectAsState(initial = emptyList())
    val writing = messages.any { it.status == "writing" }

    val attachments = remember { mutableStateListOf<ChatAttachment>().apply { addAll(initialAttachments.distinctBy { it.key }) } }
    var showSource by remember { mutableStateOf(false) }
    var uploadToo by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<AttachBus.PickRequest?>(null) }
    var drivePicker by remember { mutableStateOf<Pair<PickFilter, Int>?>(null) }
    fun ctxNow(atts: List<ChatAttachment>) = AiChat.Ctx(currentPlayingItem, vm.folderStack.value.lastOrNull(), atts)

    fun send(text: String) {
        val q = text.trim(); if (q.isEmpty()) return
        input = ""
        val atts = attachments.toList()
        attachments.clear()
        scope.launch {
            runCatching { AiChat.send(context, sessionId, q, ctxNow(atts)) }
                .onSuccess { currentSession.value = it }
                .onFailure { Toast.makeText(context, it.message ?: "error", Toast.LENGTH_SHORT).show() }
        }
    }

    fun onPicked(picked: List<ChatAttachment>) {
        if (picked.isEmpty()) return
        val p = pending
        pending = null
        if (p != null) {
            scope.launch {
                val msg = withContext(Dispatchers.IO) { AiChat.dao.message(p.messageId) }
                if (msg != null) AiChat.resumePick(context, msg, picked, ctxNow(emptyList()))
            }
        } else picked.forEach { a -> if (attachments.none { it.key == a.key }) attachments.add(a) }
    }
    fun phonePicked(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) { pending = null; return }
        scope.launch {
            val atts = withContext(Dispatchers.IO) { uris.map { PhoneFiles.attachmentOf(context, it) } }
            if (uploadToo) runCatching { Graph.repo.enqueueUploads(uris, vm.folderStack.value.lastOrNull()) }
            onPicked(atts)
        }
    }
    val mediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { phonePicked(it) }
    val filesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { phonePicked(it) }
    fun openPhoneMedia(filter: PickFilter) {
        val type = when (filter) {
            PickFilter.IMAGE -> ActivityResultContracts.PickVisualMedia.ImageOnly
            PickFilter.VIDEO -> ActivityResultContracts.PickVisualMedia.VideoOnly
            else -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
        }
        runCatching { mediaLauncher.launch(PickVisualMediaRequest(type)) }
    }
    fun openPhoneFiles(filter: PickFilter) {
        val types = when (filter) {
            PickFilter.IMAGE -> arrayOf("image/*"); PickFilter.VIDEO -> arrayOf("video/*")
            PickFilter.MEDIA -> arrayOf("image/*", "video/*"); PickFilter.ANY -> arrayOf("*/*")
        }
        runCatching { filesLauncher.launch(types) }
    }

    var cameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        cameraUri = null
        if (ok && u != null) scope.launch {
            val a = withContext(Dispatchers.IO) { runCatching { PhoneFiles.attachmentOf(context, u) }.getOrNull() }
            if (a != null) onPicked(listOf(a.copy(mime = a.mime ?: "image/jpeg", kind = "IMAGE")))
        }
    }
    fun openCamera() {
        runCatching {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3L * 24 * 3600 * 1000 }?.forEach { it.delete() }
            val f = File(dir, "IMG_${System.currentTimeMillis()}.jpg")
            val u = FileProvider.getUriForFile(context, context.packageName + ".files", f)
            cameraUri = u
            cameraLauncher.launch(u)
        }.onFailure { Toast.makeText(context, tr("No camera app found", "Camera app nahi mila", "कैमरा ऐप नहीं मिला"), Toast.LENGTH_SHORT).show() }
    }

    val voice = remember { VoiceInput(context) }
    DisposableEffect(Unit) { onDispose { voice.stop() } }
    val speechLang = ChatUiText.speechLang(lang, runCatching { com.ghostsensei.drive.Graph.prefs.uiLocale.value }.getOrNull())
    var beforeVoice by remember { mutableStateOf("") }
    val voiceScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!t.isNullOrBlank()) input = (input.trimEnd() + " " + t).trim()
    }
    val voiceOut = remember { com.ghostsensei.drive.ai.ui.VoiceOutput(context) }
    DisposableEffect(Unit) { onDispose { voiceOut.shutdown() } }
    val ttsLang = com.ghostsensei.drive.ai.ui.VoiceOutput.langFor(Graph.prefs.uiLocale.collectAsState().value.tag, speechLang)
    var showReadingVoices by remember { mutableStateOf(false) }
    var showAiSettings by remember { mutableStateOf(false) }
    val readingVoice by com.ghostsensei.drive.ai.voice.OfflineVoicePack.choice.collectAsState()
    val readingPack by com.ghostsensei.drive.ai.voice.OfflineVoicePack.state.collectAsState()
    var noVoiceFor by remember { mutableStateOf<String?>(null) }
    var speakingId by remember { mutableStateOf<Long?>(null) }
    // v2.9.63: read-aloud was tapped but audio has not STARTED yet (first offline read-aloud loads the
    // 128 MB model and generates before a sound exists). The action row shows a preparing indicator so
    // the silent seconds read as "working", not "broken". Cleared by onStarted / done / error / stop.
    var preparingId by remember { mutableStateOf<Long?>(null) }

    // One-time hint tied to his own Read-aloud tap: the phone voice plays and he does not know
    // where the new voices are. A Toast, not a popup; shown once ever, and never when a natural
    // voice is already usable. Does not interrupt or change playback.
    val voiceHintPrefs = remember { context.getSharedPreferences("ghost_ai_hints", android.content.Context.MODE_PRIVATE) }
    fun maybeNaturalVoiceHint() {
        if (readingVoice.sid >= 0 || readingPack.ready) return
        if (voiceHintPrefs.getBoolean("natural_voices_hint_shown", false)) return
        voiceHintPrefs.edit().putBoolean("natural_voices_hint_shown", true).apply()
        Toast.makeText(context, tr("This is the phone's voice. For 10 natural voices, tap 'Reading voices' below.",
            "Ye phone ki awaaz hai. 10 natural voices ke liye neeche 'Reading voices' dabao.",
            "यह फ़ोन की आवाज़ है। 10 नैचुरल आवाज़ों के लिए नीचे 'Reading voices' दबाएँ।"), Toast.LENGTH_LONG).show()
    }

    fun startVoice(step: Int = 0) {
        if (step == 0) beforeVoice = input
        fun join(t: String) = (beforeVoice.trimEnd() + " " + t).trim()
        voiceOut.stop()
        fun systemScreen() {
            val ok = runCatching { voiceScreen.launch(voice.intent(speechLang, preferOffline = false)); true }.getOrDefault(false)
            if (!ok) Toast.makeText(context, tr("This phone has no voice typing", "Is phone mein voice typing nahi hai", "इस फ़ोन में वॉइस टाइपिंग नहीं है"), Toast.LENGTH_LONG).show()
        }
        if (step >= 2) { systemScreen(); return }
        val started = voice.start(speechLang, preferOffline = step == 0,
            onPartial = { input = join(it) },
            onFinal = { if (it.isNotBlank()) input = join(it) },
            onError = { code ->
                if (VoiceInput.retryable(code)) startVoice(step + 1)
                else VoiceInput.errorText(code) { en, hing, hi -> tr(en, hing, hi) }?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            })
        if (!started) startVoice(2)
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoice()
        else Toast.makeText(context, tr("Allow the microphone to speak to Ghost AI", "Bol ke poochhne ke liye mic allow karo", "बोलकर पूछने के लिए माइक की अनुमति दें"), Toast.LENGTH_LONG).show()
    }
    fun onMic() {
        if (voice.listening) { voice.stopListening(); return }
        val has = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (has) startVoice() else runCatching { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
    }
    fun openPick(r: AttachBus.PickRequest) {
        pending = r
        drivePicker = r.filter to (r.min - r.keep.size).coerceAtLeast(1)
    }
    val pickReq by AttachBus.pick.collectAsState()
    LaunchedEffect(pickReq) {
        val r = pickReq ?: return@LaunchedEffect
        AttachBus.pick.value = null
        if (r.sessionId == currentSession.value || currentSession.value == null) openPick(r)
    }
    LaunchedEffect(Unit) {
        AttachBus.open.collect { o ->
            o.item?.let { onOpenItem(DriveItem.File(it)) }
            o.uri?.let { u ->
                runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(u), o.mime ?: "*/*")
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }
    val openFromChat: (DriveItem) -> Unit = { d -> if (d is DriveItem.File) AiChat.noteOpened(currentSession.value, d.f); onOpenItem(d) }

    val downloaded by produceState(initialValue = emptySet<AiModel>(), model.ready, choice) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "ai_model")
                AiModel.entries.filter { File(dir, it.fileName).let { f -> f.exists() && f.length() == it.approxBytes } }.toSet()
            }.getOrDefault(emptySet())
        }
    }
    val ramGb = remember { runCatching { AiModel.ramGb(context) }.getOrDefault(0.0) }
    val onlineActive = onlineOn && onlineReadyAny
    val selected = if (onlineActive) ChatUiText.Choice.ONLINE else ChatUiText.Choice.valueOf(choice.name)
    val selModel = choice
    fun rowFor(c: ChatUiText.Choice): ModelRow {
        val m = if (c == ChatUiText.Choice.ONLINE) AiModel.SMART else AiModel.valueOf(c.name)
        val isCur = c != ChatUiText.Choice.ONLINE && m == choice
        val owned=modelStates[m] ?: AiModelState(modelId=m,totalBytes=m.approxBytes)
        val st = ChatUiText.status(lang, c, downloaded = if (isCur) model.ready else m in downloaded,
            downloading = c != ChatUiText.Choice.ONLINE && owned.downloading, done = owned.downloadedBytes,
            total = owned.totalBytes, error = owned.error, onlineKeySet = onlineReadyAny)
        return ModelRow(c, c.name.lowercase().replaceFirstChar { it.uppercase() }, ChatUiText.description(lang, c), st,
            if (c == ChatUiText.Choice.ONLINE) "" else ChatUiText.gb(m.approxBytes), c != ChatUiText.Choice.ONLINE || onlineReadyAny)
    }
    fun select(c: ChatUiText.Choice) {
        when (c) {
            ChatUiText.Choice.ONLINE -> if (onlineReadyAny) Graph.prefs.setOnline(true)
                else Toast.makeText(context, tr("Add a Ghost AI key or set up your own AI in Settings → Ghost AI", "Settings → Ghost AI mein key daalo ya apna AI set karo", "सेटिंग्स → Ghost AI में key डालें या अपना AI सेट करें"), Toast.LENGTH_LONG).show()
            else -> {
                val m = if (c == ChatUiText.Choice.ONLINE) AiModel.SMART else AiModel.valueOf(c.name)
                Graph.prefs.setOnline(false)
                if (choice != m) scope.launch { GhostAiEngine.switchModel(m); GhostAiEngine.checkModel(context) }
            }
        }
    }
    val needDownload = !model.ready && !onlineActive

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val sessions by AiChat.dao.sessions().collectAsState(initial = emptyList())
    val latestAnswers by AiChat.dao.latestAnswers().collectAsState(initial=emptyList())
    val seenPrefs=remember{context.getSharedPreferences("ai-answer-seen",0)}
    val seenAccount=com.ghostsensei.drive.data.Accounts.activeId(context)
    var seenRevision by remember{mutableStateOf(0)}
    val answerStatuses=latestAnswers.filter{it.status=="writing" || it.createdAt>=seenPrefs.getLong("enabled-at",Long.MAX_VALUE)}.mapNotNull{m->com.ghostsensei.drive.ai.ui.AnswerStatus.badge(m.status,m.id,seenPrefs.getLong("$seenAccount:${m.sessionId}",0))?.let{m.sessionId to it}}.toMap()
    @Suppress("UNUSED_EXPRESSION") seenRevision

    val list = rememberLazyListState()
    LaunchedEffect(messages.size, writing) {
        if (messages.isNotEmpty()) runCatching { list.scrollToItem(messages.lastIndex) }
    }

    val owner=androidx.lifecycle.compose.LocalLifecycleOwner.current
    val visibleLifecycle by owner.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(sessionId,messages,drawer.isOpen,seenAccount,visibleLifecycle,showAiSettings,showReadingVoices){
        androidx.compose.runtime.snapshotFlow{list.layoutInfo.visibleItemsInfo.map{it.key}.toSet() to owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)}.collect{(keys,resumed)->
            if(resumed && !drawer.isOpen && !showAiSettings && !showReadingVoices){
                val visible=messages.filter{!it.fromUser && it.status!="writing" && it.text.isNotBlank() && (it.id in keys || "msg:${it.id}" in keys)}.maxOfOrNull{it.id}
                if(visible!=null && sessionId!=null && visible>seenPrefs.getLong("$seenAccount:$sessionId",0)){seenPrefs.edit().putLong("$seenAccount:$sessionId",visible).apply();seenRevision++}
            }
        }
    }
    var askName by remember { mutableStateOf(Graph.prefs.userName.value.isBlank() && !Graph.prefs.plainBool("ai_name_asked")) }
    if (askName) com.ghostsensei.drive.ui.NamePromptDialog { Graph.prefs.setPlainBool("ai_name_asked", true); askName = false }

    // While the Reading voices dialog is open, back belongs to the dialog (it stops the preview
    // and closes only the dialog). Without this guard the sheet's handler could also fire and
    // close the whole Ghost AI sheet under the user's tap - reported on a real phone.
    BackHandler(enabled = !drawer.isOpen && !showReadingVoices && !showAiSettings) { voice.stop(); onDismiss() }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = drawer.isOpen,
            drawerContent = {
                ModalDrawerSheet(drawerContainerColor = ChatColors.Drawer, drawerContentColor = ChatColors.Text, modifier = Modifier.widthIn(max = 320.dp)) {
                    HistoryDrawer(
                        sessions = sessions, current = sessionId, answerStatuses=answerStatuses,
                        labels = DrawerLabels(
                            newChat = tr("New chat", "Nayi chat", "नई चैट"), search = tr("Search chats", "Chats dhoondho", "चैट खोजें"),
                            recent = tr("Recent", "Purani chats", "पिछली चैट"), rename = tr("Rename", "Naam badlo", "नाम बदलें"),
                            delete = tr("Delete", "Delete karo", "हटाएँ"), deleteQ = tr("Delete this chat?", "Ye chat delete karein?", "यह चैट हटाएँ?"),
                            empty = tr("No chats yet", "Abhi koi chat nahi", "अभी कोई चैट नहीं"), ok = "OK", cancel = tr("Cancel", "Rehne do", "रद्द करें"),
                        ),
                        onSettings = { scope.launch { drawer.close(); showAiSettings = true } },
                        onNew = { currentSession.value = null; scope.launch { drawer.close() } },
                        onPick = { currentSession.value = it; scope.launch { drawer.close() } },
                        onRename = { id, t -> scope.launch { AiChat.renameSession(id, t) } },
                        onDelete = { id -> scope.launch { AiChat.deleteSession(id); if (currentSession.value == id) currentSession.value = null } },
                    )
                }
            },
        ) {
            Box(Modifier.fillMaxSize().background(ChatColors.background)) {
                val kbBottom = com.ghostsensei.drive.ui.rememberChatImeBottom()
                val keyboardOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0 || kbBottom > 120.dp
                LaunchedEffect(kbBottom > 120.dp) { if (kbBottom > 120.dp && messages.isNotEmpty()) runCatching { list.scrollToItem(messages.lastIndex) } }
                Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = kbBottom)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, tr("Chats", "Chats", "चैट"), tint = ChatColors.Text) }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            ModelPill(ChatUiText.pillLabel(selected), ChatUiText.Choice.entries.filter{it!=ChatUiText.Choice.SMALL}.sortedBy { if(it==ChatUiText.Choice.ONLINE) Long.MAX_VALUE else AiModel.valueOf(it.name).approxBytes }.map { rowFor(it) }, selected) { select(it) }
                        }
                        IconButton(onClick = { currentSession.value = null }) { Icon(Icons.Outlined.AddComment, stringResource(R.string.ai_new_chat), tint = ChatColors.Text) }
                        val initial = ChatUiText.shortName(userName).take(1).uppercase()
                        var avatarMenu by remember { mutableStateOf(false) }
                        Box {
                            Box(Modifier.padding(end = 8.dp).size(32.dp).clip(CircleShape).background(Brand.accent).clickable { avatarMenu = true }, contentAlignment = Alignment.Center) {
                                if (initial.isNotEmpty()) Text(initial, color = Color.White, fontWeight = FontWeight.Bold)
                                else Text("👻", fontSize = 16.sp)
                            }
                            DropdownMenu(expanded = avatarMenu, onDismissRequest = { avatarMenu = false }) {
                                if (userName.isNotBlank()) DropdownMenuItem(text = { Text(userName, fontWeight = FontWeight.SemiBold) }, onClick = { avatarMenu = false }, enabled = false)
                                DropdownMenuItem(text = { Text(tr("Close Ghost AI", "Ghost AI band karo", "Ghost AI बंद करें")) }, leadingIcon = { Icon(Icons.Filled.Close, null) },
                                    onClick = { avatarMenu = false; voice.stop(); onDismiss() })
                            }
                        }
                    }
                    if (model.downloading && messages.isNotEmpty()) {
                        LinearProgressIndicator(progress = { if (model.totalBytes > 0) (model.downloadedBytes.toFloat() / model.totalBytes).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().height(2.dp))
                    }

                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (messages.isEmpty()) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                                Spacer(Modifier.height(24.dp))
                                EmptyState(
                                    greeting = ChatUiText.greeting(lang, userName), subtitle = ChatUiText.subtitle(lang),
                                    suggestions = ChatUiText.suggestions(lang), modifier = Modifier,
                                    card = {
                                        if (needDownload && !GhostAiEngine.onDeviceSupported) Text(
                                            GhostAiEngine.UNSUPPORTED_MSG,
                                            color = Color(0xFFFFD54F), fontSize = 13.sp, textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                                        )
                                        else if (needDownload && !GhostAiEngine.OFFLINE_DOWNLOAD_ENABLED) com.ghostsensei.drive.ai.ui.NoKeyCard()
                                        else if (needDownload) DownloadCard(
                                            title = ChatUiText.downloadTitle(lang, selected, selModel.approxBytes),
                                            wifi = ChatUiText.wifiNote(lang), slowNote = ChatUiText.slowNote(lang, selected, ramGb),
                                            downloading = model.downloading, done = model.downloadedBytes, total = model.totalBytes,
                                            error = model.error, progressText = "${formatBytes(model.downloadedBytes)} / ${formatBytes(model.totalBytes)} · ${ChatUiText.percent(model.downloadedBytes, model.totalBytes)}%",
                                            labels = Triple(tr("Download", "Download karo", "डाउनलोड करें"), tr("Pause", "Roko", "रोकें"), tr("Resume", "Fir shuru karo", "फिर शुरू करें")),
                                            onDownload = { runCatching { GhostAiEngine.startOrResumeDownload(context, Graph.prefs.currentModelUrl()) } },
                                            onPause = { runCatching { GhostAiEngine.pauseDownload() } },
                                        )
                                    },
                                    onPick = { send(it) },
                                )
                                Spacer(Modifier.height(24.dp))
                            }
                        } else {
                            val lastAi = messages.lastOrNull { !it.fromUser }?.id
                            LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                item { Spacer(Modifier.height(4.dp)) }
                                items(messages, key = { it.id }) { m ->
                                    ChatMessage(m, live[m.id], canRegenerate = m.id == lastAi && !writing, onOpenItem = openFromChat,
                                        speaking = speakingId == m.id, preparing = preparingId == m.id,
                                        onSpeak = { txt ->
                                            if (speakingId == m.id || preparingId == m.id) { voiceOut.stop(); speakingId = null; preparingId = null }
                                            else {
                                                voice.stop(); speakingId = m.id; preparingId = m.id
                                                voiceOut.speak(com.ghostsensei.drive.ui.Markdown.strip(txt), ttsLang,
                                                    onNoVoice = { speakingId = null; preparingId = null; noVoiceFor = ttsLang },
                                                    done = { if (speakingId == m.id) speakingId = null; if (preparingId == m.id) preparingId = null },
                                                    onStarted = { if (preparingId == m.id) preparingId = null })
                                                maybeNaturalVoiceHint()
                                            }
                                        },
                                        onAction = {
                                            val pr = AiChat.pickRequestOf(m)
                                            if (pr != null) openPick(pr)
                                            else scope.launch { runCatching { AiChat.runAction(context, m) { item -> openFromChat(DriveItem.File(item)) } } }
                                        },
                                        onQuick = { send(it) },
                                        onRegenerate = { scope.launch { runCatching { AiChat.regenerate(context, m, ctxNow(emptyList())) } } },
                                        onSwitchLight = {
                                            scope.launch { runCatching { AiChat.switchToLight(context) } }
                                            scope.launch { withContext(Dispatchers.IO) { runCatching { AiChat.dao.markActionDone(m.id, "✓ Light") } } }
                                        },
                                    )
                                }
                                item { Spacer(Modifier.height(12.dp)) }
                            }
                        }

                        // Anchored Ghost AI typing indicator overlay cleanly above the chat input bar so the keyboard never covers it
                        androidx.compose.animation.AnimatedVisibility(
                            visible = writing,
                            enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 6.dp).testTag("ghost_ai_typing_anchor"),
                        ) {
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(ChatColors.Pill.copy(alpha = 0.94f))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                GhostMark(18, pulsing = true)
                                Text(stringResource(R.string.ai_writing), color = ChatColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                TypingDots()
                            }
                        }
                    }

                    val videoTarget by produceState<ItemEntity?>(null, currentPlayingItem, attachments.size) {
                        value = currentPlayingItem?.takeIf { it.kind == "VIDEO" }
                            ?: attachments.firstOrNull { it.isDrive && it.isVideo }?.let { a -> withContext(Dispatchers.IO) { Graph.repo.dao.item(a.messageId) } }
                    }
                    var consentFor by remember { mutableStateOf<ItemEntity?>(null) }
                    fun runVideo(v: ItemEntity) {
                        val q = input.trim(); input = ""
                        attachments.removeAll { it.isDrive && it.messageId == v.messageId }
                        scope.launch {
                            val sid = sessionId ?: AiChat.newSession(v.name.take(40)).also { currentSession.value = it }
                            VideoAi.analyze(context, sid, v, q.ifBlank { null })
                        }
                    }
                    videoTarget?.let { v ->
                        androidx.compose.material3.AssistChip(
                            onClick = { if (v.messageId in VideoAi.allowed) runVideo(v) else consentFor = v },
                            label = { Text(tr("🎬 Analyse this video with AI", "🎬 Is video ko AI se samjho", "🎬 इस वीडियो को AI से समझें"), color = ChatColors.Text) },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                    consentFor?.let { v ->
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { consentFor = null },
                            title = { Text(tr("Send this video to AI?", "Ye video AI ko bhejein?", "यह वीडियो AI को भेजें?")) },
                            text = { Text(tr(
                                "\"${v.name}\" will be sent to the AI service of Ghost AI Online (with your own key) so it can watch it and describe it. Only this video, only now. You are responsible for what you send; AI answers can be wrong.",
                                "\"${v.name}\" Ghost AI Online ki AI service (aapki apni key se) ko bheji jayegi taaki wo dekh ke bata sake. Sirf ye video, sirf abhi. Jo bhejte ho uski zimmedari aapki; AI ke jawab galat ho sakte hain.",
                                "\"${v.name}\" Ghost AI Online की AI सेवा (आपकी अपनी key से) को भेजा जाएगा ताकि वह देखकर बता सके। सिर्फ़ यह वीडियो, सिर्फ़ अभी। जो भेजते हैं उसकी ज़िम्मेदारी आपकी; AI के जवाब गलत हो सकते हैं।",
                            )) },
                            confirmButton = { TextButton(onClick = { consentFor = null; VideoAi.allowed += v.messageId; runVideo(v) }) { Text(tr("Allow", "Allow karo", "अनुमति दें")) } },
                            dismissButton = { TextButton(onClick = { consentFor = null }) { Text(tr("Not now", "Abhi nahi", "अभी नहीं")) } },
                        )
                    }
                    AttachmentChips(attachments) { a -> attachments.remove(a) }
                    InputPill(
                        value = input, onValueChange = { input = it }, hint = ChatUiText.inputHint(lang, attachments.isNotEmpty()),
                        attachCount = attachments.size, writing = writing, listening = voice.listening, micLevel = voice.level,
                        onPlus = { showSource = true }, onCamera = { openCamera() }, onMic = { onMic() },
                        onSend = { voice.stop(); send(input) }, onStop = { runCatching { AiChat.stopGenerating() } },
                    )
                    val idx by ContentIndex.progress.collectAsState()
                    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { ContentIndex.refreshProgress(Graph.app, Graph.repo.dao.allItemsNow()); ContentIndex.schedule(Graph.app, kick = true) } } }
                    if (!keyboardOpen && idx.on && idx.total > 0 && idx.done < idx.total) Text(
                        tr("👁 Understanding photos on this phone: ${idx.done}/${idx.total}", "👁 Photo samjho: ${idx.done}/${idx.total} photo/video samjhe", "👁 फ़ोटो समझ रहा हूँ: ${idx.done}/${idx.total}"),
                        color = ChatColors.Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 2.dp))
                    if (!keyboardOpen) Text(tr("Ghost AI can make mistakes — check important things.", "Ghost AI galti kar sakta hai — zaroori baatein check kar lena.", "Ghost AI गलती कर सकता है — ज़रूरी बातें जाँच लें।"),
                        color = ChatColors.Muted.copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp))
                }
            }
        }
        if (showAiSettings) com.ghostsensei.drive.ai.ui.ChatSettingsPanel(
            onBack = { showAiSettings = false },
            onReadingVoices = { voiceOut.stop(); speakingId = null; preparingId = null; showReadingVoices = true })
        if (showReadingVoices) com.ghostsensei.drive.ai.voice.OfflineVoiceDialog(
            onDismiss = { showReadingVoices = false }, onVoiceChange = { voiceOut.stop(); speakingId = null; preparingId = null })
        noVoiceFor?.let { tag ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { noVoiceFor = null },
                text = { Text(voiceOut.error ?: tr("This phone has no reading voice for ${java.util.Locale.forLanguageTag(tag).displayLanguage}. Install one in the phone's text-to-speech settings.",
                    "Is phone mein ${java.util.Locale.forLanguageTag(tag).displayLanguage} ki padhne wali awaaz nahi hai. Phone ki text-to-speech settings mein install karo.",
                    "इस फ़ोन में ${java.util.Locale.forLanguageTag(tag).displayLanguage} की पढ़ने वाली आवाज़ नहीं है। फ़ोन की text-to-speech सेटिंग में इंस्टॉल करें।")) },
                confirmButton = { TextButton(onClick = { noVoiceFor = null; showReadingVoices = true }) { Text("Reading voices") } },
                dismissButton = { TextButton(onClick = { noVoiceFor = null }) { Text("OK") } },
            )
        }
        if (showSource) AttachSourceSheet(
            uploadToo = uploadToo, onUploadToo = { uploadToo = it },
            onDrive = { showSource = false; pending = null; drivePicker = PickFilter.ANY to 1 },
            onPhoneMedia = { showSource = false; pending = null; openPhoneMedia(PickFilter.MEDIA) },
            onPhoneFiles = { showSource = false; pending = null; openPhoneFiles(PickFilter.ANY) },
            onDismiss = { showSource = false },
        )
        drivePicker?.let { (filter, min) ->
            DrivePickerDialog(
                filter = filter, min = min, title = pending?.command,
                onDismiss = { drivePicker = null; pending = null },
                onPhone = {
                    drivePicker = null
                    if (filter == PickFilter.ANY) openPhoneFiles(filter) else openPhoneMedia(filter)
                },
                onPicked = { items -> drivePicker = null; onPicked(items.map { AiChat.attachmentOf(it) }) },
            )
        }
}

private fun timeFmt() = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())

@Composable
private fun ChatMessage(
    m: AiMessageEntity, liveText: String?, canRegenerate: Boolean,
    onOpenItem: (DriveItem) -> Unit, onAction: () -> Unit, onQuick: (String) -> Unit, onRegenerate: () -> Unit, onSwitchLight: () -> Unit,
    speaking: Boolean = false, preparing: Boolean = false, onSpeak: ((String) -> Unit)? = null,
) {
    val mine = m.fromUser
    val streaming = m.status == "writing"
    val text = if (streaming) liveText ?: m.text else m.text
    val scope = rememberCoroutineScope()
    val ctxLocal = LocalContext.current
    fun openKey(k: String) {
        scope.launch {
            val d = withContext(Dispatchers.IO) { runCatching { resolveKey(k) }.getOrNull() }
            if (d != null) onOpenItem(d)
        }
    }
    var menu by remember { mutableStateOf(false) }
    var reported by remember { mutableStateOf(false) }
    val action = remember(m.action) { AiChat.decodeAction(m.action) }

    if (mine) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            val att = action?.takeIf { it.type == "attach" }?.attachments.orEmpty()
            if (att.isNotEmpty()) Row(Modifier.padding(bottom = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                att.forEach { a ->
                    AttachThumb(a, Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)).clickable { if (a.isDrive) openKey(a.key) })
                }
            }
            if (text.isNotBlank()) Box {
                Surface(
                    color = ChatColors.UserBubble,
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 6.dp, bottomStart = 22.dp, bottomEnd = 22.dp),
                    modifier = Modifier.widthIn(max = 300.dp).pointerInput(m.id) { detectTapGestures(onLongPress = { menu = true }) },
                ) {
                    Text(text, color = ChatColors.Text, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(tr("Copy", "Copy karo", "कॉपी करें")) }, onClick = { menu = false; copyText(ctxLocal, text) })
                }
            }
        }
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        GhostMark(26, pulsing = streaming)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).animateContentSize()) {
            Box(Modifier.pointerInput(m.id) { detectTapGestures(onLongPress = { menu = true }) }) {
                when {
                    text.isBlank() && streaming -> com.ghostsensei.drive.ai.ui.TypingDots()
                    m.status == "error" -> Text(text, color = MaterialTheme.colorScheme.error, fontSize = 15.sp)
                    else -> MarkdownBody(text, streaming, ChatColors.Text) { openKey(it) }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(tr("Copy", "Copy karo", "कॉपी करें")) }, onClick = { menu = false; copyText(ctxLocal, ChatMarkdown.plain(text) { Markdown.strip(it) }) })
                    DropdownMenuItem(text = { Text(if (reported) tr("Reported ✓", "Report ho gaya ✓", "रिपोर्ट हुआ ✓") else tr("Report this reply", "Is jawab ko report karo", "इस जवाब की रिपोर्ट करें")) }, onClick = {
                        menu = false
                        if (!reported) { AiReports.add(m); reported = true }
                    })
                }
            }

            val res = action?.takeIf { it.type == "result" }?.attachments.orEmpty()
            if (res.isNotEmpty()) {
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    res.forEach { a ->
                        AttachThumb(a, Modifier.size(200.dp).clip(RoundedCornerShape(16.dp)).clickable {
                            if (a.isDrive) openKey(a.key)
                            else runCatching {
                                ctxLocal.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW)
                                    .setDataAndType(android.net.Uri.parse(a.uri), a.mime ?: "image/*")
                                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        })
                    }
                }
            }
            val inline = remember(text) { Markdown.linkKeys(text).toSet() }
            val items by produceState(initialValue = emptyList<DriveItem>(), m.itemKeys, inline) {
                value = withContext(Dispatchers.IO) { runCatching { m.itemKeys.split(",").filter { it.isNotBlank() && it !in inline }.mapNotNull { k -> resolveKey(k) } }.getOrDefault(emptyList()) }
            }
            items.forEach { d ->
                Row(
                    Modifier.padding(top = 6.dp).widthIn(max = 340.dp).clip(RoundedCornerShape(14.dp))
                        .background(ChatColors.Pill).clickable { onOpenItem(d) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (d is DriveItem.File && (d.f.kind == "IMAGE" || d.f.kind == "VIDEO")) com.ghostsensei.drive.ui.ItemThumb(d.f, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), iconSize = 18.dp)
                    else Icon(if (d is DriveItem.Folder) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile, null, tint = ChatColors.Link, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ChatColors.Text, fontSize = 14.sp)
                        if (d is DriveItem.File) Text(formatBytes(d.f.size) + (if (d.f.duration > 0) " · " + (d.f.duration / 60).toString() + ":" + (d.f.duration % 60).toString().padStart(2, '0') else ""),
                            color = ChatColors.Muted, fontSize = 12.sp)
                    }
                }
            }
            if (action != null && !m.actionDone && action.type == AiPlan.TYPE) {
                val planScope = rememberCoroutineScope()
                var busy by remember(m.id) { mutableStateOf(false) }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { if (!busy) { busy = true; onAction() } }, enabled = !busy) {
                        Icon(Icons.Filled.Check, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text(tr("Confirm", "Haan, karo", "हाँ, करो"))
                    }
                    OutlinedButton(onClick = { if (!busy) { busy = true; planScope.launch { runCatching { AiChat.cancelPlan(m) } } } }, enabled = !busy) {
                        Text(tr("Cancel", "Cancel", "रद्द करें"))
                    }
                }
            }
            if (action != null && !m.actionDone && (action.type == "trash" || action.type == "play" || action.type == "pick")) {
                Button(onClick = onAction, modifier = Modifier.padding(top = 8.dp)) {
                    if (action.type == "pick") { Icon(Icons.Filled.AttachFile, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
                    Text(when (action.type) { "trash" -> stringResource(R.string.ai_confirm); "pick" -> tr("Pick file", "File chuno", "फ़ाइल चुनें"); else -> "▶ Open" })
                }
            }
            if (action != null && !m.actionDone && action.type == "switch_light") {
                Button(onClick = onSwitchLight, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Filled.Bolt, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text(tr("Use Light", "Light pe chalao", "Light पर चलाएँ"))
                }
            }
            if (action != null && action.type == "query" && (action.b ?: 1.0) > (action.a ?: 0.0) + 1) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val more = stringResource(R.string.ai_more)
                    val all = stringResource(R.string.ai_show_all)
                    AssistChip(onClick = { onQuick(more) }, label = { Text(more) }, colors = AssistChipDefaults.assistChipColors(labelColor = ChatColors.Text))
                    AssistChip(onClick = { onQuick(all) }, label = { Text(all) }, colors = AssistChipDefaults.assistChipColors(labelColor = ChatColors.Text))
                }
            }
            if (!streaming && text.isNotBlank() && m.status != "error") {
                AnswerActions(
                    reported = reported, canRegenerate = canRegenerate,
                    labels = listOf(tr("Copy", "Copy", "कॉपी"), tr("Share", "Share", "शेयर"), tr("Report", "Report", "रिपोर्ट"), tr("Regenerate", "Dobara likho", "फिर से लिखें")),
                    onCopy = { copyText(ctxLocal, ChatMarkdown.plain(text) { Markdown.strip(it) }) },
                    onShare = { shareText(ctxLocal, ChatMarkdown.plain(text) { Markdown.strip(it) }, "Ghost AI") },
                    onReport = {
                        if (!reported) { AiReports.add(m); reported = true }
                        Toast.makeText(ctxLocal, tr("Reported — thanks, it stays on this phone", "Report ho gaya — shukriya, ye phone pe hi rehta hai", "रिपोर्ट हो गया — धन्यवाद, यह फ़ोन पर ही रहता है"), Toast.LENGTH_SHORT).show()
                    },
                    onRegenerate = onRegenerate,
                    speaking = speaking, preparing = preparing, onSpeak = onSpeak?.let { f -> { f(ChatMarkdown.plain(text) { Markdown.strip(it) }) } },
                    speakLabel = if (preparing) tr("Preparing audio · Cancel", "Awaaz taiyaar ho rahi · Roko", "आवाज़ तैयार हो रही · रद्द करें") else if (speaking) tr("Stop reading", "Padhna roko", "पढ़ना रोकें") else tr("Read aloud", "Bol ke sunao", "बोलकर सुनाएँ"),
                )
            } else if (m.status == "error" && canRegenerate) {
                AnswerActions(reported = reported, canRegenerate = true, labels = listOf("Copy", "Share", "Report", tr("Try again", "Fir try karo", "फिर कोशिश करें")),
                    onCopy = { copyText(ctxLocal, text) }, onShare = { shareText(ctxLocal, text, "Ghost AI") },
                    onReport = { if (!reported) { AiReports.add(m); reported = true } }, onRegenerate = onRegenerate)
            }
            val result = m.meta.takeIf { it.startsWith("✓") }
            if (!streaming) Text(listOfNotNull(result, timeFmt().format(java.util.Date(m.createdAt))).joinToString("  ·  "),
                color = ChatColors.Muted.copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

private suspend fun resolveKey(k: String): DriveItem? = when {
    k.startsWith("m:") -> k.removePrefix("m:").toLongOrNull()?.let { Graph.repo.dao.item(it) }?.let { DriveItem.File(it) }
    k.startsWith("f:") -> Graph.repo.dao.allFolders().firstOrNull { it.id == k.removePrefix("f:") }?.let { DriveItem.Folder(it) }
    else -> null
}

/** Reading-voices entry label: shows the current voice, install progress, and — while the pack is
 *  not installed — invites the one-time install instead of a bare "Phone TTS" (pure, tested). */
internal fun readingVoiceEntryLabel(sid: Int, voiceName: String?, ready: Boolean, busy: Boolean, pick: (String, String, String) -> String): String = when {
    sid >= 0 && voiceName != null -> "Machine-generated voice · $voiceName"
    busy -> pick("Reading voices · installing…", "Reading voices · install ho rahi hai…", "Reading voices · इंस्टॉल हो रही है…")
    ready -> pick("Reading voices · Phone TTS · 10 voices installed", "Reading voices · Phone TTS · 10 voices installed hain", "Reading voices · Phone TTS · 10 आवाज़ें इंस्टॉल हैं")
    else -> pick("Reading voices · Phone TTS · get 10 natural voices", "Reading voices · Phone TTS · 10 natural voices lo", "Reading voices · Phone TTS · 10 नैचुरल आवाज़ें लें")
}
