package com.ghostsensei.drive

import com.ghostsensei.drive.data.PackagedApi
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Default developer-credentials asset parsing (v2.9.45: the API Step-1 screen must be skipped when
 * credentials are baked in). DUMMY values only - real credentials never enter source or tests.
 */
class PackagedApiTest {
    private fun asset(text: String) = { ByteArrayInputStream(text.toByteArray()) }

    @Test fun validAssetYieldsCredentials() {
        val c = PackagedApi.read(asset("GD_API_ID=12345678\nGD_API_HASH=0123456789abcdef0123456789abcdef\n"))
        assertNotNull(c)
        assertEquals(12345678, c!!.apiId)
        assertEquals("0123456789abcdef0123456789abcdef", c.apiHash)
    }

    @Test fun malformedAssetsFailSafe() {
        assertNull(PackagedApi.read(asset("")))                                                    // empty
        assertNull(PackagedApi.read(asset("GD_API_ID=0\nGD_API_HASH=0123456789abcdef0123456789abcdef")))  // id must be > 0
        assertNull(PackagedApi.read(asset("GD_API_ID=abc\nGD_API_HASH=0123456789abcdef0123456789abcdef"))) // non-numeric id
        assertNull(PackagedApi.read(asset("GD_API_ID=12345678\nGD_API_HASH=short")))               // hash must be 32 hex
        assertNull(PackagedApi.read(asset("GD_API_ID=12345678\nGD_API_HASH=0123456789abcdef0123456789abcdeg"))) // non-hex
        assertNull(PackagedApi.read(asset("GD_API_HASH=0123456789abcdef0123456789abcdef")))        // id missing
        assertNull(PackagedApi.read { throw java.io.IOException("asset missing") })                // unreadable asset
    }

    @Test fun whitespaceAndCaseNormalized() {
        val c = PackagedApi.read(asset(" GD_API_ID = 12345678 \n GD_API_HASH = 0123456789ABCDEF0123456789ABCDEF \n"))
        // java.util.Properties trims around '='; hash is lowercased by the reader.
        assertNotNull(c)
        assertEquals("0123456789abcdef0123456789abcdef", c!!.apiHash)
    }
}
