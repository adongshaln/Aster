package com.adong.adchat.ui

import com.adong.adchat.data.ChatCitation
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.character.ProsePresentation
import com.adong.adchat.data.character.ProsePresenter
import com.adong.adchat.data.character.ThoughtParser
import com.adong.adchat.data.character.visibleBody
import com.adong.adchat.data.rp.RpSession
import com.adong.adchat.data.rp.RpReadingContext
import com.adong.adchat.ui.markdown.stripNameMarks
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class TranscriptLine(
    val id: Long, val author: String, val user: Boolean, val text: String,
    val reasoning: String = "", val model: String = "", val citations: List<ChatCitation> = emptyList()
)

internal data class TranscriptOptions(
    val markdown: Boolean = true,
    val reasoning: Boolean = false,
    val models: Boolean = false,
    val references: Boolean = false
)

internal data class Transcript(val title: String, val lines: List<TranscriptLine>) {
    val latestTurn: List<TranscriptLine> get() {
        val position = lines.indexOfLast { it.user }
        return if (position < 0) lines.takeLast(1) else lines.drop(position)
    }

    fun file(options: TranscriptOptions): ChatFileAttachment {
        val heading = stripNameMarks(title).replace(Regex("[\\r\\n]+"), " ").trim().ifBlank { "Aster-记录" }
        val stem = heading.replace(Regex("[\\\\/:*?\"<>|\\s\\p{Cc}]+"), "_")
            .trim('.', '_').take(48).trimEnd { it.isHighSurrogate() }.ifBlank { "Aster" }
        val markdown = options.markdown
        val text = buildString {
            if (markdown) append("# ")
            append(heading).append("\n\n")
            lines.forEach { entry ->
                if (markdown) append("## ")
                append(entry.author.replace('\n', ' ').replace('\r', ' '))
                if (options.models && entry.model.isNotBlank()) append(" (").append(entry.model).append(")")
                append("\n\n")
                if (options.reasoning && entry.reasoning.isNotBlank()) {
                    append(if (markdown) "<details><summary>思考过程</summary>\n\n" else "思考过程\n")
                    append(entry.reasoning.trim())
                    append(if (markdown) "\n\n</details>\n\n" else "\n\n")
                }
                append(entry.text.trim()).append("\n\n")
                if (options.references && entry.citations.isNotEmpty()) {
                    var printed = 0
                    for (citation in entry.citations) {
                        val link = citation.url.toHttpUrlOrNull() ?: continue
                        if (link.username.isNotBlank() || link.password.isNotBlank()) continue
                        val label = stripNameMarks(citation.title).replace('\n', ' ').replace('\r', ' ').ifBlank { link.host }
                        if (printed == 0) append(if (markdown) "**参考来源**\n" else "参考来源\n")
                        append(++printed).append(". ")
                        if (markdown) {
                            val title = label.replace("\\", "\\\\").replace("]", "\\]").replace("[", "\\[")
                            val url = citation.url.replace("(", "%28").replace(")", "%29")
                            append("[").append(title).append("](").append(url).append(")\n")
                        } else append(label).append("  ").append(citation.url).append("\n")
                    }
                    if (printed > 0) append("\n")
                }
                if (markdown) append("---\n\n")
            }
        }
        return ChatFileAttachment(name = stem + if (markdown) ".md" else ".txt",
            mimeType = if (markdown) "text/markdown" else "text/plain", content = text)
    }

    companion object {
        fun chat(title: String, messages: List<ChatMessage>) = Transcript(title,
            messages.filterNot { it.isContinuation || it.isStreaming || it.isError }.mapNotNull { message ->
                val user = message.role == "user"
                val parsed = if (user) null else ThoughtParser.split(message.content)
                val text = stripNameMarks(parsed?.body ?: message.content)
                val thought = message.reasoning.ifBlank {
                    parsed?.thinking?.joinToString("\n\n") { it.text }.orEmpty()
                }
                if (text.isBlank() && thought.isBlank()) return@mapNotNull null
                TranscriptLine(message.id, if (user) "提问" else "回答", user, text,
                    stripNameMarks(thought), message.model.takeUnless { user }.orEmpty(), message.citations)
            })

        /** Export only selected swipes and visible text, without card code or helper state. */
        fun story(session: RpSession, context: RpReadingContext = RpReadingContext()): Transcript {
            val names = context.names(session)
            val lines = session.messages.filterNot { it.isError || it.hidden }.mapNotNull { message ->
                val raw = if (message.isUser) message.content else ThoughtParser.split(message.content).body
                val body = ProsePresentation(blocks = ProsePresenter.nativeBlocks(names.display(raw))).visibleBody().trim()
                if (body.isEmpty()) return@mapNotNull null
                val author = message.name.ifBlank { if (message.isUser) "我" else session.config.card.macroName.ifBlank { "角色" } }
                TranscriptLine(message.id, author, message.isUser, body, model = message.current.model)
            }
            return Transcript(session.title.ifBlank { session.config.card.name }, lines)
        }
    }
}
