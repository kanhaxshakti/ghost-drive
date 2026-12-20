package com.ghostsensei.drive.data

import java.io.InputStream
import java.util.Properties

/** Read only the developer-app credentials. Never contains a user's phone, code, password or session. */
object PackagedApi {
    const val ASSET = "ghost_app_api.properties"

    fun read(open: () -> InputStream): ApiCredentials? = runCatching {
        val p = Properties().apply { open().use { load(it) } }
        val id = p.getProperty("GD_API_ID")?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val hash = p.getProperty("GD_API_HASH")?.trim()?.lowercase().orEmpty()
        if (!hash.matches(Regex("[0-9a-f]{32}"))) return null
        ApiCredentials(id, hash)
    }.getOrNull()
}
