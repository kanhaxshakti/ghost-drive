package com.ghostsensei.drive.player.external

/** Only explicitly pinned external saves use this guard. No network or Android state. */
object ExternalSavePolicy {
    const val KEY_ACCOUNT = "external_save_account"
    const val CHANGED = "Ghost Drive account changed. Save again from the intended account."
    fun requireDestination(valid: () -> Boolean) { check(valid()) { CHANGED } }
    fun matches(expected: String?, active: String, sameRepository: Boolean, sameClient: Boolean = true): Boolean =
        !expected.isNullOrBlank() && expected == active && sameRepository && sameClient
}
