package com.ghostsensei.drive

import com.ghostsensei.drive.ai.AiIntent
import com.ghostsensei.drive.ai.EditOp
import com.ghostsensei.drive.ai.IntentParser
import com.ghostsensei.drive.ai.SortKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentParserTest {
    private fun p(s: String) = IntentParser.parse(s)

    @Test fun createFolder() {
        assertEquals(AiIntent.CreateFolder("Anime"), p("make folder Anime"))
        assertEquals(AiIntent.CreateFolder("Movies"), p("folder banao Movies"))
        assertEquals(AiIntent.CreateFolder("Trip 2026"), p("Trip 2026 naam ka folder banao"))
        assertEquals(AiIntent.CreateFolder("Office"), p("create a new folder called Office"))
        assertEquals(AiIntent.CreateFolder("movies"), p("make folder movies"))
    }

    @Test fun renameMoveDelete() {
        assertEquals(AiIntent.Rename("resume", "CV final.pdf"), p("rename resume to CV final.pdf"))
        assertEquals(AiIntent.Rename("this", "Holiday.mp4"), p("rename to Holiday.mp4"))
        assertEquals(AiIntent.Rename("aadhar", "Aadhar card"), p("aadhar ka naam Aadhar card kar do"))
        assertEquals(AiIntent.Move("goa photos", "Trips"), p("move goa photos to Trips"))
        assertEquals(AiIntent.Move("salary slip", "Office"), p("salary slip ko Office folder mein daal do"))
        assertEquals(AiIntent.Delete("old resume"), p("delete old resume"))
        assertEquals(AiIntent.Delete("old resume"), p("old resume ko delete kar do"))
    }

    @Test fun starSortSummaryPlayHelp() {
        assertEquals(AiIntent.Star("passport", true), p("star passport"))
        assertEquals(AiIntent.Star("passport", false), p("unstar passport"))
        assertEquals(AiIntent.Sort(SortKey.SIZE, true), p("sort by size, sabse badi pehle"))
        assertEquals(AiIntent.Sort(SortKey.DATE, true), p("sort by newest"))
        assertEquals(AiIntent.Sort(SortKey.NAME, false), p("sort by name"))
        assertEquals(AiIntent.Summary, p("meri drive mein kya kahan hai?"))
        assertEquals(AiIntent.Summary, p("give me a summary"))
        assertEquals(AiIntent.Play("dark episode 3"), p("play dark episode 3"))
        assertEquals(AiIntent.Play("interstellar"), p("interstellar chala do"))
        assertEquals(AiIntent.HowTo("subtitles"), p("subtitle kaise lagaun"))
        assertEquals(AiIntent.HowTo("volume"), p("How do I boost volume to 200%?"))
        assertEquals(AiIntent.HowTo("edit_photo"), p("photo ka background kaise hataye"))
        assertEquals(AiIntent.HowTo("pip"), p("picture in picture kya hai"))
    }

    @Test fun find() {
        assertEquals(AiIntent.Find("aadhar card"), p("aadhar card kahan hai"))
        assertEquals(AiIntent.Find("aadhar card"), p("meri aadhar card kahan hai?"))
        assertEquals(AiIntent.Find("passport"), p("where is my passport"))
        assertEquals(AiIntent.Find("goa photos"), p("goa photos dikhao"))
        assertEquals(AiIntent.Find("bills"), p("find bills"))
    }

    @Test fun edits() {
        val bg = p("is photo ka background hata do") as AiIntent.Edit
        assertEquals(EditOp.REMOVE_BG, bg.op); assertEquals("this", bg.target)
        val bg2 = p("remove background from passport photo") as AiIntent.Edit
        assertEquals(EditOp.REMOVE_BG, bg2.op); assertEquals("from passport", bg2.target.replace("from ", "from "))
        assertEquals(EditOp.UPSCALE_4X, (p("is photo ko 4x upscale karo") as AiIntent.Edit).op)
        assertEquals(EditOp.UPSCALE_2X, (p("upscale this") as AiIntent.Edit).op)
        assertEquals(EditOp.ENHANCE, (p("enhance this photo") as AiIntent.Edit).op)
        assertEquals(EditOp.MUTE, (p("is video ko mute kar do") as AiIntent.Edit).op)
        assertEquals(EditOp.EXTRACT_AUDIO, (p("is video se audio nikalo") as AiIntent.Edit).op)
        assertEquals(EditOp.COMPRESS, (p("video compress karo") as AiIntent.Edit).op)
        val sp = p("is video ko 1.5x speed kar do") as AiIntent.Edit
        assertEquals(EditOp.SPEED, sp.op); assertEquals(1.5, sp.a!!, 0.001)
        val tr = p("trim 0:10 to 1:20") as AiIntent.Edit
        assertEquals(EditOp.TRIM, tr.op); assertEquals(10.0, tr.a!!, 0.01); assertEquals(80.0, tr.b!!, 0.01)
        val tr2 = p("pehle 15 second kaat do") as AiIntent.Edit
        assertEquals(15.0, tr2.a!!, 0.01); assertEquals(null, tr2.b)
        val tr3 = p("is video ko 1 min tak trim karo") as AiIntent.Edit
        assertEquals(EditOp.TRIM, tr3.op); assertEquals(0.0, tr3.a!!, 0.01); assertEquals(60.0, tr3.b!!, 0.01); assertEquals("this", tr3.target)
        val rot = p("rotate 180") as AiIntent.Edit
        assertEquals(EditOp.ROTATE, rot.op); assertEquals(180.0, rot.a!!, 0.01); assertEquals("this", rot.target)
        assertEquals("this", (p("इस फोटो का बैकग्राउंड हटा दो") as AiIntent.Edit).target)
    }

    @Test fun freeQuestionsGoToModel() {
        assertTrue(p("what should I name my vacation album?") is AiIntent.Chat)
        assertTrue(p("tell me a joke") is AiIntent.Chat)
    }

    @Test fun settings() {
        assertEquals(AiIntent.Setting("theme", "DARK"), p("dark theme kar do"))
        assertEquals(AiIntent.Setting("lang", "HINDI"), p("language Hindi kar do"))
        assertEquals(AiIntent.Setting("lang", "ENGLISH"), p("change language to english"))
        assertEquals(AiIntent.Setting("volume", "200"), p("volume 200% kar do"))
    }

    @Test fun fileSearchIsNotHowTo() {
        assertEquals(AiIntent.Find("aadhar card"), p("aadhar card kahan hai"))
    }

    @Test fun times() {
        assertEquals(80.0, IntentParser.parseTime("1:20")!!, 0.0)
        assertEquals(3723.0, IntentParser.parseTime("1:02:03")!!, 0.0)
    }
}
