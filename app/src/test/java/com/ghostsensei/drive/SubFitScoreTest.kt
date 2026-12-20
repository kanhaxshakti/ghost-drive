package com.ghostsensei.drive

import com.ghostsensei.drive.player.SubtitleSync
import com.ghostsensei.drive.player.SubtitleCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.9.50 (Shakti, Nov 20): the best-fit subtitle hint must be honest — green only on strong combined
 * evidence (name tokens + length), NEVER on length or a bare top score, and abstains on ambiguity.
 */
class SubFitScoreTest {

    @Test fun exactBaseNameIsGreen() {
        val i = SubtitleSync.pickBest("Movie.Name.2024.1080p.WEB-DL.x264.mkv", 7000,
            listOf("Movie.Name.2024.1080p.WEB-DL.x264.srt" to null, "other.srt" to null))
        assertEquals(0, i)
    }

    @Test fun wrongEpisodeIsNeverSuggested() {
        // S01E03 sub for an S01E02 video: hard disqualify, even with matching tags and length
        val s = SubtitleSync.fitScore("Show.S01E02.1080p.WEB-DL.mkv", 2500, "Show.S01E03.1080p.WEB-DL.srt", 2_490_000L)
        assertEquals(-1, s)
    }

    @Test fun rightEpisodePlusTagsPlusLengthIsGreen() {
        val i = SubtitleSync.pickBest("Show.Name.S01E02.1080p.WEB-DL.x265.mkv", 2500,
            listOf("Show.Name.S01E02.1080p.WEB-DL.srt" to 2_480_000L, "Show.Name.S01E05.1080p.WEB-DL.srt" to 2_480_000L))
        assertEquals(0, i)
    }

    @Test fun episodeAloneWithoutLengthStaysBelowGreen() {
        // episode + tags match but no length evidence (not parsed): honest abstain
        val i = SubtitleSync.pickBest("Show.S01E02.1080p.WEB-DL.mkv", 2500,
            listOf("Show.S01E02.720p.srt" to null, "random.srt" to null))
        assertNull(i)
    }

    @Test fun lengthAloneIsNeverGreen() {
        // Telegram special: video has a generic name, sub has a real name. Length match only → abstain.
        val i = SubtitleSync.pickBest("videoplayback.mp4", 7000,
            listOf("Movie.Name.2024.1080p.srt" to 6_980_000L))
        assertNull(i)
    }

    @Test fun nearTieAbstains() {
        // two same-episode rips, both plausible, both above threshold, no clear winner: abstain
        val i = SubtitleSync.pickBest("Show.S01E02.1080p.mkv", 2500,
            listOf("Show.S01E02.WEB-DL.srt" to 2_480_000L,
                "Show.S01E02.BluRay.srt" to 2_480_000L))
        assertNull(i)
    }

    @Test fun subsetNamePlusLengthIsGreen() {
        // the everyday Telegram case: sub named from the same release, video has extra tokens
        val i = SubtitleSync.pickBest("Movie.2024.Hindi.1080p.WEB-DL.x264.mkv", 7000,
            listOf("Movie.2024.1080p.WEB-DL.srt" to 6_980_000L, "Something.Else.2019.srt" to 6_980_000L))
        assertEquals(0, i)
    }

    @Test fun clearMarginPicks() {
        val i = SubtitleSync.pickBest("Movie.2024.1080p.WEB-DL.x264.mkv", 7000,
            listOf("Movie.2024.1080p.WEB-DL.x264.srt" to 6_980_000L,
                "Totally.Other.Film.2019.720p.srt" to 6_980_000L))
        assertEquals(0, i)
    }

    @Test fun wayOffLengthBlocksGreen() {
        // plausible name but length off by >25%: likely a different cut → penalty sinks it
        val i = SubtitleSync.pickBest("Movie.2024.1080p.WEB-DL.mkv", 7000,
            listOf("Movie.2024.1080p.WEB-DL.Hindi.srt" to 4_000_000L))
        assertNull(i)
    }

    @Test fun episodeTagParsing() {
        assertEquals("s01e02", SubtitleSync.episodeTag("Show.S01E02.1080p.mkv"))
        assertEquals("s01e02", SubtitleSync.episodeTag("show.s1e2.mkv"))
        assertEquals("s02e11", SubtitleSync.episodeTag("Show.2x11.WEB.mkv"))
        assertEquals("e12", SubtitleSync.episodeTag("Anime E12 1080p.mkv"))
        assertNull(SubtitleSync.episodeTag("Movie.2024.1080p.mkv"))
    }

    @Test fun candidatesListEmptyAbstains() {
        assertNull(SubtitleSync.pickBest("Movie.2024.mkv", 7000, emptyList()))
    }

    @Test fun singleCandidateNeedsThresholdToo() {
        // one candidate but only weak evidence: still abstain
        assertNull(SubtitleSync.pickBest("Movie.2024.mkv", 7000, listOf("something_else.srt" to 6_900_000L)))
        // one candidate with strong evidence: green
        val i = SubtitleSync.pickBest("Movie.2024.1080p.WEB-DL.mkv", 7000, listOf("Movie.2024.1080p.WEB-DL.srt" to 6_900_000L))
        assertEquals(0, i)
    }

    @Test fun exactNameCannotOverrideContradictoryTiming() {
        assertNull(SubtitleSync.pickBest("Movie.2024.1080p.mkv", 7000,
            listOf("Movie.2024.1080p.srt" to 4_000_000L)))
    }

    @Test fun exactNameWithNearbyTimingStillWins() {
        assertEquals(0, SubtitleSync.pickBest("Movie.2024.1080p.mkv", 7000,
            listOf("Movie.2024.1080p.srt" to 6_980_000L)))
    }

    @Test fun invalidOrEmptyCueTimeDoesNotCountAsMatchingLength() {
        assertNull(SubtitleSync.pickBest("Movie.2024.1080p.mkv", 7000,
            listOf("Movie.2024.1080p.srt" to 0L)))
    }

    @Test fun overlappingCuesUseLatestEndNotLastStart() {
        assertEquals(7_000_000L, SubtitleSync.subtitleEndMs(listOf(
            SubtitleCue(6_900_000L, 7_000_000L, "long closing credit"),
            SubtitleCue(6_910_000L, 6_915_000L, "brief overlapping line"))))
    }

    @Test fun emptyOrInvalidCuesHaveUnknownDuration() {
        assertNull(SubtitleSync.subtitleEndMs(emptyList()))
        assertNull(SubtitleSync.subtitleEndMs(listOf(SubtitleCue(10L, 5L, "invalid"))))
    }

    @Test fun releaseTagsExtract() {
        val t = SubtitleSync.releaseTags("Movie.2024.1080p.WEB-DL.x265.HEVC.Hindi.mkv")
        assertTrue("1080p" in t && "webdl" in t && "x265" in t && "hevc" in t && "hindi" in t)
    }
}
