package com.ghostsensei.drive.player

import android.content.Context
import android.net.Uri
import android.system.Os
import java.io.FileInputStream

/** Accept only a real local filesystem descriptor, not a cloud proxy, pipe or network URI. */
object LocalVideoReport {
    fun read(context: Context, uri: Uri): String {
        require(uri.scheme == "content" || uri.scheme == "file") { "Choose a file already downloaded on this phone" }
        if (uri.scheme == "content") require(uri.authority in setOf(
            "com.android.providers.downloads.documents", "com.android.externalstorage.documents"
        )) { "Choose the local Downloads or device-storage provider, not a cloud provider" }
        return context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            val path = Os.readlink("/proc/self/fd/${descriptor.fd}")
            require(path.startsWith("/storage/") || path.startsWith("/mnt/") || path.startsWith("/data/")) {
                "This provider did not give a local file. Choose the original in Downloads, not a cloud file."
            }
            require(android.system.OsConstants.S_ISREG(Os.fstat(descriptor.fileDescriptor).st_mode)) { "Choose a regular local file" }
            require(Os.fstat(descriptor.fileDescriptor).st_size > 0L) { "The local file is empty" }
            FileInputStream(descriptor.fileDescriptor).use { input -> ContainerMetadata.inspect(input.channel) }
        } ?: error("Could not open the selected local file")
    }
}
