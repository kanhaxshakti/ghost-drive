package com.ghostsensei.drive.core

/** Eligibility only. Does not delete files or infer what "app closed" means. */
internal object ProtectedCachePolicy {
    const val HOUR_MS = 3_600_000L
    enum class Kind { WATCHED_VIDEO_TEMP, PREVIEW, PDF_PAGE, WEB_SESSION, TRANSFER_PARTIAL, EDIT_STAGING, SAVED_MEDIA, VOICE_MODEL, SAVED_SPEECH, LOGIN, SIGNING_KEY }
    fun eligible(kind: Kind, idleAgeMs: Long, active: Boolean, pausedTransfer: Boolean, explicitAppExit: Boolean): Boolean {
        if (active || pausedTransfer) return false
        // Scope is deliberately narrow pending the user's clarification, never entire cacheDir.
        if (kind != Kind.WATCHED_VIDEO_TEMP) return false
        return explicitAppExit || idleAgeMs >= HOUR_MS
    }
}
