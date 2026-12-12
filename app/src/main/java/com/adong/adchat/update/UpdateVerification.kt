package com.adong.adchat.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.adong.adchat.BuildConfig
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.util.Base64

internal const val OFFICIAL_CERT_SHA256 = "3e4da1d062819d9f1065f85654de71ae5f0ad93aa10c52fc85faad0338a4e3b1"
private val versionPattern = Regex("""(?:0|[1-9][0-9]{0,8})\.(?:0|[1-9][0-9]{0,8})\.(?:0|[1-9][0-9]{0,8})""")
private val digestPattern = Regex("[a-f0-9]{64}")

internal class UpdateIntegrityException(message: String) : Exception(message)

private fun ByteArray.strictUtf8() = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this)).toString()
private fun JSONObject.requiredText(name: String) = get(name) as String
private fun JSONObject.requiredNumber(name: String): Long = when (val value = get(name)) {
    is Long -> value
    is Int -> value.toLong()
    else -> error("invalid integer")
}

internal fun ByteArray.hexDigestText(): String {
    val alphabet = "0123456789abcdef"
    return buildString(size * 2) {
        for (byte in this@hexDigestText) {
            val value = byte.toInt() and 255
            append(alphabet[value shr 4])
            append(alphabet[value and 15])
        }
    }
}

internal fun File.updateSha256(): String {
    val hash = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { source ->
        val buffer = ByteArray(65536)
        while (true) {
            val read = source.read(buffer)
            if (read == -1) break
            hash.update(buffer, 0, read)
        }
    }
    return hash.digest().hexDigestText()
}

/** Verify the exact original bytes, before interpreting any update metadata or constructing a URL. */
internal fun verifyUpdateManifest(raw: ByteArray, publicKey: PublicKey): UpdateRelease {
    try {
        require(raw.size in 1..65536)
        val envelope = JSONObject(raw.strictUtf8())
        val bytes = Base64.getDecoder().decode(envelope.requiredText("payload"))
        val signed = Base64.getDecoder().decode(envelope.requiredText("signature"))
        val algorithm = when (publicKey.algorithm) {
            "RSA" -> "SHA256withRSA"
            "EC" -> "SHA256withECDSA"
            else -> error("unsupported signing key")
        }
        val verifier = Signature.getInstance(algorithm)
        verifier.initVerify(publicKey)
        verifier.update(bytes)
        require(verifier.verify(signed))
        val data = JSONObject(bytes.strictUtf8())
        require(data.requiredNumber("schema") == 1L && data.requiredText("packageName") == OFFICIAL_PACKAGE)
        val code = data.requiredNumber("versionCode").also { require(it in 1..Int.MAX_VALUE.toLong()) }
        val minimum = data.requiredNumber("minSdk").also { require(it in 1L..1000L) }
        return UpdateRelease(
            versionCode = code.toInt(),
            versionName = data.requiredText("versionName").also { require(versionPattern.matches(it)) },
            minSdk = minimum.toInt(),
            apkBytes = data.requiredNumber("apkBytes").also { require(it in 1..MAX_APK_BYTES) },
            apkSha256 = data.requiredText("apkSha256").also { require(digestPattern.matches(it)) },
            notes = data.requiredText("notes").also { require(it.length <= 4000 && !it.contains('\u0000')) }
        )
    } catch (_: Exception) {
        throw UpdateIntegrityException("更新清单未通过签名或格式校验，已停止更新")
    }
}

@Suppress("DEPRECATION")
private val signerFlags: Int get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

@Suppress("DEPRECATION")
private fun PackageInfo.signerBytes(): ByteArray? {
    val signers = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return signers?.singleOrNull()?.toByteArray()
}

@Suppress("DEPRECATION")
internal fun installedUpdateKey(context: Context): PublicKey? {
    if (BuildConfig.DEBUG || context.packageName != OFFICIAL_PACKAGE) return null
    return runCatching {
        val bytes = context.packageManager.getPackageInfo(OFFICIAL_PACKAGE, signerFlags).signerBytes() ?: return null
        if (MessageDigest.getInstance("SHA-256").digest(bytes).hexDigestText() != OFFICIAL_CERT_SHA256) return null
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)).publicKey
    }.getOrNull()
}

internal data class ArchiveIdentity(
    val packageName: String, val versionCode: Long, val versionName: String?,
    val minimum: Int, val certificate: String
)

internal fun verifyArchiveIdentity(archive: ArchiveIdentity, release: UpdateRelease, localCode: Int, sdk: Int) {
    if (archive.packageName != OFFICIAL_PACKAGE || archive.certificate != OFFICIAL_CERT_SHA256 ||
        archive.versionCode != release.versionCode.toLong() || archive.versionCode <= localCode ||
        archive.versionName != release.versionName || archive.minimum != release.minSdk || archive.minimum > sdk
    ) throw UpdateIntegrityException("安装包与本机版本、签名或系统不匹配，已停止安装")
}

internal fun verifyUpdateApk(context: Context, file: File, release: UpdateRelease) {
    val archive = inspectUpdateApk(context, file, release)
    verifyArchiveIdentity(archive, release, BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT)
}

@Suppress("DEPRECATION")
internal fun inspectUpdateApk(context: Context, file: File, release: UpdateRelease): ArchiveIdentity {
    if (!file.isFile || file.length() != release.apkBytes || file.updateSha256() != release.apkSha256)
        throw UpdateIntegrityException("安装包不完整或校验失败，请重新下载")
    return runCatching {
        val pkg = requireNotNull(context.packageManager.getPackageArchiveInfo(file.path, signerFlags))
        val cert = requireNotNull(pkg.signerBytes())
        ArchiveIdentity(pkg.packageName, PackageInfoCompat.getLongVersionCode(pkg), pkg.versionName,
            requireNotNull(pkg.applicationInfo).minSdkVersion,
            MessageDigest.getInstance("SHA-256").digest(cert).hexDigestText())
    }.getOrNull() ?: throw UpdateIntegrityException("无法验证安装包签名，请重新下载")
}
