package com.adong.adchat.data

import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
import java.util.Date
import javax.crypto.KeyGenerator
import org.junit.rules.ExternalResource

/** Robolectric has no hardware-backed AndroidKeyStore. Supply an ephemeral AES key in JVM tests only. */
class TestKeyStore : ExternalResource() {
    private val provider = object : Provider("AndroidKeyStore", 1.0, "Aster unit tests") {
        init { put("KeyStore.AndroidKeyStore", FixtureKeyStore::class.java.name) }
    }

    override fun before() {
        ConfigStore.clearCachesForTesting()
        FixtureKeyStore.key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        check(Security.addProvider(provider) != -1)
    }

    override fun after() {
        Security.removeProvider(provider.name)
        ConfigStore.clearCachesForTesting()
    }
}

class FixtureKeyStore : KeyStoreSpi() {
    companion object { lateinit var key: Key }
    override fun engineGetKey(alias: String, password: CharArray?) = key
    override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
    override fun engineStore(stream: OutputStream?, password: CharArray?) = error("Read-only test store")
    override fun engineGetCertificate(alias: String): Certificate? = null
    override fun engineGetCreationDate(alias: String) = Date(0)
    override fun engineAliases() = java.util.Collections.enumeration(listOf("key"))
    override fun engineContainsAlias(alias: String) = true
    override fun engineSize() = 1
    override fun engineIsKeyEntry(alias: String) = true
    override fun engineIsCertificateEntry(alias: String) = false
    override fun engineGetCertificateAlias(cert: Certificate?): String? = null
    override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
    override fun engineSetCertificateEntry(alias: String, cert: Certificate?) = error("Read-only test store")
    override fun engineSetKeyEntry(alias: String, key: Key?, password: CharArray?, chain: Array<out Certificate>?) = error("Read-only test store")
    override fun engineSetKeyEntry(alias: String, key: ByteArray?, chain: Array<out Certificate>?) = error("Read-only test store")
    override fun engineDeleteEntry(alias: String) = error("Read-only test store")
}
