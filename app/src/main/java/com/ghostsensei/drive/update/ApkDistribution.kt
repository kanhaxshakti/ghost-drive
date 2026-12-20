package com.ghostsensei.drive.update

/** Owner-selected APK landing page. Legacy update metadata cannot redirect this button. */
object ApkDistribution {
    const val WEBSITE = "https://ghost-drive.blogspot.com/"

    @Suppress("UNUSED_PARAMETER")
    fun website(remoteWebsite: String?): String = WEBSITE
}
