package com.ghostsensei.drive.ghostball

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.tr
import kotlinx.coroutines.delay

/**
 * v2.9.19 Ghost Ball card at the very top of Settings (Kanha 2:30 PM): ON/OFF (default OFF) + one line + "?" help.
 * Turning ON asks for "Display over other apps" first (explained), then once for battery / autostart so it keeps running.
 */
@Composable
fun GhostBallSettingsCard() {
    val ctx = LocalContext.current
    val prefs = remember { GhostBallPrefs(ctx) }
    val running by GhostBallState.running.collectAsState()
    // v2.9.21: Ghost Ball needs Android 14+; older phones see the switch disabled with the reason, nothing is started
    val supported = remember { GbSupport.supported(Build.VERSION.SDK_INT) }
    var on by remember { mutableStateOf(supported && prefs.enabled && Settings.canDrawOverlays(ctx)) }
    var askOverlay by rememberSaveable { mutableStateOf(false) }
    var waitingOverlay by rememberSaveable { mutableStateOf(false) }
    var askKeepAlive by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    var resumes by remember { mutableIntStateOf(0) }

    // the service stopped by itself (Off on the wheel, permission removed) → the switch shows OFF
    LaunchedEffect(running) { if (!running && !prefs.enabled) on = false; if (running) on = true }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // back from the system "Display over other apps" page: start if granted, else leave OFF
    LaunchedEffect(resumes) {
        if (!waitingOverlay) return@LaunchedEffect
        var granted = Settings.canDrawOverlays(ctx)
        if (!granted) { delay(600); granted = Settings.canDrawOverlays(ctx) }   // Android 8 reports late
        waitingOverlay = false
        if (granted) { enable(ctx, prefs); on = true; if (!prefs.keepAliveAsked) askKeepAlive = true } else on = false
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF8B5CF6).copy(alpha = if (on) 0.7f else 0.25f), RoundedCornerShape(20.dp)),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CleanGhostBallSettingsBadge()
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Ghost Ball", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        tr("Ghost Player's filters and adjust on any app, from a line at the screen edge",
                            "Kisi bhi app pe Ghost Player ke filter aur adjust, screen ke kinare ki line se",
                            "किसी भी ऐप पर Ghost Player के फ़िल्टर और एडजस्ट, स्क्रीन के किनारे की लाइन से"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { help = !help }) { Icon(Icons.AutoMirrored.Filled.HelpOutline, tr("Help", "Help", "मदद")) }
                Switch(checked = on && supported, enabled = supported, onCheckedChange = { want ->
                    if (want && !supported) return@Switch
                    if (want) {
                        if (Settings.canDrawOverlays(ctx)) { enable(ctx, prefs); on = true; if (!prefs.keepAliveAsked) askKeepAlive = true }
                        else askOverlay = true
                    } else { GhostBallService.stop(ctx); on = false }
                })
            }
            if (!supported) {
                Spacer(Modifier.padding(top = 6.dp))
                Text(
                    tr("Ghost Ball needs Android 14 or newer", "Ghost Ball ke liye Android 14 ya usse naya chahiye", "Ghost Ball के लिए Android 14 या उससे नया चाहिए"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
            if (help) {
                Spacer(Modifier.padding(top = 8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { helpLines().forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) } }
            }
        }
    }

    if (askOverlay) AlertDialog(
        onDismissRequest = { askOverlay = false },
        title = { Text(tr("Allow \"Display over other apps\"", "\"Display over other apps\" allow karo", "\"Display over other apps\" की अनुमति दें")) },
        text = { Text(tr(
            "Ghost Ball shows a thin line at the edge of your screen and the effect layer on top of other apps. Android needs the \"Display over other apps\" permission for that. On the next screen, turn it on for Ghost Drive and come back.",
            "Ghost Ball screen ke kinare ek patli line aur doosre apps ke upar effect layer dikhata hai. Iske liye Android ko \"Display over other apps\" permission chahiye. Agli screen pe Ghost Drive ke liye ise ON karo aur wapas aao.",
            "Ghost Ball स्क्रीन के किनारे एक पतली लाइन और दूसरे ऐप्स के ऊपर इफ़ेक्ट की परत दिखाता है। इसके लिए Android को \"Display over other apps\" अनुमति चाहिए। अगली स्क्रीन पर Ghost Drive के लिए इसे चालू करें और वापस आएँ।")) },
        confirmButton = { TextButton(onClick = {
            askOverlay = false
            waitingOverlay = true
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { waitingOverlay = false }
        }) { Text(tr("Open settings", "Settings kholo", "सेटिंग्स खोलें")) } },
        dismissButton = { TextButton(onClick = { askOverlay = false }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )

    if (askKeepAlive) AlertDialog(
        onDismissRequest = { askKeepAlive = false; prefs.keepAliveAsked = true },
        title = { Text(tr("Keep Ghost Ball running", "Ghost Ball chalta rahe", "Ghost Ball चलता रहे")) },
        text = { Text(tr(
            "So that Ghost Ball keeps running when Ghost Drive is closed, allow it to run in the background (no battery restriction). On Xiaomi, Oppo, Vivo, Realme and some other phones, also turn on \"Autostart\" for Ghost Drive.",
            "Ghost Drive band hone pe bhi Ghost Ball chalta rahe, iske liye background mein chalne do (battery restriction hatao). Xiaomi, Oppo, Vivo, Realme jaise phones pe Ghost Drive ke liye \"Autostart\" bhi ON karo.",
            "Ghost Drive बंद होने पर भी Ghost Ball चलता रहे, इसके लिए इसे बैकग्राउंड में चलने दें (बैटरी पाबंदी हटाएँ)। Xiaomi, Oppo, Vivo, Realme जैसे फ़ोन पर Ghost Drive के लिए \"Autostart\" भी चालू करें।")) },
        confirmButton = { TextButton(onClick = { askKeepAlive = false; prefs.keepAliveAsked = true; requestBattery(ctx) }) { Text(tr("Allow", "Allow karo", "अनुमति दें")) } },
        dismissButton = {
            Row {
                if (hasAutostartPage()) TextButton(onClick = { askKeepAlive = false; prefs.keepAliveAsked = true; openAutostart(ctx) }) { Text(tr("Autostart", "Autostart", "ऑटोस्टार्ट")) }
                TextButton(onClick = { askKeepAlive = false; prefs.keepAliveAsked = true }) { Text(tr("Not now", "Abhi nahi", "अभी नहीं")) }
            }
        },
    )
}

private fun enable(ctx: Context, prefs: GhostBallPrefs) {
    prefs.enabled = true
    if (!GhostBallService.start(ctx)) prefs.enabled = Settings.canDrawOverlays(ctx)
}

@Composable
private fun helpLines(): List<String> = listOf(
    tr("Tap or swipe the thin line at the screen edge: the ghost and the wheel come out. Drag the line up or down; long-press it to move it to the other side.",
        "Screen ke kinare ki patli line pe tap ya swipe karo: ghost aur wheel bahar aayenge. Line ko upar-neeche kheencho; long-press karke doosri side le jao.",
        "स्क्रीन के किनारे की पतली लाइन पर टैप या स्वाइप करें: घोस्ट और व्हील बाहर आएँगे। लाइन को ऊपर-नीचे खींचें; लंबा दबाकर दूसरी तरफ़ ले जाएँ।"),
    tr("The wheel has Ghost Player's own Filter and Adjust. Tap the ghost to go back. Hold a value to go to max.",
        "Wheel mein Ghost Player ke apne Filter aur Adjust hain. Wapas jaane ke liye ghost pe tap karo. Value ko hold karo to max.",
        "व्हील में Ghost Player के अपने Filter और Adjust हैं। वापस जाने के लिए घोस्ट पर टैप करें। वैल्यू को होल्ड करें तो मैक्स।"),
    tr("Copy layer (Android 14 and newer): Android asks to share the screen. Choose \"A single app\" and the app you want; the effect is drawn on a live copy of it. \"Entire screen\" can't work (the copy would copy itself) and is stopped.",
        "Copy layer (Android 14 aur naya): Android screen share poochhega. \"A single app\" chuno aur apna app; effect us app ki live copy pe lagega. \"Entire screen\" nahi chal sakta (copy khud ki copy banayegi), isliye band ho jata hai.",
        "कॉपी लेयर (Android 14 और नया): Android स्क्रीन शेयर पूछेगा। \"A single app\" चुनें और अपना ऐप; इफ़ेक्ट उस ऐप की लाइव कॉपी पर लगेगा। \"Entire screen\" नहीं चल सकता (कॉपी खुद की कॉपी बनाएगी), इसलिए बंद हो जाता है।"),
    tr("Android lets touches reach the app only through a layer that is at most 80% solid, so the copy is a little softer than in Ghost Player and can trail slightly while scrolling.",
        "Android touch ko app tak tabhi jaane deta hai jab layer 80% se zyada solid na ho, isliye copy Ghost Player se thodi halki hai aur scroll karte waqt thoda peeche reh sakti hai.",
        "Android टच को ऐप तक तभी जाने देता है जब परत 80% से ज़्यादा ठोस न हो, इसलिए कॉपी Ghost Player से थोड़ी हल्की है और स्क्रॉल करते समय थोड़ी पीछे रह सकती है।"),
    tr("Protected apps (some video and bank apps) show black in the copy, so no effect there. Android shows its screen-sharing sign while the copy layer is on. It uses more battery.",
        "Protected apps (kuch video aur bank apps) copy mein kaale dikhte hain, wahan effect nahi lagega. Copy layer on ho to Android apna screen-share nishaan dikhata hai. Battery zyada lagti hai.",
        "सुरक्षित ऐप्स (कुछ वीडियो और बैंक ऐप्स) कॉपी में काले दिखते हैं, वहाँ इफ़ेक्ट नहीं लगेगा। कॉपी लेयर चालू हो तो Android अपना स्क्रीन-शेयर निशान दिखाता है। बैटरी ज़्यादा लगती है।"),
    tr("No colour sheet: effects work only on the real copy of the app (Android 14+, 'Share one app'). Without screen sharing — or on Android 13 and older — nothing is applied.",
        "Koi rang ki parat nahi: effect sirf app ki asli copy pe chalta hai (Android 14+, 'Share one app'). Screen share ke bina — ya Android 13 ya purane pe — kuch nahi lagta.",
        "कोई रंग की परत नहीं: इफ़ेक्ट सिर्फ़ ऐप की असली कॉपी पर चलता है (Android 14+, 'Share one app')। स्क्रीन शेयर के बिना — या Android 13 या पुराने पर — कुछ नहीं लगता।"),
    tr("Ghost Ball uses the copy of your screen only for the live effect on this phone. Nothing is saved or sent. Android asks for permission once; it won't ask again while Ghost Ball stays on. On ORIGINAL nothing is drawn, and turning Ghost Ball off ends the copy.",
        "Ghost Ball screen ki copy sirf phone pe live effect ke liye use karta hai — kuch save ya bheja nahi jaata. Android ek baar permission maangta hai; Ghost Ball ON rehne tak dobara nahi. ORIGINAL pe kuch nahi lagta, aur Ghost Ball band karte hi copy band.",
        "Ghost Ball स्क्रीन की कॉपी सिर्फ़ फ़ोन पर लाइव इफ़ेक्ट के लिए इस्तेमाल करता है — कुछ सेव या भेजा नहीं जाता। Android एक बार अनुमति माँगता है; Ghost Ball चालू रहने तक दोबारा नहीं। ORIGINAL पर कुछ नहीं लगता, और Ghost Ball बंद करते ही कॉपी बंद।"),
    tr("Turn off: this switch, or hold the ghost for 3 seconds and tap Off. It keeps running when Ghost Drive is closed and after a restart; Android's \"Force stop\" stops it until you open Ghost Drive again.",
        "Band karne ke liye: ye switch, ya ghost ko 3 second hold karke Off. Ghost Drive band ho ya phone restart ho, chalta rahega; Android ka \"Force stop\" use tab tak rokta hai jab tak Ghost Drive dobara na kholo.",
        "बंद करने के लिए: यह स्विच, या घोस्ट को 3 सेकंड होल्ड करके Off। Ghost Drive बंद हो या फ़ोन रीस्टार्ट हो, चलता रहेगा; Android का \"Force stop\" इसे तब तक रोकता है जब तक Ghost Drive दोबारा न खोलें।"),
)

@SuppressLint("BatteryLife")
private fun requestBattery(ctx: Context) {
    val pm = ctx.getSystemService(PowerManager::class.java)
    if (pm != null && pm.isIgnoringBatteryOptimizations(ctx.packageName)) return
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Known OEM "Autostart" pages (opened safely; if missing, the app's own system page opens instead). */
private val AUTOSTART = mapOf(
    "xiaomi" to ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    "redmi" to ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    "poco" to ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    "oppo" to ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
    "realme" to ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
    "vivo" to ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
    "iqoo" to ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
    "huawei" to ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    "honor" to ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
)

private fun hasAutostartPage(): Boolean = AUTOSTART.containsKey(Build.MANUFACTURER.lowercase())

private fun openAutostart(ctx: Context) {
    val c = AUTOSTART[Build.MANUFACTURER.lowercase()]
    val ok = c != null && runCatching { ctx.startActivity(Intent().setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    if (!ok) runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
