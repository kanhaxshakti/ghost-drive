package com.ghostsensei.drive.ai.models
import org.junit.Test
import org.junit.Assert.*
import kotlinx.coroutines.*
import com.ghostsensei.drive.ai.voice.orderedAudioPipeline
class ModelAndPipeline122Test {
 private val d=DeviceBudget(8_000_000_000,4_000_000_000,500_000_000,500_000_000,20_000_000_000,true,setOf("test"))
 private fun p(id:String,task:String="erase",verified:Boolean=true)=ModelProfile(id,task,"test",0,100,100,0,verified)
 @Test fun missingMetricsMeansUnknownNotFailed(){assertEquals(Fit.UNQUALIFIED,ModelFit.evaluate(p("x"),d,512,false).fit)}
 @Test fun qualifiedFirstAndCategoriesNeverMix(){val good=p("good").copy(measuredRamPeak=100,measuredHeapPeak=100,measuredDelegate="cpu",qualifiedResolution=512);val ranked=ModelFit.rank(listOf(p("unknown"),p("other","sky"),good),d,"erase",512,emptySet());assertEquals(listOf("good","unknown"),ranked.map{it.model.id})}
 @Test fun noStorageIsHeavyNotFakeRecommendation(){assertEquals(Fit.HEAVY,ModelFit.evaluate(p("x"),d.copy(freeDisk=0),512,false).fit)}
 @Test fun orderedLookaheadNeverSkipsAndGenerationDoesNotOverlap()= runBlocking {
  val played=mutableListOf<String>();var generating=0;var max=0;var madeWhilePlaying=false;var playing=false
  orderedAudioPipeline(listOf("a","b","c"),generate={s->generating++;max=maxOf(max,generating);delay(10);if(playing)madeWhilePlaying=true;generating--;s},play={s->playing=true;delay(35);played+=s;playing=false})
  assertEquals(listOf("a","b","c"),played);assertEquals(1,max);assertTrue(madeWhilePlaying)
 }
 @Test fun cancellationStopsProducerAndPlayback()=runBlocking {
  var made=0;var played=0;val job=launch { orderedAudioPipeline((0..100).map{it.toString()},generate={delay(5);made++;it},play={delay(100);played++}) };delay(40);job.cancelAndJoin();val before=made;delay(40);assertEquals(before,made);assertEquals(0,played)
 }
}
