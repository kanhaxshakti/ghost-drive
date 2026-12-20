package com.ghostsensei.drive.ai.models

/** A fit rating is per task/runtime, never a comparison between unrelated tools. */
internal enum class Fit { RECOMMENDED, HEAVY, NOT_COMPATIBLE, UNQUALIFIED }
internal data class DeviceBudget(val totalRam:Long,val availableRam:Long,val reserveRam:Long,val availableHeap:Long,val freeDisk:Long,val is64Bit:Boolean,val runtimes:Set<String>,val lowMemory:Boolean=false,val delegate:String="cpu")
internal data class ModelProfile(val id:String,val task:String,val runtime:String,val qualityRank:Int,val downloadBytes:Long,val extractedBytes:Long,val mappedMinimum:Long,val artifactVerified:Boolean,val requires64Bit:Boolean=true,val measuredRamPeak:Long?=null,val measuredHeapPeak:Long?=null,val measuredDelegate:String?=null,val qualifiedResolution:Int?=null)
internal data class ModelRating(val model:ModelProfile,val fit:Fit,val reason:String)
internal object ModelFit {
 fun order(f:Fit):Int = when(f){Fit.RECOMMENDED->0;Fit.UNQUALIFIED->1;Fit.HEAVY->2;Fit.NOT_COMPATIBLE->3}
 fun evaluate(m:ModelProfile,d:DeviceBudget,resolution:Int,installed:Boolean):ModelRating {
  fun result(f:Fit,s:String)=ModelRating(m,f,s)
  if(m.requires64Bit && !d.is64Bit)return result(Fit.NOT_COMPATIBLE,"Requires a 64-bit process")
  if(m.runtime !in d.runtimes)return result(Fit.NOT_COMPATIBLE,"Runtime not available in this build")
  if(!m.artifactVerified)return result(Fit.UNQUALIFIED,"Model artifact not verified; not ready to install")
  val diskNeeded=if(installed)0L else sumSafe(m.downloadBytes,m.extractedBytes,64L*1024*1024)
  if(d.freeDisk<diskNeeded)return result(Fit.HEAVY,"Not enough free storage to download and extract")
  val ram=(d.availableRam-d.reserveRam).coerceAtLeast(0)
  if(d.lowMemory || ram<m.mappedMinimum)return result(Fit.HEAVY,"Not enough available memory now")
  val peak=m.measuredRamPeak;val heap=m.measuredHeapPeak
  if(peak==null || heap==null || m.measuredDelegate!=d.delegate || m.qualifiedResolution==null || resolution>m.qualifiedResolution)return result(Fit.UNQUALIFIED,"Not tested on this phone yet. This is not a failed compatibility test. Available RAM, backend and context must be checked when loading.")
  if(peak>ram || heap>d.availableHeap)return result(Fit.HEAVY,"Measured memory requirement exceeds current budget")
  return result(Fit.RECOMMENDED,"Measured runtime and memory requirements fit this budget snapshot")
 }
 fun rank(models:List<ModelProfile>,d:DeviceBudget,task:String,resolution:Int,installed:Set<String>):List<ModelRating> = models.filter{it.task==task}.map{evaluate(it,d,resolution,it.id in installed)}.sortedWith(compareBy<ModelRating>{order(it.fit)}.thenByDescending{it.model.qualityRank}.thenBy{it.model.id})
 private fun sumSafe(vararg x:Long):Long {var r=0L;for(n in x){if(n>Long.MAX_VALUE-r)return Long.MAX_VALUE;r+=n};return r}
}
