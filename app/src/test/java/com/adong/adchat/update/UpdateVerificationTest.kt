package com.adong.adchat.update

import com.adong.adchat.updateActivity
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateVerificationTest {
    @get:Rule val tmp = TemporaryFolder()
    private val release = UpdateRelease(94, "5.2.0", 26, 543L, "a".repeat(64), "修复\n支持在线更新。")
    private val archive = ArchiveIdentity(OFFICIAL_PACKAGE, 94, "5.2.0", 26, OFFICIAL_CERT_SHA256)

    private fun payload() = JSONObject()
        .put("schema", 1).put("packageName", OFFICIAL_PACKAGE)
        .put("versionName", release.versionName).put("versionCode", release.versionCode)
        .put("minSdk", release.minSdk).put("apkBytes", release.apkBytes)
        .put("apkSha256", release.apkSha256).put("notes", release.notes)

    private fun envelope(data: JSONObject, key: KeyPair = signing): ByteArray {
        val body = data.toString().toByteArray()
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(key.private)
        signer.update(body)
        return JSONObject().put("payload", Base64.getEncoder().encodeToString(body))
            .put("signature", Base64.getEncoder().encodeToString(signer.sign())).toString().toByteArray()
    }

    @Test fun verifiedBytesAreDecodedAndOnlyTheVersionSelectsTheGithubRelease() {
        val update = verifyUpdateManifest(envelope(payload().put("apkUrl", "https://example.invalid/something.apk")), signing.public)
        assertEquals(release, update)
        assertEquals("https://github.com/adongshaln/Aster/releases/download/v5.2.0/Aster-v5.2.0.apk", update.apkUrl)
    }

    @Test fun alteredBodyWrongKeyAndUnsignedTextAreRejected() {
        val modified = JSONObject(String(envelope(payload())))
            .put("payload", Base64.getEncoder().encodeToString(payload().put("versionCode", 999).toString().toByteArray()))
        val wrong = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        listOf(modified.toString().toByteArray(), envelope(payload(), wrong),
            ByteArray(65537), payload().toString().toByteArray(), "{}".toByteArray()).forEach {
            assertThrows(UpdateIntegrityException::class.java) { verifyUpdateManifest(it, signing.public) }
        }
    }

    @Test fun validSignatureDoesNotOverrideSchemaOrStrictFields() {
        listOf("schema" to 2, "packageName" to "$OFFICIAL_PACKAGE.preview",
            "versionCode" to 0L, "versionCode" to 1.5, "versionCode" to "94",
            "versionCode" to Int.MAX_VALUE.toLong() + 1, "versionName" to "5.2.0-beta", "versionName" to "5.2.0/../x",
            "versionName" to "05.2.0", "minSdk" to -1, "apkBytes" to MAX_APK_BYTES + 1, "apkBytes" to 0,
            "apkSha256" to "g".repeat(64), "notes" to "x".repeat(4001)).forEach { (name, value) ->
            assertThrows(UpdateIntegrityException::class.java) { verifyUpdateManifest(envelope(payload().put(name, value)), signing.public) }
        }
    }

    @Test fun installationRequiresMatchingSignerPackageSdkAndStrictlyHigherVersion() {
        verifyArchiveIdentity(archive, release, 93, 26)
        listOf(archive.copy(packageName = "other"), archive.copy(certificate = "b".repeat(64)),
            archive.copy(versionName = "4.0.0"), archive.copy(versionCode = 95), archive.copy(minimum = 23)).forEach {
            assertThrows(UpdateIntegrityException::class.java) { verifyArchiveIdentity(it, release, 93, 36) }
        }
        assertThrows(UpdateIntegrityException::class.java) { verifyArchiveIdentity(archive, release, 94, 36) }
        assertThrows(UpdateIntegrityException::class.java) { verifyArchiveIdentity(archive, release, 93, 25) }
        assertEquals(UpdatePhase.Current, phaseForRelease(release, 94, 29))
        assertEquals(UpdatePhase.Current, phaseForRelease(release, 95, 36))
        assertEquals(UpdatePhase.Available, phaseForRelease(release, 93, 34))
        assertEquals(UpdatePhase.Incompatible, phaseForRelease(release, 93, 25))
    }

    @Test fun reminderAndSkippedReleaseNeverHideANewerUpdate() {
        val day = MIN_CHECK_INTERVAL_MS
        assertFalse(automaticCheckDue(4 * day - 1, 3 * day))
        assertTrue(automaticCheckDue(4 * day, 3 * day))
        assertTrue(automaticCheckDue(day, 2 * day))
        assertFalse(shouldNotify(94, 94, -1, 0, 1))
        assertFalse(shouldNotify(94, -1, 94, day * 2, day))
        assertTrue(shouldNotify(94, -1, 94, day * 2, day * 2))
        assertTrue(shouldNotify(95, 94, 94, day * 2, day))
    }

    @Test fun separatesPartialFilesAndCleansOnlyUpdaterFiles() {
        val cache = UpdateFiles(tmp.root)
        val external = tmp.newFile("preserve.me")
        cache.prepare(release)
        val bytes = cache.partial(release).apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", bytes.updateSha256())
        assertNotEquals(bytes.parentFile, cache.verified(release).parentFile)
        cache.promote(release)
        assertEquals("abc", cache.verified(release).readText())
        assertFalse(bytes.exists())
        cache.prepare(release.copy(versionName = "5.2.1", apkSha256 = "2".repeat(64)))
        assertFalse(cache.verified(release).exists())
        assertTrue(external.exists())
    }

    @Test fun activitiesAppearOnlyForActualTransfersOrActionableDownloads() {
        val s = UpdateState(release = release, badge = true)
        assertNull(updateActivity(s))
        assertNull(updateActivity(s.copy(phase = UpdatePhase.Ready, badge = false)))
        assertEquals(100, updateActivity(s.copy(phase = UpdatePhase.Downloading, bytes = 900L))?.percent)
        assertEquals(true, updateActivity(s.copy(phase = UpdatePhase.Failed))?.attention)
    }

    companion object {
        private val signing: KeyPair by lazy { KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair() }
    }
}
