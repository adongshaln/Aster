package com.adong.adchat.data

import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol

/**
 * Process-wide OkHttp foundation sharing one [ConnectionPool], [Dispatcher], and lazily cached
 * TLS configuration across the app. All feature clients derive via [baseClient.newBuilder()] or
 * [newClient] so idle connections and worker threads are not duplicated.
 */
internal object SharedHttp {
    internal val sharedDispatcher: Dispatcher by lazy { Dispatcher() }
    internal val sharedConnectionPool: ConnectionPool by lazy {
        ConnectionPool(12, 5, TimeUnit.MINUTES)
    }

    val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(sharedDispatcher)
            .connectionPool(sharedConnectionPool)
            .applyNetworkTrust()
            .build()
    }

    /** Strictly verified client sharing [sharedConnectionPool] and [sharedDispatcher]. */
    val strictBaseClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .applyNetworkTrust(allowInsecureTls = false)
            .build()
    }

    /** Starts a derived builder from [baseClient], optionally pinning TLS verification mode. */
    fun newBuilder(allowInsecureTls: Boolean? = null): OkHttpClient.Builder =
        baseClient.newBuilder().apply {
            if (allowInsecureTls != null) applyNetworkTrust(allowInsecureTls)
        }

    /** Derives a feature-configured [OkHttpClient] while preserving shared pooling by default. */
    fun newClient(
        allowInsecureTls: Boolean? = null,
        connectTimeoutMs: Long? = null,
        readTimeoutMs: Long? = null,
        writeTimeoutMs: Long? = null,
        callTimeoutMs: Long? = null,
        connectionPool: ConnectionPool? = null,
        dispatcher: Dispatcher? = null,
        dns: Dns? = null,
        protocols: List<Protocol>? = null,
        followRedirects: Boolean? = null,
        followSslRedirects: Boolean? = null,
        retryOnConnectionFailure: Boolean? = null,
        configure: (OkHttpClient.Builder.() -> Unit)? = null
    ): OkHttpClient = newBuilder(allowInsecureTls).apply {
        if (connectTimeoutMs != null) connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
        if (readTimeoutMs != null) readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        if (writeTimeoutMs != null) writeTimeout(writeTimeoutMs, TimeUnit.MILLISECONDS)
        if (callTimeoutMs != null) callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        if (connectionPool != null) connectionPool(connectionPool)
        if (dispatcher != null) dispatcher(dispatcher)
        if (dns != null) dns(dns)
        if (protocols != null) protocols(protocols)
        if (followRedirects != null) followRedirects(followRedirects)
        if (followSslRedirects != null) followSslRedirects(followSslRedirects)
        if (retryOnConnectionFailure != null) retryOnConnectionFailure(retryOnConnectionFailure)
        configure?.invoke(this)
    }.build()
}
