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
    if (!profile.permitsCertificateException(request)) return newCall(request)
    return newBuilder().applyNetworkTrust(allowInsecureTls = true)
        .followRedirects(false).followSslRedirects(false).build().newCall(request)
}
