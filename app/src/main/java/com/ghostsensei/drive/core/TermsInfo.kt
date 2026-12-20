package com.ghostsensei.drive.core

/**
 * v2.9.7: the Terms & Conditions + Privacy Policy agreement shown before login (pure, unit-tested).
 * Bump [VERSION] whenever the terms change: every phone is asked to agree again.
 */
object TermsInfo {
    const val VERSION = "2.2"   // v2.9.9: deletion wording matches "Delete permanently" (v2.9.8); 2.1 added the Ghost AI clause
    const val DATE = "3 November 2026"
    const val TERMS_URL = "https://ghostdrive.sites.tab.bot/terms"
    const val PRIVACY_URL = "https://ghostdrive.sites.tab.bot/privacy"

    /** Value stored in encrypted prefs when the user agrees: "<version>|<epoch millis>". */
    fun record(nowMs: Long): String = "$VERSION|$nowMs"

    /** true only when the stored record is for the CURRENT terms version. */
    fun isAccepted(stored: String?): Boolean =
        !stored.isNullOrBlank() && stored.substringBefore('|') == VERSION

    /** The login / Continue button is enabled only after the box is ticked (and never while busy). */
    fun canContinue(checked: Boolean, busy: Boolean = false): Boolean = checked && !busy
}
