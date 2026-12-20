package com.ghostsensei.drive.player

/** Back leaves video fullscreen before it changes the open player or library route. */
object PlayerNavigation {
    enum class Back { PORTRAIT, CLOSE }
    fun back(landscape: Boolean, minimized: Boolean, audioOnly: Boolean): Back = when {
        landscape && !minimized && !audioOnly -> Back.PORTRAIT
        else -> Back.CLOSE
    }
    /** Read the actual configuration, never a stale requested-orientation value. */
    fun rotateToLandscape(currentlyLandscape: Boolean): Boolean = !currentlyLandscape
}
