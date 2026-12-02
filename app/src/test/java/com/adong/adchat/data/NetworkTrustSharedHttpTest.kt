package com.adong.adchat.data

import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.Protocol
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession

class NetworkTrustSharedHttpTest {
    @Test
    fun networkTrustReusesCachedTlsInstancesPerMode() {
        val strict1 = NetworkTrust.tlsConfig(allowInsecureTls = false)
        val strict2 = NetworkTrust.tlsConfig(allowInsecureTls = false)
        assertSame(strict1, strict2)
        assertSame(strict1.sslContext, strict2.sslContext)
        assertSame(strict1.socketFactory, strict2.socketFactory)
        assertSame(strict1.trustManager, strict2.trustManager)
        assertSame(strict1.hostnameVerifier, strict2.hostnameVerifier)

        val insecure1 = NetworkTrust.tlsConfig(allowInsecureTls = true)
        val insecure2 = NetworkTrust.tlsConfig(allowInsecureTls = true)
        assertSame(insecure1, insecure2)
        assertSame(insecure1.sslContext, insecure2.sslContext)
        assertSame(insecure1.socketFactory, insecure2.socketFactory)
        assertSame(insecure1.trustManager, insecure2.trustManager)
        assertSame(insecure1.hostnameVerifier, insecure2.hostnameVerifier)

        val dynamic1 = NetworkTrust.tlsConfig(allowInsecureTls = null)
        val dynamic2 = NetworkTrust.tlsConfig(allowInsecureTls = null)
        assertSame(dynamic1, dynamic2)
        assertNotSame(strict1, insecure1)
        assertNotSame(strict1, dynamic1)
        assertNotSame(insecure1, dynamic1)
    }

    @Test
    fun dynamicAndInsecureHostnameVerifiersHonorPolicy() {
        val dummySession = Proxy.newProxyInstance(
            SSLSession::class.java.classLoader,
            arrayOf(SSLSession::class.java)
        ) { _, method, _ ->
            if (method.name == "getPeerCertificates") throw SSLPeerUnverifiedException("No peer certificates")
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                else -> null
            }
        } as SSLSession

        assertTrue(NetworkTrust.insecureTls.hostnameVerifier.verify("self-signed.local", dummySession))

        val previous = NetworkTrust.allowInsecureCertificates
        try {
            NetworkTrust.allowInsecureCertificates = true
            assertTrue(NetworkTrust.dynamicTls.hostnameVerifier.verify("self-signed.local", dummySession))
            NetworkTrust.allowInsecureCertificates = false
            assertFalse(NetworkTrust.dynamicTls.hostnameVerifier.verify("self-signed.local", dummySession))
        } finally {
            NetworkTrust.allowInsecureCertificates = previous
        }
    }

    @Test
    fun sharedHttpDerivedClientsSharePoolAndDispatcherWhileSupportingOverrides() {
        val base = SharedHttp.baseClient
        val derivedA = SharedHttp.newClient(connectTimeoutMs = 4_000, readTimeoutMs = 9_000)
        val derivedB = SharedHttp.strictBaseClient
        val apiDefault = defaultApiClient()

        assertSame(SharedHttp.sharedConnectionPool, base.connectionPool)
        assertSame(SharedHttp.sharedDispatcher, base.dispatcher)
        assertSame(base.connectionPool, derivedA.connectionPool)
        assertSame(base.dispatcher, derivedA.dispatcher)
        assertSame(base.connectionPool, derivedB.connectionPool)
        assertSame(base.dispatcher, derivedB.dispatcher)
        assertSame(base.connectionPool, apiDefault.connectionPool)
        assertSame(base.dispatcher, apiDefault.dispatcher)

        assertEquals(4_000, derivedA.connectTimeoutMillis)
        assertEquals(9_000, derivedA.readTimeoutMillis)
        assertNotEquals(4_000, base.connectTimeoutMillis)
        assertSame(NetworkTrust.strictTls.sslSocketFactoryCompat(), derivedB.sslSocketFactory)

        val customPool = ConnectionPool(0, 1, TimeUnit.SECONDS)
        val customDispatcher = longTaskDispatcher()
        val customDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname)
        }
        val specialized = SharedHttp.newClient(
            allowInsecureTls = true,
            connectionPool = customPool,
            dispatcher = customDispatcher,
            dns = customDns,
            protocols = listOf(Protocol.HTTP_1_1)
        )

        assertSame(customPool, specialized.connectionPool)
        assertSame(customDispatcher, specialized.dispatcher)
        assertSame(customDns, specialized.dns)
        assertEquals(listOf(Protocol.HTTP_1_1), specialized.protocols)
        assertSame(NetworkTrust.insecureTls.socketFactory, specialized.sslSocketFactory)
        assertSame(NetworkTrust.insecureTls.hostnameVerifier, specialized.hostnameVerifier)

        // Base client remains untouched by overrides.
        assertSame(SharedHttp.sharedConnectionPool, base.connectionPool)
        assertSame(SharedHttp.sharedDispatcher, base.dispatcher)
        assertSame(NetworkTrust.dynamicTls.socketFactory, base.sslSocketFactory)
    }

    private fun NetworkTrust.TlsConfig.sslSocketFactoryCompat() = socketFactory
}
