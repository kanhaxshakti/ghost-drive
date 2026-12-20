package com.ghostsensei.drive.core

/**
 * v2.9.33 (Kanha: "AI wale hisse ko premium structure"): the one gate in front of the premium AI edit section.
 *
 * This build has no purchase or billing hook (no store library, no entitlement record), so [entitled] stays open for
 * everyone and nothing is charged. When a purchase state exists, set [entitled] to read it; the section then shows its
 * lock on its own. No paid service is added here.
 */
object PremiumGate {
    @Volatile var entitled: () -> Boolean = { true }

    fun aiEditsUnlocked(): Boolean = runCatching { entitled() }.getOrDefault(false)
}
