package com.ghostsensei.drive.data

/**
 * v2.9.49: the pure decisions of the add-account back/cancel + duplicate-collapse flow. Android side (prefs,
 * clients, folders) lives in Graph; every destructive step goes through these rules so the transitions are
 * unit-testable. The standing rule: only the FRESH entry a pending add created may ever be torn down, and a
 * duplicate collapses only on a verified Telegram user id.
 */
object AddAccountFlow {

    /**
     * What a cancel tap may tear down: the fresh entry [pendingId], only while the pending-add marker is a
     * complete pair AND the active account still is that fresh entry. Any other state (marker cleared by a
     * completed login, half-written marker, active already back on the origin) means the add has resolved:
     * null, and nothing may be deleted.
     */
    fun cancelTarget(activeId: String, pendingFrom: String?, pendingId: String?): String? =
        if (pendingFrom != null && pendingId != null && activeId == pendingId && activeId != pendingFrom) pendingId else null

    /**
     * Whether a just-completed login on [loggedInId] collapses into [duplicateId]: only when the login is the
     * FRESH pending entry AND the duplicate was found by verified user id (the caller passes null otherwise).
     * A duplicate on any established entry is left for the person - never auto-removed.
     */
    fun shouldCollapse(duplicateId: String?, pendingId: String?, loggedInId: String): Boolean =
        duplicateId != null && pendingId != null && pendingId == loggedInId

    /**
     * How to close the fresh entry's client on cancel: a login that COMPLETED before the cancel tap has a live
     * Telegram session which must be ended (LogOut, no orphan left in Active Sessions); before completion a
     * plain Close suffices because no session exists yet.
     */
    fun closeWithLogout(clientReady: Boolean): Boolean = clientReady
}
