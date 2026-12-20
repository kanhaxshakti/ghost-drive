package com.ghostsensei.drive

import com.ghostsensei.drive.player.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Test

/** Guards the SRT/VTT/ASS time regexes that were mangled in the pasted source. */
class SubtitleParserTest {
    @Test fun srt() {
        val srt = "1\n00:00:01,500 --> 00:00:03,250\nHello <i>Kanha</i>\n\n2\n1:02:03,04 --> 1:02:05,000\nSecond line\n"
        val cues = SubtitleParser.parse(srt, "movie.srt")
        assertEquals(2, cues.size)
        assertEquals(1500L, cues[0].startMs)
        assertEquals(3250L, cues[0].endMs)
        assertEquals("Hello Kanha", cues[0].text)
        assertEquals(3723040L, cues[1].startMs)
        assertEquals("Hello Kanha", SubtitleParser.activeCueText(cues, 2000L, 0L))
    }

    @Test fun vttShortTimes() {
        val vtt = "WEBVTT\n\n00:05.000 --> 00:07.500\nShort form\n"
        val cues = SubtitleParser.parse(vtt, "a.vtt")
        assertEquals(1, cues.size)
        assertEquals(5000L, cues[0].startMs)
        assertEquals(7500L, cues[0].endMs)
    }

    @Test fun ass() {
        val ass = "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:10.50,0:00:12.00,Default,,0,0,0,,{\\b1}Bold\\Nnext\n"
        val cues = SubtitleParser.parse(ass, "a.ass")
        assertEquals(1, cues.size)
        assertEquals(10500L, cues[0].startMs)
        assertEquals(12000L, cues[0].endMs)
        assertEquals("Bold\nnext", cues[0].text)
    }
}
