package com.ghostsensei.drive.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/** Selected navigation/filter fills must remain distinguishable on bright surfaces.
 * Only the selected secondary container changes. Existing hue, surfaces and dark modes stay intact. */
internal fun clearLightSelection(s: ColorScheme, dark: Boolean): ColorScheme {
    if (dark) return s
    fun contrast(a:Color,b:Color):Float=(maxOf(a.luminance(),b.luminance())+.05f)/(minOf(a.luminance(),b.luminance())+.05f)
    var fill=s.secondaryContainer
    fun visible(c:Color)=contrast(c,s.surface)>=3f && contrast(c,s.background)>=3f
    for(i in 0..100) {
        fill=lerp(s.secondaryContainer,s.secondary,i/100f)
        if(visible(fill))break
    }
    if(!visible(fill)) for(i in 0..100) {
        fill=lerp(s.secondary,Color.Black,i/100f)
        if(visible(fill))break
    }
    val ink=if(contrast(Color.Black,fill)>=contrast(Color.White,fill))Color.Black else Color.White
    return s.copy(secondaryContainer=fill,onSecondaryContainer=ink)
}
