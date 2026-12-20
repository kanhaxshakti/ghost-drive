package com.ghostsensei.drive.ui

import com.ghostsensei.drive.td.AuthUi

/** A native startup failure must reach LoginScreen's error card, never a permanent splash. */
internal fun rootScreen(auth: AuthUi, hasKeys: Boolean, termsAccepted: Boolean, settings: Boolean, startupError: String?): Int = when {
    startupError != null -> 3
    auth == AuthUi.Ready && !termsAccepted -> 4
    auth == AuthUi.Ready -> if (settings) 2 else 1
    auth == AuthUi.Starting && hasKeys -> 0
    else -> 3
}
