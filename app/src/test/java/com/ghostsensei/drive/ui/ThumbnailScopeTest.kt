package com.ghostsensei.drive.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ThumbnailScopeTest {
    private val repository = Any()
    private val preferences = Any()
    private val connection = Any()
    private val database = Any()
    private fun scope(account: String = "account-a", generation: Long = 7,
        repo: Any = repository, prefs: Any = preferences, client: Any? = connection, db: Any = database) =
        ThumbnailScope(account, generation, repo, prefs, client, db)

    @Test fun identicalCapturedSourcesHaveEqualCacheKeys() {
        assertEquals(ThumbnailKey(scope(), 42), ThumbnailKey(scope(), 42))
        assertEquals(scope().hashCode(), scope().hashCode())
    }
    @Test fun sameMessageInDifferentAccountsNeverCollides() {
        assertNotEquals(ThumbnailKey(scope(), 42), ThumbnailKey(scope(account = "account-b"), 42))
    }
    @Test fun generationRepositoryPreferencesConnectionAndDatabaseEachInvalidate() {
        val original = scope()
        for (changed in listOf(scope(generation = 8), scope(repo = Any()), scope(prefs = Any()),
            scope(client = Any()), scope(client = null), scope(db = Any()))) assertNotEquals(original, changed)
    }
    @Test fun identityIsReferentialEvenIfObjectsClaimValueEquality() {
        class ValueEqual { override fun equals(other: Any?) = other is ValueEqual; override fun hashCode() = 1 }
        assertNotEquals(scope(repo = ValueEqual()), scope(repo = ValueEqual()))
    }
    @Test fun fallbackDoesNotDisplayPriorAccountEvenBeforeProducerResets() {
        val previous = ThumbnailValue(ThumbnailKey(scope(), 42), "old pixels")
        assertNull(previous.visibleFor(ThumbnailKey(scope(account = "account-b"), 42)))
        assertNull(previous.visibleFor(null))
        assertEquals("old pixels", previous.visibleFor(ThumbnailKey(scope(), 42)))
    }
    @Test fun fallbackDoesNotDisplayPriorGenerationOrDifferentItem() {
        val previous = ThumbnailValue(ThumbnailKey(scope(), 42), "old pixels")
        assertNull(previous.visibleFor(ThumbnailKey(scope(generation = 8), 42)))
        assertNull(previous.visibleFor(ThumbnailKey(scope(), 43)))
    }
    @Test fun stalePublicationNeverInvokesCommit() {
        var committed = false
        assertNull(thumbnailIfCurrent(scope(), { scope(account = "account-b") }) { committed = true; "pixels" })
        assertFalse(committed)
    }
    @Test fun changeDuringPublicationCannotReturnVisibleResultAndKeyRemainsOld() {
        val old = scope()
        var current = old
        val cache = mutableMapOf<ThumbnailKey, String>()
        val result = thumbnailIfCurrent(old, { current }) {
            current = scope(account = "account-b")
            cache[ThumbnailKey(old, 42)] = "old pixels"
            "old pixels"
        }
        assertNull(result)
        assertNull(cache[ThumbnailKey(current, 42)])
    }
    @Test fun delayedAccountAResultAfterSwitchCannotPopulateAccountB() = runBlocking {
        val old = scope()
        var current = old
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val cache = mutableMapOf<ThumbnailKey, String>()
        val request = async {
            val captured = old
            started.complete(Unit)
            release.await()
            thumbnailIfCurrent(captured, { current }) {
                cache[ThumbnailKey(captured, 42)] = "late A pixels"
                "late A pixels"
            }
        }
        started.await()
        current = scope(account = "account-b")
        release.complete(Unit)
        assertNull(request.await())
        assertTrue(cache.isEmpty())
    }
    @Test fun delayedOldGenerationResultAfterClearIsDropped() = runBlocking {
        val old = scope()
        var current = old
        val release = CompletableDeferred<Unit>()
        var committed = false
        val job = async {
            release.await()
            thumbnailIfCurrent(old, { current }) { committed = true; "pixels" }
        }
        current = scope(generation = 8)
        release.complete(Unit)
        assertNull(job.await())
        assertFalse(committed)
    }
    @Test fun unresolvableSwitchGapDropsRequestAndStableScopePublishes() {
        assertNull(thumbnailIfCurrent(scope(), { null }) { "pixels" })
        assertEquals("pixels", thumbnailIfCurrent(scope(), { scope() }) { "pixels" })
    }
    @Test fun verifiedOwnerDiskNamespaceSurvivesColdProcessReconstruction() {
        val beforeRestart = thumbnailDiskNamespace("account-a", 7, 123456L)
        val afterRestart = thumbnailDiskNamespace("account-a", 7, 123456L)
        assertNotNull(beforeRestart)
        assertEquals(beforeRestart, afterRestart)
        // Runtime cache identity still changes with a reconstructed repository.
        assertNotEquals(scope(repo = Any()), scope(repo = Any()))
    }
    @Test fun diskNamespaceSeparatesAccountOwnerAndOfflineGeneration() {
        val original = thumbnailDiskNamespace("account-a", 7, 123456L)
        assertNotEquals(original, thumbnailDiskNamespace("account-b", 7, 123456L))
        assertNotEquals(original, thumbnailDiskNamespace("account-a", 7, 654321L))
        assertNotEquals(original, thumbnailDiskNamespace("account-a", 8, 123456L))
    }
    @Test fun unknownOwnerNeverClaimsPersistentVerifiedNamespace() {
        assertNull(thumbnailDiskNamespace("account-a", 7, null))
        assertNull(thumbnailDiskNamespace("account-a", 7, 0L))
        assertNull(thumbnailDiskNamespace("account-a", 7, -1L))
        assertNull(thumbnailDiskNamespace("", 7, 123456L))
    }
    @Test fun stableDiskNamespaceNeverContainsRawAccountPathText() {
        val namespace = thumbnailDiskNamespace("../../outside", 7, 123456L)!!
        assertFalse(namespace.contains(".."))
        assertFalse(namespace.contains("/"))
        assertFalse(namespace.contains("outside"))
    }
    @Test fun ownerChangeInvalidatesRuntimeScopeAsWellAsDiskNamespace() {
        val known = ThumbnailScope("account-a", 7, repository, preferences, connection, database, 123456L)
        val changed = ThumbnailScope("account-a", 7, repository, preferences, connection, database, 654321L)
        assertNotEquals(known, changed)
        assertNull(ThumbnailValue(ThumbnailKey(known, 42), "old owner pixels").visibleFor(ThumbnailKey(changed, 42)))
    }

}
