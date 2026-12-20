package com.ghostsensei.drive

import com.ghostsensei.drive.player.SubtitleCue
import com.ghostsensei.drive.player.SubtitleTimingMatch as Timing
import com.ghostsensei.drive.player.SubtitleTimingScan
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Neutral fixtures only. Timing match is not a claim about dialogue or filenames. */
class SubtitleTimingMatchTest {
    private val video = 7_200_000L
    private fun parsed(end: Long) = Timing.Evidence(Timing.Status.PARSED, end)
    private fun sample() = File.createTempFile("neutral-timing-", ".srt").apply {
        writeText("1\n00:00:01,000 --> 01:59:30,000\nNeutral final cue\n")
        deleteOnExit()
    }

    @Test fun thirtySecondSilentTailIsGreen() { assertTrue(Timing.matches(video, video - 30_000L)) }
    @Test fun thirtySecondOverrunIsGreen() { assertTrue(Timing.matches(video, video + 30_000L)) }
    @Test fun oneMillisecondBeyondEarlyBoundIsNotGreen() { assertFalse(Timing.matches(video, video - 60_001L)) }
    @Test fun oneMillisecondBeyondLateBoundIsNotGreen() { assertFalse(Timing.matches(video, video + 60_001L)) }
    @Test fun sixtySecondSilentTailIsGreen() { assertTrue(Timing.matches(video, video - 60_000L)) }
    @Test fun sixtySecondOverrunIsGreen() { assertTrue(Timing.matches(video, video + 60_000L)) }
    @Test fun screenshotTimingGapIsEightyFourSecondsAndNotGreen() {
        val videoMs = (2L * 3600 + 32 * 60 + 10) * 1000
        val lastCueMs = (2L * 3600 + 30 * 60 + 45) * 1000 + 960
        assertEquals(84_040L, videoMs - lastCueMs)
        assertFalse(Timing.matches(videoMs, parsed(lastCueMs)))
        assertEquals("Last cue 2:30:45.960 · -0:01:24.040 from video end", Timing.label(videoMs, parsed(lastCueMs)))
    }
    @Test fun exactEndMatches() { assertTrue(Timing.matches(video, video)) }
    @Test fun missingVideoDurationIsNotGreen() { assertFalse(Timing.matches(0L, video)); assertFalse(Timing.matches(-1L, video)) }
    @Test fun missingCueEndIsNotGreen() { assertFalse(Timing.matches(video, null as Long?)); assertFalse(Timing.matches(video, 0L)) }
    @Test fun failedEvidenceCannotSupplyGreenEvenWithEnd() { assertFalse(Timing.matches(video, Timing.Evidence(Timing.Status.FAILED, video))) }
    @Test fun unknownEvidenceIsNotGreen() { assertFalse(Timing.matches(video, null as Timing.Evidence?)) }
    @Test fun overlapUsesMaximumValidEnd() {
        assertEquals(9_000L, Timing.endOf(listOf(SubtitleCue(1_000, 9_000, "long"), SubtitleCue(2_000, 3_000, "short"))))
    }
    @Test fun malformedEmptyAndNegativeCuesAreExcluded() {
        assertNull(Timing.endOf(listOf(SubtitleCue(-1, 100, "negative"), SubtitleCue(20, 10, "reverse"), SubtitleCue(1, 999, " "))))
    }
    @Test fun inspectParsesWholeFileNotVisiblePartialCue() {
        val f = sample()
        f.appendText("\n2\n01:59:40,000 --> 02:01:01,000\nLater neutral cue\n")
        val result = Timing.inspect(f, "unrelated-name.srt")
        assertEquals(7_261_000L, result.endMs)
        assertFalse(Timing.matches(video, result))
    }
    @Test fun allTimingMatchesSortBeforeWrongTimingRegardlessOfName() {
        val names = listOf("video-exact-name.srt", "unrelated-z.srt", "unrelated-a.srt", "no-evidence.srt")
        val evidence = mapOf(names[0] to parsed(video - 500_000), names[1] to parsed(video), names[2] to parsed(video - 30_000))
        assertEquals(listOf(names[2], names[1], names[3], names[0]), Timing.rank(names, video, { evidence[it] }, { it }))
    }
    @Test fun tiesDoNotRemoveGreenFromEitherMatch() {
        assertTrue(Timing.matches(video, parsed(video))); assertTrue(Timing.matches(video, parsed(video)))
    }
    @Test fun matchingNamesWithUnknownTimingDoNotGainGreen() {
        assertFalse(Timing.matches(video, Timing.Evidence(Timing.Status.EMPTY)))
    }
    @Test fun unknownRealDurationReclassifiesWithoutReparsing() {
        val evidence = parsed(video)
        assertFalse(Timing.matches(0L, evidence)); assertTrue(Timing.matches(video, evidence))
    }
    @Test fun failedAndUnknownSizeLabelsDoNotClaimMatch() {
        assertTrue(Timing.label(video, Timing.Evidence(Timing.Status.FAILED)).contains("failed"))
        assertTrue(Timing.label(video, Timing.Evidence(Timing.Status.UNKNOWN_SIZE)).contains("not checked"))
    }
    @Test fun timingLabelStatesFinalCueAndDifference() {
        assertEquals("Last cue 1:59:30 · -0:00:30 from video end", Timing.label(video, parsed(video - 30_000)))
    }
    @Test fun millisecondBoundaryRemainsVisibleInLabel() {
        assertTrue(Timing.label(video, parsed(video + 60_001L)).contains("+0:01:00.001"))
        assertFalse(Timing.matches(video, parsed(video + 60_001L)))
    }
    @Test fun keyChangesWhenUnderlyingSubtitleChanges() {
        val key = Timing.Key(1, 3, 5, 100, "neutral.srt")
        assertNotEquals(key, key.copy(fileId = 4)); assertNotEquals(key, key.copy(size = 200)); assertNotEquals(key, key.copy(date = 6))
    }
    @Test fun scanVisitsFifthAndLaterFiles() = runBlocking {
        val result = mutableMapOf<Int, Timing.Evidence>()
        val f = sample()
        SubtitleTimingScan.run((1..7).toList(), result, { it }, { "neutral-$it.srt" }, { f.length() }, { f }, { k, v -> result[k] = v })
        assertEquals(7, result.size)
        assertTrue(Timing.matches(video, result[7]))
    }
    @Test fun successfulEvidenceIsReused() = runBlocking {
        val f = sample()
        val result = mutableMapOf(1 to parsed(video))
        var downloads = 0
        SubtitleTimingScan.run(listOf(1), result, { it }, { "neutral.srt" }, { f.length() }, { downloads++; f }, { k, v -> result[k] = v })
        assertEquals(0, downloads)
    }
    @Test fun transientFailureRetriesOnNextScan() = runBlocking {
        val f = sample(); val result = mutableMapOf<Int, Timing.Evidence>(); var downloads = 0
        val fetch: suspend (Int) -> File = { downloads++; if (downloads == 1) throw java.io.IOException("neutral failure") else f }
        SubtitleTimingScan.run(listOf(1), result, { it }, { "neutral.srt" }, { f.length() }, fetch, { k, v -> result[k] = v })
        assertEquals(Timing.Status.FAILED, result[1]?.status)
        SubtitleTimingScan.run(listOf(1), result, { it }, { "neutral.srt" }, { f.length() }, fetch, { k, v -> result[k] = v })
        assertEquals(Timing.Status.PARSED, result[1]?.status); assertEquals(2, downloads)
    }
    @Test fun declaredOversizeAndUnknownSizeNeverAutoDownload() = runBlocking {
        val result = mutableMapOf<Int, Timing.Evidence>(); var downloads = 0
        SubtitleTimingScan.run(listOf(1, 2), result, { it }, { "neutral.srt" }, { if (it == 1) Timing.MAX_FILE_BYTES + 1L else 0L },
            { downloads++; sample() }, { k, v -> result[k] = v })
        assertEquals(0, downloads)
        assertEquals(Timing.Status.TOO_LARGE, result[1]?.status); assertEquals(Timing.Status.UNKNOWN_SIZE, result[2]?.status)
    }
    @Test fun cancellationDoesNotPublishFailureOrStaleResult() = runBlocking {
        val started = CompletableDeferred<Unit>(); val held = CompletableDeferred<File>()
        val result = mutableMapOf<Int, Timing.Evidence>()
        val job = launch {
            SubtitleTimingScan.run(listOf(1), result, { it }, { "neutral.srt" }, { 200L },
                { started.complete(Unit); held.await() }, { k, v -> result[k] = v })
        }
        started.await(); job.cancelAndJoin()
        assertTrue(result.isEmpty())
    }
}
