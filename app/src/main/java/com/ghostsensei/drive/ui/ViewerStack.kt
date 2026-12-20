package com.ghostsensei.drive.ui

/**
 * v2.9.31 (Kanha 2:15 and 2:21 PM): the viewers one viewer was opened over. Pure, JVM-tested in V2931Test.
 * [push] shows [v] over [cur] and remembers [cur] (opened from the list = nothing remembered); [pop] gives back what
 * Back returns to (null = the list).
 */
class ViewerStack<T : Any> {
    private val back = ArrayDeque<T>()

    fun push(cur: T?, v: T, rememberCurrent: Boolean = true): T {
        if (cur == null || !rememberCurrent) back.clear() else if (cur != v) back.addLast(cur)
        return v
    }

    fun pop(): T? = back.removeLastOrNull()

    fun depth(): Int = back.size
}
