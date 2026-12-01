package com.adong.adchat.ui.chat

import com.adong.adchat.data.ChatMessage
import com.adong.adchat.ui.markdown.stripNameMarks

internal data class InChatSearchMatch(val messageIndex: Int, val messageId: Long)

internal fun findInChatMatches(messages: List<ChatMessage>, query: String): List<InChatSearchMatch> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return emptyList()
    return messages.mapIndexedNotNull { index, message ->
        if (message.isContinuation) return@mapIndexedNotNull null
        val matchesContent = stripNameMarks(message.content).contains(keyword, ignoreCase = true)
        if (matchesContent || (message.reasoning.isNotEmpty() &&
                stripNameMarks(message.reasoning).contains(keyword, ignoreCase = true))
        ) {
            InChatSearchMatch(index, message.id)
        } else null
    }
}

internal fun stepInChatMatchIndex(current: Int, total: Int, delta: Int): Int {
    if (total <= 0) return -1
    if (current !in 0 until total) return if (delta < 0) total - 1 else 0
    return (current.toLong() + delta).mod(total)
}
