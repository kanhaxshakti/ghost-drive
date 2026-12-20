package com.ghostsensei.drive.ui.web

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Browser theme: 0 System, 1 Dark (app purple), 2 AMOLED, 3 Light. */
@Composable
fun ThemeWrap(theme: Int, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val sysDark = isSystemInDarkTheme()
    val light = lightColorScheme(primary = Color(0xFF6B4EFF), onPrimary = Color.White, background = Color(0xFFF7F6FB), surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFEAE8F3), onSurface = Color(0xFF16151D), onBackground = Color(0xFF16151D), onSurfaceVariant = Color(0xFF55536A),
        primaryContainer = Color(0xFFE3DDFF), onPrimaryContainer = Color(0xFF1C0F5E), tertiaryContainer = Color(0xFFD9D4EE))
    val scheme = when (theme) {
        1 -> base
        2 -> base.copy(background = Color.Black, surface = Color.Black, surfaceVariant = Color(0xFF121216), tertiaryContainer = Color(0xFF1A1630))
        3 -> light
        else -> if (sysDark) base else light
    }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
}

/**
 * Private-tab protections: screenshots blocked in private tabs unless allowed in settings, and the optional lock
 * that hides private tabs after the app was in the background until the user confirms with the device screen lock.
 */
@Composable
fun PrivateGuards(st: BrowserState) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val store = st.store
    val priv = st.tab.priv
    val secure = priv && !store.privShots.value
    LaunchedEffect(secure) {
        val w = (view.parent as? DialogWindowProvider)?.window
        if (secure) w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    DisposableEffect(Unit) { onDispose { (view.parent as? DialogWindowProvider)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, store.lockPrivate.value) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_STOP && store.lockPrivate.value && st.tabs.any { it.priv }) st.privLocked = true
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (st.privLocked && priv) {
        fun unlock() {
            val act = ctx.findActivity() ?: run { st.privLocked = false; return }
            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (!km.isDeviceSecure) { st.privLocked = false; return }
            if (Build.VERSION.SDK_INT >= 28) {
                val cancel = android.os.CancellationSignal()
                val prompt = android.hardware.biometrics.BiometricPrompt.Builder(act).setTitle("Unlock private tabs")
                    .apply { if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL) else setNegativeButton("Cancel", act.mainExecutor) { _, _ -> } }
                    .build()
                prompt.authenticate(cancel, act.mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { st.privLocked = false }
                })
            } else {
                // Android 8: no framework prompt with device PIN support; close private tabs instead of leaving them open.
                st.tabs.toList().filter { it.priv }.forEach { st.closeTab(st.tabs.indexOf(it)) }
                st.privLocked = false
            }
        }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Private tabs are locked")
                Button(onClick = { unlock() }) { Text("Unlock") }
                androidx.compose.material3.TextButton(onClick = { st.privLocked = false; st.selectTab(st.tabs.indexOfFirst { !it.priv }.coerceAtLeast(0)) }) { Text("Leave private tabs") }
            }
        }
        LaunchedEffect(Unit) { unlock() }
    }
}

private fun Context.findActivity(): Activity? { var c = this; while (c is android.content.ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }
