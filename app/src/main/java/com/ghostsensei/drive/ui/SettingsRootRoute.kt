package com.ghostsensei.drive.ui
/** Typing changes content, never the saveable owner of the focused Settings field. */
internal fun settingsRootRoute(licences:Boolean,pageName:String?):String = if(licences)"licences" else pageName ?: "settings_root"
