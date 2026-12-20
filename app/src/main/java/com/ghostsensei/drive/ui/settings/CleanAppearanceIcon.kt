package com.ghostsensei.drive.ui.settings
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.data.ThemeMode
@Composable
internal fun CleanAppearanceIcon(category:String,mode:ThemeMode) {
 val colour=when(category){"themes"->Color(0xFF9654CE);"custom_colour"->Color(0xFFDF6C30);"font_family"->Color(0xFF367FCB);else->error("Unknown Appearance icon")}
 val icon=when(category){"themes"->Icons.Filled.Palette;"custom_colour"->Icons.Filled.Colorize;else->Icons.Filled.TextFields}
 val coloured=mode==ThemeMode.SYSTEM||mode==ThemeMode.LIGHT
 val top=if(coloured)androidx.compose.ui.graphics.lerp(colour,Color.White,0.25f) else Color(0xFF30333C)
 val bottom=if(coloured)androidx.compose.ui.graphics.lerp(colour,Color.Black,0.3f) else Color(0xFF111319)
 val ink=if(coloured)Color.White else if(mode==ThemeMode.AMOLED)Color(0xFFD5D9E2) else colour
 Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(top,colour.takeIf{coloured}?:Color(0xFF20222B),bottom))).border(0.5.dp,top,CircleShape),contentAlignment=Alignment.Center) {
  Icon(icon,null,tint=ink,modifier=Modifier.size(20.dp))
 }
}
