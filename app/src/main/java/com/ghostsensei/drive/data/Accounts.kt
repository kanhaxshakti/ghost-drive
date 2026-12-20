package com.ghostsensei.drive.data

import android.content.Context
import java.io.File

/**
 * v2.9.46 multi-login: the Android side of the account store (shared prefs + per-account folders). Pure codec and
 * naming rules live in [AccountsStore]. The ORIGINAL single-account folders are migrated into the first account on
 * upgrade, so the existing login and its downloaded files survive untouched; if the move fails the app keeps using
 * the original folders and retries on the next launch - the login is never stranded by a failed move.
 */
object Accounts {
    private const val PREFS = "ghost_accounts"
    private const val KEY_ACCOUNTS = "accounts"
    private const val KEY_ACTIVE = "active_id"
    private const val KEY_MIGRATED = "dirs_migrated_v2946"
    private const val KEY_PENDING_ADD_FROM = "pending_add_from"
    private const val KEY_PENDING_ADD_ID = "pending_add_id"

    private fun sp(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun accounts(context: Context): List<AccountInfo> =
        AccountsStore.decode(sp(context).getStringSet(KEY_ACCOUNTS, emptySet()) ?: emptySet())

    fun activeId(context: Context): String =
        sp(context).getString(KEY_ACTIVE, AccountsStore.DEFAULT_ID) ?: AccountsStore.DEFAULT_ID

    fun setActive(context: Context, id: String) {
        sp(context).edit().putString(KEY_ACTIVE, id).apply()
    }

    /**
     * v2.9.49 (Shakti: "add account galti se khul jaaye to back jaane ka option nahi hai"): the account the
     * person came from when they tapped "Add another account" - the login screen offers a way BACK to it
     * while this is set; null outside a pending add (set on tap, cleared on login or on cancel).
     */
    fun pendingAddFrom(context: Context): String? = sp(context).getString(KEY_PENDING_ADD_FROM, null)

    /** The fresh, still-unlogged-in entry created by "Add another account"; null outside a pending add. */
    fun pendingAddId(context: Context): String? = sp(context).getString(KEY_PENDING_ADD_ID, null)

    /** Sets or clears the pending-add marker as a pair; survives process death (shared prefs). */
    fun setPendingAdd(context: Context, fromId: String?, newId: String?) {
        val e = sp(context).edit()
        if (fromId == null || newId == null) e.remove(KEY_PENDING_ADD_FROM).remove(KEY_PENDING_ADD_ID)
        else e.putString(KEY_PENDING_ADD_FROM, fromId).putString(KEY_PENDING_ADD_ID, newId)
        e.apply()
    }

    @Synchronized
    fun add(context: Context, label: String = ""): AccountInfo {
        val now = System.currentTimeMillis()
        val list = accounts(context)
        val acc = AccountInfo(AccountsStore.nextId(list, now), label, now)
        sp(context).edit().putStringSet(KEY_ACCOUNTS, AccountsStore.encode(list + acc)).apply()
        return acc
    }

    @Synchronized
    fun relabel(context: Context, id: String, label: String) {
        val list = accounts(context)
        val cur = list.firstOrNull { it.id == id } ?: return
        if (cur.label == label) return
        sp(context).edit().putStringSet(
            KEY_ACCOUNTS,
            AccountsStore.encode(list.map { if (it.id == id) it.copy(label = label) else it }),
        ).apply()
    }

    /** v2.9.49: record the label AND the authoritative Telegram user id once a login is known. */
    @Synchronized
    fun updateIdentity(context: Context, id: String, label: String, userId: Long) {
        val list = accounts(context)
        val cur = list.firstOrNull { it.id == id } ?: return
        if (cur.label == label && cur.userId == userId) return
        sp(context).edit().putStringSet(
            KEY_ACCOUNTS,
            AccountsStore.encode(list.map { if (it.id == id) it.copy(label = label, userId = userId) else it }),
        ).apply()
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        com.ghostsensei.drive.ui.FolderPhotos.removeAccount(context,id)
        sp(context).edit().putStringSet(KEY_ACCOUNTS, AccountsStore.encode(accounts(context).filter { it.id != id })).apply()
    }

    // ---------- per-account folders ----------

    private fun extRoot(context: Context): File = context.getExternalFilesDir(null) ?: context.filesDir

    /** TDLib's session/database folder for [id] (before migration, acc_1 = the original "tdlib" folder). */
    fun tdlibDir(context: Context, id: String): File =
        File(context.filesDir, AccountsStore.tdlibRelativePath(id, sp(context).getBoolean(KEY_MIGRATED, false)))

    /** TDLib's downloaded-files folder for [id] (before migration, acc_1 = the original "telegram" folder). */
    fun telegramFilesDir(context: Context, id: String): File =
        File(extRoot(context), AccountsStore.telegramRelativePath(id, sp(context).getBoolean(KEY_MIGRATED, false)))

    /**
     * One-time upgrade step: move the original single-account folders (filesDir/tdlib + externalFilesDir/telegram)
     * into accounts/acc_1/ so the existing login and every downloaded file survive.
     */
    @Synchronized
    fun ensureMigrated(context: Context) {
        val p = sp(context)
        if (p.getBoolean(KEY_MIGRATED, false)) return
        val legacyDb = File(context.filesDir, "tdlib")
        val legacyFiles = File(extRoot(context), "telegram")
        if (legacyDb.exists()) {
            val dbTarget = File(context.filesDir, "accounts/${AccountsStore.DEFAULT_ID}/tdlib")
            val filesTarget = File(extRoot(context), "accounts/${AccountsStore.DEFAULT_ID}/telegram")
            dbTarget.parentFile?.mkdirs()
            filesTarget.parentFile?.mkdirs()
            val dbMoved = legacyDb.renameTo(dbTarget)
            val filesMoved = !legacyFiles.exists() || legacyFiles.renameTo(filesTarget)
            if (!dbMoved || !filesMoved) return   // stay on the legacy layout this launch
            if (accounts(context).none { it.id == AccountsStore.DEFAULT_ID }) {
                val list = accounts(context)
                p.edit().putStringSet(
                    KEY_ACCOUNTS,
                    AccountsStore.encode(list + AccountInfo(AccountsStore.DEFAULT_ID, "", System.currentTimeMillis())),
                ).apply()
            }
        }
        p.edit().putBoolean(KEY_MIGRATED, true).apply()
    }
}
