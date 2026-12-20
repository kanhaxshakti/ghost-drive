package com.ghostsensei.drive.ai.models
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

/** Functional icons are Material icons, not unlicensed model-owner logos. */
@Composable internal fun AiCategoryLanding(onCategory:(String)->Unit){
 Column(verticalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.padding(12.dp)){
  Text("AI categories",style=MaterialTheme.typography.titleLarge)
  listOf(Triple("chat","Chatbot",Icons.Filled.Chat),Triple("voice","Voice",Icons.Filled.RecordVoiceOver)).forEach{(id,label,icon)->
   Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainerHigh,modifier=Modifier.fillMaxWidth().clickable{onCategory(id)}){
    Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
     Icon(icon,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(30.dp))
     Column(Modifier.weight(1f)){Text(label,style=MaterialTheme.typography.titleMedium);Text(when(id){"chat"->"Offline and online chat models";"photo"->"Erase, Sky, Expand, Depth and Cutout";"upscale"->"Photo enlargement and face restoration";else->"Offline voices and phone TTS"},style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
     Icon(Icons.Filled.ChevronRight,null)
    }
   }
  }
 }
}
