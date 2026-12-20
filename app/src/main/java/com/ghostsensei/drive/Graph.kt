package com.ghostsensei.drive

import android.content.Context
import android.util.Log
import com.ghostsensei.drive.data.ApiCredentials
import com.ghostsensei.drive.data.DriveDb
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.data.Prefs
import com.ghostsensei.drive.td.AuthUi
import com.ghostsensei.drive.td.TdClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.io.File

/** Tiny hand-written dependency container. */
object Graph {
    @Volatile private var initialized = false
    lateinit var app: Context; private set
    lateinit var db: DriveDb; private set
    lateinit var prefs: Prefs; private set
    lateinit var repo: DriveRepository; private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _td = MutableStateFlow<TdClient?>(null)
    val td: StateFlow<TdClient?> = _td.asStateFlow()

    /** Set when the native Telegram library could not be loaded (unsupported phone CPU). */
    private val _fatal = MutableStateFlow<String?>(null)
    val fatal: StateFlow<String?> = _fatal.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        app = context.applicationContext
        // v2.9.46 multi-login: the original login's folders move into its account BEFORE anything opens them.
        com.ghostsensei.drive.data.Accounts.ensureMigrated(app)
        com.ghostsensei.drive.data.AccountsStore.activeIdProvider = { com.ghostsensei.drive.data.Accounts.activeId(app) }
        db = DriveDb.create(app, com.ghostsensei.drive.data.AccountsStore.driveDbName(com.ghostsensei.drive.data.Accounts.activeId(app)))
        prefs = Prefs(app)
        repo = DriveRepository(app, db.dao(), prefs)
        com.ghostsensei.drive.ui.drawer.BinStore.onChanged = { repo.metaChanged() }   // v2.9.24: Bin goes into the index
        initialized = true
        // v2.9.45: encrypted-prefs/keystore load is OFF the launch path (intermittent black-launch fix).
        if (android.os.Build.FINGERPRINT == "robolectric") {
            prefs.loadSecureStateBlocking()
        } else scope.launch { prefs.loadSecureStateBlocking() }
        // Native library loading / Client.create can block. Do not block the first UI frame.
        scope.launch { prefs.awaitSecureLoaded(); prefs.api.value?.let { creds -> startTd(creds) } }
        // On secure-store failure the UI shows a recoverable error; retry lands here too.
    }

    /** Retries a failed secure-store load (user tapped Retry on the startup error screen). */
    fun retrySecureLoad() { scope.launch { prefs.retrySecureLoad() } }

    /** v2.9.8: the client changeCredentials is closing on purpose; its Closed must not auto-start a client on the old database. */
    @Volatile private var replacing: TdClient? = null

    @Synchronized
    fun startTd(creds: ApiCredentials) {
        val cur = _td.value
        if (cur != null && !cur.closed) return
        val client = try {
            TdClient(app, creds.apiId, creds.apiHash, com.ghostsensei.drive.data.Accounts.activeId(app))
        } catch (t: Throwable) {
            Log.e("GhostDrive", "TDLib failed to start", t)
            _fatal.value = "Telegram engine start nahi hua: ${t.message}"
            return
        }
        _fatal.value = null
        _td.value = client
        repo.attach(client)
        // v2.9.46: the switcher shows each account's phone/name once it is known.
        val accId = com.ghostsensei.drive.data.Accounts.activeId(app)
        scope.launch {
            val me = repo.me.first { it != null } ?: return@launch
            // v2.9.49 (Shakti: "ek account do baar add ho jaata hai, single ek baar hi rehna chahiye"): a fresh
            // add-account entry that turns out to be the SAME Telegram account (authoritative user id, phone
            // only as fallback) collapses back into the entry already stored. Only the FRESH pending-add entry
            // is ever removed - never an existing account: pre-existing duplicates are left for the person.
            val dup = com.ghostsensei.drive.data.AccountsStore.findDuplicate(
                com.ghostsensei.drive.data.Accounts.accounts(app), accId, me.id)
            val pendingId = com.ghostsensei.drive.data.Accounts.pendingAddId(app)
            if (com.ghostsensei.drive.data.AddAccountFlow.shouldCollapse(dup?.id, pendingId, accId) && dup != null) {
                // LogOut goes ONLY to this fresh entry's own TDLib client/session (its own auth key); the
                // original account's client is already closed and its session lives in its own folders,
                // unreachable from here.
                replacing = client
                runCatching { client.send(TdApi.LogOut()) }
                withTimeoutOrNull(15_000) { client.auth.first { it == AuthUi.Closed } }
                // A cancelAddAccount racing us may already have switched away - then leave everything alone.
                if (com.ghostsensei.drive.data.Accounts.activeId(app) != accId) {
                    synchronized(this@Graph) { if (_td.value === client) _td.value = null }
                    replacing = null
                    return@launch
                }
                com.ghostsensei.drive.data.Accounts.setPendingAdd(app, null, null)
                synchronized(this@Graph) { if (_td.value === client) _td.value = null }
                replacing = null
                runCatching { androidx.work.WorkManager.getInstance(app).cancelAllWork() }
                runCatching { db.close() }
                com.ghostsensei.drive.data.Accounts.remove(app, accId)
                runCatching { com.ghostsensei.drive.data.Accounts.tdlibDir(app, accId).deleteRecursively() }
                runCatching { com.ghostsensei.drive.data.Accounts.telegramFilesDir(app, accId).deleteRecursively() }
                runCatching { app.getDatabasePath(com.ghostsensei.drive.data.AccountsStore.driveDbName(accId)).delete() }
                runCatching { app.getDatabasePath(com.ghostsensei.drive.data.AccountsStore.aiDbName(accId)).delete() }
                com.ghostsensei.drive.data.Accounts.setActive(app, dup.id)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(app, com.ghostsensei.drive.ai.tr(
                        "This account is already added - opening it",
                        "Ye account pehle se add hai - wahi khol rahe hain",
                        "\u092f\u0939 \u0905\u0915\u093e\u0909\u0902\u091f \u092a\u0939\u0932\u0947 \u0938\u0947 \u091c\u0941\u0921\u093c\u093e \u0939\u0948 - \u0935\u0939\u0940 \u0916\u094b\u0932 \u0930\u0939\u0947 \u0939\u0948\u0902"),
                        android.widget.Toast.LENGTH_LONG).show()
                }
                relaunch()
                return@launch
            }
            com.ghostsensei.drive.data.Accounts.setPendingAdd(app, null, null)   // a pending add completed: it stays
            val label = "+" + me.phoneNumber + (if (me.firstName.isNotBlank()) " " + me.firstName else "")
            com.ghostsensei.drive.data.Accounts.updateIdentity(app, accId, label, me.id)
        }
        // When TDLib closes (logout / key change), start a fresh client so the login screen works again.
        scope.launch {
            client.auth.first { it == AuthUi.Closed }
            synchronized(this@Graph) { if (_td.value === client) _td.value = null }
            if (replacing === client) return@launch   // changeCredentials wipes the old database first, then starts the new client
            prefs.api.value?.let { startTd(it) }
        }
    }

    /** New api_id/hash: close the old client and wipe its (not logged in) database. */
    fun changeCredentials(creds: ApiCredentials) {
        scope.launch {
            val old = _td.value
            replacing = old
            prefs.saveApi(creds)
            if (old != null && !old.closed) {
                runCatching { old.send(TdApi.Close()) }
                withTimeoutOrNull(10_000) { old.auth.first { it == AuthUi.Closed } }
            }
            com.ghostsensei.drive.data.Accounts.tdlibDir(app, com.ghostsensei.drive.data.Accounts.activeId(app)).deleteRecursively()
            synchronized(this@Graph) { if (_td.value === old) _td.value = null }
            replacing = null
            startTd(creds)
        }
    }

    /**
     * v2.9.46 multi-login (Shakti: "multiple login feature lao"; one ACTIVE account at a time): close the current
     * account's Telegram client (its session stays valid in its own folders), activate [id], and reopen the app on
     * that account - its own login, index, cache and downloads, fully separate. The current account is untouched:
     * switching back lands on it exactly as left.
     */
    fun switchAccount(id: String) {
        if (id == com.ghostsensei.drive.data.Accounts.activeId(app)) return
        scope.launch {
            closeForAccountChange()
            com.ghostsensei.drive.data.Accounts.setActive(app, id)
            relaunch()
        }
    }

    /**
     * v2.9.46: log out of the ACTIVE account only (Telegram session ended, its local index wiped, its login
     * folders removed) and land on the next account - or a fresh login screen when none remain. Downloaded files
     * the person kept on the phone stay on the phone, exactly like the old single-account logout.
     */
    fun logoutActiveAccount() {
        scope.launch {
            val id = com.ghostsensei.drive.data.Accounts.activeId(app)
            val next = com.ghostsensei.drive.data.Accounts.accounts(app).firstOrNull { it.id != id }?.id
            runCatching { repo.logout() }   // TdApi.LogOut + this account's local index wipe
            closeForAccountChange()
            com.ghostsensei.drive.data.Accounts.remove(app, id)
            runCatching { com.ghostsensei.drive.data.Accounts.tdlibDir(app, id).deleteRecursively() }
            val target = next ?: com.ghostsensei.drive.data.Accounts.add(app).id   // fresh: login screen
            com.ghostsensei.drive.data.Accounts.setActive(app, target)
            relaunch()
        }
    }

    /**
     * v2.9.49 (Shakti: "add account galti se khul jaaye to back jaane ka option nahi hai"): leave a pending
     * add-account login WITHOUT logging in - the half-made account entry and its fresh folders are removed and
     * the app reopens on the account the person came from, exactly as it was left. No Telegram session exists
     * on the half-made account at this point (a session only exists after login completes), so nothing is
     * logged out and no other account is touched.
     */
    fun cancelAddAccount() {
        scope.launch {
            val from = com.ghostsensei.drive.data.Accounts.pendingAddFrom(app) ?: return@launch
            val newId = com.ghostsensei.drive.data.Accounts.pendingAddId(app) ?: return@launch
            val cur = com.ghostsensei.drive.data.Accounts.activeId(app)
            // Only ever tear down the FRESH entry this pending add created - any other state means the add
            // already resolved (login completed / duplicate collapsed), so just clear the marker.
            if (com.ghostsensei.drive.data.AddAccountFlow.cancelTarget(cur, from, newId) == null) {
                com.ghostsensei.drive.data.Accounts.setPendingAdd(app, null, null); return@launch
            }
            val old = _td.value
            // A login that COMPLETED just before the cancel tap already made a Telegram session: honouring the
            // cancel means ending that brand-new session too (LogOut), so no orphan is left in the account's
            // Active Sessions. Before completion a plain Close is enough - no session exists yet.
            val completed = old != null && !old.closed && old.auth.value == AuthUi.Ready
            replacing = old
            if (old != null && !old.closed) {
                runCatching { old.send(if (com.ghostsensei.drive.data.AddAccountFlow.closeWithLogout(completed)) TdApi.LogOut() else TdApi.Close()) }
                withTimeoutOrNull(10_000) { old.auth.first { it == AuthUi.Closed } }
            }
            synchronized(this@Graph) { if (_td.value === old) _td.value = null }
            replacing = null
            runCatching { androidx.work.WorkManager.getInstance(app).cancelAllWork() }
            runCatching { db.close() }
            // Re-check after the close: a completed login (or the duplicate collapse) may have resolved the
            // add while the client was closing - then nothing may be deleted.
            if (com.ghostsensei.drive.data.Accounts.pendingAddId(app) != cur ||
                com.ghostsensei.drive.data.Accounts.activeId(app) != cur) return@launch
            com.ghostsensei.drive.data.Accounts.remove(app, cur)
            runCatching { com.ghostsensei.drive.data.Accounts.tdlibDir(app, cur).deleteRecursively() }
            runCatching { com.ghostsensei.drive.data.Accounts.telegramFilesDir(app, cur).deleteRecursively() }
            runCatching { app.getDatabasePath(com.ghostsensei.drive.data.AccountsStore.driveDbName(cur)).delete() }
            runCatching { app.getDatabasePath(com.ghostsensei.drive.data.AccountsStore.aiDbName(cur)).delete() }
            com.ghostsensei.drive.data.Accounts.setPendingAdd(app, null, null)
            val back = com.ghostsensei.drive.data.Accounts.accounts(app).firstOrNull { it.id == from }
                ?: com.ghostsensei.drive.data.Accounts.accounts(app).firstOrNull() ?: return@launch
            com.ghostsensei.drive.data.Accounts.setActive(app, back.id)
            relaunch()
        }
    }

    /** Close the current client (its Closed must NOT auto-start a client), cancel transfers, close the index db. */
    private suspend fun closeForAccountChange() {
        val old = _td.value
        replacing = old
        if (old != null && !old.closed) {
            runCatching { old.send(TdApi.Close()) }
            withTimeoutOrNull(10_000) { old.auth.first { it == AuthUi.Closed } }
        }
        synchronized(this@Graph) { if (_td.value === old) _td.value = null }
        replacing = null
        runCatching { androidx.work.WorkManager.getInstance(app).cancelAllWork() }
        runCatching { db.close() }
    }

    /** Reopen the app from scratch: Graph.init builds everything for the now-active account. */
    private fun relaunch() {
        initialized = false
        val i = app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.startActivity(i)
    }

    /** Waits (up to [timeoutMs]) for a logged-in client. Used by background workers. */
    suspend fun readyTd(timeoutMs: Long = 60_000): TdClient? = withTimeoutOrNull(timeoutMs) {
        val c = td.first { it != null }!!
        c.auth.first { it == AuthUi.Ready }
        c
    }
}
