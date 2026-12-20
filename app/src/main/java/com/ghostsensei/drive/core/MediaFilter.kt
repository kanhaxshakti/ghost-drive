package com.ghostsensei.drive.core

/** v2.9.8 Photos section: the Photos tab shows only pictures, the Videos tab only videos (pure, tested). */
object MediaFilter {
    fun <T> of(items: List<T>, videos: Boolean, kindOf: (T) -> String): List<T> =
        items.filter { kindOf(it) == if (videos) FileKind.VIDEO.name else FileKind.IMAGE.name }

    fun of(items: List<com.ghostsensei.drive.data.ItemEntity>, videos: Boolean): List<com.ghostsensei.drive.data.ItemEntity> = of(items, videos) { it.kind }
}
