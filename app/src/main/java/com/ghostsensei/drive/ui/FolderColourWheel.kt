package com.ghostsensei.drive.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import kotlin.math.*

@Composable
internal fun FolderColourWheel(selected: Long, wheelHeight: androidx.compose.ui.unit.Dp = 112.dp, onChoose: (Long) -> Unit) {
    val hsv=remember(selected) {FloatArray(3).also {android.graphics.Color.colorToHSV(selected.toInt(),it)}}
    val value=hsv[2]
    val hue=hsv[0]
    val saturation=hsv[1]
    val wheel = remember {
        android.graphics.Bitmap.createBitmap(192,192,android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
            val pixels=IntArray(192*192)
            for(y in 0 until 192)for(x in 0 until 192) {
                val dx=x-95.5f;val dy=y-95.5f;val sat=sqrt(dx*dx+dy*dy)/96f
                pixels[y*192+x]=if(sat>1f)0 else android.graphics.Color.HSVToColor(floatArrayOf((atan2(dy,dx)*180f/PI.toFloat()+360f)%360f,sat,1f))
            }
            bitmap.setPixels(pixels,0,192,0,0,192,192)
        }.asImageBitmap()
    }
    val currentValue by rememberUpdatedState(value)
    val choose by rememberUpdatedState(onChoose)
    Column {
        Canvas(Modifier.fillMaxWidth().height(wheelHeight).testTag("folder_colour_wheel").semantics {contentDescription="Selected colour $selected"}.pointerInput(Unit) {
            fun pick(at: Offset) {
                val dx=at.x-size.width/2f;val dy=at.y-size.height/2f;val radius=minOf(size.width,size.height)/2f
                if(radius<=0f)return
                val nextSaturation=(sqrt(dx*dx+dy*dy)/radius).coerceIn(0f,1f)
                val nextHue=((atan2(dy,dx)*180f/PI.toFloat())+360f)%360f
                choose(android.graphics.Color.HSVToColor(floatArrayOf(nextHue,nextSaturation,currentValue)).toLong() and 0xffffffffL)
            }
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false)
                pick(down.position);down.consume()
                do {
                    val event=awaitPointerEvent()
                    val change=event.changes.firstOrNull {it.id==down.id}
                    if(change!=null) {pick(change.position);change.consume()}
                } while(change?.pressed==true)
            }
        }) {
            val radius=minOf(size.width,size.height)/2f
            drawImage(wheel,dstOffset=androidx.compose.ui.unit.IntOffset((center.x-radius).toInt(),(center.y-radius).toInt()),dstSize=androidx.compose.ui.unit.IntSize((radius*2).toInt(),(radius*2).toInt()))
            if(value<1f)drawCircle(Color.Black.copy(alpha=1f-value),radius)
            val a=hue*PI.toFloat()/180f
            drawCircle(Color.Black,5.dp.toPx(),center+Offset(cos(a)*radius*saturation,sin(a)*radius*saturation),style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        Text("Brightness")
        Slider(modifier=Modifier.testTag("folder_brightness"),value=value,onValueChange={onChoose(android.graphics.Color.HSVToColor(floatArrayOf(hue,saturation,it)).toLong() and 0xffffffffL)},valueRange=0.1f..1f)
    }
}
