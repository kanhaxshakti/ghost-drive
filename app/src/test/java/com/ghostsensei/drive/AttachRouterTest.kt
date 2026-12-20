package com.ghostsensei.drive

import com.ghostsensei.drive.ai.AttachRoute
import com.ghostsensei.drive.ai.AttachRouter
import com.ghostsensei.drive.ai.ChatAttachment
import com.ghostsensei.drive.ai.ChatRouter
import com.ghostsensei.drive.ai.DrivePick
import com.ghostsensei.drive.ai.EditOp
import com.ghostsensei.drive.ai.FileCmd
import com.ghostsensei.drive.ai.PickFilter
import com.ghostsensei.drive.ai.QOp
import com.ghostsensei.drive.data.FolderEntity
import com.ghostsensei.drive.data.ItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.6 📎: attachment → command routing, the no-file → picker path, and chatbot routing. */
class AttachRouterTest {
    private val photo = ChatAttachment.drive(1, "IMG_1001.jpg", "IMAGE", 2_000_000)
    private val photo2 = ChatAttachment.drive(2, "IMG_1002.jpg", "IMAGE", 2_000_000)
    private val video = ChatAttachment.drive(3, "Trip.mp4", "VIDEO", 90_000_000)
    private val video2 = ChatAttachment.drive(4, "Party.mp4", "VIDEO", 80_000_000)
    private val phonePhoto = ChatAttachment.phone("content://media/picker/0/1", "selfie.jpg", "IMAGE", 1_000_000, "image/jpeg")

    private fun route(q: String, att: List<ChatAttachment> = emptyList(), ctx: List<ChatAttachment> = emptyList(), shown: List<ChatAttachment> = emptyList()) =
        AttachRouter.route(q, att, ctx, emptyList(), shown)

    // ---- Kanha's exact case (1:38 PM): nothing open, nothing attached → the picker, not "Open first"
    @Test fun noTargetOpensPhotoPicker() {
        val r = route("Is photo ka background hata do")
        assertTrue(r is AttachRoute.Pick)
        r as AttachRoute.Pick
        assertEquals(PickFilter.IMAGE, r.filter)
        assertEquals(FileCmd.Edit(EditOp.REMOVE_BG), r.cmd)
        assertEquals(1, r.min)
    }

    @Test fun noTargetPickerFilters() {
        assertEquals(PickFilter.VIDEO, (route("1 min tak trim karo") as AttachRoute.Pick).filter)
        assertEquals(PickFilter.IMAGE, (route("upscale karo") as AttachRoute.Pick).filter)
        val m = route("merge karo") as AttachRoute.Pick
        assertEquals(PickFilter.VIDEO, m.filter); assertEquals(2, m.min)
        assertEquals(PickFilter.VIDEO, (route("is video ki details") as AttachRoute.Pick).filter)
        assertEquals(PickFilter.VIDEO, (route("is video mein kya hai") as AttachRoute.Pick).filter)
        assertEquals(PickFilter.MEDIA, (route("play karo") as AttachRoute.Pick).filter)
        assertTrue(route("delete karo") is AttachRoute.Pick)
        assertTrue(route("rename karo Holiday") is AttachRoute.Pick)
    }

    // ---- attached chips: the next command applies to them
    @Test fun commandsApplyToAttachments() {
        val bg = route("background hata do", listOf(photo, photo2)) as AttachRoute.Apply
        assertEquals(FileCmd.Edit(EditOp.REMOVE_BG), bg.cmd); assertEquals(listOf(photo, photo2), bg.targets); assertFalse(bg.fromContext)
        val up = route("upscale karo", listOf(phonePhoto)) as AttachRoute.Apply
        assertEquals(EditOp.UPSCALE_2X, (up.cmd as FileCmd.Edit).op); assertEquals(listOf(phonePhoto), up.targets)
        val trim = route("1 min tak trim karo", listOf(video)) as AttachRoute.Apply
        val e = trim.cmd as FileCmd.Edit
        assertEquals(EditOp.TRIM, e.op); assertEquals(0.0, e.a!!, 0.0); assertEquals(60.0, e.b!!, 0.0)
        val merge = route("merge karo", listOf(video, video2)) as AttachRoute.Apply
        assertEquals(EditOp.MERGE, (merge.cmd as FileCmd.Edit).op); assertEquals(listOf(video, video2), merge.targets)
        assertEquals(FileCmd.Details(false), (route("is video ki details", listOf(video)) as AttachRoute.Apply).cmd)
        assertEquals(FileCmd.Details(true), (route("is video mein kya hai", listOf(video)) as AttachRoute.Apply).cmd)
        assertEquals(FileCmd.Play, (route("play karo", listOf(video)) as AttachRoute.Apply).cmd)
        assertEquals(FileCmd.Delete, (route("delete karo", listOf(photo)) as AttachRoute.Apply).cmd)
        assertEquals(FileCmd.Rename("Holiday"), (route("rename karo Holiday", listOf(photo)) as AttachRoute.Apply).cmd)
        assertEquals(FileCmd.Rename("Goa trip"), (route("naam badlo Goa trip", listOf(photo)) as AttachRoute.Apply).cmd)
        // English + Hindi
        assertTrue((route("remove background", listOf(photo)) as AttachRoute.Apply).cmd is FileCmd.Edit)
        assertEquals(EditOp.MERGE, ((route("इन्हें जोड़ दो", listOf(video, video2)) as AttachRoute.Apply).cmd as FileCmd.Edit).op)
    }

    @Test fun mixedAttachmentsOnlyFittingOnes() {
        val r = route("background hata do", listOf(photo, video)) as AttachRoute.Apply
        assertEquals(listOf(photo), r.targets)
        val t = route("trim karo 10 se 20 tak", listOf(photo, video)) as AttachRoute.Apply
        assertEquals(listOf(video), t.targets)
    }

    @Test fun wrongKindOrTooFewOpensPicker() {
        val r = route("background hata do", listOf(video)) as AttachRoute.Pick
        assertEquals(PickFilter.IMAGE, r.filter); assertEquals(listOf(video), r.have)
        val m = route("merge karo", listOf(video)) as AttachRoute.Pick
        assertEquals(2, m.min); assertEquals(listOf(video), m.keep)
    }

    @Test fun singleCommandsTakeOne() {
        assertEquals(listOf(video), (route("play karo", listOf(video, video2)) as AttachRoute.Apply).targets)
        assertEquals(listOf(photo), (route("rename karo X", listOf(photo, photo2)) as AttachRoute.Apply).targets)
    }

    // ---- rule 4: "is photo / is video" = the last file attached, opened or shown in this chat
    @Test fun contextResolvesThis() {
        val ctx = listOf(video, photo)                       // newest first: the video, then a photo
        val bg = route("is photo ka background hata do", ctx = ctx) as AttachRoute.Apply
        assertEquals(listOf(photo), bg.targets); assertTrue(bg.fromContext)
        val d = route("is video ki details", ctx = ctx) as AttachRoute.Apply
        assertEquals(listOf(video), d.targets)
        assertEquals(listOf(video), (route("play karo", ctx = ctx) as AttachRoute.Apply).targets)
        // merge needs 2: one from context is kept, the picker asks for more
        val m = route("merge karo", ctx = ctx) as AttachRoute.Pick
        assertEquals(listOf(video), m.keep)
    }

    @Test fun namedFileGoesTheNormalWay() {
        assertEquals(AttachRoute.PassThrough, route("IMG_1234 ka background hata do"))
        assertEquals(AttachRoute.PassThrough, route("Avengers chalao"))
        assertEquals(AttachRoute.PassThrough, route("sabse bada file"))
        assertEquals(AttachRoute.PassThrough, route("Movies folder me kya hai"))
        assertEquals(AttachRoute.PassThrough, route("kal kya upload kiya", listOf(photo)))
        assertEquals(AttachRoute.PassThrough, route("folder banao Trips", listOf(photo)))
    }

    // ---- Kanha 2:11 PM: "in image main kya je" is a content question about the files just shown, not a search for "je"
    @Test fun kanhaContentPhrasings() {
        assertTrue(ChatRouter.isContentAsk("in image main kya je"))
        assertTrue(ChatRouter.isContentAsk("in image mage main kya he"))
        assertTrue(ChatRouter.isContentAsk("is photo mein kya hai"))
        assertTrue(ChatRouter.isContentAsk("what is in this video"))
        assertTrue(ChatRouter.isContentAsk("ye kya hai", hasAttachments = true))
        assertFalse(ChatRouter.isContentAsk("ye kya hai"))
        assertFalse(ChatRouter.isContentAsk("Movies folder me kya hai"))
        assertFalse(ChatRouter.isContentAsk("sabse badi video mein kya hai"))
        assertFalse(ChatRouter.isContentAsk("kal kya upload kiya"))
        assertFalse(ChatRouter.isContentAsk("AI kya hota hai"))
        val shown = listOf(photo, photo2, ChatAttachment.drive(5, "IMG_1003.jpg", "IMAGE", 1))
        val r = route("in image main kya je", shown = shown, ctx = shown) as AttachRoute.Apply
        assertEquals(FileCmd.Details(true), r.cmd); assertEquals(3, r.targets.size)
        val one = route("is photo mein kya hai", shown = shown, ctx = shown) as AttachRoute.Apply
        assertEquals(1, one.targets.size)
        assertTrue(route("in image main kya je") is AttachRoute.Pick)
    }

    @Test fun chatVsData() {
        // a search word that matched nothing is a misread sentence → chat, never "couldn't find 'je'"
        assertTrue(ChatRouter.trustData(QOp.LIST, listOf("je"), null, 0))         // "je" is filler → trusted (no real word)
        assertFalse(ChatRouter.trustData(QOp.LIST, listOf("quantum", "physics"), null, 0))
        assertTrue(ChatRouter.trustData(QOp.LIST, listOf("avengers"), null, 3))
        assertTrue(ChatRouter.trustData(QOp.TOP, emptyList(), null, 0))
        assertFalse(ChatRouter.trustData(QOp.DETAILS, emptyList(), "je mage", 0))
        assertTrue(ChatRouter.isSmallTalk("hello"))
        assertTrue(ChatRouter.isSmallTalk("kaise ho bhai"))
        assertTrue(ChatRouter.isSmallTalk("thank you"))
        assertFalse(ChatRouter.isSmallTalk("sabse bada file"))
        assertEquals(listOf("image"), ChatRouter.meaningfulWords("in image main kya je"))
    }

    @Test fun genericTargets() {
        assertTrue(AttachRouter.isGeneric("this"))
        assertTrue(AttachRouter.isGeneric("is photo"))
        assertTrue(AttachRouter.isGeneric("in dono videos"))
        assertFalse(AttachRouter.isGeneric("IMG_1234"))
        assertEquals("IMAGE", AttachRouter.kindHint("is photo ka background"))
        assertEquals("VIDEO", AttachRouter.kindHint("is vedio ko trim karo"))
        assertEquals(null, AttachRouter.kindHint("ise delete karo"))
    }

    @Test fun phoneKinds() {
        assertEquals("IMAGE", ChatAttachment.kindOf("image/heic", "a"))
        assertEquals("VIDEO", ChatAttachment.kindOf(null, "clip.MP4"))
        assertEquals("OTHER", ChatAttachment.kindOf("application/zip", "x.zip"))
        assertTrue(phonePhoto.key.startsWith("p:")); assertFalse(phonePhoto.isDrive)
    }

    // ---- drive picker: folder navigation, whole-drive search, filter
    private fun item(id: Long, name: String, kind: String, folder: String?, caption: String = "") = ItemEntity(
        messageId = id, date = id, kind = kind, tgName = name, mime = "", size = 1, caption = caption, fileId = 0, thumbFileId = null, mini = null,
        width = 0, height = 0, duration = 0, isForward = false, folderId = folder,
    )

    @Test fun drivePickerVisible() {
        val folders = listOf(FolderEntity("f1", "Trips", null, 0), FolderEntity("f2", "Goa", "f1", 0))
        val items = listOf(
            item(1, "beach.jpg", "IMAGE", "f2"), item(2, "dance.mp4", "VIDEO", "f2"), item(3, "root.jpg", "IMAGE", null),
            item(4, "copy.mp4", "VIDEO", null, "#gd-rendition 360p"), item(5, "notes.pdf", "PDF", null),
        )
        val (rootFolders, rootFiles) = DrivePick.visible(items, folders, null, "", PickFilter.ANY)
        assertEquals(listOf("Trips"), rootFolders.map { it.name }); assertEquals(setOf(3L, 5L), rootFiles.map { it.messageId }.toSet())
        assertEquals(listOf("Goa"), DrivePick.visible(items, folders, "f1", "", PickFilter.ANY).first.map { it.name })
        assertEquals(listOf(2L), DrivePick.visible(items, folders, "f2", "", PickFilter.VIDEO).second.map { it.messageId })
        // search covers the whole drive, never the hidden copies
        assertEquals(listOf(1L), DrivePick.visible(items, folders, null, "beach", PickFilter.IMAGE).second.map { it.messageId })
        assertEquals(emptyList<Long>(), DrivePick.visible(items, folders, null, "copy", PickFilter.ANY).second.map { it.messageId })
    }
}
