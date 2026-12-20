package com.ghostsensei.drive.ai.models
import android.app.ActivityManager
import android.content.Context
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
internal object DeviceMemory {
 /** Call on selection-screen resume and immediately before allocation/load, not once at install. */
 fun read(context:Context,runtimes:Set<String>,delegate:String="cpu"):DeviceBudget {
  val info=ActivityManager.MemoryInfo();context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
  val rt=Runtime.getRuntime()
  return DeviceBudget(info.totalMem,info.availMem,info.threshold,(rt.maxMemory()-(rt.totalMemory()-rt.freeMemory())).coerceAtLeast(0),context.filesDir.usableSpace,Process.is64Bit(),runtimes,info.lowMemory,delegate)
 }
}

@androidx.compose.runtime.Composable
internal fun rememberDeviceBudget():DeviceBudget? {
 val context=androidx.compose.ui.platform.LocalContext.current
 val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
 var revision by androidx.compose.runtime.remember{androidx.compose.runtime.mutableIntStateOf(0)}
 androidx.compose.runtime.DisposableEffect(lifecycle){
  val observer=androidx.lifecycle.LifecycleEventObserver{_,event->if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)revision++}
  lifecycle.addObserver(observer);onDispose{lifecycle.removeObserver(observer)}
 }
 return androidx.compose.runtime.remember(revision){runCatching{DeviceMemory.read(context,setOf("mediapipe","tflite"))}.getOrNull()}
}
