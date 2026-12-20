package com.ghostsensei.drive
import com.ghostsensei.drive.core.ProtectedCachePolicy as P
import org.junit.Assert.*
import org.junit.Test
class ProtectedCache120Test {
 @Test fun protectedKindsNeverDeletedEvenAtExit(){for(k in P.Kind.entries.filter{it!=P.Kind.WATCHED_VIDEO_TEMP})assertFalse(P.eligible(k,Long.MAX_VALUE,false,false,true))}
 @Test fun liveAndPausedTransfersSurvive(){for(active in listOf(true,false))for(paused in listOf(true,false))if(active||paused)assertFalse(P.eligible(P.Kind.WATCHED_VIDEO_TEMP,Long.MAX_VALUE,active,paused,true))}
 @Test fun onlyIdleWatchedVideoAtHourOrExplicitExit(){assertFalse(P.eligible(P.Kind.WATCHED_VIDEO_TEMP,P.HOUR_MS-1,false,false,false));assertTrue(P.eligible(P.Kind.WATCHED_VIDEO_TEMP,P.HOUR_MS,false,false,false));assertTrue(P.eligible(P.Kind.WATCHED_VIDEO_TEMP,0,false,false,true))}
}
