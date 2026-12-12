package com.adong.adchat.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A completed model request. Never persist message, draft, URL, key or prompt contents here. */
data class ChatUsageRecord(
    val id: String,
    val conversationId: String,
    val createdAt: Long,
    val profileName: String,
    val model: String,
    val usage: TokenUsage,
    val mode: String = "chat",
    val estimatedTime: Boolean = false
)

/**
 * Append-only local accounting, independent of message retention, edits and regeneration.
 * Chat and RP share the same directory-scoped ledger and publish immutable Compose snapshots.
 */
class ChatUsageStore internal constructor(private val file: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "request-usage-v1.jsonl"))

    private class Ledger {
        val ids = hashSetOf<String>()
        var loaded = false
        var rows by mutableStateOf<List<ChatUsageRecord>>(emptyList())
    }

    private val ledger = ledgers.computeIfAbsent(file.absolutePath) { Ledger() }
    val records: List<ChatUsageRecord> get() = ledger.rows

    suspend fun record(record: ChatUsageRecord): Boolean = append(sequenceOf(record))

    suspend fun restore(history: List<Conversation>): Boolean = append(sequence {
        for (conversation in history) {
            for (message in conversation.messages) {
                val usage = message.usage ?: continue
                if (message.role != "assistant") continue
                // Branches retain their source cache key. Replaying their copied prefix must
                // never create a second billable request in the local statistics.
                if (usage.cacheKey.startsWith("adchat-") &&
                    usage.cacheKey != "adchat-${conversation.id}".take(64)) continue
                val timestamp = (message.id / 1000).takeIf {
                    it in conversation.createdAt - 60_000L..conversation.updatedAt + 60_000L
                } ?: conversation.updatedAt
                yield(ChatUsageRecord(
                    id = "chat:${conversation.id}:${message.id}",
                    conversationId = conversation.id,
                    createdAt = timestamp,
                    profileName = message.profileName,
                    model = message.model.ifBlank { conversation.model },
                    usage = usage,
                    estimatedTime = true
                ))
            }
        }
    })

    private suspend fun append(input: Sequence<ChatUsageRecord>): Boolean = withContext(Dispatchers.IO) {
        synchronized(ledger) {
            try {
                if (!ledger.loaded) {
                    val rows = mutableListOf<ChatUsageRecord>()
                    if (file.isFile) file.forEachLine { line ->
                        if (line.isNotBlank()) runCatching { decode(JSONObject(line)) }.getOrNull()?.let { rows += it }
                    }
                    ledger.rows = rows.distinctBy { it.id }.sortedByDescending { it.createdAt }
                    ledger.rows.mapTo(ledger.ids) { it.id }
                    ledger.loaded = true
                }
                val additions = input.filter { it.id !in ledger.ids }.distinctBy { it.id }.toList()
                if (additions.isNotEmpty()) {
                    file.parentFile?.mkdirs()
                    FileOutputStream(file, true).use { output ->
                        // Leading delimiter also isolates a torn last line following a power loss.
                        output.write(10)
                        for (record in additions) {
                            output.write(encode(record).toString().toByteArray(Charsets.UTF_8))
                            output.write(10)
                        }
                        output.fd.sync()
                    }
                    additions.mapTo(ledger.ids) { it.id }
                    ledger.rows = if (additions.size == 1 &&
                        additions.first().createdAt >= (ledger.rows.firstOrNull()?.createdAt ?: 0L)
                    ) additions + ledger.rows else (additions + ledger.rows).sortedByDescending { it.createdAt }
                }
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun encode(row: ChatUsageRecord) = JSONObject()
        .put("id", row.id)
        .put("conversationId", row.conversationId)
        .put("createdAt", row.createdAt)
        .put("profileName", row.profileName)
        .put("model", row.model)
        .put("usage", encodeUsage(row.usage))
        .put("mode", row.mode)
        .put("estimatedTime", row.estimatedTime)

    private fun decode(json: JSONObject) = ChatUsageRecord(
        id = json.getString("id"),
        conversationId = json.getString("conversationId"),
        createdAt = json.getLong("createdAt"),
        profileName = json.optString("profileName"),
        model = json.getString("model"),
        usage = decodeUsage(json.getJSONObject("usage")),
        mode = json.optString("mode", "chat"),
        estimatedTime = json.optBoolean("estimatedTime")
    )

    private companion object {
        val ledgers = ConcurrentHashMap<String, Ledger>()
    }
}

internal fun encodeUsage(usage: TokenUsage): JSONObject = JSONObject()
    .put("inputTokens", usage.inputTokens)
    .put("cachedTokens", usage.cachedTokens)
    .put("cacheWriteTokens", usage.cacheWriteTokens)
    .put("outputTokens", usage.outputTokens)
    .put("reasoningTokens", usage.reasoningTokens)
    .put("totalTokens", usage.totalTokens)
    .put("timeToFirstTokenMs", usage.timeToFirstTokenMs)
    .put("durationMs", usage.durationMs)
    .put("cacheRequested", usage.cacheRequested)
    .put("cacheKey", usage.cacheKey)
    .put("cacheMetricsReported", usage.cacheMetricsReported)
    .put("cacheStrategy", usage.cacheStrategy)
    .put("streamRecoveryCount", usage.streamRecoveryCount)
    .put("providerUsageReported", usage.providerUsageReported)

internal fun decodeUsage(item: JSONObject): TokenUsage = TokenUsage(
    inputTokens = item.optInt("inputTokens"),
    cachedTokens = item.optInt("cachedTokens"),
    cacheWriteTokens = item.optInt("cacheWriteTokens"),
    outputTokens = item.optInt("outputTokens"),
    reasoningTokens = item.optInt("reasoningTokens"),
    totalTokens = item.optInt("totalTokens"),
    timeToFirstTokenMs = item.optLong("timeToFirstTokenMs").takeIf { item.has("timeToFirstTokenMs") && !item.isNull("timeToFirstTokenMs") },
    durationMs = item.optLong("durationMs").takeIf { item.has("durationMs") && !item.isNull("durationMs") },
    cacheRequested = item.optBoolean("cacheRequested"),
    cacheKey = item.optString("cacheKey"),
    cacheMetricsReported = item.optBoolean("cacheMetricsReported"),
    cacheStrategy = item.optString("cacheStrategy").ifBlank { if (item.optBoolean("cacheRequested")) "automatic" else "off" },
    streamRecoveryCount = item.optInt("streamRecoveryCount"),
    providerUsageReported = item.optBoolean("providerUsageReported")
)
