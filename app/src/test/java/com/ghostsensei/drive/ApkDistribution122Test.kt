package com.ghostsensei.drive

import com.ghostsensei.drive.update.ApkDistribution
import org.junit.Assert.assertEquals
import org.junit.Test

class ApkDistribution122Test {
    @Test fun noMetadataUsesOwnerSite() { assertEquals("https://ghost-drive.blogspot.com/", ApkDistribution.website(null)) }
    @Test fun legacyRemoteCannotOverrideOwner() { assertEquals(ApkDistribution.WEBSITE, ApkDistribution.website("https://ghostdrive.sites.tab.bot/")) }
    @Test fun otherRemoteCannotOverrideOwner() { assertEquals(ApkDistribution.WEBSITE, ApkDistribution.website("https://example.test/download")) }
    @Test fun emptyAndRelativeCannotOverrideOwner() { for (value in listOf("", "/download", "http://old.invalid")) assertEquals(ApkDistribution.WEBSITE, ApkDistribution.website(value)) }
    @Test fun ownerMetadataStaysOwner() { assertEquals(ApkDistribution.WEBSITE, ApkDistribution.website(ApkDistribution.WEBSITE)) }
}
