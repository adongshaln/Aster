package com.adong.adchat

import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adong.adchat.update.*
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in release smoke test on the isolated preview only. Never launches an installer. */
@RunWith(AndroidJUnit4::class)
class UpdateReleaseTest {
    @Test fun signedReleaseAndReadOnlyInstallerGrant() {
        val mode = InstrumentationRegistry.getArguments().getString("asterRelease")
        assumeTrue(mode == "local" || mode == "online")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "$OFFICIAL_PACKAGE.preview")
        val fixture = File(context.filesDir, "update-fixture")
        val certificate = File(fixture, "previous.pem").inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        assertEquals(OFFICIAL_CERT_SHA256, MessageDigest.getInstance("SHA-256").digest(certificate.encoded).hexDigestText())
        val network = UpdateNetwork()
        val raw = if (mode == "online") runBlocking { network.fetchManifest() }
            else File(fixture, "aster-update.json").readBytes()
        val release = verifyUpdateManifest(raw, certificate.publicKey)
        assertEquals(BuildConfig.VERSION_CODE, release.versionCode)
        assertEquals(BuildConfig.VERSION_NAME.substringBefore('-'), release.versionName)
        assertEquals(context.assets.open(release.versionName + ".txt").bufferedReader().use { it.readText() }.trim(), release.notes.trim())
        val files = UpdateFiles(context.cacheDir)
        files.prepare(release)
        val file = files.partial(release)
        try {
            val source = File(fixture, release.apkName)
            if (mode == "online") {
                // Use the first bytes of the published file to exercise the real release CDN range route.
                java.io.DataInputStream(source.inputStream()).use { input ->
                    file.outputStream().use { output -> output.write(ByteArray(4096).also { input.readFully(it) }) }
                }
                val offsets = mutableListOf<Long>()
                runBlocking { network.download(release, file) { offsets.add(it) } }
                assertEquals(4096L, offsets.first())
                assertEquals(release.apkBytes, offsets.last())
            } else source.copyTo(file, overwrite = true)
            val identity = inspectUpdateApk(context, file, release)
            verifyArchiveIdentity(identity, release, BuildConfig.VERSION_CODE - 1, Build.VERSION.SDK_INT)
            // Identical versions must be rejected by the actual installer path.
            assertThrows(UpdateIntegrityException::class.java) { verifyUpdateApk(context, file, release) }
            assertThrows(IllegalArgumentException::class.java) { updateInstallerIntent(context, file) }
            files.promote(release)
            val install = updateInstallerIntent(context, files.verified(release))
            assertEquals(Intent.ACTION_VIEW, install.action)
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, install.flags)
            assertEquals("application/vnd.android.package-archive", install.type)
            val uri = requireNotNull(install.data)
            assertEquals(context.packageName + ".files", uri.authority)
            assertEquals("content", uri.scheme)
            assertEquals(release.apkBytes, context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize })
        } finally {
            files.discard(release)
        }
    }
}
