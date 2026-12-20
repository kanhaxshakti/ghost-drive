package com.ghostsensei.drive

import com.ghostsensei.drive.data.LauncherIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.49: launcher identity plans + custom-shortcut rules. */
class LauncherIdentityTest {

    private val pkg = "com.ghostsensei.drive"

    @Test fun defaultIdentityEnablesOnlyTheAppEntry() {
        val plan = LauncherIdentity.enabledPlan(pkg, null)
        assertEquals(true, plan["com.ghostsensei.drive.MainActivity"])
        LauncherIdentity.presets.forEach { assertEquals(false, plan[pkg + it.aliasClass]) }
    }

    @Test fun aPresetIdentityEnablesExactlyOneComponent() {
        val notes = LauncherIdentity.presets.first { it.label == "Notes" }
        val plan = LauncherIdentity.enabledPlan(pkg, notes)
        assertEquals(1, plan.values.count { it })
        assertEquals(true, plan[pkg + notes.aliasClass])
        assertEquals(false, plan["com.ghostsensei.drive.MainActivity"])
    }

    @Test fun planReadbackDetectsUnappliedState() {
        val notes = LauncherIdentity.presets.first()
        val applied = LauncherIdentity.enabledPlan(pkg, notes)
        assertTrue(LauncherIdentity.planApplied(pkg, notes) { applied[it] == true })
        assertTrue(!LauncherIdentity.planApplied(pkg, notes) { true })   // everything still enabled
    }

    @Test fun shortcutLabelTrimsFallsBackAndCaps() {
        assertEquals("Ghost Drive", LauncherIdentity.shortcutLabel("   ", "Ghost Drive"))
        assertEquals("Meri Drive", LauncherIdentity.shortcutLabel("  Meri Drive  ", "Ghost Drive"))
        assertEquals(24, LauncherIdentity.shortcutLabel("x".repeat(40), "Ghost Drive").length)
    }

    @Test fun squareCropCentersTheLargestSquare() {
        assertTrue(LauncherIdentity.squareCrop(100, 60).contentEquals(intArrayOf(20, 0, 60)))
        assertTrue(LauncherIdentity.squareCrop(60, 100).contentEquals(intArrayOf(0, 20, 60)))
        assertTrue(LauncherIdentity.squareCrop(50, 50).contentEquals(intArrayOf(0, 0, 50)))
    }
}
