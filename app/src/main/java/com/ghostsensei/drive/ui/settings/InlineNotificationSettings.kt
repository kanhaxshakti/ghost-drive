package com.ghostsensei.drive.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ghostsensei.drive.work.NotificationChoices

@Composable
internal fun InlineNotificationSettings() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var revision by remember { mutableIntStateOf(0) }
    val manager = context.getSystemService(NotificationManager::class.java)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if(event == Lifecycle.Event.ON_RESUME) revision++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { revision++ }
    val channels = remember(revision) { manager?.notificationChannels.orEmpty() }
    val appAllowed = remember(revision) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    fun systemSettings(channel: String? = null) {
        val intent = if(channel == null) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        else Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID,channel)
        openNotificationControls(intent, context.packageName) { context.startActivity(it) }
    }
    fun allowSystem() {
        if(Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else systemSettings()
    }
    val all = NotificationChoices.allEnabled(context)
    SettingsGroup(null) {
        SwitchRow("Optional notifications", if(appAllowed) null else "Blocked by Android", all, icon=Icons.Filled.Notifications) {
            NotificationChoices.setAll(context,it); revision++
        }
        if(!appAllowed) ActionRow("Allow in Android", "Permission is required before alerts can appear", onClick = ::allowSystem)
    }
    SettingsGroup("Updates") {
        listOf("done" to "Finished transfers", "ai" to "Ghost AI replies").forEachIndexed { index,(channel,title) ->
            if(index > 0) RowDivider()
            val blocked = channels.firstOrNull { it.id == channel }?.importance == NotificationManager.IMPORTANCE_NONE
            val enabled = NotificationChoices.effective(appAllowed, NotificationChoices.enabled(context,channel), !blocked)
            SwitchRow(title, if(blocked) "Blocked by Android" else null, enabled, enabled=all, icon=if(channel=="done")Icons.Filled.DownloadDone else Icons.Filled.AutoAwesome) {
                NotificationChoices.set(context,channel,it); revision++
            }
            if(blocked) ActionRow("Allow $title in Android", onClick={systemSettings(channel)})
        }
    }
    SettingsGroup("While active") {
        val rows = listOf(
            Triple("default_channel_id", "Now playing", Icons.Filled.PlayArrow),
            Triple("transfers", "Uploads & downloads", Icons.Filled.SwapVert),
            Triple("ai", "Ghost AI", Icons.Filled.AutoAwesome),
        )
        rows.forEachIndexed { index, (id, title, icon) ->
            if(index > 0) RowDivider()
            val existing = channels.firstOrNull { it.id == id }
            val state = when(activeNoticeState(existing?.importance,appAllowed,id=="default_channel_id")) {
                ActiveNoticeState.NOT_CREATED -> "Not created yet"
                ActiveNoticeState.CHANNEL_OFF -> "Off in Android"
                ActiveNoticeState.APP_BLOCKED -> "Blocked by Android"
                ActiveNoticeState.ON -> "On in Android"
            }
            NavRow(icon, title, state + " · Manage" + if(id == "ai") " · Also controls reply alerts" else "") {
                // Existing channel behaviour belongs to Android. Do not create a substitute
                // channel or stop background work to imitate an in-app notification switch.
                systemSettings(if(existing == null) null else id)
            }
        }
    }
}
