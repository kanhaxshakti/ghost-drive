package com.ghostsensei.drive.ui.settings
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
val LocalSettingsMode=androidx.compose.runtime.staticCompositionLocalOf {com.ghostsensei.drive.data.ThemeMode.SYSTEM}

/** Scoped Settings surface, preserves accent hue with readable dark-mode contrast. */
@Composable
fun SettingsFamilySurface(mode:com.ghostsensei.drive.data.ThemeMode,enabled:Boolean=true,fill:Boolean=true,content:@Composable ()->Unit) {
    if(!enabled){androidx.compose.runtime.CompositionLocalProvider(LocalSettingsMode provides mode){content()};return}
    val dark=when(mode){com.ghostsensei.drive.data.ThemeMode.SYSTEM->androidx.compose.foundation.isSystemInDarkTheme();com.ghostsensei.drive.data.ThemeMode.LIGHT->false;else->true}
    val oled=mode==com.ghostsensei.drive.data.ThemeMode.AMOLED
    val page=if(oled)Color.Black else if(dark)Color(0xff0a0b0e) else Color(0xfff2f3f8)
    val card=if(oled)Color(0xff0a0a0e) else if(dark)Color(0xff16171f) else Color.White
    val ink=if(dark)Color(0xfff2f3f7) else Color(0xff14151c)
    val accent=MaterialTheme.colorScheme.primary.let {if(dark && it.luminance()<0.35f)androidx.compose.ui.graphics.lerp(it,Color.White,0.4f) else it}
    val scheme=com.ghostsensei.drive.ui.theme.clearLightSelection(MaterialTheme.colorScheme.copy(primary=accent,onPrimary=if(accent.luminance()>0.4f)Color(0xff14151c) else Color.White,secondaryContainer=card,onSecondaryContainer=ink,primaryContainer=if(dark)androidx.compose.ui.graphics.lerp(accent,Color.Black,0.65f) else MaterialTheme.colorScheme.primaryContainer,onPrimaryContainer=if(dark)ink else MaterialTheme.colorScheme.onPrimaryContainer,background=page,onBackground=ink,surface=page,onSurface=ink,surfaceContainer=card,surfaceContainerHigh=card,onSurfaceVariant=if(dark)Color(0xffb8bbc5) else Color(0xff5a5e6b)),dark)
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsMode provides mode) {
        MaterialTheme(colorScheme=scheme){Surface(if(fill)Modifier.fillMaxSize() else Modifier,color=page,contentColor=ink){content()}}
    }
}
