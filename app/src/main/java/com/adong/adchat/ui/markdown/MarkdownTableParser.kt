package com.adong.adchat.ui.markdown

internal enum class MarkdownTableAlignment {
    Start,
    Center,
    End
}

internal data class MarkdownTable(
    val header: List<String>,
    val alignments: List<MarkdownTableAlignment>,
    val rows: List<List<String>>
) {
    val columnCount: Int get() = header.size
}

internal data class MarkdownTableMatch(
    val table: MarkdownTable,
    val nextLineIndex: Int
)

private val TABLE_DELIMITER_CELL = Regex("^:?-{3,}:?$")
private val NEXT_BLOCK = Regex("""^ {0,3}(?:#{1,6}\s|>|`{3,}|~{3,})""")
private val HTML_LINE_BREAK = Regex("(?i)<br\\s*/?>")
private const val MAX_TABLE_COLUMNS = 16

/**
 * Parses a GitHub-flavoured Markdown table beginning at [headerIndex]. The parser is deliberately
 * tolerant of model output: missing edge pipes, uneven rows, escaped pipes, inline-code pipes and
 * HTML line breaks are all handled without dropping content.
 */
internal fun parseMarkdownTableAt(lines: List<String>, headerIndex: Int): MarkdownTableMatch? {
    if (headerIndex !in lines.indices || headerIndex + 1 !in lines.indices) return null

    val headerCells = splitMarkdownTableRow(lines[headerIndex]) ?: return null
    val delimiterCells = splitMarkdownTableRow(lines[headerIndex + 1]) ?: return null
    if (headerCells.isEmpty() || delimiterCells.isEmpty()) return null
    if (!delimiterCells.all(::isDelimiterCell)) return null

    val columnCount = maxOf(headerCells.size, delimiterCells.size).coerceAtMost(MAX_TABLE_COLUMNS)
    if (columnCount == 1 && !hasEdgePipe(lines[headerIndex])) return null

    val normalizedHeader = normalizeRow(headerCells, columnCount)
    val alignments = normalizeRow(delimiterCells, columnCount).map(::delimiterAlignment)
    val bodyRows = mutableListOf<List<String>>()
    var cursor = headerIndex + 2

    while (cursor < lines.size) {
        val line = lines[cursor]
        if (line.isBlank() || NEXT_BLOCK.containsMatchIn(line)) break
        val cells = splitMarkdownTableRow(line) ?: break
        if (cells.isEmpty() || cells.all(::isDelimiterCell)) break
        // An explicit pipe-delimited empty row is a form field. It must not turn into a
        // paragraph, terminate the table, or expose delimiters in the final cell.
        bodyRows += if (cells.all(String::isBlank)) List(columnCount) { "" }
            else normalizeRow(cells, columnCount)
        cursor++
    }

    return MarkdownTableMatch(
        table = MarkdownTable(
            header = normalizedHeader,
            alignments = alignments,
            rows = bodyRows
        ),
        nextLineIndex = cursor
    )
}

internal fun markdownTableToTsv(table: MarkdownTable): String = buildString {
    append(table.header.joinToString("\t", transform = ::tsvCell))
    table.rows.forEach { row ->
        append('\n')
        append(row.joinToString("\t", transform = ::tsvCell))
    }
}

private fun tsvCell(value: String): String = stripNameMarks(value).replace('\t', ' ').replace('\n', ' ')

internal fun splitMarkdownTableRow(line: String): List<String>? {
    val source = line.trim()
    if (source.isEmpty()) return null

    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var separatorCount = 0
    var index = 0

    while (index < source.length) {
        val char = source[index]
        when {
            char == '\\' && index + 1 < source.length && source[index + 1] == '|' -> {
                cell.append('|')
                index += 2
            }
            char == '`' -> {
                val runEnd = backtickRunEnd(source, index)
                val end = inlineCodeSpanAt(source, index, runEnd)?.end ?: runEnd
                cell.append(source, index, end)
                index = end
            }
            char == '<' && HTML_LINE_BREAK.matchesAt(source, index) -> {
                cell.append('\n')
                index = HTML_LINE_BREAK.matchAt(source, index)!!.range.last + 1
            }
            char == '|' -> {
                cells += cell.toString().trim()
                cell.clear()
                separatorCount++
                index++
            }
            else -> {
                cell.append(char)
                index++
            }
        }
    }
    cells += cell.toString().trim()

    if (separatorCount == 0) return null
    if (source.startsWith('|') && cells.firstOrNull().isNullOrBlank()) cells.removeAt(0)
    if (source.endsWith('|') && cells.lastOrNull().isNullOrBlank()) cells.removeAt(cells.lastIndex)
    return cells
}

private fun normalizeRow(cells: List<String>, columnCount: Int): List<String> {
    if (columnCount <= 0) return emptyList()
    if (cells.size == columnCount) return cells
    if (cells.size < columnCount) return cells + List(columnCount - cells.size) { "" }
    if (columnCount == 1) return listOf(cells.joinToString(" | "))
    return cells.take(columnCount - 1) + cells.drop(columnCount - 1).joinToString(" | ")
}

private fun isDelimiterCell(value: String): Boolean = TABLE_DELIMITER_CELL.matches(
    value.filterNot(Char::isWhitespace)
)

private fun delimiterAlignment(value: String): MarkdownTableAlignment {
    val marker = value.filterNot(Char::isWhitespace)
    return when {
        marker.startsWith(':') && marker.endsWith(':') -> MarkdownTableAlignment.Center
        marker.endsWith(':') -> MarkdownTableAlignment.End
        else -> MarkdownTableAlignment.Start
    }
}

private fun hasEdgePipe(line: String): Boolean {
    val value = line.trim()
    return value.startsWith('|') || value.endsWith('|')
}
