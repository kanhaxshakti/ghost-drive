package com.ghostsensei.drive.edit.photo

/** References only private session files, never a published output or a bitmap history. */
internal data class PhotoSessionSnapshot(
    val edit:PhotoEditState = PhotoEditState(),
    val basePath:String? = null,
    val cutoutPath:String? = null,
    val backgroundUri:String? = null,
)

/** Late async results cannot replace a newer undo/redo or source. */
internal class PhotoSessionGeneration {
    private var value=0L
    fun begin():Long { value++;return value }
    fun current(token:Long)=token==value
    fun invalidate(){value++}
}
