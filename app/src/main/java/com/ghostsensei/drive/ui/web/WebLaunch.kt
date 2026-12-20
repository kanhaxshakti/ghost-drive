package com.ghostsensei.drive.ui.web

import kotlinx.coroutines.flow.MutableStateFlow

/** A home-screen shortcut asks Ghost Web to open this page: (http/https url, standalone). Consumed by the browser screen. */
object WebLaunch {
    val pending = MutableStateFlow<Pair<String, Boolean>?>(null)
    fun offer(url: String?, standalone: Boolean) {
        if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) pending.value = Pair(url, standalone)
    }
}
