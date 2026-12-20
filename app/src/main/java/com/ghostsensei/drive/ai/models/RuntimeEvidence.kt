package com.ghostsensei.drive.ai.models

import android.content.Context
import android.os.Build

/** Evidence is scoped to this device/build, exact artifact, backend and completed workload. */
internal object RuntimeEvidence {
 private fun key(id:String,sha:String)="$id:$sha:${Build.FINGERPRINT}:${Build.VERSION.SDK_INT}"
 fun record(context:Context,id:String,sha:String,delegate:String,resolution:Int,processBytes:Long,heapBytes:Long) {
  if(processBytes<=0 || heapBytes<=0)return
  val p=context.getSharedPreferences("ai-runtime-evidence",0);val k=key(id,sha)
  p.edit().putLong("$k:ram",processBytes).putLong("$k:heap",heapBytes).putString("$k:backend",delegate).putInt("$k:resolution",resolution).apply()
 }
 // Observational samples only, not a certified native/RSS peak or a future-fit guarantee.
 fun hasCompletedRun(context:Context,id:String,sha:String):Boolean = context.getSharedPreferences("ai-runtime-evidence",0).contains("${key(id,sha)}:ram")
}
