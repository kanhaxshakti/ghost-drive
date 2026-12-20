package com.ghostsensei.drive

import com.ghostsensei.drive.ai.OnlineAi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Opt-in, real network: runs the app's OWN request code against the real service with a real key read from a file
 * (-Dgd.keyfile, never in the source). Skipped in normal builds. Prints only model names / lengths, never the key.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyLiveIntegrationTest {
    private fun key(): String? = System.getProperty("gd.keyfile")?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).readText().trim() }.getOrNull() }

    @Test fun chatHiAnswer() {
        val k = key(); assumeTrue(k != null)
        runBlocking {
            OnlineAi.workingModel = null
            val chat = OnlineAi.streamModels(k!!, { m -> OnlineAi.body("You are Ghost AI. Reply briefly in Hinglish.", listOf(OnlineAi.Turn(true, "hi")), emptyList(), m) }) {}
            println("KEYTEST chat hi -> model=${OnlineAi.workingModel} len=${chat.length} text=${chat.take(80)}")
            assertTrue(chat.isNotBlank())
        }
    }
}
