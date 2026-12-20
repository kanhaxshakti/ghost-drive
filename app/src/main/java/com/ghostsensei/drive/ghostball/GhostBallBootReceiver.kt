package com.ghostsensei.drive.ghostball

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * v2.9.19 Ghost Ball keeps running (Kanha 2:58 PM): after a reboot or an app update it starts again if it was ON.
 * (Android's own "Force stop" in system settings stops it until Ghost Drive is opened again — that can't be bypassed.)
 */
class GhostBallBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // v2.9.21: Android 13 and older → Ghost Ball is never started (not after a reboot / update either)
                if (!GbSupport.supported(Build.VERSION.SDK_INT)) return
                val prefs = runCatching { GhostBallPrefs(context) }.getOrNull() ?: return
                if (!prefs.enabled) return
                if (!Settings.canDrawOverlays(context)) { prefs.enabled = false; return }
                GhostBallService.start(context)
            }
        }
    }
}
