package com.adong.adchat.data

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ServerTrustTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun validatesOnlyTheSelectedServerAndStillVerifiesHostnameAndFileType() {
        // Create a temporary local identity with the JDK. No private test key in the repository.
        val file = File(temp.root, "test.p12")
        val password = "local-test"
        val keytool = File(System.getProperty("java.home"), "bin/keytool")
        val task = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", "loopback", "-dname", "CN=localhost",
            "-ext", "SAN=dns:localhost", "-keystore", file.absolutePath, "-storetype", "PKCS12",
            "-storepass", password, "-keyalg", "EC", "-validity", "7", "-noprompt"
        ).redirectErrorStream(true).start()
        assertTrue(task.waitFor(30, TimeUnit.SECONDS))
        assertEquals(task.inputStream.bufferedReader().readText(), 0, task.exitValue())
        val keys = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password.toCharArray()) } }
        val cert = keys.getCertificate("loopback")
        val pem = "-----BEGIN CERTIFICATE-----\n" + Base64.getEncoder().encodeToString(cert.encoded) + "\n-----END CERTIFICATE-----"
        val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keys, password.toCharArray())
        }
        val serverTls = SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, null) }
        MockWebServer().use { server ->
            server.useHttps(serverTls.socketFactory, false)
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val origin = "https://localhost:${server.port}"
            val trust = NetworkTrust.read(origin, pem.byteInputStream())
            assertEquals(trust, NetworkTrust.read(origin, cert.encoded.inputStream()))
            assertEquals(95, NetworkTrust.fingerprint(NetworkTrust.inspect(trust)).length)
            for (bad in listOf(pem + pem, "", "-----BEGIN PRIVATE KEY-----", "x".repeat(65537), pem + "trailing")) {
                assertThrows(IllegalArgumentException::class.java) { NetworkTrust.read(origin, bad.byteInputStream()) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                NetworkTrust.read(origin, (cert.encoded + 0.toByte()).inputStream())
            }
            val profile = ApiProfile(baseUrl = origin, serverTrust = trust)
            assertFalse(encodeProfiles(listOf(profile), true).contains(trust.certificate))
            val client = SharedHttp.newClient(callTimeoutMs = 4_000)
            fun connect(p: ApiProfile): Int {
                val request = Request.Builder().url(p.baseUrl + "/v1/models").build()
                return client.apiCall(p, request).execute().use { it.code }
            }
            assertThrows(IOException::class.java) { connect(profile.copy(serverTrust = null)) }
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", origin + "/elsewhere"))
            assertEquals(200, connect(profile))
            assertEquals(302, connect(profile))
            // Another service sharing a pool cannot reuse an exceptional socket.
            assertThrows(IOException::class.java) { connect(profile.copy(serverTrust = null)) }
            val wrongName = "https://127.0.0.1:${server.port}"
            assertThrows(IOException::class.java) {
                connect(profile.copy(baseUrl = wrongName, serverTrust = trust.copy(origin = wrongName)))
            }
            assertThrows(IOException::class.java) { connect(profile.copy(serverTrust = trust.copy(certificate = "broken"))) }
            assertEquals(2, server.requestCount)
        }
    }
}
