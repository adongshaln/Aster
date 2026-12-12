package com.adong.adchat.island

import com.adong.adchat.data.ChatMessage
import java.util.UUID

/** A screenshot stays with the overlay. Only the text of each confirmed turn is transferred. */
internal data class IslandChatHandoff(
    val source: String,
    val result: String,
    val actionLabel: String,
    val history: List<ChatMessage> = emptyList(),
    val token: String = UUID.randomUUID().toString()
) {
    companion object {
        fun screen(question: String, result: String, history: List<ChatMessage>) = IslandChatHandoff(
            source = question.trim().ifBlank { "屏幕选区问答" },
            result = result.trim(),
            actionLabel = StarIslandAction.AskScreen.label,
            history = history.takeLast(8).mapNotNull { message ->
                if (message.role !in setOf("user", "assistant") || message.content.isBlank()) null
                else ChatMessage(role = message.role, content = message.content)
            }
        )
    }
}

/**
 * Both entry points live in the same process. Only an opaque identifier crosses the exported
 * activity boundary. Retain the request through rotation until the chat has actually accepted it.
 */
internal object IslandChatTransfers {
    private val pending = linkedMapOf<String, IslandChatHandoff>()

    @Synchronized
    fun offer(item: IslandChatHandoff): Boolean {
        if (pending.size >= 8 || item.source.isBlank()) return false
        pending[item.token] = item
        return true
    }

    @Synchronized
    fun find(token: String?): IslandChatHandoff? = pending[token]

    @Synchronized
    fun finish(token: String) { pending.remove(token) }
}

/** Keep pending requests across rotations, without placing conversations into saved state. */
internal class IslandTransferQueue : androidx.lifecycle.ViewModel() {
    val items = androidx.compose.runtime.mutableStateListOf<IslandChatHandoff>()

    override fun onCleared() {
        items.forEach { IslandChatTransfers.finish(it.token) }
        items.clear()
        super.onCleared()
    }
}
