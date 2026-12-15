package com.adong.adchat.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.Immutable
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val DEFAULT_SYSTEM_PROMPT = "你是 Aster 中可靠、友好的 AI 助手。请使用清晰、自然的中文回答。"
private const val LEGACY_DEFAULT_SYSTEM_PROMPT = "你是 ADChat 中可靠、友好的 AI 助手。请使用清晰、自然的中文回答。"

@Immutable
data class ApiModel(val id: String, val ownedBy: String = "")

@Immutable
data class ApiProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "新 API",
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelsPath: String = "/v1/models",
    val chatPath: String = "/v1/chat/completions",
    val responsesPath: String = "/v1/responses",
    val reasoningEffort: String = "medium",
    val autoResumeStream: Boolean = true,
    val promptCacheEnabled: Boolean = true,
    val promptCacheMode: String = "adaptive",
    val webSearchEnabled: Boolean = false,
    val fileCreationEnabled: Boolean = false,
    val imagePath: String = "/v1/images/generations",
    val imageEditPath: String = "/v1/images/edits",
    val imageApiMode: String = IMAGE_API_MODE_AUTO,
    val chatModel: String = "",
    val imageModel: String = "",
    val mangaAnalysisModel: String = "",
    val searchModel: String = "",
    val suggestionModel: String = "",
    val extraHeaders: String = "",
    val cachedModels: List<ApiModel> = emptyList(),
    val lastLatencyMs: Long? = null,
    val modelContexts: Map<String, ModelContextLimits> = emptyMap(),
    val apiFormat: String = API_FORMAT_OPENAI,
    val messagesPath: String = "/v1/messages",
    val serverTrust: ServerTrust? = null,
    val reviewLegacyCertificate: Boolean = false
)

fun ApiProfile.normalized(): ApiProfile = copy(
    name = name.trim().ifBlank { "未命名 API" },
    baseUrl = baseUrl.trim().trimEnd('/'),
    apiKey = apiKey.trim(),
    modelsPath = modelsPath.trim().ifBlank { "/v1/models" },
    chatPath = chatPath.trim().ifBlank { "/v1/chat/completions" },
    responsesPath = responsesPath.trim().ifBlank { "/v1/responses" },
    reasoningEffort = reasoningEffort.ifBlank { "medium" },
    promptCacheMode = promptCacheMode.takeIf { it in setOf("adaptive", "compatibility") } ?: "adaptive",
    imagePath = imagePath.trim().ifBlank { "/v1/images/generations" },
    imageEditPath = imageEditPath.trim().ifBlank { "/v1/images/edits" },
    imageApiMode = imageApiMode.takeIf { it in setOf(IMAGE_API_MODE_AUTO, IMAGE_API_MODE_OPENAI, IMAGE_API_MODE_GEMINI) } ?: IMAGE_API_MODE_AUTO,
    chatModel = chatModel.trim(),
    imageModel = imageModel.trim(),
    mangaAnalysisModel = mangaAnalysisModel.trim(),
    searchModel = searchModel.trim(),
    suggestionModel = suggestionModel.trim(),
    extraHeaders = extraHeaders.lineSequence().map(String::trim).filter(String::isNotBlank).joinToString("\n"),
    apiFormat = if (apiFormat == API_FORMAT_ANTHROPIC) API_FORMAT_ANTHROPIC else API_FORMAT_OPENAI,
    messagesPath = messagesPath.trim().ifBlank { "/v1/messages" }
)

fun ApiProfile.hasValidBaseUrl(): Boolean {
    val value = baseUrl.trim().trimEnd('/')
    val parsed = value.toHttpUrlOrNull() ?: return false
    return parsed.host.isNotBlank()
}

fun ApiProfile.invalidExtraHeaderLines(): List<String> = extraHeaders.lineSequence()
    .map(String::trim)
    .filter(String::isNotBlank)
    .filter { line ->
        val separator = line.indexOf(':')
        separator <= 0 || line.substring(0, separator).trim().isBlank() || line.substring(separator + 1).trim().isBlank()
    }
    .toList()

const val THEME_MODE_ASTER = "aster"
const val THEME_MODE_DARK = "dark"
const val THEME_MODE_SYSTEM = "system"

/** 主题家族：纸墨排版（默认）与 Liquid 液态玻璃；与 `themeMode` 的明暗正交。 */
const val THEME_FAMILY_PAPER = "paper"
const val THEME_FAMILY_LIQUID = "liquid"

const val BILLING_CURRENCY_CNY = "CNY"
const val BILLING_CURRENCY_USD = "USD"
const val BILLING_CURRENCY_OFF = "OFF"
const val CUSTOM_BILLING_ROWS_MAX = 24

@Immutable
data class AppConfig(
    val profiles: List<ApiProfile>,
    val activeChatProfileId: String,
    val activeImageProfileId: String,
    val activeMangaAnalysisProfileId: String = activeChatProfileId,
    val activeSearchProfileId: String = activeChatProfileId,
    val activeSuggestionProfileId: String = activeChatProfileId,
    val allowXSearch: Boolean = false,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val themeMode: String = THEME_MODE_ASTER,
    val themeFamily: String = THEME_FAMILY_PAPER,
    /** 用户希望被怎样称呼。空串表示尚未设置。 */
    val userName: String = "",
    /** 兼容旧版称呼提示状态。 */
    val userNamePromptDone: Boolean = false,
    /** 计费币种：CNY（人民币 ¥）、USD（美元 $）或 OFF（关闭费用估算）。 */
    val billingCurrency: String = BILLING_CURRENCY_CNY,
    /** 自定义计费表条目：`model|input|cacheRead|output`（每百万 token 单价）。 */
    val customBillingRows: List<String> = emptyList(),
    /** The saved unit is independent of display currency, including when estimates are hidden. */
    val customBillingCurrency: String = if (billingCurrency == BILLING_CURRENCY_USD) BILLING_CURRENCY_USD else BILLING_CURRENCY_CNY,
    /** A separate route, initialized once from the drawing route for older installations. */
    val activeChatIllustrationProfileId: String = activeImageProfileId,
    /** 是否启用回车键直接发送消息；关闭时回车换行，点按发送按钮发送。 */
    val enterToSend: Boolean = false
) {
    fun chatProfile(): ApiProfile = profiles.firstOrNull { it.id == activeChatProfileId } ?: profiles.first()
    fun imageProfile(): ApiProfile = profiles.firstOrNull { it.id == activeImageProfileId } ?: profiles.first()
    fun chatIllustrationProfile(): ApiProfile? = profiles.firstOrNull { it.id == activeChatIllustrationProfileId }
    fun mangaAnalysisProfile(): ApiProfile = profiles.firstOrNull { it.id == activeMangaAnalysisProfileId } ?: chatProfile()
    fun searchProfile(): ApiProfile = profiles.firstOrNull { it.id == activeSearchProfileId } ?: chatProfile()
    fun suggestionProfile(): ApiProfile = profiles.firstOrNull { it.id == activeSuggestionProfileId } ?: chatProfile()
}

class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("adchat_api_config", Context.MODE_PRIVATE)

    fun load(): AppConfig = synchronized(configLock) { loadConfig() }

    private fun loadConfig(): AppConfig {
        val json = prefs.getString("appConfigV2", null)
        if (json != null) {
            val cached = decodedCache
            if (cached != null && cached.rawJson == json) {
                recordUndecryptableKeys(cached.undecryptableIds)
                return cached.config
            }
            runCatching {
                val root = JSONObject(json)
                val config = decode(root)
                val migrated = config.copy(systemPrompt = migrateSystemPrompt(config.systemPrompt))
                val undecryptable = undecryptableKeyProfileIds(root, migrated)
                recordUndecryptableKeys(undecryptable)
                if (migrated != config || !root.has("activeChatIllustrationProfileId") ||
                    root.optBoolean("allowInsecureCertificates") || containsLegacyProfileFields(root) || prefs.contains("apiKey") || prefs.contains("extraHeaders")) {
                    save(migrated)
                } else {
                    decodedCache = DecodedConfigCache(json, migrated, undecryptable)
                }
                return migrated
            }
        }
        decodedCache = null
        return migrateLegacy(persist = json == null)
    }

    private fun containsLegacyProfileFields(root: JSONObject): Boolean {
        val profiles = root.optJSONArray("profiles") ?: return false
        return (0 until profiles.length()).any { i ->
            val profile = profiles.optJSONObject(i) ?: return@any false
            val key = profile.optString("apiKey")
            key.isNotBlank() && !key.startsWith("enc:v1:") || profile.optString("extraHeaders").isNotBlank() ||
                profile.optBoolean("allowInsecureCertificates")
        }
    }

    /** Never replace a good profile with a plaintext or incomplete copy after a Keystore failure. */
    fun save(config: AppConfig): Boolean = synchronized(configLock) {
        val root = try {
            encode(config)
        } catch (_: SecretStorageUnavailable) {
            return@synchronized false
        }
        val pending = profilesWithUndecryptableKeys()
        if (pending.isNotEmpty()) {
            val previous = prefs.getString("appConfigV2", null)?.let { raw ->
                runCatching { JSONObject(raw).optJSONArray("profiles") }.getOrNull()
            }
            if (previous != null) preserveLockedCredentials(previous, root.getJSONArray("profiles"), pending)
        }
        val rawJson = root.toString()
        val remainingUndecryptable = if (pending.isEmpty()) emptySet() else undecryptableKeyProfileIds(root, config)
        val update = prefs.edit().putString("appConfigV2", rawJson).remove("apiKey").remove("extraHeaders")
        if (pending != remainingUndecryptable) update.putStringSet(KEY_REENTRY_IDS, remainingUndecryptable)
        update.apply()
        encryptedSecretCache.keys.retainAll(config.profiles.flatMap { listOf(it.apiKey, it.extraHeaders) }.toSet())
        decodedCache = if (canCacheSavedConfig(config)) {
            DecodedConfigCache(rawJson, config, remainingUndecryptable)
        } else {
            null
        }
        true
    }

    /**
     * Profiles whose stored key could not be decrypted, e.g. after a reinstall or a
     * signature change wiped the Keystore key. The key is blank in memory, so every
     * request fails authentication unless the user is told to fill it in again.
     */
    fun profilesWithUndecryptableKeys(): Set<String> =
        prefs.getStringSet(KEY_REENTRY_IDS, null).orEmpty().toSet()

    private fun recordUndecryptableKeys(nextIds: Set<String>) {
        runCatching {
            val existing = prefs.getStringSet(KEY_REENTRY_IDS, null).orEmpty()
            if (existing == nextIds) return
            prefs.edit().putStringSet(KEY_REENTRY_IDS, nextIds.toSet()).apply()
        }
    }

    private fun canCacheSavedConfig(config: AppConfig): Boolean {
        if (config.profiles.isEmpty()) return false
        if (config.systemPrompt.isBlank() || config.systemPrompt == LEGACY_DEFAULT_SYSTEM_PROMPT) return false
        if (config.themeMode !in setOf(THEME_MODE_ASTER, THEME_MODE_DARK, THEME_MODE_SYSTEM)) return false
        if (config.themeFamily !in setOf(THEME_FAMILY_PAPER, THEME_FAMILY_LIQUID)) return false
        if (config.billingCurrency !in setOf(BILLING_CURRENCY_CNY, BILLING_CURRENCY_USD, BILLING_CURRENCY_OFF)) return false
        if (config.userName != config.userName.trim().take(24)) return false
        if (config.customBillingCurrency !in setOf(BILLING_CURRENCY_CNY, BILLING_CURRENCY_USD)) return false
        if (config.customBillingRows.size > CUSTOM_BILLING_ROWS_MAX) return false
        if (config.customBillingRows.any { it.isBlank() || it != it.trim() }) return false
        val ids = config.profiles.mapTo(hashSetOf()) { it.id }
        if (config.activeChatProfileId !in ids || config.activeImageProfileId !in ids) return false
        if (config.activeChatIllustrationProfileId.isNotEmpty() && config.activeChatIllustrationProfileId !in ids) return false
        if (config.activeMangaAnalysisProfileId !in ids || config.activeSearchProfileId !in ids || config.activeSuggestionProfileId !in ids) return false
        return config.profiles.all { p ->
            p.id.isNotBlank() &&
                p.name.isNotBlank() &&
                p.modelsPath.isNotBlank() &&
                p.chatPath.isNotBlank() &&
                p.responsesPath.isNotBlank() &&
                p.reasoningEffort.isNotBlank() &&
                p.promptCacheMode in setOf("adaptive", "compatibility") &&
                p.imagePath.isNotBlank() &&
                p.imageEditPath.isNotBlank() &&
                p.imageApiMode.isNotBlank() &&
                p.apiFormat.isNotBlank() &&
                p.messagesPath.isNotBlank() &&
                p.cachedModels.all { it.id.isNotBlank() } &&
                p.modelContexts.keys.all { it.isNotBlank() }
        }
    }

    private fun migrateLegacy(persist: Boolean): AppConfig {
        val profile = ApiProfile(
            id = "default",
            name = prefs.getString("profileName", null) ?: "默认连接",
            baseUrl = prefs.getString("baseUrl", null) ?: "https://api.openai.com",
            apiKey = prefs.getString("apiKey", null) ?: "",
            modelsPath = prefs.getString("modelsPath", null) ?: "/v1/models",
            chatPath = prefs.getString("chatPath", null) ?: "/v1/chat/completions",
            responsesPath = prefs.getString("responsesPath", null) ?: "/v1/responses",
            reasoningEffort = prefs.getString("reasoningEffort", null) ?: "medium",
            autoResumeStream = true,
            promptCacheEnabled = prefs.getBoolean("promptCacheEnabled", true),
            promptCacheMode = "adaptive",
            webSearchEnabled = false,
            fileCreationEnabled = false,
            imagePath = prefs.getString("imagePath", null) ?: "/v1/images/generations",
            imageEditPath = prefs.getString("imageEditPath", null) ?: "/v1/images/edits",
            chatModel = prefs.getString("chatModel", null) ?: "gpt-4.1-mini",
            imageModel = prefs.getString("imageModel", null) ?: "gpt-image-1",
            extraHeaders = prefs.getString("extraHeaders", null) ?: ""
        )
        return AppConfig(
            profiles = listOf(profile),
            activeChatProfileId = profile.id,
            activeImageProfileId = profile.id,
            activeMangaAnalysisProfileId = profile.id,
            activeSearchProfileId = profile.id,
            allowXSearch = false,
            systemPrompt = migrateSystemPrompt(prefs.getString("systemPrompt", null) ?: DEFAULT_SYSTEM_PROMPT)
        ).also { if (persist) save(it) }
    }

    private fun encode(config: AppConfig): JSONObject = JSONObject()
        .put("activeChatProfileId", config.activeChatProfileId)
        .put("activeImageProfileId", config.activeImageProfileId)
        .put("activeChatIllustrationProfileId", config.activeChatIllustrationProfileId)
        .put("activeMangaAnalysisProfileId", config.activeMangaAnalysisProfileId)
        .put("activeSearchProfileId", config.activeSearchProfileId)
        .put("activeSuggestionProfileId", config.activeSuggestionProfileId)
        .put("allowXSearch", config.allowXSearch)
        .put("systemPrompt", config.systemPrompt)
        .put("themeMode", config.themeMode)
        .put("themeFamily", config.themeFamily)
        .put("userName", config.userName)
        .put("userNamePromptDone", config.userNamePromptDone)
        .put("enterToSend", config.enterToSend)
        .put("billingCurrency", config.billingCurrency)
        .put("customBillingCurrency", config.customBillingCurrency)
        .put("customBillingRows", JSONArray().apply { config.customBillingRows.take(CUSTOM_BILLING_ROWS_MAX).forEach(::put) })
        .put("profiles", JSONArray().apply {
            config.profiles.forEach { profile ->
                put(JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("baseUrl", profile.baseUrl)
                    .put("apiKey", encryptSecret(profile.apiKey))
                    .put("modelsPath", profile.modelsPath)
                    .put("chatPath", profile.chatPath)
                    .put("responsesPath", profile.responsesPath)
                    .put("reasoningEffort", profile.reasoningEffort)
                    .put("autoResumeStream", profile.autoResumeStream)
                    .put("promptCacheEnabled", profile.promptCacheEnabled)
                    .put("promptCacheMode", profile.promptCacheMode)
                    .put("webSearchEnabled", profile.webSearchEnabled)
                    .put("fileCreationEnabled", profile.fileCreationEnabled)
                    .put("imagePath", profile.imagePath)
                    .put("imageEditPath", profile.imageEditPath)
                    .put("imageApiMode", profile.imageApiMode)
                    .put("modelContexts", ModelContextSettings.encode(profile.modelContexts))
                    .put("chatModel", profile.chatModel)
                    .put("imageModel", profile.imageModel)
                    .put("mangaAnalysisModel", profile.mangaAnalysisModel)
                    .put("searchModel", profile.searchModel)
                    .put("suggestionModel", profile.suggestionModel)
                    .put("apiFormat", profile.apiFormat)
                    .put("messagesPath", profile.messagesPath)
                    .put("reviewLegacyCertificate", profile.reviewLegacyCertificate)
                    .apply {
                        profile.serverTrust?.let { trust ->
                            put("serverTrust", JSONObject().put("origin", trust.origin).put("certificate", trust.certificate))
                        }
                    }
                    .put("secureHeaders", encryptSecret(profile.extraHeaders))
                    .put("lastLatencyMs", profile.lastLatencyMs)
                    .put("cachedModels", JSONArray().apply {
                        profile.cachedModels.forEach { model -> put(JSONObject().put("id", model.id).put("ownedBy", model.ownedBy)) }
                    })
                )
            }
        })

    private fun decode(root: JSONObject): AppConfig {
        val array = root.optJSONArray("profiles") ?: JSONArray()
        val profiles = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(ApiProfile(
                    id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = item.optString("name").ifBlank { "未命名 API" },
                    baseUrl = item.optString("baseUrl"),
                    apiKey = decryptSecret(item.optString("apiKey")),
                    modelsPath = item.optString("modelsPath").ifBlank { "/v1/models" },
                    chatPath = item.optString("chatPath").ifBlank { "/v1/chat/completions" },
                    responsesPath = item.optString("responsesPath").ifBlank { "/v1/responses" },
                    reasoningEffort = item.optString("reasoningEffort").ifBlank { "medium" },
                    autoResumeStream = item.optBoolean("autoResumeStream", true),
                    promptCacheEnabled = item.optBoolean("promptCacheEnabled", true),
                    promptCacheMode = when (item.optString("promptCacheMode")) {
                        "compatibility" -> "compatibility"
                        else -> "adaptive"
                    },
                    webSearchEnabled = item.optBoolean("webSearchEnabled", false),
                    fileCreationEnabled = item.optBoolean("fileCreationEnabled", false),
                    imagePath = item.optString("imagePath").ifBlank { "/v1/images/generations" },
                    imageEditPath = item.optString("imageEditPath").ifBlank { "/v1/images/edits" },
                    imageApiMode = item.optString("imageApiMode").ifBlank { IMAGE_API_MODE_AUTO },
                    modelContexts = ModelContextSettings.decode(item.optJSONObject("modelContexts")),
                    chatModel = item.optString("chatModel"),
                    imageModel = item.optString("imageModel"),
                    mangaAnalysisModel = item.optString("mangaAnalysisModel"),
                    searchModel = item.optString("searchModel"),
                    suggestionModel = item.optString("suggestionModel"),
                    extraHeaders = if (item.has("secureHeaders")) decryptSecret(item.optString("secureHeaders"))
                        else item.optString("extraHeaders"),
                    apiFormat = item.optString("apiFormat").ifBlank { API_FORMAT_OPENAI },
                    messagesPath = item.optString("messagesPath").ifBlank { "/v1/messages" },
                    serverTrust = item.optJSONObject("serverTrust")?.let { trust ->
                        ServerTrust(trust.optString("origin"), trust.optString("certificate"))
                    },
                    reviewLegacyCertificate = item.optBoolean("allowInsecureCertificates") ||
                        item.optBoolean("reviewLegacyCertificate"),
                    cachedModels = decodeModels(item.optJSONArray("cachedModels")),
                    lastLatencyMs = item.optLong("lastLatencyMs").takeIf { item.has("lastLatencyMs") && !item.isNull("lastLatencyMs") }
                ))
            }
        }.ifEmpty { listOf(ApiProfile(id = "default", name = "默认连接", baseUrl = "https://api.openai.com")) }
        return AppConfig(
            profiles = profiles,
            activeChatProfileId = root.optString("activeChatProfileId").takeIf { id -> profiles.any { it.id == id } } ?: profiles.first().id,
            activeImageProfileId = root.optString("activeImageProfileId").takeIf { id -> profiles.any { it.id == id } } ?: profiles.first().id,
            activeChatIllustrationProfileId = if (root.has("activeChatIllustrationProfileId")) {
                root.optString("activeChatIllustrationProfileId").takeIf { id -> profiles.any { it.id == id } }.orEmpty()
            } else {
                root.optString("activeImageProfileId").takeIf { id -> profiles.any { it.id == id } } ?: profiles.first().id
            },
            activeMangaAnalysisProfileId = root.optString("activeMangaAnalysisProfileId")
                .takeIf { id -> profiles.any { it.id == id } }
                ?: root.optString("activeChatProfileId").takeIf { id -> profiles.any { it.id == id } }
                ?: profiles.first().id,
            activeSearchProfileId = root.optString("activeSearchProfileId")
                .takeIf { id -> profiles.any { it.id == id } }
                ?: root.optString("activeChatProfileId").takeIf { id -> profiles.any { it.id == id } }
                ?: profiles.first().id,
            activeSuggestionProfileId = root.optString("activeSuggestionProfileId")
                .takeIf { id -> profiles.any { it.id == id } }
                ?: root.optString("activeChatProfileId").takeIf { id -> profiles.any { it.id == id } }
                ?: profiles.first().id,
            allowXSearch = root.optBoolean("allowXSearch", false),
            systemPrompt = migrateSystemPrompt(root.optString("systemPrompt").ifBlank { DEFAULT_SYSTEM_PROMPT }),
            themeMode = root.optString("themeMode").takeIf { it in setOf(THEME_MODE_DARK, THEME_MODE_SYSTEM) } ?: THEME_MODE_ASTER,
            themeFamily = root.optString("themeFamily").takeIf { it == THEME_FAMILY_LIQUID } ?: THEME_FAMILY_PAPER,
            userName = root.optString("userName").trim().take(24),
            userNamePromptDone = root.optBoolean("userNamePromptDone", false),
            enterToSend = root.optBoolean("enterToSend", false),
            billingCurrency = root.optString("billingCurrency").takeIf {
                it in setOf(BILLING_CURRENCY_CNY, BILLING_CURRENCY_USD, BILLING_CURRENCY_OFF)
            } ?: BILLING_CURRENCY_CNY,
            customBillingCurrency = if (root.optString("customBillingCurrency", root.optString("billingCurrency")) == BILLING_CURRENCY_USD)
                BILLING_CURRENCY_USD else BILLING_CURRENCY_CNY,
            customBillingRows = buildList {
                val arr = root.optJSONArray("customBillingRows")
                if (arr != null) {
                    for (i in 0 until minOf(arr.length(), CUSTOM_BILLING_ROWS_MAX)) {
                        val row = arr.optString(i).trim()
                        if (row.isNotBlank()) add(row)
                    }
                }
            }
        )
    }

    private fun migrateSystemPrompt(value: String): String =
        if (value == LEGACY_DEFAULT_SYSTEM_PROMPT) DEFAULT_SYSTEM_PROMPT else value


    private class SecretStorageUnavailable : Exception()

    private fun encryptSecret(value: String): String {
        if (value.isBlank()) return ""
        encryptedSecretCache[value]?.let { return it }
        repeat(2) {
            try {
                return encryptSecretOnce(value).also { encryptedSecretCache[value] = it }
            } catch (_: Exception) {
                invalidateSecretKeyCache()
            }
        }
        throw SecretStorageUnavailable()
    }

    private fun encryptSecretOnce(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return "enc:v1:${Base64.encodeToString(cipher.iv, Base64.NO_WRAP)}:${Base64.encodeToString(encrypted, Base64.NO_WRAP)}"
    }

    private fun decryptSecret(value: String): String {
        if (!value.startsWith("enc:v1:")) return value
        val parts = value.split(':', limit = 4)
        if (parts.size < 4) return ""
        return try {
            decryptSecretOnce(parts).also { plain ->
                if (plain.isNotBlank()) encryptedSecretCache.putIfAbsent(plain, value)
            }
        } catch (_: GeneralSecurityException) {
            invalidateSecretKeyCache()
            runCatching {
                decryptSecretOnce(parts).also { plain ->
                    if (plain.isNotBlank()) encryptedSecretCache.putIfAbsent(plain, value)
                }
            }.getOrDefault("")
        } catch (_: Throwable) {
            ""
        }
    }

    private fun decryptSecretOnce(parts: List<String>): String {
        val iv = Base64.decode(parts[2], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[3], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        cachedSecretKey?.let { return it }
        synchronized(secretKeyLock) {
            cachedSecretKey?.let { return it }
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val resolved = (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build())
                    generateKey()
                }
            cachedSecretKey = resolved
            return resolved
        }
    }

    private fun decodeModels(array: JSONArray?): List<ApiModel> = buildList {
        if (array == null) return@buildList
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            item.optString("id").takeIf { it.isNotBlank() }?.let { add(ApiModel(it, item.optString("ownedBy"))) }
        }
    }

    private data class DecodedConfigCache(
        val rawJson: String,
        val config: AppConfig,
        val undecryptableIds: Set<String>
    )

    internal companion object {
        private const val KEY_ALIAS = "adchat_api_config_key_v1"
        private const val KEY_REENTRY_IDS = "apiKeyReentryProfileIds"
        private val configLock = Any()
        private val secretKeyLock = Any()
        @Volatile private var cachedSecretKey: SecretKey? = null
        private val encryptedSecretCache = ConcurrentHashMap<String, String>()
        @Volatile private var decodedCache: DecodedConfigCache? = null

        private fun invalidateSecretKeyCache() {
            synchronized(secretKeyLock) {
                cachedSecretKey = null
                encryptedSecretCache.clear()
            }
        }

        internal fun clearCachesForTesting() {
            invalidateSecretKeyCache()
            decodedCache = null
        }

        internal fun hasCachedDecodedJson(rawJson: String): Boolean = decodedCache?.rawJson == rawJson
    }
}

/**
 * Pure part of the key-reentry bookkeeping: profiles whose stored ciphertext exists
 * but decrypted to a blank key, which means the Keystore key is gone and the user
 * has to fill the API key in again.
 */
internal fun undecryptableKeyProfileIds(storedRoot: JSONObject, config: AppConfig): Set<String> {
    val array = storedRoot.optJSONArray("profiles") ?: return emptySet()
    return buildSet {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
            val profile = config.profiles.firstOrNull { it.id == id } ?: continue
            val keyMissing = item.optString("apiKey").startsWith("enc:v1:") && profile.apiKey.isBlank()
            val headersMissing = item.optString("secureHeaders").startsWith("enc:v1:") && profile.extraHeaders.isBlank()
            if (keyMissing || headersMissing) add(id)
        }
    }
}

/** Keep unreadable ciphertext through unrelated settings changes, only for the same destination. */
internal fun preserveLockedCredentials(previous: JSONArray, next: JSONArray, pending: Set<String>) {
    val old = (0 until previous.length()).mapNotNull(previous::optJSONObject).associateBy { it.optString("id") }
    for (i in 0 until next.length()) {
        val item = next.getJSONObject(i)
        val id = item.optString("id").takeIf { it in pending } ?: continue
        val source = old[id] ?: continue
        if (listOf("baseUrl", "modelsPath", "chatPath", "messagesPath", "responsesPath", "imagePath", "imageEditPath")
                .any { source.optString(it) != item.optString(it) }) continue
        for (key in listOf("apiKey", "secureHeaders")) {
            val value = source.optString(key)
            if (value.startsWith("enc:v1:") && item.optString(key).isBlank()) item.put(key, value)
        }
    }
}

data class ConnectionResult(val latencyMs: Long, val models: List<ApiModel>, val endpoint: String)

data class ChatCompletionResult(
    val text: String,
    val usage: TokenUsage,
    val citations: List<ChatCitation> = emptyList(),
    val generatedFiles: List<GeneratedFileDraft> = emptyList(),
    val toolActivities: List<ChatToolActivity> = emptyList(),
    val reasoning: String = "",
    val outputComplete: Boolean = true
)

data class StreamRecoveryEvent(
    val attempt: Int,
    val maxAttempts: Int,
    val reconnecting: Boolean
)

@Immutable
data class TokenUsage(
    val inputTokens: Int = 0,
    val cachedTokens: Int = 0,
    val cacheWriteTokens: Int = 0,
    val outputTokens: Int = 0,
    val reasoningTokens: Int = 0,
    val totalTokens: Int = 0,
    val timeToFirstTokenMs: Long? = null,
    val durationMs: Long? = null,
    val cacheRequested: Boolean = false,
    val cacheKey: String = "",
    val cacheMetricsReported: Boolean = false,
    val cacheStrategy: String = "off",
    val streamRecoveryCount: Int = 0,
    val providerUsageReported: Boolean = false
) {
    val uncachedInputTokens: Int get() = (inputTokens - cachedTokens - cacheWriteTokens).coerceAtLeast(0)
    val cacheHitRate: Float get() = if (inputTokens > 0) cachedTokens.toFloat() / inputTokens else 0f
    val cacheEligible: Boolean get() = inputTokens >= 1024
}

/** Process-wide monotonic chat message ids so LazyColumn keys never collide across tight loops or restarts. */
object ChatMessageIds {
    private val last = AtomicLong(0L)

    fun next(): Long {
        val now = System.currentTimeMillis() * 1000L
        return last.updateAndGet { previous -> if (now > previous) now else previous + 1L }
    }

    /** Advances the high-water mark so newly generated ids always exceed ids loaded from disk. */
    fun observe(id: Long) {
        last.updateAndGet { previous -> maxOf(previous, id) }
    }
}

@Immutable
data class ChatMessage(
    val id: Long = ChatMessageIds.next(),
    val role: String,
    val content: String,
    val attachments: List<ChatImageAttachment> = emptyList(),
    val reasoning: String = "",
    val isError: Boolean = false,
    val isStreaming: Boolean = false,
    val isInterrupted: Boolean = false,
    val isStopped: Boolean = false,
    val isRecovering: Boolean = false,
    val streamRecoveryCount: Int = 0,
    val profileName: String = "",
    val model: String = "",
    val usage: TokenUsage? = null,
    val citations: List<ChatCitation> = emptyList(),
    val generatedFiles: List<ChatFileAttachment> = emptyList(),
    val toolActivities: List<ChatToolActivity> = emptyList(),
    val previousContent: String = "",
    val previousReasoning: String = "",
    val requestProtocol: String = "",
    val reasoningEffort: String = "",
    val requestWebSearchEnabled: Boolean? = null,
    val requestFileCreationEnabled: Boolean? = null,
    val delegatedSearchProfileName: String = "",
    val delegatedSearchModel: String = "",
    val xSearchEnabled: Boolean? = null,
    /** 「继续生成」这类由应用代发的指令：会进上下文，但不该显示成用户打过的话。 */
    val isContinuation: Boolean = false,
    /** Display-only output: never serialized into the model's conversation history. */
    val illustration: ChatIllustration? = null,
    val failedBeforeDispatch: Boolean = false,
    val references: List<ChatFileAttachment> = emptyList(),
    val requestSelection: ChatRequestSelection? = null
)

@Immutable
data class GeneratedFileDraft(
    val name: String,
    val mimeType: String,
    val content: String,
    val encoding: String = "utf-8"
)

@Immutable
data class ChatFileAttachment(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mimeType: String,
    val content: String,
    val encoding: String = "utf-8"
) {
    val sizeBytes: Int get() = if (encoding == "base64") content.length / 4 * 3 - content.takeLast(2).count { it == '=' }
        else content.toByteArray(Charsets.UTF_8).size
    fun bytes(): ByteArray = when (encoding) {
        "utf-8" -> content.toByteArray(Charsets.UTF_8)
        "base64" -> java.util.Base64.getDecoder().decode(content)
        else -> error("不支持的文件编码")
    }
}

@Immutable
data class ChatCitation(
    val title: String,
    val url: String,
    val startIndex: Int? = null,
    val endIndex: Int? = null
)

@Immutable
data class ChatToolActivity(
    val id: String,
    val name: String,
    val label: String,
    val status: String = TOOL_STATUS_COMPLETED
)

const val TOOL_STATUS_RUNNING = "running"
const val TOOL_STATUS_COMPLETED = "completed"
const val TOOL_STATUS_FAILED = "failed"

/**
 * An image attached to a chat message.  [bytes] is intentionally transient:
 * it is used to build the current API request, while the URI and metadata are
 * persisted so that a restored conversation can reload the image when needed.
 */
@Immutable
data class ChatImageAttachment(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    val mimeType: String = "image/jpeg",
    val size: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val bytes: ByteArray? = null
)

@Immutable
data class GeneratedImage(
    val id: Long = System.nanoTime(),
    val prompt: String,
    val source: String,
    val size: String = "1024x1024",
    val style: String = "原始",
    val profileName: String = "",
    val model: String = "",
    val seriesId: String = "",
    val seriesIndex: Int = 0,
    val seriesTotal: Int = 0,
    val seriesTitle: String = ""
)



@Immutable
data class Conversation(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val messages: List<ChatMessage>,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val profileId: String = "",
    val model: String = "",
    val titleSummarized: Boolean = false,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val favorite: Boolean = false,
    val tags: List<String> = emptyList(),
    val illustrationsEnabled: Boolean = false,
    val lorebookIds: List<String> = emptyList()
)

data class ReferenceImageInput(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String
)

@Immutable
data class ReferenceImageAttachment(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    val size: Long,
    val width: Int = 0,
    val height: Int = 0
)
