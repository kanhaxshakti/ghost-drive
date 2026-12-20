package com.ghostsensei.drive.ai.models
import com.ghostsensei.drive.ai.AiModel
import com.ghostsensei.drive.edit.ai.AiModels

/** Metadata from the app's own catalog. Unknown peaks and quality ranks stay unknown, not RAM guesses. */
internal object ModelCatalog {
 val profiles:List<ModelProfile> get() = AiModel.entries.map {m ->
  ModelProfile("chat:${m.name}","chat","mediapipe",0,m.approxBytes,m.approxBytes,0,m.sha256.isNotBlank())
 } + (AiModels.ALL+AiModels.OPTIONAL_PIPELINES).map {m ->
  ModelProfile("photo:${m.id}",when(m.id){"lama"->"erase";"sky"->"sky";"depth"->"depth";"gfpgan"->"face";"u2net_mobilesam"->"cutout";else->"generate"},"tflite",0,m.zipBytes,m.tfliteBytes,0,m.sha256.isNotEmpty(),requires64Bit=false)
 } + listOf(
 ModelProfile("builtin:subject","cutout","tflite",0,0,0,0,true,requires64Bit=false),
 ModelProfile("photo:expand-lama","expand","tflite",0,AiModels.LAMA.zipBytes,AiModels.LAMA.tfliteBytes,0,AiModels.LAMA.sha256.isNotEmpty(),requires64Bit=false),
 ModelProfile("photo:upscale","upscale","tflite",0,4_539_005,com.ghostsensei.drive.edit.Upscaler.MODEL_BYTES,0,true,requires64Bit=false))
 fun title(id:String):String=when {
  id.startsWith("chat:")->AiModel.entries.firstOrNull{"chat:${it.name}"==id}?.label ?: id
  id=="builtin:subject"->"Subject segmentation (built in)"
  id=="photo:expand-lama"->"Expand · LaMa"
  id=="photo:upscale"->"Ultra HD · Real-ESRGAN"
  else->AiModels.byId(id.removePrefix("photo:"))?.title ?: id
 }
 fun installed(context:android.content.Context,id:String):Boolean = if(id.startsWith("chat:")) {
  val m=AiModel.entries.firstOrNull{"chat:${it.name}"==id}
  m!=null && java.io.File(java.io.File(context.getExternalFilesDir(null) ?: context.filesDir,"ai_model"),m.fileName).let{it.exists() && it.length()==m.approxBytes}
 } else if(id=="photo:upscale")com.ghostsensei.drive.edit.Upscaler.modelFile(context).exists()
 else if(id=="builtin:subject")true else if(id=="photo:expand-lama")AiModels.isReady(context,AiModels.LAMA) else AiModels.byId(id.removePrefix("photo:"))?.let{AiModels.isReady(context,it)} ?: false
 val tasks=listOf("chat","erase","expand","upscale","sky","depth","face","cutout","generate")
}
