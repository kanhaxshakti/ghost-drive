package com.ghostsensei.drive

import com.ghostsensei.drive.player.ContainerMetadata
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ContainerMetadata122Test {
    private fun report(bytes: ByteArray): String {
        val file = File.createTempFile("neutral-container-", ".bin")
        try { file.writeBytes(bytes); return file.inputStream().channel.use(ContainerMetadata::inspect) }
        finally { file.delete() }
    }
    @Test fun actualNeutralIndexFamiliesAreReportedWithoutSampleRead() {
        fun fixture(name: String) = javaClass.classLoader!!.getResourceAsStream("containers/$name")!!.readBytes()
        val unindexed = report(fixture("fmp4_no_sidx.mp4"))
        assertTrue(unindexed.contains("fragments=true; sidx=false"))
        assertTrue(unindexed.contains("No video/audio decoded"))
        assertTrue(report(fixture("fmp4_sidx.mp4")).contains("sidx=true"))
        assertTrue(report(fixture("mp4_faststart.mp4")).contains("nonempty_sample_timing=true"))
    }
    @Test fun malformedSizesDoNotLoopOrAllocateFromFileSizes() {
        for (bytes in listOf(byteArrayOf(), byteArrayOf(0,0,0,2,102,116,121,112),
            byteArrayOf(0,0,0,1,109,111,111,118,127,127,127,127,127,127,127,127))) {
            assertTrue(report(bytes).length < 2000)
        }
    }
    @Test fun hostileHeadersStayBounded() {
        val random = kotlin.random.Random(122)
        repeat(1500) {
            val bytes = ByteArray(random.nextInt(0, 512)).also(random::nextBytes)
            assertTrue(report(bytes).length < 10000)
        }
    }
    @Test fun encodedPayloadIsSkipped() {
        val bytes = byteArrayOf(0,0,0,16,109,100,97,116) + ByteArray(8) { 127 }
        val text = report(bytes)
        assertTrue(text.contains("boxes_scanned=1"))
        assertFalse(text.contains("Unrecognized box"))
    }
    @Test fun payloadBytesAreNeverRead() {
        val bytes = byteArrayOf(0,0,0,16,109,100,97,116) + ByteArray(8) { 127 }
        val channel = object : java.nio.channels.SeekableByteChannel {
            var offset = 0L
            var opened = true
            override fun read(dst: java.nio.ByteBuffer): Int {
                check(offset < 8 && offset + dst.remaining() <= 8) { "Encoded sample payload was read" }
                val n = dst.remaining()
                dst.put(bytes, offset.toInt(), n); offset += n
                return n
            }
            override fun write(src: java.nio.ByteBuffer): Int = error("Must not write")
            override fun position() = offset
            override fun position(newPosition: Long): java.nio.channels.SeekableByteChannel { offset = newPosition; return this }
            override fun size() = bytes.size.toLong()
            override fun truncate(size: Long): java.nio.channels.SeekableByteChannel = error("Must not truncate")
            override fun isOpen() = opened
            override fun close() { opened = false }
        }
        assertTrue(ContainerMetadata.inspect(channel).contains("mdat: offset=0 bytes=16"))
    }

}
