package com.ghostsensei.drive.edit

/** Native pixel dimensions or explicit refusal. Never silently reduces the source. */
internal object UpscaleBudget {
    data class Plan(val width:Int,val height:Int,val estimatedBytes:Long,val allowed:Boolean)
    fun availableBudget(context:android.content.Context):Long {
        val rt=Runtime.getRuntime()
        val heap=(rt.maxMemory()-(rt.totalMemory()-rt.freeMemory())).coerceAtLeast(0)
        val system=runCatching {
            val am=context.getSystemService(android.app.ActivityManager::class.java)
            val info=android.app.ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
            if(info.lowMemory)0L else (info.availMem-info.threshold).coerceAtLeast(0)
        }.getOrDefault(0L)
        return minOf(heap,system)
    }
    fun plan(w:Int,h:Int,factor:Int,availableHeap:Long):Plan {
        require(w>0 && h>0 && factor in listOf(2,4))
        val ow=w.toLong()*factor;val oh=h.toLong()*factor
        val pixels=if(ow>Long.MAX_VALUE/oh)Long.MAX_VALUE else ow*oh
        // Output plus restoration copy, input, tile scratch and model workspace reserve.
        val sourcePixels=w.toLong()*h
        val estimate=addSafe(multiplySafe(pixels,8L),multiplySafe(sourcePixels,4L),64L*1024*1024)
        val limit=(availableHeap.coerceAtLeast(0)*0.65).toLong()
        return Plan(ow.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),oh.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),estimate,ow<=Int.MAX_VALUE && oh<=Int.MAX_VALUE && estimate<=limit)
    }
    /** Model predicts RGB only. Restore source alpha per tile, without a second full output bitmap. */
    fun copyTileAlpha(source:IntArray,output:IntArray,side:Int,factor:Int) {
        require(source.size==side*side && output.size==side*factor*side*factor)
        val width=side*factor
        for(y in 0 until width)for(x in 0 until width){
            val fx=((x+0.5f)/factor-0.5f).coerceIn(0f,(side-1).toFloat());val fy=((y+0.5f)/factor-0.5f).coerceIn(0f,(side-1).toFloat())
            val ix=fx.toInt();val iy=fy.toInt();val nx=minOf(ix+1,side-1);val ny=minOf(iy+1,side-1)
            val a0=(source[iy*side+ix] ushr 24)*(1-(fx-ix))+(source[iy*side+nx] ushr 24)*(fx-ix)
            val a1=(source[ny*side+ix] ushr 24)*(1-(fx-ix))+(source[ny*side+nx] ushr 24)*(fx-ix)
            val alpha=kotlin.math.round(a0*(1-(fy-iy))+a1*(fy-iy)).toInt().coerceIn(0,255)
            output[y*width+x]=(output[y*width+x] and 0x00ffffff) or (alpha shl 24)
        }
    }

    fun canRenderFull(w:Int,h:Int,available:Long):Boolean {
        if(w<=0 || h<=0)return false
        val estimate=addSafe(multiplySafe(w.toLong()*h,24L),64L*1024*1024)
        return estimate<=(available.coerceAtLeast(0)*0.65).toLong()
    }
    private fun multiplySafe(a:Long,b:Long)=if(a>Long.MAX_VALUE/b)Long.MAX_VALUE else a*b
    private fun addSafe(vararg values:Long):Long {var total=0L;for(v in values){if(v>Long.MAX_VALUE-total)return Long.MAX_VALUE;total+=v};return total}

}
