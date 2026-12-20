package com.ghostsensei.drive
import com.ghostsensei.drive.ai.*
import com.ghostsensei.drive.ai.chat.PhotoOpRouter
import org.junit.Test
import org.junit.Assert.*
class Chat102ExplanationRoutingTest {
 @Test fun explanationsNeverBecomeFileOperations() {
  val qs=listOf("what is a zip file","what is a pdf","what is an apk","how do videos get compressed","difference between audio and video","how to create a zip file","explain photo compression","why are files large","teach me video editing","compare audio formats","what are duplicate files","how does storage work","what is background blur","explain image sharpness","how to rotate a video")
  for(q in qs) {
   assertTrue(q,IntentParser.parse(q) is AiIntent.Chat)
   assertNull(q,DataQueryParser.parse(q))
   assertNull(q,PhotoOpRouter.parse(q))
   assertEquals(q,AttachRoute.PassThrough,AttachRouter.route(q,emptyList(),emptyList()))
  }
 }
 @Test fun attachmentCommandsRemainAvailable() {
  val photo=ChatAttachment.drive(1,"neutral.jpg","IMAGE",100)
  assertTrue(AttachRouter.route("isko rotate karo",listOf(photo),emptyList()) is AttachRoute.Apply)
  assertTrue(AttachRouter.route("is photo ka background hata do",emptyList(),emptyList()) is AttachRoute.Pick)
  assertNotNull(PhotoOpRouter.parse("isko blur karo"))
  assertTrue(IntentParser.parse("delete old resume") is AiIntent.Delete)
  assertTrue(IntentParser.parse("How do I boost volume to 200%?") is AiIntent.HowTo)
 }
 @Test fun generalMediaDoesNotRequestDriveContext() {
  assertFalse(GhostAiPrompt.looksLikeDrive("i like movies"))
  assertFalse(GhostAiPrompt.looksLikeDrive("which song is this"))
 }
}
