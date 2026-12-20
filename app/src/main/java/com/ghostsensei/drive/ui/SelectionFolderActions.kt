package com.ghostsensei.drive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr

/** Both actions are visible words, not two indistinguishable folder-arrow icons. */
@Composable
fun SelectionFolderActions(canRemove: Boolean, onMove: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick=onMove,modifier=Modifier.weight(1f).testTag("selection_move_folder")) {
            Icon(Icons.AutoMirrored.Filled.DriveFileMove,null,modifier=Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp));Text(tr("Move to folder","Folder mein move","फ़ोल्डर में मूव"))
        }
        if(canRemove) OutlinedButton(onClick=onRemove,modifier=Modifier.weight(1f).testTag("selection_remove_folder")) {
            Icon(Icons.Filled.ArrowUpward,null,modifier=Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp));Text(tr("Take out of folder","Folder se bahar","फ़ोल्डर से बाहर"))
        }
    }
}

/** Opening and first review never mutate. Final confirm is separate and can be rejected by the caller. */
@Composable
fun RemoveFromFolderReview(names: List<String>, destinationValid: () -> Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    var finalStep by remember(names) { mutableStateOf(false) }
    var changed by remember(names) { mutableStateOf(false) }
    var submitted by remember(names) { mutableStateOf(false) }
    AlertDialog(
        modifier=Modifier.testTag("remove_folder_review"),
        onDismissRequest=onDismiss,
        title={Text(if(finalStep) tr("Confirm move to My Drive","My Drive mein bhejein?","My Drive में भेजें?") else tr("Take ${names.size} file(s) out of folder?","${names.size} file folder se bahar?","${names.size} फ़ाइल फ़ोल्डर से बाहर?"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(tr("Only the folder placement changes. Files move to My Drive. Nothing is deleted from Ghost Drive or Telegram.","Sirf folder ki jagah badlegi. Files My Drive mein jayengi. Ghost Drive ya Telegram se kuch delete nahi hoga.","सिर्फ़ फ़ोल्डर की जगह बदलेगी। फ़ाइलें My Drive में जाएँगी। Ghost Drive या Telegram से कुछ डिलीट नहीं होगा।"))
            names.take(3).forEach { Text(it,maxLines=2) }
            if(names.size>3)Text(tr("And ${names.size-3} more","Aur ${names.size-3}","और ${names.size-3}"))
            if(changed)Text(tr("Account changed. Close and select the files again.","Account badla. Band karke files dobara chuno.","अकाउंट बदला। बंद करके फ़ाइलें फिर चुनें।"),color=MaterialTheme.colorScheme.error)
        }},
        confirmButton={TextButton(enabled=names.isNotEmpty() && !changed && !submitted,onClick={
            if(!destinationValid())changed=true
            else if(!finalStep)finalStep=true
            else { submitted=true;onConfirm() }
        },modifier=Modifier.testTag(if(finalStep)"remove_folder_final" else "remove_folder_next")) {
            Text(if(finalStep)tr("Move ${names.size} to My Drive","${names.size} My Drive mein bhejo","${names.size} My Drive में भेजें") else tr("Review again","Dobara dekho","फिर देखें"))
        }},
        dismissButton={TextButton(onClick=onDismiss,modifier=Modifier.testTag("remove_folder_cancel")){Text(tr("Cancel","Cancel","रद्द करें"))}}
    )
}
