package com.ghostsensei.drive
import com.ghostsensei.drive.data.OfflineCopies
import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.nio.file.Files
class OfflineCopyMutationTest {
 private fun scenario(run:(File,OfflineCopies)->Unit){val d=Files.createTempDirectory("neutral-copy-mutation").toFile();try{run(d,OfflineCopies(File(d,"durable")))}finally{d.deleteRecursively()}}
 @Test fun cancellationAfterCopyBeforeRenameKeepsPreviousBytes()=scenario{d,c->
  val source=File(d,"source").apply{writeText("old")};c.persist(1,source,3)
  source.writeBytes(ByteArray(700000){65});var checks=0
  try{c.persist(1,source,source.length()){if(++checks==6)throw java.util.concurrent.CancellationException()};fail()}catch(_:java.util.concurrent.CancellationException){}
  assertEquals("old",c.ready(1,3)!!.readText());assertEquals(listOf("1.bin"),c.file(1).parentFile!!.listFiles()!!.map{it.name})
 }
 @Test fun shrinkingSourceMidCopyRejectsNewBytesAndKeepsPrevious()=scenario{d,c->
  val source=File(d,"source").apply{writeText("old")};c.persist(2,source,3)
  source.writeBytes(ByteArray(700000){65});var checks=0
  try{c.persist(2,source,source.length()){if(++checks==3)java.io.RandomAccessFile(source,"rw").use{it.setLength(270000)}};fail()}catch(_:java.io.IOException){}
  assertEquals("old",c.ready(2,3)!!.readText());assertEquals(listOf("2.bin"),c.file(2).parentFile!!.listFiles()!!.map{it.name})
 }
 @Test fun growingSourceMidCopyRejectsNewBytesAndKeepsPrevious()=scenario{d,c->
  val source=File(d,"source").apply{writeText("old")};c.persist(3,source,3)
  source.writeBytes(ByteArray(700000){65});var checks=0
  try{c.persist(3,source,source.length()){if(++checks==3)source.appendBytes(ByteArray(2000){66})};fail()}catch(_:java.io.IOException){}
  assertEquals("old",c.ready(3,3)!!.readText());assertEquals(listOf("3.bin"),c.file(3).parentFile!!.listFiles()!!.map{it.name})
 }
}
