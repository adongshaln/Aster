package com.adong.adchat.data

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal fun OkHttpClient.apiCall(profile: ApiProfile, request: Request): Call {
    profile.trustFor(request)?.let { trust ->
        val client = newBuilder()
        NetworkTrust.applyTo(client, trust)
        return client.build().newCall(request)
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
