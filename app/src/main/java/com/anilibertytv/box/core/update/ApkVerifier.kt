package com.anilibertytv.box.core.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Проверка загруженного APK перед установкой (PLAN §6.9): размер, SHA-256 и подпись.
 * Подпись должна совпадать с подписью установленного приложения, а пакет — с нашим:
 * так битый или чужой файл не установится, даже если его подменили по дороге.
 */
fun interface UpdateFileVerifier {
    fun verify(apk: File, expectedSize: Long, expectedSha256: String): Boolean
}

class ApkVerifier(private val context: Context) : UpdateFileVerifier {

    override fun verify(apk: File, expectedSize: Long, expectedSha256: String): Boolean =
        apk.length() == expectedSize &&
            sha256(apk).equals(expectedSha256.trim(), ignoreCase = true) &&
            sameSigner(apk)

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sameSigner(apk: File): Boolean {
        val pm = context.packageManager
        val archive = archiveInfo(pm, apk) ?: return false
        if (archive.packageName != context.packageName) return false
        val installed = installedInfo(pm) ?: return false
        val fresh = signers(archive)
        // при ротации ключа история содержит и старый сертификат — достаточно совпадения одного
        return fresh.isNotEmpty() && fresh.any { it in signers(installed) }
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= 28) pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        else pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= 28) pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        else pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val s = info.signingInfo ?: return emptySet()
            if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptySet()
        return sigs.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
