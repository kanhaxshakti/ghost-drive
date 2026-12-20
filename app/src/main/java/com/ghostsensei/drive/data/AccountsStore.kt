package com.ghostsensei.drive.data

/**
 * One Telegram account the app can switch to (v2.9.46 multi-login: ONE active account at a time).
 * [userId] is the Telegram user id learned after a successful login (v2.9.49; 0 until known) - the
 * authoritative identity for duplicate detection, unlike the display label.
 */
data class AccountInfo(val id: String, val label: String, val addedAtMs: Long, val userId: Long = 0L)

/**
 * v2.9.46 (Shakti: "multiple login feature lao"): pure rules of the multi-account store - the codec, id rules and
 * per-account file names. The Android-prefs store and folder migration live in [Accounts] (Context). One account
 * is active at a time; each account keeps its own login, index, cache and downloads completely separate.
 */
object AccountsStore {

    /** The original install's account keeps this id (and its original database file names). */
    const val DEFAULT_ID = "acc_1"

    /** Set by Graph.init: who is active right now (overridable for tests; default = the original account). */
    @Volatile var activeIdProvider: () -> String = { DEFAULT_ID }

    /** The active account id without a Context (cache-folder naming in the player stack). */
    fun currentActiveId(): String = activeIdProvider()

    // ---------- pure codec (JVM-tested) ----------

    fun encode(list: List<AccountInfo>): Set<String> =
        list.map { "${it.id}\t${it.label.replace("\t", " ")}\t${it.addedAtMs}\t${it.userId}" }.toSet()

    /** Reads both the v2.9.46 three-field lines (userId unknown = 0) and the v2.9.49 four-field lines. */
    fun decode(raw: Set<String>): List<AccountInfo> = raw.mapNotNull { line ->
        val p = line.split("\t")
        when {
            p.size == 3 && p[0].isNotBlank() -> AccountInfo(p[0], p[1], p[2].toLongOrNull() ?: 0L)
            p.size == 4 && p[0].isNotBlank() -> AccountInfo(p[0], p[1], p[2].toLongOrNull() ?: 0L, p[3].toLongOrNull() ?: 0L)
            else -> null
        }
    }.sortedBy { it.addedAtMs }

    /** A new account id that never collides with an existing one. */
    fun nextId(existing: List<AccountInfo>, nowMs: Long): String {
        var id = "acc_" + nowMs.toString(36)
        while (existing.any { it.id == id }) id += "x"
        return id
    }

    /** Display label: the phone/name once known, otherwise a stable placeholder. */
    fun displayLabel(a: AccountInfo, index: Int): String = a.label.ifBlank { "Account ${index + 1}" }

    /**
     * v2.9.49 (Shakti: "ek account do baar add ho jaata hai"): the stored account that ALREADY represents the
     * Telegram identity logging in, ignoring [excludeId] itself - null when it is genuinely new. Only the
     * Telegram user id from successful auth decides: a display label is user-mutable text and must never
     * trigger a destructive collapse, so when either side's user id is still unknown the answer is DEFER
     * (null), and the entries coexist until the unknown side's next login records its id.
     */
    fun findDuplicate(list: List<AccountInfo>, excludeId: String, userId: Long): AccountInfo? {
        if (userId <= 0) return null
        return list.firstOrNull { it.id != excludeId && it.userId == userId }
    }

    /** The account-scoped Room database names; acc_1 keeps the ORIGINAL file names so its data carries over. */
    fun driveDbName(id: String): String = if (id == DEFAULT_ID) "ghostdrive.db" else "ghostdrive_$id.db"
    fun aiDbName(id: String): String = if (id == DEFAULT_ID) "ghostai.db" else "ghostai_$id.db"
    fun uiPrefsName(id: String): String = "ghost_acct_$id"

    /**
     * Folder layout per account, relative to filesDir (tdlib) / externalFilesDir (telegram). Until the one-time
     * migration has moved them, the ORIGINAL account keeps using the original "tdlib"/"telegram" folders, so a
     * failed move never strands the existing login; every other account always lives under accounts/<id>/ and
     * can never share a folder with another account.
     */
    fun tdlibRelativePath(id: String, migrated: Boolean): String =
        if (id == DEFAULT_ID && !migrated) "tdlib" else "accounts/$id/tdlib"
    fun telegramRelativePath(id: String, migrated: Boolean): String =
        if (id == DEFAULT_ID && !migrated) "telegram" else "accounts/$id/telegram"
}
