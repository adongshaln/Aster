package com.adong.adchat.data

import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.Protocol
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class NetworkTrustSharedHttpTest {
    @Test fun allSharedCallersUseTheSystemVerifier() {
        val defaults = okhttp3.OkHttpClient()
        val shared = SharedHttp.baseClient
        assertSame(defaults.hostnameVerifier, shared.hostnameVerifier)
        assertSame(shared, SharedHttp.strictBaseClient)
        assertSame(shared.sslSocketFactory, SharedHttp.newClient().sslSocketFactory)
        assertSame(shared.hostnameVerifier, defaultApiClient().hostnameVerifier)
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
        assertSame(base.sslSocketFactory, derivedB.sslSocketFactory)

        val customPool = ConnectionPool(0, 1, TimeUnit.SECONDS)
        val customDispatcher = longTaskDispatcher()
        val customDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname)
        }
        val specialized = SharedHttp.newClient(
            connectionPool = customPool,
            dispatcher = customDispatcher,
            dns = customDns,
            protocols = listOf(Protocol.HTTP_1_1)
        )

        assertSame(customPool, specialized.connectionPool)
        assertSame(customDispatcher, specialized.dispatcher)
        assertSame(customDns, specialized.dns)
        assertEquals(listOf(Protocol.HTTP_1_1), specialized.protocols)
        assertSame(base.sslSocketFactory, specialized.sslSocketFactory)
        assertSame(base.hostnameVerifier, specialized.hostnameVerifier)

        // Base client remains untouched by overrides.
        assertSame(SharedHttp.sharedConnectionPool, base.connectionPool)
        assertSame(SharedHttp.sharedDispatcher, base.dispatcher)
    }
}
