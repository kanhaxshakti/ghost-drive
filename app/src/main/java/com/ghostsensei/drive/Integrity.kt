package com.ghostsensei.drive

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * v2.6 anti-tamper: the official Ghost Drive is signed with Cloud Ghost's key. A copy that was modified and re-signed
 * with another key shows "not the official version" and doesn't run (data is never wiped). This deters re-signed copies;
 * it is not unbreakable (a determined attacker can patch the check out).
 */
object Integrity {
    // expected certificate SHA-256, stored masked in pieces (not a readable hex string in the APK)
    private val p0 = byteArrayOf(1, -56, -38, 0, 10, 1, 96, 109)
    private val p2 = byteArrayOf(-21, -123, -83, 103, -45, 23, -112, -55)
    private val p1 = byteArrayOf(-43, 96, 108, 107, 17, -3, -69, 83)
    private val p3 = byteArrayOf(48, -80, -96, -50, -26, -111, 14, -72)

    private fun expected(): ByteArray {
        val all = p0 + p1 + p2 + p3
        return ByteArray(all.size) { i -> (all[i].toInt() xor ((i * 73 + 29) and 0xff)).toByte() }
    }

    @Volatile private var cached: Boolean? = null

    /** true when this APK is the official signed build (or a debug / test build). */
    fun ok(context: Context): Boolean {
        cached?.let { return it }
        if (BuildConfig.DEBUG || Build.FINGERPRINT == "robolectric" || Build.FINGERPRINT.isNullOrEmpty()) return true.also { cached = it }
        val certs = runCatching { signingCerts(context) }.getOrNull()
        if (BuildConfig.APPLICATION_ID != "com.ghostsensei.drive") {
            val hash = BuildConfig.PARALLEL_CERT_SHA256
            // Missing new-app signing configuration fails closed. Never reuse the original certificate implicitly.
            val validHash = hash.matches(Regex("[0-9a-f]{64}"))
            val r = validHash && !certs.isNullOrEmpty() && certs.any {
                MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b) } == hash
            } && com.ghostsensei.drive.ui.Credit.intact()
            cached = r
            return r
        }
        // if Android can't tell us (very unusual) don't lock the user out
        val r = (certs == null || certs.isEmpty() || certs.any { MessageDigest.getInstance("SHA-256").digest(it).contentEquals(expected()) }) &&
            com.ghostsensei.drive.ui.Credit.intact()   // v2.7 credit lock
        cached = r
        return r
    }

    @Suppress("DEPRECATION")
    private fun signingCerts(context: Context): List<ByteArray> {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val s = info.signingInfo ?: return emptyList()
            (if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory).map { it.toByteArray() }
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.map { it.toByteArray() }.orEmpty()
        }
    }

    /** for tests: the expected hash as hex */
    internal fun expectedHex(): String = expected().joinToString("") { "%02x".format(it) }
}
