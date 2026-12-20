package com.ghostsensei.drive.ai.ui
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal object AnswerStatus {
 fun badge(status:String,messageId:Long,seenId:Long):String?=if(status=="writing" || messageId>seenId)status else null
 fun mayMarkSeen(terminal:Boolean,hasText:Boolean,visible:Boolean,resumed:Boolean,covered:Boolean)=terminal && hasText && visible && resumed && !covered
}
@Composable internal fun AnswerStatusDot(status:String){
 val label=when(status){"writing"->"Answer in progress";"error"->"Answer failed, unread";else->"Answer complete, unread"}
 val tint=when(status){"writing"->Color(0xffffd54f);"error"->Color(0xffef5350);else->Color(0xff66bb6a)}
 Box(Modifier.padding(end=8.dp).size(8.dp).clip(CircleShape).background(tint).semantics{contentDescription=label})
}
