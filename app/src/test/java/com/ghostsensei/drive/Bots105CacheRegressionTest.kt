package com.ghostsensei.drive
import com.ghostsensei.drive.bots.*
import org.junit.Test
import org.junit.Assert.*
class Bots105CacheRegressionTest {
 private fun body(date:String)="""{"version":1,"updated":"$date","categories":[{"id":"tools","name":"Tools","bots":[{"username":"NeutralHelperBot","name":"Neutral Helper","desc_en":"Neutral helper"}]}]}"""
 @Test fun staleNetworkCannotReplaceNewerCache(){val r=BotsRepository.load({body("2026-11-05")},{body("2026-11-22")})!!;assertEquals("2026-11-22",r.dir.updated);assertEquals(BotsRepository.Source.CACHE,r.source);assertNull(r.bodyToCache)}
 @Test fun newerNetworkStillReplacesCache(){val r=BotsRepository.load({body("2026-11-24")},{body("2026-11-22")})!!;assertEquals(BotsRepository.Source.NETWORK,r.source);assertNotNull(r.bodyToCache)}
 @Test fun equalCacheKeepsNetworkSource(){val r=BotsRepository.load({body("2026-11-22")},{body("2026-11-22")})!!;assertEquals(BotsRepository.Source.NETWORK,r.source)}
}
