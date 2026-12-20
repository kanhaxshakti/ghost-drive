package com.ghostsensei.drive.edit.ai
/** Image-model editing is removed. Ordinary pixel edits and chat vision are separate. */
internal object PhotoModelPolicy {
 val disabledOps=setOf("REMOVE_BG","UPSCALE_2X","UPSCALE_4X","UPSCALE","BLUR_FACES","PIXELATE_FACES","BOKEH","BG_BLUR","SKY","EXPAND_9_16","EXPAND_1_1","EXPAND_4_5","EXPAND_16_9","ERASE","CUTOUT","BG_COLOR")
 const val message="AI photo editing has been removed. Normal editing and photo understanding in chat are still available."
 fun requireAllowed(op:String){check(op !in disabledOps){message}}
}
