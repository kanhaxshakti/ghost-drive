package com.ghostsensei.drive.ui

import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.data.DriveItem

/**
 * v2.9.17 (Kanha, data-loss bug): selection is always derived from the list that is ON SCREEN right now — the exact
 * chip (Photos / Videos / Files…), folder, category or search result. Up to 2.9.16 "Select all" on the Photos tab
 * selected every photo AND video (the Videos chip only filtered the grid inside PhotosTab), so "Videos → Select all →
 * Delete" also binned the photos. Same for the Home kind chips and the Starred section chips.
 */
object SelectionLogic {
    /** Select all = exactly the visible items, nothing hidden, no other chip or folder. */
    fun selectAll(visible: List<DriveItem>): Set<String> = visible.mapTo(LinkedHashSet()) { it.key }

    /** Drops keys that are not on screen any more (chip/folder/search changed, item binned elsewhere). */
    fun prune(selection: Set<String>, visible: List<DriveItem>): Set<String> {
        if (selection.isEmpty()) return selection
        val keys = visible.mapTo(HashSet()) { it.key }
        val next = selection.filterTo(LinkedHashSet()) { it in keys }
        return if (next.size == selection.size) selection else next
    }

    /** What an action (delete / move / star / share) may touch: selected AND visible, in screen order. */
    fun actionable(selection: Set<String>, visible: List<DriveItem>): List<DriveItem> =
        if (selection.isEmpty()) emptyList() else visible.filter { it.key in selection }

    enum class Type { PHOTO, VIDEO, DOCUMENT, AUDIO, FOLDER, FILE }

    fun typeOf(item: DriveItem): Type = when (item) {
        is DriveItem.Folder -> Type.FOLDER
        is DriveItem.File -> when (runCatching { FileKind.valueOf(item.f.kind) }.getOrDefault(FileKind.OTHER)) {
            FileKind.IMAGE -> Type.PHOTO
            FileKind.VIDEO -> Type.VIDEO
            FileKind.AUDIO -> Type.AUDIO
            FileKind.PDF, FileKind.DOC, FileKind.SHEET, FileKind.SLIDES, FileKind.TEXT, FileKind.CODE -> Type.DOCUMENT
            else -> Type.FILE
        }
    }

    /** Counts by type, in a fixed order (only non-zero). */
    fun countsByType(items: List<DriveItem>): List<Pair<Type, Int>> {
        val m = items.groupingBy { typeOf(it) }.eachCount()
        return Type.entries.mapNotNull { t -> m[t]?.takeIf { it > 0 }?.let { t to it } }
    }

    private fun en(t: Type, n: Int): String {
        val one = when (t) { Type.PHOTO -> "photo"; Type.VIDEO -> "video"; Type.DOCUMENT -> "document"; Type.AUDIO -> "audio file"; Type.FOLDER -> "folder"; Type.FILE -> "file" }
        return "$n " + if (n == 1) one else one + "s"
    }
    private fun hing(t: Type, n: Int): String = "$n " + when (t) {
        Type.PHOTO -> "photo"; Type.VIDEO -> "video"; Type.DOCUMENT -> "document"; Type.AUDIO -> "audio"; Type.FOLDER -> "folder"; Type.FILE -> "file"
    }
    private fun hi(t: Type, n: Int): String = "$n " + when (t) {
        Type.PHOTO -> "फ़ोटो"; Type.VIDEO -> "वीडियो"; Type.DOCUMENT -> "डॉक्यूमेंट"; Type.AUDIO -> "ऑडियो"; Type.FOLDER -> "फ़ोल्डर"; Type.FILE -> "फ़ाइल"
    }

    private fun join(parts: List<String>, and: String): String = when (parts.size) {
        0 -> ""
        1 -> parts[0]
        else -> parts.dropLast(1).joinToString(", ") + " $and " + parts.last()
    }

    /** "3 videos and 1 photo" (en), "3 video aur 1 photo" (Hinglish), "3 वीडियो और 1 फ़ोटो" (Hindi). */
    fun countLabel(items: List<DriveItem>): Triple<String, String, String> {
        val c = countsByType(items)
        return Triple(
            join(c.map { en(it.first, it.second) }, "and"),
            join(c.map { hing(it.first, it.second) }, "aur"),
            join(c.map { hi(it.first, it.second) }, "और"),
        )
    }

    /** Dialog label: the exact count by type; a single item also shows its name. */
    fun deleteLabel(items: List<DriveItem>): Triple<String, String, String> {
        val c = countLabel(items)
        if (items.size != 1) return c
        val n = "\"" + items[0].name + "\""
        return Triple("${c.first} $n", "${c.second} $n", "${c.third} $n")
    }
}
