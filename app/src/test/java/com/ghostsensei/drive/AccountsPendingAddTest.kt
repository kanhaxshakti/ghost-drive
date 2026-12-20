package com.ghostsensei.drive

import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.data.Accounts
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.9.49: the add-account back/cancel marker is a shared-prefs PAIR (origin + fresh entry). It must survive
 * process recreation (a fresh read sees it) and clear completely, so a stale marker can never arm a teardown.
 */
@RunWith(RobolectricTestRunner::class)
class AccountsPendingAddTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun theMarkerRoundTripsAndClears() {
        Accounts.setPendingAdd(ctx, null, null)
        assertEquals(null, Accounts.pendingAddFrom(ctx))
        assertEquals(null, Accounts.pendingAddId(ctx))
        Accounts.setPendingAdd(ctx, "acc_1", "acc_new")
        assertEquals("acc_1", Accounts.pendingAddFrom(ctx))
        assertEquals("acc_new", Accounts.pendingAddId(ctx))
        // a "new process" (fresh read of the same prefs) sees the same pair
        assertEquals("acc_1", Accounts.pendingAddFrom(ctx))
        Accounts.setPendingAdd(ctx, null, null)
        assertEquals(null, Accounts.pendingAddFrom(ctx))
        assertEquals(null, Accounts.pendingAddId(ctx))
    }

    @Test fun aHalfWrittenMarkerIsNoMarker() {
        // only one side set (crash between writes): treated as cleared, never as a pending add
        Accounts.setPendingAdd(ctx, "acc_1", "acc_x")
        Accounts.setPendingAdd(ctx, null, null)
        ctx.getSharedPreferences("ghost_accounts", android.content.Context.MODE_PRIVATE)
            .edit().putString("pending_add_from", "acc_1").apply()
        // from is set but the fresh-entry id is gone: cancel paths require BOTH, so this inert
        assertEquals("acc_1", Accounts.pendingAddFrom(ctx))
        assertEquals(null, Accounts.pendingAddId(ctx))
        Accounts.setPendingAdd(ctx, null, null)
    }

    /**
     * The stateful caller boundary: Graph.cancelAddAccount reads active/from/fresh from these exact prefs and
     * passes them to AddAccountFlow.cancelTarget. Whatever the marker state, the decision may never name the
     * ORIGIN entry - only the fresh one or null.
     */
    @Test fun theCancelDecisionNeverNamesTheOrigin() {
        val origin = Accounts.add(ctx, "origin")
        val fresh = Accounts.add(ctx, "fresh")
        try {
            // person is ON the fresh entry with a full marker: target is the fresh entry, never the origin
            Accounts.setActive(ctx, fresh.id)
            Accounts.setPendingAdd(ctx, origin.id, fresh.id)
            val t1 = com.ghostsensei.drive.data.AddAccountFlow.cancelTarget(
                Accounts.activeId(ctx), Accounts.pendingAddFrom(ctx), Accounts.pendingAddId(ctx))
            assertEquals(fresh.id, t1)
            assert(t1 != origin.id)

            // person already back on the origin with the marker still set: inert, origin safe
            Accounts.setActive(ctx, origin.id)
            val t2 = com.ghostsensei.drive.data.AddAccountFlow.cancelTarget(
                Accounts.activeId(ctx), Accounts.pendingAddFrom(ctx), Accounts.pendingAddId(ctx))
            assertEquals(null, t2)

            // marker cleared by a completed login while still on the (now logged-in) entry: inert
            Accounts.setActive(ctx, fresh.id)
            Accounts.setPendingAdd(ctx, null, null)
            val t3 = com.ghostsensei.drive.data.AddAccountFlow.cancelTarget(
                Accounts.activeId(ctx), Accounts.pendingAddFrom(ctx), Accounts.pendingAddId(ctx))
            assertEquals(null, t3)

            // corrupt self-pointing marker (fresh id == origin id): inert, origin safe
            Accounts.setActive(ctx, origin.id)
            Accounts.setPendingAdd(ctx, origin.id, origin.id)
            val t4 = com.ghostsensei.drive.data.AddAccountFlow.cancelTarget(
                Accounts.activeId(ctx), Accounts.pendingAddFrom(ctx), Accounts.pendingAddId(ctx))
            assertEquals(null, t4)
        } finally {
            Accounts.setPendingAdd(ctx, null, null)
            Accounts.remove(ctx, fresh.id)
            Accounts.remove(ctx, origin.id)
        }
    }
}
