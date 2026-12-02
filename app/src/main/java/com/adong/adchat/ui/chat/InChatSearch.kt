package com.adong.adchat.ui.chat

import com.adong.adchat.data.ChatMessage
import com.adong.adchat.ui.markdown.stripNameMarks

internal data class InChatSearchMatch(val messageIndex: Int, val messageId: Long, val excerpt: String? = null)

internal fun findInChatMatches(messages: List<ChatMessage>, query: String): List<InChatSearchMatch> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return emptyList()
    return messages.mapIndexedNotNull { index, message ->
        if (message.isContinuation) return@mapIndexedNotNull null
        val content = stripNameMarks(message.content)
        val position = content.indexOf(keyword, ignoreCase = true)
        if (position >= 0) {
            val deep = position >= 80 || content.take(position).count { it == '\n' } >= 4
            InChatSearchMatch(index, message.id, if (deep) matchExcerpt(content, position, keyword.length) else null)
        } else {
            val reasoning = stripNameMarks(message.reasoning)
            val reasoningPosition = reasoning.indexOf(keyword, ignoreCase = true)
            if (reasoningPosition < 0) null
            else InChatSearchMatch(index, message.id, "思考 · " + matchExcerpt(reasoning, reasoningPosition, keyword.length))
        }
    }
}

// The list navigates by message. Keep deep or collapsed matches readable above the keyboard.
private fun matchExcerpt(text: String, position: Int, length: Int): String {
    var start = (position - 8).coerceAtLeast(0)
    var end = (position + length.coerceAtMost(32) + 12).coerceAtMost(text.length)
    if (start > 0 && text[start].isLowSurrogate()) start--
    if (end < text.length && text[end].isLowSurrogate()) end++
    val excerpt = text.substring(start, end).replace('\n', ' ').trim()
    return (if (start > 0) "…" else "") + excerpt + (if (end < text.length) "…" else "")
}

internal fun stepInChatMatchIndex(current: Int, total: Int, delta: Int): Int {
    if (total <= 0) return -1
    if (current !in 0 until total) return if (delta < 0) total - 1 else 0
    return (current.toLong() + delta).mod(total)
}
