package com.ghostsensei.drive.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.9.13: model order, rests after refusals, the 429's own wait — measured with a new key on Nov 4. */
class GoogleModelsTest {
    private val real429 = """{"error":{"code":429,"message":"You exceeded your current quota ... limit: 15, model: gemini-3.1-flash-lite ...\nPlease retry in 51.471521959s.","status":"RESOURCE_EXHAUSTED","details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier","quotaValue":"15"}]},{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"51s"}]}}"""

    @Test fun liteModelsFirstAndNoDeadModels() {
        assertEquals("gemini-3.1-flash-lite", GoogleModels.CHAT.first())
        assertEquals("gemini-3.5-flash-lite", GoogleModels.CHAT[1])
        assertFalse(GoogleModels.CHAT.contains("gemini-2.0-flash"))
    }

    @Test fun thinkingFieldOnlyForTwoPointFive() {
        assertTrue(GoogleModels.thinkingOff("gemini-2.5-flash"))
        assertFalse(GoogleModels.thinkingOff("gemini-flash-lite-latest")) // 400 "invalid argument" with it (Nov 4)
        assertFalse(GoogleModels.thinkingOff("gemini-3.1-flash-lite"))
        assertFalse(OnlineAi.thinkingOff("gemini-flash-latest"))
    }

    @Test fun retryDelayIsRead() {
        assertEquals(51_000L, GoogleModels.retryDelayMs(real429))
        assertEquals(12_500L, GoogleModels.retryDelayMs("Please retry in 12.5s."))
        assertNull(GoogleModels.retryDelayMs("""{"error":{"code":429,"message":"Resource has been exhausted (e.g. check quota)."}}"""))
        assertFalse(GoogleModels.isPerDay(real429))
        assertTrue(GoogleModels.isPerDay("GenerateRequestsPerDayPerProjectPerModel-FreeTier"))
    }

    @Test fun refusalsMapToReasons() {
        assertEquals(ModelRotation.Why.GONE, ModelRotation.why(404, GhostKey.reason(404, "no longer available to new users")))
        assertEquals(ModelRotation.Why.BUSY, ModelRotation.why(503, GhostKey.reason(503, "high demand")))
        assertEquals(ModelRotation.Why.QUOTA, ModelRotation.why(429, GhostKey.reason(429, real429)))
        assertEquals(ModelRotation.Why.BAD_REQUEST, ModelRotation.why(400, GhostKey.reason(400, "Request contains an invalid argument.")))
        assertNull(ModelRotation.why(400, GhostKey.reason(400, "API key not valid. Please pass a valid API key.")))
    }

    @Test fun rotationSkipsRestingModelsAndHonours429Wait() {
        var now = 1_000_000L
        val r = ModelRotation(listOf("a", "b", "c"), clock = { now })
        assertEquals(listOf("a", "b", "c"), r.order())
        r.onFailure("a", ModelRotation.Why.GONE)
        r.onFailure("b", ModelRotation.Why.QUOTA, retryAfterMs = 51_000)
        assertEquals(listOf("c"), r.order())
        r.onSuccess("c")
        r.onFailure("c", ModelRotation.Why.BUSY)
        assertEquals(emptyList<String>(), r.order())
        assertEquals(20_000L, r.waitMs()) // the busy one is back first
        now += 20_000
        assertEquals(listOf("c"), r.order())
        now += 31_000
        assertEquals(listOf("b", "c"), r.order()) // b rested exactly its 51 s
        r.onSuccess("b")
        assertEquals("b", r.order().first())     // the one that worked leads
    }

    @Test fun rotationStaysUnderThePerMinuteLimit() {
        var now = 0L
        val r = ModelRotation(listOf("a", "b"), clock = { now }, perMinute = 3)
        repeat(3) { r.onSent("a"); now += 1_000 }
        assertEquals(listOf("b"), r.order())
        repeat(3) { r.onSent("b"); now += 1_000 }
        assertEquals(emptyList<String>(), r.order())
        assertEquals(54_000L, r.waitMs()) // a's first send leaves the 60 s window
        now += 54_000
        assertEquals(listOf("a"), r.order())
    }
}
