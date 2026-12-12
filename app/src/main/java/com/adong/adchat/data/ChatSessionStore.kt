package com.adong.adchat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class ChatSessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("adchat_chat_session", Context.MODE_PRIVATE)

    fun load(): ChatSessionState = runCatching {
        val draftsJson = JSONObject(prefs.getString(KEY_DRAFTS, "{}") ?: "{}")
        val drafts = buildMap {
            draftsJson.keys().forEach { key ->
                val value = draftsJson.optString(key)
                if (value.isNotBlank()) put(key, value)
            }
        }
        val newLorebookIds = runCatching {
            val raw = prefs.getString(KEY_NEW_LOREBOOK_IDS, null) ?: return@runCatching emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
        }.getOrDefault(emptyList())
        ChatSessionState(
            drafts = drafts,
            lastActiveKey = prefs.getString(KEY_LAST_ACTIVE, NEW_CONVERSATION_KEY) ?: NEW_CONVERSATION_KEY,
            hasSavedSession = prefs.contains(KEY_LAST_ACTIVE),
            newConversationIllustrationsEnabled = prefs.getBoolean("newIllustrationsEnabled", false),
            newConversationLorebookIds = newLorebookIds
        )
    }.getOrDefault(ChatSessionState())

    // Only URI metadata is durable. The normal image loader resolves the private cache or picker grant.
    fun saveDraftImages(key: String, images: List<ChatImageAttachment>) {
        val editor = prefs.edit()
        if (images.isEmpty()) editor.remove("images.$key")
        else editor.putString("images.$key", encodeAttachments(images).toString())
        editor.apply()
    }

    fun draftImages(key: String): List<ChatImageAttachment> {
        val raw = prefs.getString("images.$key", null) ?: return emptyList()
        return runCatching { decodeAttachments(JSONArray(raw)) }.getOrDefault(emptyList())
    }

    fun save(
        drafts: Map<String, String>,
        lastActiveKey: String,
        newConversationIllustrationsEnabled: Boolean = false,
        newConversationLorebookIds: List<String> = emptyList()
    ) {
        val root = JSONObject()
        drafts.asSequence()
            .filter { it.value.isNotBlank() }
            .forEach { (key, value) -> root.put(key, value) }
        prefs.edit()
            .putString(KEY_DRAFTS, root.toString())
            .putString(KEY_LAST_ACTIVE, lastActiveKey)
            .putBoolean("newIllustrationsEnabled", newConversationIllustrationsEnabled)
            .putString(KEY_NEW_LOREBOOK_IDS, JSONArray(newConversationLorebookIds.distinct()).toString())
            .apply()
    }

    companion object {
        const val NEW_CONVERSATION_KEY = "__new_conversation__"
        private const val KEY_DRAFTS = "drafts_v1"
        private const val KEY_LAST_ACTIVE = "last_active_v1"
        private const val KEY_NEW_LOREBOOK_IDS = "new_lorebook_ids_v1"
    }
}

data class ChatSessionState(
    val drafts: Map<String, String> = emptyMap(),
    val lastActiveKey: String = ChatSessionStore.NEW_CONVERSATION_KEY,
    val hasSavedSession: Boolean = false,
    val newConversationIllustrationsEnabled: Boolean = false,
    val newConversationLorebookIds: List<String> = emptyList()
)

internal fun encodeAttachments(attachments: List<ChatImageAttachment>): JSONArray = JSONArray().apply {
    attachments.forEach { attachment ->
        put(JSONObject()
            .put("id", attachment.id)
            .put("uri", attachment.uri)
            .put("name", attachment.name)
            .put("mimeType", attachment.mimeType)
            .put("size", attachment.size)
            .put("width", attachment.width)
            .put("height", attachment.height))
    }
}

internal fun decodeAttachments(array: JSONArray?): List<ChatImageAttachment> = buildList {
    if (array == null) return@buildList
    for (index in 0 until array.length()) {
        val item = array.optJSONObject(index) ?: continue
        val uri = item.optString("uri").takeIf { it.isNotBlank() } ?: continue
        add(ChatImageAttachment(
            id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            uri = uri,
            name = item.optString("name").ifBlank { "image" },
            mimeType = item.optString("mimeType").ifBlank { "image/jpeg" },
            size = item.optLong("size"),
            width = item.optInt("width"),
            height = item.optInt("height")
        ))
    }
}
