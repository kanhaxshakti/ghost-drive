package com.ghostsensei.drive.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** Android/OEM settings may not implement a channel or app-specific panel. */
internal fun openNotificationControls(first: Intent, packageName: String, launch: (Intent) -> Unit): Boolean {
    val intents = listOf(first,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    for (intent in intents.distinctBy { it.action }) {
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { launch(intent) }.isSuccess) return true
    }
    return false
}
