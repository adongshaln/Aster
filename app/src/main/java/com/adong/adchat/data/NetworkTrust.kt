package com.adong.adchat.data

import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A user-selected public trust anchor, never a client key or an instruction to bypass TLS. */
data class ServerTrust(val origin: String, val certificate: String)

internal fun HttpUrl.httpsOrigin(): String? = if (!isHttps || encodedUsername.isNotEmpty() ||
    encodedPassword.isNotEmpty()) null else HttpUrl.Builder().scheme("https").host(host).port(port)
        .build().toString().removeSuffix("/")

internal fun ApiProfile.trustOrigin(): String? = baseUrl.toHttpUrlOrNull()?.httpsOrigin()

internal fun ApiProfile.trustFor(request: Request): ServerTrust? = serverTrust?.takeIf {
    it.origin == trustOrigin() && it.origin == request.url.httpsOrigin()
}

internal object NetworkTrust {
    private const val MAX_CERTIFICATE_BYTES = 64 * 1024
    private const val BEGIN = "-----BEGIN CERTIFICATE-----"
    private const val END = "-----END CERTIFICATE-----"

    /** Reject oversized files, certificate bundles, PEM private keys and trailing data before storing. */
    fun read(origin: String, input: InputStream): ServerTrust {
        require(origin.toHttpUrlOrNull()?.httpsOrigin() == origin) { "请选择有效的 HTTPS 服务" }
        val buffer = ByteArray(MAX_CERTIFICATE_BYTES + 1)
        var size = 0
        while (size < buffer.size) {
            val count = input.read(buffer, size, buffer.size - size)
            if (count < 0) break
            if (count == 0) throw IOException("无法读取证书")
            size += count
        }
        require(size in 1..MAX_CERTIFICATE_BYTES) { "请选择 64 KB 以内的单份证书" }
        val bytes = if (buffer[0] == 0x30.toByte()) buffer.copyOf(size) else {
            val text = String(buffer, 0, size, Charsets.US_ASCII).trim()
            require(text.startsWith(BEGIN) && text.endsWith(END)) { "只接受一份 PEM 或 DER 公钥证书" }
            val body = text.removePrefix(BEGIN).removeSuffix(END).filterNot { it.isWhitespace() }
            require('-' !in body) { "文件含多份证书或私钥，请单独导出公钥证书" }
            Base64.getDecoder().decode(body)
        }
        val trust = ServerTrust(origin, Base64.getEncoder().encodeToString(bytes))
        inspect(trust)
        return trust
    }

    fun inspect(trust: ServerTrust): X509Certificate {
        require(trust.certificate.length <= (MAX_CERTIFICATE_BYTES + 2) / 3 * 4)
        val bytes = Base64.getDecoder().decode(trust.certificate)
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(bytes.inputStream()) as X509Certificate
        require(certificate.encoded.contentEquals(bytes)) { "仅接受单份证书" }
        certificate.checkValidity()
        return certificate
    }

    fun fingerprint(cert: X509Certificate): String = MessageDigest.getInstance("SHA-256")
        .digest(cert.encoded).joinToString(":") { "%02X".format(it.toInt() and 255) }

    private data class Authority(
        val cert: X509Certificate, val context: SSLContext, val manager: X509TrustManager
    )

    // The ordinary HTTP client never sees a custom trust manager. Keep the small cache separate,
    // and re-check the anchor lifetime even on pooled connections.
    private val authorities = object : LinkedHashMap<ServerTrust, Authority>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ServerTrust, Authority>?) = size > 8
    }

    fun applyTo(builder: OkHttpClient.Builder, trust: ServerTrust) {
        val authority = try {
            synchronized(authorities) {
                authorities.getOrPut(trust) {
                    val cert = inspect(trust)
                    val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                        load(null, null)
                        setCertificateEntry("server", cert)
                    }
                    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                    factory.init(keys)
                    val manager = factory.trustManagers.filterIsInstance<X509TrustManager>().single()
                    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
                    Authority(cert, tls, manager)
                }
            }.also { it.cert.checkValidity() }
        } catch (e: Exception) {
            throw IOException("服务证书无效或已过期，请在网络与安全中重新选择", e)
        }
        builder.sslSocketFactory(authority.context.socketFactory, authority.manager)
            .followRedirects(false).followSslRedirects(false)
        // Retain OkHttp's built-in hostname verification.
    }
}
