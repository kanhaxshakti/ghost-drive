package com.ghostsensei.drive
import com.ghostsensei.drive.additional.DocumentCopy
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
class DocumentCopy122Test {
 @Test fun exactBytesAcrossMultipleChunks(){val bytes=ByteArray(200001){(it%251).toByte()};val out=ByteArrayOutputStream();DocumentCopy.transfer(ByteArrayInputStream(bytes),out);assertArrayEquals(bytes,out.toByteArray())}
 @Test fun cancelBeforeWriteCopiesNothing(){val out=ByteArrayOutputStream();try{DocumentCopy.transfer(ByteArrayInputStream(ByteArray(90000)),out,{throw CancellationException()});fail()}catch(expected:CancellationException){};assertEquals(0,out.size())}
 @Test fun midCopyAccountRejectionStopsNextChunk(){var checks=0;val out=ByteArrayOutputStream();try{DocumentCopy.transfer(ByteArrayInputStream(ByteArray(200000)),out,{if(++checks==2)error("Account changed")});fail()}catch(expected:IllegalStateException){assertEquals("Account changed",expected.message)};assertEquals(65536,out.size())}
 @Test fun spaceRefusalOccursBeforeWritingChunk(){val out=ByteArrayOutputStream();try{DocumentCopy.transfer(ByteArrayInputStream(ByteArray(90000)),out,checkSpace={throw IOException("No space")});fail()}catch(expected:IOException){};assertEquals(0,out.size())}
 @Test fun validatesAgainAtEnd(){var checks=0;val out=ByteArrayOutputStream();try{DocumentCopy.transfer(ByteArrayInputStream(ByteArray(2)),out,{if(++checks==3)error("Account changed")});fail()}catch(expected:IllegalStateException){};assertEquals(2,out.size())}
}
