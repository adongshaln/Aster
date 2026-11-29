package com.adong.adchat.data

import android.annotation.SuppressLint
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/**
 * Process-wide TLS configuration cache.
 *
 * Avoids scanning `/system/etc/security/cacerts/` via [TrustManagerFactory] on every
 * [OkHttpClient.Builder] construction and defers initialization off cold start via `by lazy`.
 * When [allowInsecureCertificates] is true, dynamic clients skip certificate and hostname checks.
 */
object NetworkTrust {
    @Volatile
    var allowInsecureCertificates: Boolean = false

    internal data class TlsConfig(
        val sslContext: SSLContext,
        val socketFactory: SSLSocketFactory,
        val trustManager: X509TrustManager,
        val hostnameVerifier: HostnameVerifier
    )

    private val systemTrustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as java.security.KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private val defaultHostnameVerifier: HostnameVerifier by lazy {
        HttpsURLConnection.getDefaultHostnameVerifier()
    }

    /** Standard system-CA certificate & hostname verification. */
    internal val strictTls: TlsConfig by lazy {
        val trust = systemTrustManager
        val context = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trust), SecureRandom())
        }
        TlsConfig(
            sslContext = context,
            socketFactory = context.socketFactory,
            trustManager = trust,
            hostnameVerifier = defaultHostnameVerifier
        )
    }

    /** Always-insecure TLS config for callers explicitly requesting `allowInsecureTls = true`. */
    internal val insecureTls: TlsConfig by lazy { createInsecureTls() }

    /**
     * Dynamic TLS config that reuses [systemTrustManager] and honors [allowInsecureCertificates]
     * at handshake time without rebuilding clients.
     */
    internal val dynamicTls: TlsConfig by lazy { createDynamicTls() }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun createInsecureTls(): TlsConfig {
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trust), SecureRandom())
        }
        return TlsConfig(
            sslContext = context,
            socketFactory = context.socketFactory,
            trustManager = trust,
            hostnameVerifier = HostnameVerifier { _, _ -> true }
        )
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun createDynamicTls(): TlsConfig {
        val system = systemTrustManager
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                if (!allowInsecureCertificates) system.checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (!allowInsecureCertificates) system.checkServerTrusted(chain, authType)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
        }
        val context = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trust), SecureRandom())
        }
        val verifier = HostnameVerifier { hostname, session ->
            allowInsecureCertificates || defaultHostnameVerifier.verify(hostname, session)
        }
        return TlsConfig(
            sslContext = context,
            socketFactory = context.socketFactory,
            trustManager = trust,
            hostnameVerifier = verifier
        )
    }

    /**
     * Returns the cached [TlsConfig]:
     * - `null`: dynamic config tracking [allowInsecureCertificates]
     * - `false`: strictly verified system CA config
     * - `true`: insecure trust-all config
     */
    internal fun tlsConfig(allowInsecureTls: Boolean? = null): TlsConfig = when (allowInsecureTls) {
        true -> insecureTls
        false -> strictTls
        null -> dynamicTls
    }
}

internal fun OkHttpClient.Builder.applyNetworkTrust(allowInsecureTls: Boolean? = null): OkHttpClient.Builder {
    val config = NetworkTrust.tlsConfig(allowInsecureTls)
    return sslSocketFactory(config.socketFactory, config.trustManager)
        .hostnameVerifier(config.hostnameVerifier)
}
