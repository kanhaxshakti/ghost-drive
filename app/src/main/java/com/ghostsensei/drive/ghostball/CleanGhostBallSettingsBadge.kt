package com.ghostsensei.drive.ghostball
import androidx.compose.runtime.Composable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.R
@Composable
internal fun CleanGhostBallSettingsBadge() {
 Box(Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF936BE3),Color(0xFF6943B7),Color(0xFF462981)))).border(0.6.dp,Color(0xFFB9A0EA),CircleShape),contentAlignment=Alignment.Center) {
  Image(painterResource(R.drawable.ic_ghostball_settings_clean),null,Modifier.size(38.dp))
 }
}
