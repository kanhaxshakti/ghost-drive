package com.ghostsensei.drive.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ghostsensei.drive.BuildConfig
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.AiReports
import com.ghostsensei.drive.ai.OnlineAi
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.launch

/** v2.6 Settings pieces: name, Ghost AI Online, About (Cloud Ghost) + Terms/Privacy, tamper screen. */

@Composable
fun NameSetting() {
    val name by Graph.prefs.userName.collectAsState()
    var draft by remember(name) { mutableStateOf(name) }
    Text(tr("Your name", "Aapka naam", "आपका नाम"), style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(draft, { draft = it.take(40) }, singleLine = true, modifier = Modifier.weight(1f),
            placeholder = { Text(tr("Name", "Naam", "नाम")) })
        if (draft.trim() != name) { Spacer(Modifier.width(8.dp)); OutlinedButton(onClick = { Graph.prefs.setUserName(draft) }) { Text(tr("Save", "Save", "सेव")) } }
    }
}

@Composable
fun OnlineAiSetting() {
    val key by Graph.prefs.onlineKey.collectAsState()
    val on by Graph.prefs.online.collectAsState()
    var draft by remember(key) { mutableStateOf(key) }
    var show by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Text("Ghost AI Online", style = MaterialTheme.typography.titleSmall)
    Text(tr(
        "Online sends chat and selected photos/frames to your key's AI service. Off: on-device only.",
        "On: chat aur chune hue photo/frames AI service ko jayenge. Off: sirf phone par.",
        "चालू: चैट और चुनी फ़ोटो/फ़्रेम AI सेवा को जाएँगे। बंद: केवल फ़ोन पर।"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(
        draft, { draft = com.ghostsensei.drive.ai.GhostKey.clean(it); test = null }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        label = { Text(tr("Ghost AI key", "Ghost AI key", "Ghost AI key")) },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null) } },
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (draft != key) OutlinedButton(onClick = { Graph.prefs.setOnlineKey(draft); if (draft.isNotBlank()) Graph.prefs.setOnline(true) }) { Text(tr("Save", "Save", "सेव")) }
        if (key.isNotBlank()) OutlinedButton(onClick = { test = "…"; scope.launch { test = OnlineAi.test(); if (test?.startsWith("✅") == true) Graph.prefs.setOnline(true) } }) { Text(tr("Test", "Test karo", "टेस्ट")) }
        Spacer(Modifier.weight(1f))
        Text(if (on && key.isNotBlank()) tr("On", "On", "चालू") else tr("Off", "Off", "बंद"), style = MaterialTheme.typography.labelLarge)
        Switch(checked = on && key.isNotBlank(), enabled = key.isNotBlank(), onCheckedChange = { Graph.prefs.setOnline(it) })
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.TextButton(onClick = {
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(com.ghostsensei.drive.ai.GhostKey.helpUrl(com.ghostsensei.drive.ai.GhostKey.Kind.GOOGLE))).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }) { Text(tr("Get a free key", "Free key lo", "फ़्री key लें")) }
    // v2.9.12: one status line only (Test result, else a key-shape warning) — 2.9.11 showed the same warning twice
    com.ghostsensei.drive.ai.GhostKey.settingsStatus(draft, test)?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("✅") || it == "…") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    }
    // v2.9.63: user's OWN OpenAI-compatible endpoint — his 19:35 request ("kisi bhi AI tool ka API").
    // Honest scope: TEXT-ONLY chat-completions over HTTPS. Images/video still go to Gemini only;
    // an endpoint that is not OpenAI-compatible chat streaming will not work and Test says so.
    Spacer(Modifier.height(14.dp))
    val customProvider by Graph.prefs.aiProvider.collectAsState()
    val customEndpoint by Graph.prefs.customAiEndpoint.collectAsState()
    val customModel by Graph.prefs.customAiModel.collectAsState()
    val customKey by Graph.prefs.customAiKey.collectAsState()
    var ep by remember { mutableStateOf<String?>(null) }
    var md by remember { mutableStateOf<String?>(null) }
    var ky by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    Text(tr("Your own AI (OpenAI-compatible)", "Apna khud ka AI (OpenAI-compatible)", "अपना खुद का AI (OpenAI-compatible)"), fontWeight = FontWeight.Bold, fontSize = 13.sp)
    Spacer(Modifier.height(2.dp))
    Text(tr("Text only — photos and videos go to Ghost AI (Gemini) when its key is set, otherwise they are not sent. The endpoint must speak OpenAI chat-completions with streaming; other APIs will not work.",
        "Sirf text — photo aur video Ghost AI (Gemini) ko jaate hain jab uski key set ho, warna nahin bheje jaate. Endpoint ko OpenAI chat-completions (streaming ke saath) bolna aana chahiye; doosri APIs kaam nahin karengi.",
        "सिर्फ़ text — फ़ोटो और वीडियो Ghost AI (Gemini) को जाते हैं जब उसकी key set हो, वरना नहीं भेजे जाते। Endpoint को OpenAI chat-completions (streaming के साथ) बोलना आना चाहिए; दूसरी APIs काम नहीं करेंगी।"),
        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(value = ep ?: customEndpoint, onValueChange = { ep = it; testResult = null },
        label = { Text(tr("Endpoint URL (…/chat/completions)", "Endpoint URL (…/chat/completions)", "Endpoint URL (…/chat/completions)")) },
        placeholder = { Text("https://api.openai.com/v1/chat/completions", fontSize = 12.sp) },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(value = md ?: customModel, onValueChange = { md = it; testResult = null },
        label = { Text(tr("Model name", "Model ka naam", "Model का नाम")) },
        placeholder = { Text("gpt-4o-mini / llama-3.3-70b-versatile / …", fontSize = 12.sp) },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(value = ky ?: customKey, onValueChange = { ky = it; testResult = null },
        label = { Text(tr("API key", "API key", "API key")) },
        visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            Graph.prefs.setCustomAiEndpoint((ep ?: customEndpoint).trim())
            Graph.prefs.setCustomAiModel((md ?: customModel).trim())
            Graph.prefs.setCustomAiKey((ky ?: customKey).trim())
            ep = null; md = null; ky = null; testResult = null
            Toast.makeText(ctx, tr("Saved", "Save ho gaya", "सेव हो गया"), Toast.LENGTH_SHORT).show()
        }, enabled = listOfNotNull(ep, md, ky).isNotEmpty()) { Text(tr("Save", "Save", "सेव"), fontSize = 12.sp) }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = {
            Graph.prefs.setCustomAiEndpoint((ep ?: customEndpoint).trim())
            Graph.prefs.setCustomAiModel((md ?: customModel).trim())
            Graph.prefs.setCustomAiKey((ky ?: customKey).trim())
            scope.launch { testing = true; testResult = com.ghostsensei.drive.ai.OnlineCustom.test(); testing = false }
        }, enabled = !testing && (ep ?: customEndpoint).isNotBlank() && (md ?: customModel).isNotBlank() && (ky ?: customKey).isNotBlank()) {
            if (testing) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            else Text(tr("Test", "Test", "टेस्ट"), fontSize = 12.sp)
        }
    }
    testResult?.let { Spacer(Modifier.height(4.dp)); Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        val customReady = customEndpoint.isNotBlank() && customModel.isNotBlank() && customKey.isNotBlank()
        Text(tr("Use this AI for answers", "Jawab ke liye ye AI use karo", "जवाब के लिए यह AI इस्तेमाल करें"), fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = customProvider == "custom",
            onCheckedChange = { on2 -> Graph.prefs.setAiProvider(if (on2) "custom" else "google"); if (on2) Graph.prefs.setOnline(true) },
            enabled = customReady)
    }
    if (customProvider == "custom") {
        Text(tr("Your endpoint is answering text questions now. Turn the switch off to go back to Ghost AI.", "Ab text sawalon ke jawab aapka endpoint de raha hai. Ghost AI par wapas jaane ke liye switch band karo.", "अब text सवालों के जवाब आपका endpoint दे रहा है। Ghost AI पर वापस जाने के लिए switch बंद करें।"),
            fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun AboutRow(onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("About Ghost Drive", "Ghost Drive ke baare mein", "Ghost Drive के बारे में"), fontWeight = FontWeight.SemiBold)
                Text(tr("Terms · Privacy · Version", "Terms · Privacy · Version", "शर्तें · गोपनीयता · वर्शन"), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Filled.ChevronRight, null)
        }
    }
}

private fun asset(name: String): String = runCatching { Graph.app.assets.open("legal/$name").bufferedReader().use { it.readText() } }.getOrDefault("")

@Composable
fun AboutScreen(onBack: () -> Unit) {
    var doc by remember { mutableStateOf<Pair<String, String>?>(null) }
    val ctx = LocalContext.current
    var reports by remember { mutableStateOf(AiReports.all().size) }
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = com.ghostsensei.drive.ui.rememberKeyboardSafeBottom())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                    Text(tr("About", "About", "परिचय"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Brand.Violet, Brand.Electric))), contentAlignment = Alignment.Center) {
                        Text("G", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Ghost Drive", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("by Cloud Ghost", style = MaterialTheme.typography.titleMedium, color = Brand.Gold, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Version " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = { doc = tr("Terms of Service", "Terms of Service", "सेवा की शर्तें") to asset("app_terms.md") }, modifier = Modifier.fillMaxWidth()) { Text(tr("Terms of Service", "Terms of Service", "सेवा की शर्तें")) }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { doc = tr("Privacy Policy", "Privacy Policy", "गोपनीयता नीति") to asset("app_privacy.md") }, modifier = Modifier.fillMaxWidth()) { Text(tr("Privacy Policy", "Privacy Policy", "गोपनीयता नीति")) }
                    Spacer(Modifier.height(20.dp))
                    Text(tr("Ghost AI replies you reported: $reports (kept only on this phone)", "Report kiye gaye Ghost AI jawab: $reports (sirf is phone pe)", "रिपोर्ट किए गए जवाब: $reports (सिर्फ़ इस फ़ोन पर)"),
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    if (reports > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            val txt = AiReports.all().joinToString("\n\n---\n\n") { "Q: ${it.question}\nA: ${it.answer}\n(${it.meta})" }
                            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Ghost AI reports", txt))
                            Toast.makeText(ctx, tr("Copied", "Copy ho gaya", "कॉपी हुआ"), Toast.LENGTH_SHORT).show()
                        }) { Text(tr("Copy", "Copy", "कॉपी")) }
                        TextButton(onClick = { AiReports.clear(); reports = 0 }) { Text(tr("Clear", "Hatao", "हटाएँ")) }
                    }
                    Spacer(Modifier.height(16.dp))
                    CreditFooter()
                }
            }
        }
    }
    doc?.let { (title, body) ->
        Dialog(onDismissRequest = { doc = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = com.ghostsensei.drive.ui.rememberKeyboardSafeBottom())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { doc = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Text(Markdown.render(body.ifBlank { tr("Document not found.", "Document nahi mila.", "दस्तावेज़ नहीं मिला।") }),
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp))
                }
            }
        }
    }
}

/** Shown instead of the app when the APK isn't signed with the official key. Data is not touched. */
@Composable
fun TamperScreen(onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("⚠️", fontSize = 48.sp)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.tamper_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.tamper_body), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onClose) { Text(stringResource(R.string.tamper_close)) }
            Spacer(Modifier.height(16.dp))
            Text("Ghost Drive by Cloud Ghost", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** First time Ghost AI opens: ask the name once (skippable). */
@Composable
fun NamePromptDialog(onDone: () -> Unit) {
    var draft by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(tr("What should Ghost AI call you?", "Ghost AI aapko kis naam se bulaye?", "Ghost AI आपको किस नाम से बुलाए?")) },
        text = { OutlinedTextField(draft, { draft = it.take(40) }, singleLine = true, placeholder = { Text(tr("Your name", "Aapka naam", "आपका नाम")) }) },
        confirmButton = { TextButton(onClick = { if (draft.isNotBlank()) Graph.prefs.setUserName(draft); onDone() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDone) { Text(tr("Skip", "Baad mein", "बाद में")) } },
    )
}
