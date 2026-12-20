package com.ghostsensei.drive.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.data.AppLockMath
import com.ghostsensei.drive.ui.theme.Brand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * v2.7 app lock: when on, the app shows the lock screen on start and when it comes back after
 * [GRACE_MS] in the background (short trips to a file picker / share sheet don't re-lock).
 */
object AppLock {
    const val GRACE_MS = 60_000L
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    @Volatile private var hiddenAt = 0L

    fun onStart() {
        val on = runCatching { Graph.prefs.appLockOn }.getOrDefault(false)
        if (!on) { _locked.value = false; return }
        if (shouldLock(hiddenAt, System.currentTimeMillis())) _locked.value = true
    }
    fun onStop() { hiddenAt = System.currentTimeMillis() }
    fun lockNow() { if (runCatching { Graph.prefs.appLockOn }.getOrDefault(false)) _locked.value = true }
    fun unlock() { _locked.value = false; hiddenAt = 0L }

    /** First start (hiddenAt 0) locks; otherwise only after the grace period. */
    fun shouldLock(hiddenAt: Long, now: Long): Boolean = hiddenAt == 0L || now - hiddenAt >= GRACE_MS

    fun biometricAvailable(): Boolean = Build.VERSION.SDK_INT >= 29

    /** Framework BiometricPrompt (Android 10+); any error → the PIN stays. */
    fun promptBiometric(activity: Activity?, onOk: () -> Unit) {
        if (activity == null) return
        if (Build.VERSION.SDK_INT >= 29) runCatching { promptQ(activity, onOk) }
    }

    @androidx.annotation.RequiresApi(29)
    private fun promptQ(activity: Activity, onOk: () -> Unit) {
        val prompt = android.hardware.biometrics.BiometricPrompt.Builder(activity)
            .setTitle("Ghost Drive")
            .setSubtitle(tr("Unlock with fingerprint", "Fingerprint se kholo", "फ़िंगरप्रिंट से खोलें"))
            .setNegativeButton(tr("Use PIN", "PIN daalo", "PIN डालें"), activity.mainExecutor) { _, _ -> }
            .build()
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { onOk() }
        })
    }

    /** FLAG_SECURE: hides the app's content in Recents and blocks screenshots. */
    fun applySecureFlag(activity: Activity?) {
        val w = activity?.window ?: return
        runCatching {
            if (Graph.prefs.hideInRecents) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@Composable
fun LockScreen() {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val bio = Graph.prefs.appLockBiometric && AppLock.biometricAvailable()
    val wrong = stringResource(R.string.set_wrong_pin)
    LaunchedEffect(Unit) { if (bio) AppLock.promptBiometric(activity) { AppLock.unlock() } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Brand.Violet, Brand.Electric))), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Lock, null, tint = Color.White, modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.set_app_locked), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            OutlinedTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(8); error = false },
                label = { Text("PIN") },
                singleLine = true,
                isError = error,
                supportingText = { if (error) Text(wrong) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.width(220.dp),
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                if (Graph.prefs.checkAppLockPin(pin)) { pin = ""; AppLock.unlock() } else error = true
            }, modifier = Modifier.width(220.dp)) { Text(stringResource(R.string.set_unlock)) }
            if (bio) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { AppLock.promptBiometric(activity) { AppLock.unlock() } }, modifier = Modifier.width(220.dp)) {
                    Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text(tr("Fingerprint", "Fingerprint", "फ़िंगरप्रिंट"))
                }
            }
        }
    }
}

/** Set a new PIN (typed twice). Calls [onDone] with the PIN, or null if cancelled. */
@Composable
fun SetPinDialog(onDone: (String?) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(tr("Set app PIN", "App PIN set karo", "ऐप PIN सेट करें")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("4–8 digits. If you forget it, you'll have to clear the app's data.", "4–8 number. Bhool gaye toh app ka data clear karna padega.", "4–8 अंक। भूल गए तो ऐप का डेटा साफ़ करना होगा।"),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Start)
                OutlinedTextField(a, { v -> a = v.filter { it.isDigit() }.take(8); err = null }, label = { Text("PIN") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(b, { v -> b = v.filter { it.isDigit() }.take(8); err = null }, label = { Text(tr("PIN again", "PIN dobara", "PIN दोबारा")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                err = when {
                    !AppLockMath.validPin(a) -> tr("PIN must be 4–8 digits", "PIN 4–8 number ka hona chahiye", "PIN 4–8 अंकों का होना चाहिए")
                    a != b -> tr("The two PINs don't match", "Dono PIN alag hain", "दोनों PIN अलग हैं")
                    else -> null
                }
                if (err == null) onDone(a)
            }) { Text(tr("Save", "Save", "सेव")) }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}
