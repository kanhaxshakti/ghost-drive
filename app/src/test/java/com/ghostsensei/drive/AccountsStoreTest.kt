package com.ghostsensei.drive

import com.ghostsensei.drive.data.AccountInfo
import com.ghostsensei.drive.data.AccountsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.46 multi-login: the accounts codec + id rules (store itself is Android prefs; phone-verified). */
class AccountsStoreTest {

    @Test fun encodeDecodeRoundTripsInOrder() {
        val list = listOf(
            AccountInfo("acc_1", "+91 98765 one", 1000L),
            AccountInfo("acc_k2", "+91 22222 two", 2000L),
        )
        val back = AccountsStore.decode(AccountsStore.encode(list))
        assertEquals(list, back)
    }

    @Test fun decodeSortsByAddedAtAndSkipsJunk() {
        val back = AccountsStore.decode(setOf("acc_b\tlater\t2000", "garbage line", "acc_a\tfirst\t1000", "acc_x\tbad\tNaN"))
        // a malformed line is dropped; a bad timestamp never loses the account (it sorts oldest)
        assertEquals(listOf("acc_x", "acc_a", "acc_b"), back.map { it.id })
    }

    @Test fun tabsInLabelsCannotBreakTheCodec() {
        val list = listOf(AccountInfo("acc_1", "tabbed\tname", 5L))
        assertEquals("tabbed name", AccountsStore.decode(AccountsStore.encode(list)).single().label)
    }

    @Test fun nextIdNeverCollides() {
        val existing = listOf(AccountInfo("acc_1", "", 1L))
        val id = AccountsStore.nextId(existing, 123456789L)
        assertTrue(id !in existing.map { it.id })
        assertEquals(id, AccountsStore.nextId(existing, 123456789L))   // deterministic
    }

    @Test fun blankLabelFallsBackToAccountNumber() {
        assertEquals("Account 2", AccountsStore.displayLabel(AccountInfo("acc_x", "", 1L), 1))
        assertEquals("+91 99999", AccountsStore.displayLabel(AccountInfo("acc_x", "+91 99999", 1L), 1))
    }

    @Test fun theOriginalAccountKeepsItsOriginalFileNames() {
        assertEquals("ghostdrive.db", AccountsStore.driveDbName(AccountsStore.DEFAULT_ID))
        assertEquals("ghostai.db", AccountsStore.aiDbName(AccountsStore.DEFAULT_ID))
        assertEquals("ghostdrive_acc_k2.db", AccountsStore.driveDbName("acc_k2"))
        assertEquals("ghostai_acc_k2.db", AccountsStore.aiDbName("acc_k2"))
    }
}

/** v2.9.46: per-account folder isolation + legacy-login migration fallback (main's review list). */
class AccountsStorePathsTest {

    @Test fun beforeMigrationTheOriginalAccountKeepsItsLegacyFolders() {
        assertEquals("tdlib", AccountsStore.tdlibRelativePath(AccountsStore.DEFAULT_ID, migrated = false))
        assertEquals("telegram", AccountsStore.telegramRelativePath(AccountsStore.DEFAULT_ID, migrated = false))
    }

    @Test fun afterMigrationTheOriginalAccountMovesUnderAccounts() {
        assertEquals("accounts/acc_1/tdlib", AccountsStore.tdlibRelativePath(AccountsStore.DEFAULT_ID, migrated = true))
        assertEquals("accounts/acc_1/telegram", AccountsStore.telegramRelativePath(AccountsStore.DEFAULT_ID, migrated = true))
    }

    @Test fun otherAccountsNeverTouchTheLegacyFolders() {
        for (migrated in listOf(false, true)) {
            assertEquals("accounts/acc_2/tdlib", AccountsStore.tdlibRelativePath("acc_2", migrated))
            assertEquals("accounts/acc_2/telegram", AccountsStore.telegramRelativePath("acc_2", migrated))
        }
    }

    @Test fun noTwoAccountsShareAFolderOrDatabase() {
        val ids = listOf("acc_1", "acc_2", "acc_3")
        for (migrated in listOf(false, true)) {
            val dirs = ids.map { AccountsStore.tdlibRelativePath(it, migrated) } + ids.map { AccountsStore.telegramRelativePath(it, migrated) }
            assertEquals(dirs.size, dirs.toSet().size)
        }
        val dbs = ids.map { AccountsStore.driveDbName(it) } + ids.map { AccountsStore.aiDbName(it) } + ids.map { AccountsStore.uiPrefsName(it) }
        assertEquals(dbs.size, dbs.toSet().size)
    }
}

/** v2.9.49: duplicate detection - ONLY the verified Telegram user id decides; unknown ids defer. */
class AccountsStoreDuplicateTest {

    private fun acc(id: String, label: String, uid: Long = 0L) = AccountInfo(id, label, 1L, uid)

    @Test fun theSameUserIdIsADuplicateEvenWithBlankLabels() {
        val list = listOf(acc("acc_1", "", uid = 42100), acc("acc_new", ""))
        assertEquals("acc_1", AccountsStore.findDuplicate(list, "acc_new", 42100)?.id)
    }

    @Test fun theAccountItselfIsNeverItsOwnDuplicate() {
        val list = listOf(acc("acc_1", "+919800000000 Sample", uid = 42100))
        assertEquals(null, AccountsStore.findDuplicate(list, "acc_1", 42100))
    }

    @Test fun anUnknownUserIdNeverCollapsesAnything() {
        // legacy entries without a recorded id coexist until their next login records it - a mutable label
        // or a matching phone in a label must never trigger a destructive false match
        val list = listOf(acc("acc_1", "+919800000000 Sample"))
        assertEquals(null, AccountsStore.findDuplicate(list, "acc_new", 0))
    }

    @Test fun aLabelPhoneMatchAloneIsNotIdentityEvidence() {
        val known = listOf(acc("acc_1", "+919800000000 Sample", uid = 99999))
        assertEquals(null, AccountsStore.findDuplicate(known, "acc_new", 42100))
    }

    @Test fun userIdSurvivesTheCodecAndLegacyLinesDecodeToZero() {
        val list = listOf(acc("acc_1", "+91 x", uid = 42100))
        assertEquals(list, AccountsStore.decode(AccountsStore.encode(list)))
        val legacy = AccountsStore.decode(setOf("acc_1\t+91 x\t1000"))
        assertEquals(0L, legacy.single().userId)
    }
}
