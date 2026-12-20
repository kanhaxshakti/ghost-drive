package com.ghostsensei.drive

import com.ghostsensei.drive.ui.AnimSpeed
import com.ghostsensei.drive.ui.AnimStyle
import com.ghostsensei.drive.ui.MotionCfg
import com.ghostsensei.drive.ui.ReorderMath
import com.ghostsensei.drive.ui.SectionOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.9: animation settings maths, drag-to-reorder maths, per-section custom order. */
class V299Test {
    @Test fun motionSpeeds() {
        assertEquals(0, MotionCfg(AnimSpeed.OFF).ms(300))
        assertEquals(450, MotionCfg(AnimSpeed.SLOW).ms(300))
        assertEquals(300, MotionCfg(AnimSpeed.SMOOTH).ms(300))
        assertEquals(180, MotionCfg(AnimSpeed.FAST).ms(300))
        assertTrue(MotionCfg(AnimSpeed.OFF, AnimStyle.BOUNCY).off)
    }

    @Test fun reorderTargetList() {
        // one column, 100 px rows: dragging 2.4 rows down from 1 lands on 3
        assertEquals(3, ReorderMath.target(1, 0f, 240f, 300f, 100f, 1, 10))
        assertEquals(0, ReorderMath.target(1, 0f, -500f, 300f, 100f, 1, 10))   // clamped
        assertEquals(9, ReorderMath.target(8, 0f, 900f, 300f, 100f, 1, 10))
    }

    @Test fun reorderTargetGrid() {
        // 3 columns: from 4 (row 1, col 1) one right + one down → 8
        assertEquals(8, ReorderMath.target(4, 110f, 105f, 100f, 100f, 3, 12))
        // dragging past the left edge stays in column 0
        assertEquals(3, ReorderMath.target(4, -400f, 0f, 100f, 100f, 3, 12))
    }

    @Test fun neighboursShift() {
        assertEquals(-1, ReorderMath.shift(2, 1, 3))
        assertEquals(-1, ReorderMath.shift(3, 1, 3))
        assertEquals(0, ReorderMath.shift(4, 1, 3))
        assertEquals(1, ReorderMath.shift(1, 3, 1))
        assertEquals(0, ReorderMath.shift(3, 3, 1))
        val o = ReorderMath.slotOffset(3, -1, 100f, 80f, 3)   // index 3 (row1,col0) → index 2 (row0,col2)
        assertEquals(200f, o.x, 0.01f); assertEquals(-80f, o.y, 0.01f)
    }

    @Test fun keyShape() {
        assertTrue(com.ghostsensei.drive.ai.ui.NoKeyGuide.looksLikeKey("AIza" + "x".repeat(35)))
        org.junit.Assert.assertFalse(com.ghostsensei.drive.ai.ui.NoKeyGuide.looksLikeKey("hello"))
        org.junit.Assert.assertFalse(com.ghostsensei.drive.ai.ui.NoKeyGuide.looksLikeKey("AIza bad key with spaces 1234567890123"))
    }

    @Test fun eraserWindows() {
        // a 1500×300 mask region in a 4000×3000 photo → windows of 512, all inside the photo, capped at 16
        val wins = com.ghostsensei.drive.edit.ai.AiMath.refineWindows(com.ghostsensei.drive.edit.ai.AiMath.Box(1000, 1000, 2500, 1300), 4000, 3000, 512, 384, 16) { _, _, _, _ -> true }
        assertTrue(wins.isNotEmpty() && wins.size <= 16)
        assertTrue(wins.all { it.l >= 0 && it.t >= 0 && it.r <= 4000 && it.b <= 3000 && it.w == 512 && it.h == 512 })
        // windows with no mask are skipped
        assertEquals(0, com.ghostsensei.drive.edit.ai.AiMath.refineWindows(com.ghostsensei.drive.edit.ai.AiMath.Box(10, 10, 900, 900), 1000, 1000, 512, 384, 16) { _, _, _, _ -> false }.size)
        // small photo: window shrinks to the photo
        val small = com.ghostsensei.drive.edit.ai.AiMath.refineWindows(com.ghostsensei.drive.edit.ai.AiMath.Box(0, 0, 300, 200), 300, 200, 512, 384, 16) { _, _, _, _ -> true }
        assertEquals(listOf(com.ghostsensei.drive.edit.ai.AiMath.Box(0, 0, 300, 200)), small)
    }

    @Test fun moveAndSectionOrder() {
        assertEquals(listOf("b", "c", "a"), ReorderMath.move(listOf("a", "b", "c"), 0, 2))
        val saved = listOf("3", "1", "2")
        val items = listOf("1", "2", "3", "9")
        assertEquals(listOf("9", "3", "1", "2"), SectionOrder.apply(saved, items) { it })
        assertEquals(items, SectionOrder.apply(emptyList(), items) { it })
    }
}
