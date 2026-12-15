package com.adong.adchat.data

import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Never transfer a self-hosted server's certificate exception to a redirect or another origin. */
internal fun ApiProfile.permitsCertificateException(request: Request): Boolean {
    val origin = baseUrl.toHttpUrlOrNull() ?: return false
    return allowInsecureCertificates && request.url.isHttps &&
        origin.scheme == request.url.scheme && origin.host == request.url.host && origin.port == request.url.port
}

internal fun OkHttpClient.apiCall(profile: ApiProfile, request: Request): Call {
    if (profile.permitsCertificateException(request)) {
        return newBuilder().applyNetworkTrust(allowInsecureTls = true)
            .followRedirects(false).followSslRedirects(false).build().newCall(request)
    }
    // OkHttp drops Authorization on cross-origin redirects, but custom headers (including
    // x-api-key) and request bodies need the same protection. Explicit endpoints are separate.
    val origin = request.url
    return newBuilder().addNetworkInterceptor { chain ->
        val next = chain.request().url
        if (origin.scheme != next.scheme || origin.host != next.host || origin.port != next.port) {
            throw java.io.IOException("服务重定向到了其他地址，请在设置中核对最终接口地址")
        }
        chain.proceed(chain.request())
    }.build().newCall(request)
}
