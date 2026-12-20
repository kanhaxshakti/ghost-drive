package com.ghostsensei.drive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.core.FolderVideoBatch as B
import com.ghostsensei.drive.data.FolderEntity
import kotlinx.coroutines.launch

/** UI state is separate from live loading, allowing neutral rendered tests with no TDLib calls. */
@Composable
fun FolderBatchReview(
    accountLabel: String, folderName: String, videos: List<B.Video>, chats: List<TgChat>,
    selectedVideos: Set<Long>, selectedChats: Set<Long>, includeSubfolders: Boolean,
    review: Boolean, busy: Boolean, status: String?,
    onVideo: (Long) -> Unit, onChat: (Long) -> Unit, onSubfolders: (Boolean) -> Unit,
    onReview: () -> Unit, onSend: () -> Unit, onBack: () -> Unit, onClose: () -> Unit, onCancel: () -> Unit,
    avatarRepo: com.ghostsensei.drive.data.DriveRepository? = null,
) {
    val chosen = videos.filter { it.id in selectedVideos }
    val targets = chats.filter { it.id in selectedChats }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text(tr("Forward folder media","Folder ke photo/video bhejo","फ़ोल्डर के फ़ोटो/वीडियो भेजें")) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max=440.dp).verticalScroll(rememberScrollState())) {
            Text(tr("From: $accountLabel","Bhejne wala: $accountLabel","भेजने वाला: $accountLabel"))
            Text(tr("Folder: $folderName","Folder: $folderName","फ़ोल्डर: $folderName"))
            Text(tr("Photos/videos: ${chosen.size} | Messages/chat: ${chosen.sumOf { it.messageIds.size }} | Chats: ${targets.size}","Photos/videos: ${chosen.size} | Har chat: ${chosen.sumOf { it.messageIds.size }} messages | Chats: ${targets.size}","वीडियो: ${chosen.size} | प्रति चैट: ${chosen.sumOf { it.messageIds.size }} संदेश | चैट: ${targets.size}"))
            if (chosen.any { it.messageIds.size > 1 }) Text(tr("Some videos are split into parts. Each chat receives every part as a separate message, not extra videos.","Kuch videos parts mein hain. Har chat ko sab parts alag messages mein milenge, extra videos nahi.","कुछ वीडियो भागों में हैं। हर चैट को सभी भाग अलग संदेशों में मिलेंगे, अतिरिक्त वीडियो नहीं।"))
            if (status != null) { Spacer(Modifier.height(8.dp)); Text(status) }
            if (!busy && status == null) {
                Row { Checkbox(includeSubfolders, onSubfolders); Text(tr("Include subfolders","Andar ke folders bhi","अंदर के फ़ोल्डर भी"), Modifier.padding(top=12.dp)) }
                Text(tr("Select photos and videos","Photo/video chuno","फ़ोटो/वीडियो चुनें"))
                videos.forEach { v -> Row { Checkbox(v.id in selectedVideos, { onVideo(v.id) }); Text(v.name, Modifier.padding(top=10.dp)) } }
                Text(tr("Select recipients","Kisko bhejna hai chuno","प्राप्तकर्ता चुनें"))
                chats.forEach { c -> RecipientRow(c, avatarRepo, selected = c.id in selectedChats, onClick = { onChat(c.id) }) }
            } else {
                Text(tr("Selection is ready. Verify recipients below, then forward once.", "Selection ready hai. Neeche recipients dekhkar ek baar bhejo.", "चयन तैयार है। नीचे प्राप्तकर्ता जाँचकर एक बार भेजें।"))
                Spacer(Modifier.height(8.dp)); Text(tr("Recipients:","Inko bhejna hai:","प्राप्तकर्ता:"))
                targets.forEach { RecipientRow(it, avatarRepo) }
                Spacer(Modifier.height(8.dp))
                Text(tr("Files are sent separately. Stop prevents later sends, not messages already submitted. Unknown outcomes are never retried automatically.","Files alag messages mein jayengi. Stop se agle messages rukenge, bheje hue wapas nahi honge. Anjaan status par apne-aap dobara nahi bhejenge.","फ़ाइलें अलग संदेशों में जाएँगी। रोकने से अगले संदेश रुकेंगे, भेजे हुए वापस नहीं होंगे। अज्ञात स्थिति पर अपने आप दोबारा नहीं भेजेंगे।"))
            }
        }
    }, confirmButton = {
        when {
            busy -> TextButton(onClick=onCancel) { Text(tr("Stop after current message","Is message ke baad roko","इस संदेश के बाद रोकें")) }
            status != null -> TextButton(onClick=onClose) { Text(tr("Close","Band karo","बंद करें")) }
            review -> TextButton(onClick=onSend) { Text(tr("Forward media (${chosen.size}) to chats (${targets.size})","${chosen.size} videos, ${targets.size} chats mein bhejo","${chosen.size} वीडियो, ${targets.size} चैट में भेजें")) }
            else -> TextButton(enabled=chosen.isNotEmpty() && targets.isNotEmpty(),onClick=onSend) { Text(tr("Send ${chosen.size} to ${targets.size} chats", "${chosen.size} files, ${targets.size} chats mein bhejo", "${chosen.size} फ़ाइलें, ${targets.size} चैट में भेजें")) }
        }
    }, dismissButton = { if (!busy && status == null) TextButton(onClick=if(review) onBack else onClose) { Text(if(review) tr("Back","Wapas","वापस") else tr("Cancel","Cancel","रद्द करें")) } })
}

@Composable
fun FolderBatchDialog(folder: FolderEntity, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val capturedRepo = remember { Graph.repo }
    val session = remember { runCatching { FolderBatchSession(capturedRepo) } }
    var videos by remember { mutableStateOf<List<B.Video>>(emptyList()) }
    var chats by remember { mutableStateOf<List<TgChat>>(emptyList()) }
    var selectedVideos by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedChats by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var subfolders by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var stop by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var approved by remember { mutableStateOf<B.Plan?>(null) }
    LaunchedEffect(subfolders) {
        loading=true
        val loaded=runCatching { val s=session.getOrThrow(); s.videos(folder.id,subfolders) to s.chats() }
        loaded.onSuccess { (v,c) -> videos=v; chats=c; selectedVideos=v.map {it.id}.toSet(); selectedChats=emptySet(); status=null }
            .onFailure { status="Could not prepare: ${it.message}" }
        loading=false
    }
    val s=session.getOrNull()
    FolderBatchReview(
        avatarRepo=capturedRepo,
        accountLabel=s?.account?.let { "Telegram ${it.userId} / ${it.localId}" } ?: tr("Not connected","Connected nahi","जुड़ा नहीं है"),
        folderName=folder.name,videos=videos,chats=chats,selectedVideos=selectedVideos,selectedChats=selectedChats,
        includeSubfolders=subfolders,review=review,busy=busy,status=if(loading) tr("Loading videos and chats. Nothing has been sent.","Videos aur chats aa rahe hain. Kuch nahi bheja.","वीडियो और चैट आ रहे हैं। कुछ नहीं भेजा।") else status,
        onVideo={ selectedVideos=if(it in selectedVideos) selectedVideos-it else selectedVideos+it },
        onChat={ selectedChats=if(it in selectedChats) selectedChats-it else selectedChats+it },onSubfolders={subfolders=it},
        onReview={
            if(s!=null) runCatching { B.prepare(s.account,folder.name,videos.filter {it.id in selectedVideos},chats.filter {it.id in selectedChats}.map {B.Target(it.id,it.title)}) }
                .onSuccess {approved=it;review=true}.onFailure {status="Selection needs review: ${it.message}"}
        },onSend={
            val plan = if (s == null) null else runCatching {
                B.prepare(s.account, folder.name, videos.filter { it.id in selectedVideos }, chats.filter { it.id in selectedChats }.map { B.Target(it.id, it.title) })
            }.onFailure { status = "Selection needs review: ${it.message}" }.getOrNull()
            if(!busy && s!=null && plan!=null) { busy=true;stop=false;scope.launch {
                try {
                    s.revalidate(plan)
                    val result=B.execute(plan,s::active,{stop},s::send) { n,total -> status=tr("Telegram confirmed $n of $total messages","Telegram ne $total mein se $n messages confirm kiye","Telegram ने $total में से $n संदेश स्वीकार किए") }
                    val heading=when(result.stop) {
                        B.Stop.COMPLETE -> tr("Finished","Poora hua","पूरा हुआ")
                        B.Stop.CANCELLED -> tr("Stopped","Rok diya","रोक दिया")
                        B.Stop.ACCOUNT_CHANGED -> tr("Account changed, stopped","Account badla, rok diya","खाता बदला, रोक दिया")
                        B.Stop.FAILED -> tr("Telegram reported a failure","Telegram ne fail bataya","Telegram ने विफलता बताई")
                        B.Stop.UNKNOWN -> tr("Last message outcome is unknown","Aakhri message ka status pata nahi","अंतिम संदेश की स्थिति अज्ञात है")
                    }
                    status=heading + "\n" + plan.targets.joinToString("\n") { target ->
                        val count=result.confirmed.count {it.target.id==target.id}
                        tr("${target.label}: $count messages confirmed","${target.label}: $count messages confirm","${target.label}: $count संदेश स्वीकार")
                    } + "\n" + tr("${result.notAttempted} messages not attempted.","${result.notAttempted} messages bhejne ki koshish nahi hui.","${result.notAttempted} संदेश भेजने का प्रयास नहीं हुआ।") +
                        (result.unresolved?.let { tr(" Last message: ${it.video.name} to ${it.target.label}. Do not blindly resend."," Aakhri message: ${it.video.name}, ${it.target.label} ko. Bina jaanche dobara mat bhejo."," अंतिम संदेश: ${it.video.name}, ${it.target.label} को। बिना जाँचे दोबारा न भेजें।") } ?: "")
                } catch(e: Exception) { status="Stopped before forwarding: ${e.message}" }
                finally {busy=false}
            } }
        },onBack={review=false;approved=null},onClose=onDismiss,onCancel={stop=true;status=tr("Stopping. A submitted message may still arrive.","Rok rahe hain. Bheja hua message abhi bhi pahunch sakta hai.","रोक रहे हैं। भेजा हुआ संदेश अभी भी पहुँच सकता है।")}
    )
}
