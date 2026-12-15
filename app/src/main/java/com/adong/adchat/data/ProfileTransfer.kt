package com.adong.adchat.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Public exports omit all request headers, user info and query parameters, even on custom paths. */
internal fun transferAddress(raw: String, includeCredentials: Boolean): String {
    if (includeCredentials) return raw
    val address = raw.trim().substringBefore('#').substringBefore('?')
    if (address.startsWith("//") || address.contains('\\')) return ""
    if (!address.contains("://")) return address
    val url = address.toHttpUrlOrNull() ?: return ""
    return url.newBuilder().username("").password("").build().toString().let {
        if (address.endsWith('/')) it else it.removeSuffix("/")
    }
}

internal fun encodeProfiles(profiles: List<ApiProfile>, includeCredentials: Boolean): String {
    fun address(raw: String) = transferAddress(raw, includeCredentials)
    return JSONObject()
        .put("format", "adchat-profiles-v1")
        .put("exportedAt", System.currentTimeMillis())
        .put("profiles", JSONArray().apply {
            profiles.forEach { profile ->
                put(JSONObject()
                    .put("name", profile.name)
                    .put("baseUrl", address(profile.baseUrl))
                    .put("apiKey", if (includeCredentials) profile.apiKey else "")
                    .put("modelsPath", address(profile.modelsPath))
                    .put("chatPath", address(profile.chatPath))
                    .put("responsesPath", address(profile.responsesPath))
                    .put("reasoningEffort", profile.reasoningEffort)
                    .put("autoResumeStream", profile.autoResumeStream)
                    .put("promptCacheEnabled", profile.promptCacheEnabled)
                    .put("promptCacheMode", profile.promptCacheMode)
                    .put("webSearchEnabled", profile.webSearchEnabled)
                    .put("fileCreationEnabled", profile.fileCreationEnabled)
                    .put("imagePath", address(profile.imagePath))
                    .put("imageEditPath", address(profile.imageEditPath))
                    .put("imageApiMode", profile.imageApiMode)
                    .put("modelContexts", ModelContextSettings.encode(profile.modelContexts))
                    .put("chatModel", profile.chatModel)
                    .put("imageModel", profile.imageModel)
                    .put("mangaAnalysisModel", profile.mangaAnalysisModel)
                    .put("searchModel", profile.searchModel)
                    .put("suggestionModel", profile.suggestionModel)
                    .put("apiFormat", profile.apiFormat)
                    .put("messagesPath", address(profile.messagesPath))
                    .put("extraHeaders", if (includeCredentials) profile.extraHeaders else "")
                )
            }
        }).toString(2)
}
