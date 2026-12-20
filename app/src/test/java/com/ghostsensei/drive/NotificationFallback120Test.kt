package com.ghostsensei.drive
import android.app.Application
import android.content.Intent
import android.provider.Settings
import com.ghostsensei.drive.ui.settings.openNotificationControls
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class NotificationFallback120Test {
 @Test fun unsupportedChannelFallsBackToApp(){val seen=mutableListOf<String?>();assertTrue(openNotificationControls(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS),"example.test"){seen+=it.action;if(seen.size==1)throw android.content.ActivityNotFoundException()});assertEquals(listOf(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,Settings.ACTION_APP_NOTIFICATION_SETTINGS),seen)}
 @Test fun unsupportedPanelsReachAppDetails(){var last:Intent?=null;assertTrue(openNotificationControls(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS),"example.test"){last=it;if(it.action!=Settings.ACTION_APPLICATION_DETAILS_SETTINGS)throw android.content.ActivityNotFoundException()});assertEquals("package:example.test",last?.data.toString())}
 @Test fun allUnsupportedReportsFailure(){assertFalse(openNotificationControls(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS),"example.test"){throw android.content.ActivityNotFoundException()})}
}
