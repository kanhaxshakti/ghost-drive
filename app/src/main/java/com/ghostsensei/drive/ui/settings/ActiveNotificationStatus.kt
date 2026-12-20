package com.ghostsensei.drive.ui.settings
internal enum class ActiveNoticeState { NOT_CREATED, CHANNEL_OFF, APP_BLOCKED, ON }
/** Media sessions are exempt from global notification-permission denial, not from channel choices. */
internal fun activeNoticeState(channelImportance:Int?,appAllowed:Boolean,mediaSession:Boolean):ActiveNoticeState = when {
 channelImportance==null -> ActiveNoticeState.NOT_CREATED
 channelImportance==0 -> ActiveNoticeState.CHANNEL_OFF
 !appAllowed && !mediaSession -> ActiveNoticeState.APP_BLOCKED
 else -> ActiveNoticeState.ON
}
