package com.ghostsensei.drive.ai.models
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Render all task-group ratings. Selection is explicit; opening this UI never installs or switches a model. */
@Composable
internal fun ModelFitCards(ratings:List<ModelRating>,selectedId:String?,title:(String)->String,onSelect:((String)->Unit)?) {
 Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
  ratings.forEachIndexed { index,r ->
   val label=when(r.fit){Fit.RECOMMENDED->"Recommended";Fit.HEAVY->"Heavy";Fit.NOT_COMPATIBLE->"Not compatible";Fit.UNQUALIFIED->"Not tested on this phone"}
   val fill=when(r.fit){Fit.RECOMMENDED->Color(0xffc8f7d0);Fit.HEAVY,Fit.UNQUALIFIED->Color(0xffffe7a0);Fit.NOT_COMPATIBLE->Color(0xffffc6c6)}
   OutlinedCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
     Text(if(r.fit==Fit.RECOMMENDED)"${index+1}. ${title(r.model.id)}" else title(r.model.id),style=MaterialTheme.typography.titleMedium)
     Surface(color=fill,contentColor=Color(0xff14151c),shape=MaterialTheme.shapes.small) {Text(label,Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelLarge)}
     Text(r.reason,style=MaterialTheme.typography.bodySmall)
     if(r.model.id==selectedId)Text("Selected",style=MaterialTheme.typography.labelMedium)
     else if(r.fit!=Fit.NOT_COMPATIBLE && r.model.artifactVerified && onSelect!=null)OutlinedButton(onClick={onSelect(r.model.id)}){Text("Choose model")}
    }
   }
  }
 }
}

@Composable
internal fun ModelFitBadge(rating:ModelRating) {
 val label=when(rating.fit){Fit.RECOMMENDED->"Recommended";Fit.HEAVY->"Heavy";Fit.NOT_COMPATIBLE->"Not compatible";Fit.UNQUALIFIED->"Not tested on this phone"}
 val fill=when(rating.fit){Fit.RECOMMENDED->Color(0xffc8f7d0);Fit.HEAVY,Fit.UNQUALIFIED->Color(0xffffe7a0);Fit.NOT_COMPATIBLE->Color(0xffffc6c6)}
 Surface(color=fill,contentColor=Color(0xff14151c),shape=MaterialTheme.shapes.small) {Text(label,Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelLarge)}
 Text(rating.reason,style=MaterialTheme.typography.bodySmall)
}
