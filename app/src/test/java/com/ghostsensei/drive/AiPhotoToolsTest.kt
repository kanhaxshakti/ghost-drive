package com.ghostsensei.drive

import com.ghostsensei.drive.edit.ai.AiMath
import com.ghostsensei.drive.edit.ai.AiModels
import com.ghostsensei.drive.edit.ai.AiOpSpec
import com.ghostsensei.drive.edit.ai.AiTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiPhotoToolsTest {
    private val required = listOf(
        "BLUR", "PIXELATE", "BLUR_FACES", "PIXELATE_FACES", "BOKEH", "SKY",
        "EXPAND_9_16", "EXPAND_1_1", "EXPAND_4_5", "EXPAND_16_9", "ERASE", "CUTOUT", "BG_COLOR", "BG_BLUR",
        "BRIGHTNESS", "CONTRAST", "SATURATION", "WARMTH", "SHARPEN", "GRAYSCALE", "SEPIA", "VIVID", "VINTAGE",
        "CROP_1_1", "CROP_9_16", "CROP_4_5", "CROP_16_9", "FLIP_H", "ROTATE_90", "UPSCALE",
    )

    @Test fun opSetHasEveryContractOp() {
        for (op in required) assertTrue("missing $op", op in AiOpSpec.OPS)
        assertEquals(required.size, AiOpSpec.OPS.size)
    }

    @Test fun labelsAndMime() {
        for (op in AiOpSpec.OPS) {
            assertTrue(AiOpSpec.label(op).isNotBlank())
            assertFalse("label must not contain a path char: $op", AiOpSpec.label(op).contains('/') || AiOpSpec.label(op).contains(':'))
        }
        assertEquals("image/png", AiOpSpec.outputMime("CUTOUT"))
        assertEquals("image/jpeg", AiOpSpec.outputMime("BOKEH"))
        assertEquals("Sky badla", AiOpSpec.label("SKY"))
        assertEquals("IMG_1 (AI Bokeh).jpg", AiOpSpec.outName("IMG_1.jpg", "BOKEH"))
        assertEquals("cat (AI Cutout).png", AiOpSpec.outName("cat.heic", "CUTOUT"))
    }

    @Test fun ratioParsing() {
        assertEquals(9 to 16, AiMath.ratioOf("EXPAND_9_16"))
        assertEquals(16 to 9, AiMath.ratioOf("CROP_16_9"))
        assertNull(AiMath.ratioOf("BOKEH"))
    }

    @Test fun expandPadPerRatio() {
        // landscape 4000×3000 → 9:16 grows height, width unchanged
        val p = AiMath.expandPad(4000, 3000, 9, 16)
        assertEquals(4000, p.newW); assertEquals(7111, p.newH); assertEquals(0, p.offX); assertEquals((7111 - 3000) / 2, p.offY)
        // portrait 3000×4000 → 16:9 grows width
        val q = AiMath.expandPad(3000, 4000, 16, 9)
        assertEquals(7111, q.newW); assertEquals(4000, q.newH); assertEquals((7111 - 3000) / 2, q.offX)
        // 1:1 of 1000×500
        val r = AiMath.expandPad(1000, 500, 1, 1)
        assertEquals(1000, r.newW); assertEquals(1000, r.newH); assertEquals(250, r.offY)
        // 4:5 of 800×1000 is already 4:5 → no growth
        val s = AiMath.expandPad(800, 1000, 4, 5)
        assertEquals(800, s.newW); assertEquals(1000, s.newH)
        // never smaller than the photo
        for ((w, h) in listOf(123 to 457, 4032 to 3024, 1080 to 1920)) for (op in listOf("EXPAND_9_16", "EXPAND_1_1", "EXPAND_4_5", "EXPAND_16_9")) {
            val (a, b) = AiMath.ratioOf(op)!!
            val e = AiMath.expandPad(w, h, a, b)
            assertTrue(e.newW >= w && e.newH >= h)
            assertTrue(e.offX >= 0 && e.offY >= 0 && e.offX + w <= e.newW && e.offY + h <= e.newH)
        }
    }

    @Test fun centerCrop() {
        val b = AiMath.centerCrop(4000, 3000, 1, 1)
        assertEquals(500, b.l); assertEquals(3000, b.w); assertEquals(3000, b.h)
        val c = AiMath.centerCrop(1080, 1920, 16, 9)
        assertEquals(1080, c.w); assertEquals(607, c.h)
    }

    @Test fun eraseBoxContainsMaskAndStaysInside() {
        val img = 4000 to 3000
        val masks = listOf(
            AiMath.Box(100, 100, 160, 140), AiMath.Box(3900, 2900, 3990, 2990), AiMath.Box(1500, 1000, 1700, 1300),
            AiMath.Box(0, 0, 4000, 200), AiMath.Box(10, 10, 3990, 2990),
        )
        for (m in masks) {
            val b = AiMath.eraseBox(m, img.first, img.second)
            assertTrue("$b inside", b.l >= 0 && b.t >= 0 && b.r <= img.first && b.b <= img.second)
            assertTrue("$b covers $m", b.l <= m.l && b.t <= m.t && b.r >= m.r && b.b >= m.b)
        }
        // small mask → at least 512 px square of context
        val s = AiMath.eraseBox(AiMath.Box(1000, 1000, 1050, 1050), 4000, 3000)
        assertEquals(512, s.w); assertEquals(512, s.h)
        // tiny photo → whole photo
        val t = AiMath.eraseBox(AiMath.Box(10, 10, 20, 20), 300, 200)
        assertEquals(0, t.l); assertEquals(200, t.h)
        assertTrue(AiMath.eraseBox(AiMath.Box(0, 0, 0, 0), 100, 100).isEmpty())
    }

    @Test fun maskRegionsSplitsFarStrokes() {
        val gw = 10; val gh = 10
        val g = BooleanArray(gw * gh)
        g[0] = true; g[1] = true; g[11] = true      // top-left blob
        g[99] = true                                // bottom-right
        val r = AiMath.maskRegions(g, gw, gh, 40, 400, 380)
        assertEquals(2, r.size)
        assertEquals(AiMath.Box(0, 0, 80, 80), r[0])
        assertEquals(AiMath.Box(360, 360, 400, 380), r[1])
    }

    @Test fun tilesCoverEverything() {
        val tiles = AiMath.tiles(1300, 700, 512, 64)
        val covered = Array(700) { BooleanArray(1300) }
        for (t in tiles) { assertTrue(t.w <= 512 && t.h <= 512); for (y in t.t until t.b) for (x in t.l until t.r) covered[y][x] = true }
        assertTrue(covered.all { row -> row.all { it } })
        assertEquals(1, AiMath.tiles(300, 200, 512, 64).size)
    }

    @Test fun fitLongAndLetterbox() {
        assertEquals(2048 to 1536, AiMath.fitLong(4000, 3000, 2048))
        assertEquals(100 to 50, AiMath.fitLong(100, 50, 2048))
        val (s, ox, oy) = AiMath.letterbox(1000, 500, 512)
        assertEquals(0.512f, s, 1e-4f); assertEquals(0, ox); assertEquals(128, oy)
    }

    @Test fun skyPresets() {
        assertEquals(6, AiMath.SKIES.size)
        assertTrue(AiMath.SKIES.count { it.stars } >= 1)
        val n = AiMath.cloudNoise(1.3f, 2.7f, 5)
        assertTrue(n in 0f..1f)
        assertEquals(n, AiMath.cloudNoise(1.3f, 2.7f, 5), 0f)  // deterministic
        assertEquals(0xFF000000.toInt(), AiMath.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), AiMath.lerpColor(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
    }

    @Test fun bokehWeights() {
        assertEquals(0f, AiMath.bokehWeight(1f, 0.9f, 0.9f), 1e-6f)          // on the subject: sharp
        assertTrue(AiMath.bokehWeight(0f, 0.1f, 0.9f) > 0.9f)                  // far background: full blur
        assertTrue(AiMath.bokehWeight(0f, 0.85f, 0.9f) < AiMath.bokehWeight(0f, 0.3f, 0.9f))  // graded by depth
    }

    @Test fun modelRegistryIsHttpsWithSizes() {
        assertEquals(3, AiModels.ALL.size)
        for (m in AiModels.ALL) {
            assertTrue(m.urls.isNotEmpty())
            for (u in m.urls) assertTrue(u, u.startsWith("https://"))
            assertTrue(m.zipBytes > 0 && m.tfliteBytes > 0)
            assertTrue(m.sha256.all { it.length == 64 })
            assertTrue(m.sizeMb > 0)
        }
        assertNotNull(AiModels.byId("lama"))
        assertEquals(listOf("lama"), AiOpSpec.modelsFor("ERASE"))
        assertEquals(listOf("sky"), AiOpSpec.modelsFor("SKY"))
        assertTrue(AiOpSpec.modelOptional("EXPAND_1_1"))
        assertFalse(AiOpSpec.modelOptional("ERASE"))
    }

    @Test fun initialToolParsing() {
        assertEquals(AiTool.ERASE, AiTool.fromInitial("AI_ERASE"))
        assertEquals(AiTool.SKY, AiTool.fromInitial("ai_sky"))
        assertNull(AiTool.fromInitial("AI"))
        assertNull(AiTool.fromInitial(null))
    }
}
