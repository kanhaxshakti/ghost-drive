package com.ghostsensei.drive.edit

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.ghostsensei.drive.data.AppLang
import com.ghostsensei.drive.data.DriveRepository
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Starts photo/video edits in the background ([EditWorker]); the result is uploaded as a new file next to the original. */
object EditJobs {
    fun enqueue(context: Context, item: ItemEntity, op: String, a: Double? = null, b: Double? = null, spec: VideoSpec? = null, maskPath: String? = null, chat: Long = 0L): UUID? {
        val req = OneTimeWorkRequestBuilder<EditWorker>()
            .setInputData(workDataOf(
                EditWorker.KEY_MSG to item.messageId,
                EditWorker.KEY_NAME to item.name,
                EditWorker.KEY_OP to op,
                EditWorker.KEY_A to (a ?: Double.NaN),
                EditWorker.KEY_B to (b ?: Double.NaN),
                EditWorker.KEY_SPEC to spec?.let { Json.encodeToString(it) },
                EditWorker.KEY_MASK to maskPath,
                EditWorker.KEY_CHAT to chat,
            ))
            .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
            .addTag(DriveRepository.TAG_TRANSFER).addTag("edit").addTag("name:${item.name}")
            .addTag(com.ghostsensei.drive.jobs.ActivityLogic.TAG_OP + op)
            .addTag(if (item.kind == com.ghostsensei.drive.core.FileKind.IMAGE.name) com.ghostsensei.drive.jobs.ActivityLogic.TAG_KIND_AI else com.ghostsensei.drive.jobs.ActivityLogic.TAG_KIND_EXPORT)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("edit-${item.messageId}-$op-${System.currentTimeMillis()}", ExistingWorkPolicy.KEEP, req)
        return req.id
    }

    /**
     * v2.6: an edit on chat attachments — drive files ("m:<id>") and/or phone files ("p:<uri>"). For MERGE the sources
     * are joined in order. [folderId] = where the result goes (null = next to the first drive file, or My Drive).
     */
    fun enqueueSources(
        context: Context, keys: List<String>, names: List<String>, kind: String, op: String,
        a: Double? = null, b: Double? = null, folderId: String? = null, toRoot: Boolean = false, maskPath: String? = null, chat: Long = 0L,
    ): UUID {
        val name = names.firstOrNull() ?: "file"
        val req = OneTimeWorkRequestBuilder<EditWorker>()
            .setInputData(workDataOf(
                EditWorker.KEY_MSG to (keys.firstOrNull { it.startsWith("m:") }?.removePrefix("m:")?.toLongOrNull() ?: 0L),
                EditWorker.KEY_SRC to keys.toTypedArray(),
                EditWorker.KEY_NAMES to names.toTypedArray(),
                EditWorker.KEY_KIND to kind,
                EditWorker.KEY_FOLDER to (folderId ?: if (toRoot) EditWorker.ROOT else null),
                EditWorker.KEY_NAME to name,
                EditWorker.KEY_OP to op,
                EditWorker.KEY_A to (a ?: Double.NaN),
                EditWorker.KEY_B to (b ?: Double.NaN),
                EditWorker.KEY_MASK to maskPath,
                EditWorker.KEY_CHAT to chat,
            ))
            .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
            .addTag(DriveRepository.TAG_TRANSFER).addTag("edit").addTag("name:$name")
            .addTag(com.ghostsensei.drive.jobs.ActivityLogic.TAG_OP + op)
            .addTag(if (kind == com.ghostsensei.drive.core.FileKind.IMAGE.name) com.ghostsensei.drive.jobs.ActivityLogic.TAG_KIND_AI else com.ghostsensei.drive.jobs.ActivityLogic.TAG_KIND_EXPORT)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("edit-${keys.joinToString("|").hashCode()}-$op-${System.currentTimeMillis()}", ExistingWorkPolicy.KEEP, req)
        return req.id
    }

    /** v2.7: AI photo tools ("AI Bokeh", "AI Sky badla", …) */
    private fun aiLabel(op: String): String =
        if (op in com.ghostsensei.drive.edit.ai.AiOpSpec.OPS) "AI " + com.ghostsensei.drive.edit.ai.AiOpSpec.label(op) else op.lowercase()

    fun label(op: String, lang: AppLang): String {
        val en = when (op) {
            "REMOVE_BG" -> "background removal"; "ENHANCE" -> "auto-enhance"; "UPSCALE_2X" -> "upscale ×2"; "UPSCALE_4X" -> "upscale ×4"
            "ROTATE" -> "rotate"; "GRAYSCALE" -> "black & white"; "TRIM" -> "trim"; "MUTE" -> "mute"; "EXTRACT_AUDIO" -> "extract audio"
            "COMPRESS" -> "compress"; "SPEED" -> "speed change"; "MERGE" -> "merge"; "VIDEO_SPEC" -> "video edit"; else -> aiLabel(op)
        }
        if (lang == AppLang.ENGLISH) return en
        val hing = when (op) {
            "REMOVE_BG" -> "background hatana"; "ENHANCE" -> "auto-enhance"; "UPSCALE_2X" -> "upscale ×2"; "UPSCALE_4X" -> "upscale ×4"
            "ROTATE" -> "ghumana"; "GRAYSCALE" -> "black & white"; "TRIM" -> "trim"; "MUTE" -> "awaaz hatana"; "EXTRACT_AUDIO" -> "audio nikalna"
            "COMPRESS" -> "compress"; "SPEED" -> "speed badalna"; "MERGE" -> "jodna (merge)"; "VIDEO_SPEC" -> "video edit"; else -> aiLabel(op)
        }
        if (lang == AppLang.HINGLISH) return hing
        return when (op) {
            "REMOVE_BG" -> "बैकग्राउंड हटाना"; "ENHANCE" -> "ऑटो-एन्हांस"; "ROTATE" -> "घुमाना"; "MUTE" -> "आवाज़ हटाना"; "EXTRACT_AUDIO" -> "ऑडियो निकालना"
            "COMPRESS" -> "कंप्रेस"; "SPEED" -> "स्पीड बदलना"; "MERGE" -> "जोड़ना"; "TRIM" -> "ट्रिम"; else -> hing
        }
    }
}
