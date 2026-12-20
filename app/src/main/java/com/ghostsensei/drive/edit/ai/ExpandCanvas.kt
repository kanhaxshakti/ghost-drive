package com.ghostsensei.drive.edit.ai

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.*

/** Stable viewport: geometry changes do not refit the preview while a handle or the photo is moving. */
@Composable
fun ExpandCanvas(photo: Bitmap, geometry: ExpandGeometry, custom: Boolean, onChange: (ExpandGeometry) -> Unit, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(geometry)
    val image=remember(photo) { photo.asImageBitmap() }
    Canvas(modifier.testTag("expand_canvas").pointerInput(photo.width,photo.height,custom) {
        val unit=min(size.width/1.4f,size.height/(max(photo.height.toFloat()/photo.width,16f/9f)+0.5f))
        val origin=Offset((size.width-unit)/2f,(size.height-unit*photo.height/photo.width)/2f)
        fun point(p:Offset)=(p-origin)/unit
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            val p=point(down.position); val g=current
            var live=g
            val tolerance=24f*density/unit
            var edge=0
            if(custom) {
                if(abs(p.x-g.left)<tolerance && p.y in g.top-tolerance..g.bottom+tolerance) edge=edge or 1
                if(abs(p.x-g.right)<tolerance && p.y in g.top-tolerance..g.bottom+tolerance) edge=edge or 2
                if(abs(p.y-g.top)<tolerance && p.x in g.left-tolerance..g.right+tolerance) edge=edge or 4
                if(abs(p.y-g.bottom)<tolerance && p.x in g.left-tolerance..g.right+tolerance) edge=edge or 8
            }
            while(true) {
                val event=awaitPointerEvent()
                val pressed=event.changes.filter { it.pressed }
                if(pressed.isEmpty()) break
                val pan=event.calculatePan()/unit
                val zoom=event.calculateZoom()
                val center=point(event.calculateCentroid(useCurrent=false))
                val next=if(pressed.size>=2) live.zoomed(zoom,center.x,center.y).moved(pan.x,pan.y)
                    else if(edge!=0) live.resized(edge,pan.x,pan.y) else live.moved(pan.x,pan.y)
                live=next
                onChange(next)
                event.changes.forEach { it.consume() }
            }
        }
    }) {
        val unit=min(size.width/1.4f,size.height/(max(photo.height.toFloat()/photo.width,16f/9f)+0.5f))
        val origin=Offset((size.width-unit)/2f,(size.height-unit*photo.height/photo.width)/2f)
        val g=geometry
        val l=origin.x+g.left*unit; val t=origin.y+g.top*unit
        val r=origin.x+g.right*unit; val b=origin.y+g.bottom*unit
        clipRect(l,t,r,b) {
            drawRect(Color(0xFF29292D),Offset(l,t),Size(r-l,b-t))
            val cell=12f*density
            for(y in 0..ceil((b-t)/cell).toInt()) for(x in 0..ceil((r-l)/cell).toInt())
                if((x+y)%2==0) drawRect(Color(0xFF45454B),Offset(l+x*cell,t+y*cell),Size(cell,cell))
            drawImage(image,dstOffset=IntOffset((origin.x+g.photoX*unit).roundToInt(),(origin.y+g.photoY*unit).roundToInt()),
                dstSize=IntSize((unit*g.photoScale).roundToInt().coerceAtLeast(1),(unit*photo.height/photo.width*g.photoScale).roundToInt().coerceAtLeast(1)))
        }
        drawRect(Color.White,Offset(l,t),Size(r-l,b-t),style=Stroke(1.5f*density))
        if(custom) {
            val pts=listOf(Offset(l,t),Offset(r,t),Offset(l,b),Offset(r,b),Offset((l+r)/2,t),Offset((l+r)/2,b),Offset(l,(t+b)/2),Offset(r,(t+b)/2))
            pts.forEach { drawRect(Color.White,it-Offset(4*density,4*density),Size(8*density,8*density)) }
        }
    }
}
