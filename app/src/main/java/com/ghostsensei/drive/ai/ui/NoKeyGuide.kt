package com.ghostsensei.drive.ai.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr

/** v2.9.9: friendly "how to get your free key" guide + paste field, shown in Ghost AI when no key is set. */
object NoKeyGuide {
    const val KEY_URL = "https://aistudio.google.com/apikey"
    /** A Ghost AI key: "AIza" + ~35 characters, or the new format "AQ." + ~50 characters with dots/dashes/underscores (v2.9.12). */
    fun looksLikeKey(s: String): Boolean = s.trim().let {
        (it.length in 30..60 && it.startsWith("AIza") && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' }) ||
            (it.startsWith("AQ.") && it.none { c -> c.isWhitespace() } && com.ghostsensei.drive.ai.GhostKey.looksComplete(it))
    }
}

@Composable
fun NoKeyCard(onSaved: () -> Unit = {}) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var key by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    Surface(color = ChatColors.Pill, shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).border(1.dp, ChatColors.PillBorder, RoundedCornerShape(20.dp))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Turn on Ghost AI (free, 1 minute)", "Ghost AI on karo (free, 1 minute)", "Ghost AI चालू करें (फ़्री, 1 मिनट)"), color = ChatColors.Text, fontWeight = FontWeight.SemiBold)
            Step(1, tr("Open the key page (button below) and sign in with your Google account.", "Neeche button se key page kholo, apne Google account se sign in karo.", "नीचे बटन से key पेज खोलें, अपने Google अकाउंट से साइन इन करें।"))
            Step(2, tr("Tap \"Create API key\" and copy it.", "\"Create API key\" dabao aur copy karo.", "\"Create API key\" दबाएँ और कॉपी करें।"))
            Step(3, tr("Come back and paste it here, then Save.", "Wapas aao, yahan paste karo, phir Save.", "वापस आएँ, यहाँ पेस्ट करें, फिर Save।"))
            OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(NoKeyGuide.KEY_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Get free key", "Free key lo", "फ़्री key लें"))
            }
            OutlinedTextField(
                value = key, onValueChange = { key = it.trim(); err = null }, singleLine = true,
                label = { Text(tr("Paste your key", "Key paste karo", "Key पेस्ट करें")) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                trailingIcon = { IconButton(onClick = { key = clip.getText()?.text?.trim().orEmpty(); err = null }) { Icon(Icons.Filled.ContentPaste, tr("Paste", "Paste", "पेस्ट")) } },
                isError = err != null, supportingText = { err?.let { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(enabled = key.isNotBlank(), onClick = {
                if (!NoKeyGuide.looksLikeKey(key)) { err = tr("That doesn't look like a Ghost AI key (it starts with AIza… or AQ.).", "Ye Ghost AI key jaisi nahi lagti (AIza… ya AQ. se shuru hoti hai).", "यह Ghost AI key जैसी नहीं लगती (AIza… या AQ. से शुरू होती है)।"); return@Button }
                Graph.prefs.setOnlineKey(key); Graph.prefs.setOnline(true); key = ""; onSaved()
            }, modifier = Modifier.fillMaxWidth()) { Text(tr("Save & turn on", "Save karke on karo", "सेव करके चालू करें")) }
            Text(tr("Your key stays encrypted on this phone. Chats then go to Google's AI under its terms.", "Key sirf is phone pe encrypted rehti hai. Phir chat Google ke AI ko jaati hai, uski terms ke saath.", "Key सिर्फ़ इस फ़ोन पर एन्क्रिप्टेड रहती है। फिर चैट Google के AI को जाती है, उसकी शर्तों के साथ।"),
                color = ChatColors.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Surface(shape = CircleShape, color = ChatColors.Link.copy(alpha = 0.2f), modifier = Modifier.size(22.dp)) {
            Text("$n", color = ChatColors.Link, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = ChatColors.Text, fontSize = 13.sp)
    }
}
