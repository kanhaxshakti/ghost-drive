package com.ghostsensei.drive.ai.models
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Selection-screen-only diagnostics. Never adds RAM/model commentary to a chat prompt. */
@Composable
internal fun ModelCatalogPanel(includeChat:Boolean=false,onlyTasks:Set<String>?=null) {
 val scope=rememberCoroutineScope()
 var details by remember{mutableStateOf(false)}
 var expandedTask by remember{mutableStateOf<String?>(null)}
 val context=LocalContext.current
 var refresh by remember{mutableIntStateOf(0)}
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 DisposableEffect(lifecycle){
  val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_RESUME)refresh++}
  lifecycle.addObserver(observer);onDispose{lifecycle.removeObserver(observer)}
 }
 val budget=remember(refresh){runCatching{DeviceMemory.read(context,setOf("mediapipe","tflite"))}.getOrNull()}
 Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
  Text("Model fit on this phone",style=MaterialTheme.typography.titleMedium)
  Text("Choose one model per tool. Nothing downloads or switches until you choose.",style=MaterialTheme.typography.bodySmall)
  TextButton(onClick={details=!details}){Text(if(details)"Hide details" else "How this check works")}
  if(details)Text("Fit uses available RAM, app heap, runtime and measured model requirements. Download size is not RAM needed. Models without measured Android requirements are marked Not tested, not incompatible. Check again before running.",style=MaterialTheme.typography.bodySmall)
  OutlinedButton(onClick={refresh++}){Text("Refresh memory check")}
  if(budget==null)Text("Memory information unavailable. No model is marked Recommended.")
  else {
   fun gib(x:Long)=String.format(java.util.Locale.ROOT,"%.1f",x/1073741824.0)
   Text("RAM ${gib(budget.totalRam)} GB total · ${gib(budget.availableRam)} GB available\nApp heap headroom ${gib(budget.availableHeap)} GB",style=MaterialTheme.typography.bodySmall)
   val profiles=remember{ModelCatalog.profiles}
   val installed=remember(refresh){profiles.filter{ModelCatalog.installed(context,it.id)}.map{it.id}.toSet()}
   ModelCatalog.tasks.filter{(includeChat || it!="chat") && (onlyTasks==null || it in onlyTasks)}.forEach { task ->
    val ratings=ModelFit.rank(profiles,budget,task,if(task=="chat")com.ghostsensei.drive.ai.GhostAiEngine.MAX_TOKENS else 512,installed)
    if(ratings.isNotEmpty()) {
     HorizontalDivider()
     Text(when(task){"chat"->"Chat";"erase"->"AI Erase";"expand"->"Expand";"upscale"->"Ultra HD";"sky"->"Sky";"depth"->"Depth / Bokeh";"face"->"Face restoration";"cutout"->"Cutout";else->"Image generation"},style=MaterialTheme.typography.titleMedium)
     val selected = if(task=="chat") "chat:${com.ghostsensei.drive.Graph.prefs.aiModel.value.name}" else CategorySelection.selected(context, task)
     TextButton(onClick={expandedTask=if(expandedTask==task)null else task}){Text(if(expandedTask==task)"Hide models" else "View ${ratings.size} model${if(ratings.size==1)"" else "s"}")}
     if(expandedTask==task)ModelFitCards(ratings,selected,ModelCatalog::title) { id ->
      val rating=ratings.first { it.model.id==id }
      if(rating.model.artifactVerified && task!="chat") { scope.launch{CategorySelection.choose(context,task,id); refresh++} }
     }
    }
   }
  }
 }
}
