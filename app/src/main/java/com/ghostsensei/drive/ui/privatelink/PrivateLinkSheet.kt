package com.ghostsensei.drive.ui.privatelink

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.td.PrivateLinks
import com.ghostsensei.drive.td.PrivateLinks.Err
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun errText(e: Throwable): String = when ((e as? PrivateLinks.PrivateLinkException)?.err) {
    Err.NOT_CONFIGURED -> tr("Private links aren't set up yet", "Private link abhi setup nahi hua", "प्राइवेट लिंक अभी सेटअप नहीं हुआ")
    Err.NOT_READY -> tr("Telegram is still connecting, try again in a moment", "Telegram abhi connect ho raha hai, thodi der mein try karo", "Telegram अभी कनेक्ट हो रहा है, थोड़ी देर में कोशिश करें")
    Err.UPLOADING -> tr("This file is still uploading", "Ye file abhi upload ho rahi hai", "यह फ़ाइल अभी अपलोड हो रही है")
    Err.BOT_NOT_FOUND -> tr("The share bot can't be reached right now", "Share bot abhi nahi mil raha", "शेयर बॉट अभी नहीं मिल रहा")
    Err.NO_REPLY -> tr("The share bot didn't answer, try again in a minute", "Share bot ne jawab nahi diya, ek minute baad try karo", "शेयर बॉट ने जवाब नहीं दिया, एक मिनट बाद कोशिश करें")
    Err.BAD_USERNAME -> tr("Enter valid Telegram @usernames (comma separated, max 10)", "Sahi Telegram @username daalo (comma se alag, max 10)", "सही Telegram @username डालें (कॉमा से अलग, अधिकतम 10)")
    Err.BAD_PIN -> tr("PIN must be 4–6 digits", "PIN 4–6 digits ka hona chahiye", "PIN 4–6 अंकों का होना चाहिए")
    Err.WEB_SIZE -> tr("Browser link only works for files up to 20 MB (and not view-only)", "Browser link sirf 20 MB tak ki file ka banta hai (view-only nahi)", "ब्राउज़र लिंक सिर्फ़ 20 MB तक की फ़ाइल का बनता है (view-only नहीं)")
    Err.RATE -> tr("Too many links this hour, try later", "Is ghante bahut links ban gaye, baad mein try karo", "इस घंटे बहुत लिंक बन गए, बाद में कोशिश करें")
    Err.SEND_FAILED, null -> tr("Couldn't make the link: ", "Link nahi bana: ", "लिंक नहीं बना: ") + (e.message ?: "")
}

private fun copy(ctx: android.content.Context, url: String) {
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Share link", url))
    Toast.makeText(ctx, tr("Link copied", "Link copy ho gaya", "लिंक कॉपी हुआ"), Toast.LENGTH_SHORT).show()
}

private fun share(ctx: android.content.Context, name: String, url: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$name\n$url")
    runCatching { ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun describe(l: PrivateLinks.Link): String {
    val who = when (l.mode) {
        PrivateLinks.Mode.PUBLIC -> tr("🌐 public: anyone with the link", "🌐 public: link wala koi bhi", "🌐 पब्लिक: लिंक वाला कोई भी")
        PrivateLinks.Mode.USER -> tr("🔒 only ", "🔒 sirf ", "🔒 सिर्फ़ ") + l.username.split(',').filter { it.isNotBlank() }.joinToString(", ") { "@$it" }
        PrivateLinks.Mode.PIN -> tr("🔑 PIN needed", "🔑 PIN se khulega", "🔑 PIN से खुलेगा")
        PrivateLinks.Mode.ONCE -> tr("🔒 one person (first to open)", "🔒 sirf ek insaan (jo pehle khole)", "🔒 सिर्फ़ एक व्यक्ति (जो पहले खोले)")
    }
    val exp = when {
        l.revoked -> tr("turned off", "band", "बंद")
        l.expires == 0L -> tr("no expiry", "kabhi expire nahi", "कभी समाप्त नहीं")
        l.expired() -> tr("expired", "expire ho gaya", "समाप्त")
        else -> tr("until ", "", "") + SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(l.expires * 1000)) + tr("", " tak", " तक")
    }
    val view = if (l.protect) tr(" · view only", " · sirf dekh sake", " · सिर्फ़ देख सकें") else ""
    return "$who · $exp$view"
}

private fun webLine(l: PrivateLinks.Link): String = when {
    l.webUrl.isBlank() -> ""
    l.webExpires == 0L -> tr("Browser link (no Telegram needed)", "Browser link (Telegram ki zarurat nahi)", "ब्राउज़र लिंक (Telegram की ज़रूरत नहीं)")
    l.webExpires < System.currentTimeMillis() / 1000 -> tr("Browser link expired", "Browser link expire ho gaya", "ब्राउज़र लिंक समाप्त")
    else -> tr("Browser link, works until ", "Browser link, chalega ", "ब्राउज़र लिंक, चलेगा ") +
        SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(l.webExpires * 1000)) + tr("", " tak", " तक")
}

@Composable
private fun Chip(selected: Boolean, label: String, onClick: () -> Unit) =
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })

/** ⋮ → Share link: Public / Private (one-time or chosen @usernames) / PIN, optional browser link ≤20 MB. Default = Private. */
@Composable
fun PrivateLinkSheet(item: ItemEntity, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val partCount by androidx.compose.runtime.produceState(0, item.messageId) {
        value = runCatching { com.ghostsensei.drive.Graph.repo.splitParts(item.messageId).size }.getOrDefault(0)
    }
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(PrivateLinks.Mode.ONCE) }
    var user by remember { mutableStateOf("") }
    var privKind by remember { mutableStateOf(PrivateLinks.Mode.ONCE) }   // Private = one-time or chosen @usernames
    var pin by remember { mutableStateOf("") }
    var webOn by remember { mutableStateOf(false) }
    var webTtl by remember { mutableStateOf(PrivateLinks.Web.H24) }
    var expiry by remember { mutableStateOf(PrivateLinks.Expiry.H24) }
    var protect by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var made by remember { mutableStateOf<PrivateLinks.Link?>(null) }
    var showList by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp + com.ghostsensei.drive.ui.rememberImeFallbackBottom()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Link, null, tint = Brand.Violet)
                Spacer(Modifier.width(10.dp))
                Text(tr("Share link", "Link share", "लिंक शेयर"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)

            val done = made
            if (done != null) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(done.url, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Brand.Electric)
                        Spacer(Modifier.height(4.dp))
                        Text(describe(done), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { copy(ctx, done.url) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Copy", "Copy", "कॉपी"))
                    }
                    Button(onClick = { share(ctx, done.fileName, done.url) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Share", "Share", "शेयर"))
                    }
                }
                Text(when (done.mode) {
                        PrivateLinks.Mode.PUBLIC -> tr("Opens in the Telegram app. Anyone with this link gets the file.", "Link Telegram app mein khulega. Jiske paas link hai, use file mil jayegi.", "लिंक Telegram ऐप में खुलेगा। जिसके पास लिंक है, उसे फ़ाइल मिलेगी।")
                        PrivateLinks.Mode.PIN -> tr("Opens in the Telegram app. The bot asks for the PIN; 5 wrong tries block that person. Send the PIN separately.", "Link Telegram app mein khulega. Bot PIN maangega; 5 galat try pe wo banda block. PIN alag se batana.", "लिंक Telegram ऐप में खुलेगा। बॉट PIN माँगेगा; 5 गलत कोशिश पर वह व्यक्ति ब्लॉक। PIN अलग से बताएँ।")
                        else -> tr("Opens in the Telegram app. Only the person it's for gets the file; everyone else is refused.", "Link Telegram app mein khulega. File sirf usi ko milegi jiske liye hai, baaki sab ko mana.", "लिंक Telegram ऐप में खुलेगा। फ़ाइल सिर्फ़ उसी को मिलेगी जिसके लिए है।")
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (done.webUrl.isNotBlank()) {
                    HorizontalDivider()
                    Text("🌍 " + webLine(done), style = MaterialTheme.typography.labelLarge)
                    Text(done.webUrl, style = MaterialTheme.typography.bodySmall, color = Brand.Electric, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { copy(ctx, done.webUrl) }, modifier = Modifier.weight(1f)) { Text(tr("Copy browser link", "Browser link copy", "ब्राउज़र लिंक कॉपी")) }
                        OutlinedButton(onClick = { share(ctx, done.fileName, done.webUrl) }, modifier = Modifier.weight(1f)) { Text(tr("Share", "Share", "शेयर")) }
                    }
                    Text(if (done.mode == PrivateLinks.Mode.PUBLIC) tr("Opens in any browser, like Chrome. Anyone with it can download.", "Chrome jaise kisi bhi browser mein khulega. Jiske paas link, wo download kar lega.", "Chrome जैसे किसी भी ब्राउज़र में खुलेगा। जिसके पास लिंक है, वह डाउनलोड कर लेगा।")
                         else tr("Opens in any browser. Anyone who has this browser link can download until it expires" + (if (done.mode == PrivateLinks.Mode.PIN) " (PIN still needed)." else "."),
                                 "Kisi bhi browser mein khulega. Expire hone tak jiske paas ye browser link hai wo download kar sakta hai" + (if (done.mode == PrivateLinks.Mode.PIN) " (PIN phir bhi lagega)." else "."),
                                 "किसी भी ब्राउज़र में खुलेगा। समाप्त होने तक जिसके पास यह ब्राउज़र लिंक है वह डाउनलोड कर सकता है" + (if (done.mode == PrivateLinks.Mode.PIN) " (PIN फिर भी लगेगा)।" else "।")),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Text(tr("Who can open it", "Kaun khol sakta hai", "कौन खोल सकता है"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(mode == PrivateLinks.Mode.ONCE || mode == PrivateLinks.Mode.USER, tr("🔒 Private", "🔒 Private", "🔒 प्राइवेट")) { mode = privKind }
                    Chip(mode == PrivateLinks.Mode.PUBLIC, tr("🌐 Public", "🌐 Public", "🌐 पब्लिक")) { mode = PrivateLinks.Mode.PUBLIC }
                    Chip(mode == PrivateLinks.Mode.PIN, tr("🔑 PIN", "🔑 PIN", "🔑 PIN")) { mode = PrivateLinks.Mode.PIN }
                }
                when (mode) {
                    PrivateLinks.Mode.ONCE, PrivateLinks.Mode.USER -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip(mode == PrivateLinks.Mode.USER, tr("Chosen @usernames", "Chune hue @username", "चुने हुए @username")) { privKind = PrivateLinks.Mode.USER; mode = privKind }
                            Chip(mode == PrivateLinks.Mode.ONCE, tr("One-time", "Ek baar wala", "एक बार वाला")) { privKind = PrivateLinks.Mode.ONCE; mode = privKind }
                        }
                        if (mode == PrivateLinks.Mode.ONCE) {
                            Text(tr("The first person who opens it gets the file. After that, nobody else can.",
                                    "Jo pehle kholega usi ko file milegi, uske baad kisi aur ko nahi.",
                                    "जो पहले खोलेगा उसी को फ़ाइल मिलेगी, उसके बाद किसी और को नहीं।"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            OutlinedTextField(value = user, onValueChange = { user = it.take(400) }, singleLine = false, maxLines = 3,
                                label = { Text(tr("Telegram @usernames", "Telegram @username", "Telegram @username")) },
                                placeholder = { Text("@rahul, @priya") },
                                supportingText = { Text(tr("Comma separated, up to 10. Only they can open it.", "Comma se alag, max 10. Sirf yahi khol payenge.", "कॉमा से अलग, अधिकतम 10। सिर्फ़ यही खोल पाएँगे।")) },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth())
                        }
                    }
                    PrivateLinks.Mode.PUBLIC -> Text(tr("Anyone who has the link can get the file.", "Jiske paas link hai, wo file le sakta hai.", "जिसके पास लिंक है, वह फ़ाइल ले सकता है।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PrivateLinks.Mode.PIN -> OutlinedTextField(value = pin, onValueChange = { v -> pin = v.filter { it.isDigit() }.take(6) }, singleLine = true,
                        label = { Text(tr("PIN (4–6 digits)", "PIN (4–6 digits)", "PIN (4–6 अंक)")) },
                        supportingText = { Text(tr("The bot asks for it. 5 wrong tries block that person. Only a salted hash is stored, never the PIN.",
                            "Bot ye PIN maangega. 5 galat try pe wo banda block. PIN save nahi hota, sirf uska hash.",
                            "बॉट यह PIN माँगेगा। 5 गलत कोशिश पर वह व्यक्ति ब्लॉक। PIN सेव नहीं होता, सिर्फ़ उसका hash।")) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth())
                }
                Text(tr("Link works for", "Link kab tak chalega", "लिंक कब तक चलेगा"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(expiry == PrivateLinks.Expiry.H24, tr("24 hours", "24 ghante", "24 घंटे")) { expiry = PrivateLinks.Expiry.H24 }
                    Chip(expiry == PrivateLinks.Expiry.D7, tr("7 days", "7 din", "7 दिन")) { expiry = PrivateLinks.Expiry.D7 }
                    Chip(expiry == PrivateLinks.Expiry.NEVER, tr("Always", "Hamesha", "हमेशा")) { expiry = PrivateLinks.Expiry.NEVER }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("View only", "Sirf dekh sake", "सिर्फ़ देख सकें"), style = MaterialTheme.typography.bodyLarge)
                        Text(tr("They can't save or forward it", "Save / forward nahi kar payenge", "सेव / फ़ॉरवर्ड नहीं कर पाएँगे"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = protect, onCheckedChange = { protect = it })
                }
                val webOk = PrivateLinks.webAllowed(item.size, protect)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Browser link (up to 20 MB)", "Browser link (sirf 20 MB tak)", "ब्राउज़र लिंक (सिर्फ़ 20 MB तक)"), style = MaterialTheme.typography.bodyLarge,
                            color = if (webOk) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(when {
                                item.size > PrivateLinks.WEB_MAX -> tr("This file is over 20 MB, so only the Telegram link works (up to 2 GB).", "Ye file 20 MB se badi hai, isliye sirf Telegram link (2 GB tak).", "यह फ़ाइल 20 MB से बड़ी है, इसलिए सिर्फ़ Telegram लिंक (2 GB तक)।")
                                protect -> tr("Not with View only.", "View only ke saath nahi.", "View only के साथ नहीं।")
                                else -> tr("Opens in Chrome, no Telegram needed.", "Chrome mein khulega, Telegram ki zarurat nahi.", "Chrome में खुलेगा, Telegram की ज़रूरत नहीं।")
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = webOn && webOk, enabled = webOk, onCheckedChange = { webOn = it })
                }
                if (webOn && webOk && mode != PrivateLinks.Mode.PUBLIC) {
                    Text(tr("Browser link expires in", "Browser link kitni der chalega", "ब्राउज़र लिंक कितनी देर चलेगा"), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Chip(webTtl == PrivateLinks.Web.H1, tr("1 hour", "1 ghanta", "1 घंटा")) { webTtl = PrivateLinks.Web.H1 }
                        Chip(webTtl == PrivateLinks.Web.H24, tr("24 hours", "24 ghante", "24 घंटे")) { webTtl = PrivateLinks.Web.H24 }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                Button(
                    enabled = !busy && when (mode) {
                        PrivateLinks.Mode.USER -> PrivateLinks.cleanUsernames(user) != null
                        PrivateLinks.Mode.PIN -> PrivateLinks.validPin(pin)
                        else -> true
                    },
                    onClick = {
                        busy = true; error = null
                        scope.launch {
                            try { made = PrivateLinks.create(item, PrivateLinks.Options(mode, user, expiry, protect, pin,
                                if (webOn && PrivateLinks.webAllowed(item.size, protect)) webTtl else PrivateLinks.Web.OFF)) }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) { error = errText(e) }
                            finally { busy = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(tr("Create link", "Link banao", "लिंक बनाएँ"), fontWeight = FontWeight.SemiBold)
                }
                Text(if (partCount > 1) tr("This file is stored in $partCount parts: the link sends all of them, with a note. In Ghost Drive they open as one file.",
                        "Ye file $partCount parts mein hai: link saare parts bhejega (note ke saath). Ghost Drive mein ek file ki tarah khulegi.",
                        "यह फ़ाइल $partCount हिस्सों में है: लिंक सारे हिस्से भेजेगा (नोट के साथ)। Ghost Drive में एक फ़ाइल की तरह खुलेगी।")
                    else tr("No re-upload: Telegram reuses the file you already have. Max 2 GB per file (bigger files are sent in parts).",
                        "Dobara upload nahi hota: Telegram wahi file use karta hai. 2 GB se badi file parts mein jaati hai.",
                        "दोबारा अपलोड नहीं होता: Telegram वही फ़ाइल इस्तेमाल करता है। 2 GB से बड़ी फ़ाइल हिस्सों में जाती है।"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            TextButton(onClick = { showList = true }) { Text(tr("My share links", "Mere share links", "मेरे शेयर लिंक")) }
        }
    }
    if (showList) PrivateLinksListSheet(onDismiss = { showList = false })
}

/** The links made on this phone, with "Turn off". Also opened from Settings → Privacy. */
@Composable
fun PrivateLinksListSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    remember { PrivateLinks.load() }
    val links by PrivateLinks.links.collectAsState()
    var working by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(tr("My share links", "Mere share links", "मेरे शेयर लिंक"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(tr("Saved on this phone only.", "Sirf is phone mein save.", "सिर्फ़ इस फ़ोन में सेव।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            if (links.isEmpty()) Text(tr("No links yet. Use ⋮ → Share link on any file.", "Abhi koi link nahi. Kisi bhi file pe ⋮ → Link share.", "अभी कोई लिंक नहीं। किसी भी फ़ाइल पर ⋮ → लिंक शेयर।"),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 18.dp))
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                items(links, key = { it.code }) { l ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(l.fileName.ifBlank { "file" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(describe(l), style = MaterialTheme.typography.bodySmall,
                            color = if (l.active) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (l.active) {
                                TextButton(onClick = { copy(ctx, l.url) }) { Text(tr("Copy", "Copy", "कॉपी")) }
                                if (l.webUrl.isNotBlank() && (l.webExpires == 0L || l.webExpires > System.currentTimeMillis() / 1000))
                                    TextButton(onClick = { copy(ctx, l.webUrl) }) { Text(tr("Browser link", "Browser link", "ब्राउज़र लिंक")) }
                                OutlinedButton(enabled = working == null, onClick = {
                                    working = l.code
                                    scope.launch {
                                        try {
                                            PrivateLinks.revoke(l)
                                            Toast.makeText(ctx, tr("Link turned off", "Link band ho gaya", "लिंक बंद हुआ"), Toast.LENGTH_SHORT).show()
                                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                        catch (e: Exception) { Toast.makeText(ctx, errText(e), Toast.LENGTH_LONG).show() }
                                        finally { working = null }
                                    }
                                }) {
                                    if (working == l.code) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    else Text(tr("Turn off", "Band karo", "बंद करें"))
                                }
                            } else {
                                TextButton(onClick = { PrivateLinks.forget(l.code) }) { Text(tr("Remove from list", "List se hatao", "सूची से हटाएँ")) }
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
