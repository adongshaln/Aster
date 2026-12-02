package com.adong.adchat.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * Lightweight, single-pass, zero-dependency syntax highlighter tuned to Aster's warm paper-and-ink
 * palette. Avoids garish neon colors and stays O(n) so long code blocks never drop 120Hz frames.
 */
internal object CodeSyntaxHighlighter {
    private const val MAX_HIGHLIGHT_CHARS = 24_000

    private data class Palette(
        val keyword: Color,
        val string: Color,
        val comment: Color,
        val number: Color,
        val type: Color,
        val annotation: Color
    )

    private val LightPalette = Palette(
        keyword = Color(0xFFB35334),    // Warm terracotta ink
        string = Color(0xFF3E6B4F),     // Editorial sage ink
        comment = Color(0xFF8A857C),    // Quiet warm stone
        number = Color(0xFF8C5B2B),     // Warm ochre
        type = Color(0xFF3E5E7A),       // Muted slate ink
        annotation = Color(0xFF7B527A)  // Soft plum ink
    )

    private val DarkPalette = Palette(
        keyword = Color(0xFFE89578),    // Warm light terracotta
        string = Color(0xFF8CC19D),     // Soft sage
        comment = Color(0xFF8A857E),    // Quiet warm gray
        number = Color(0xFFE0B27A),     // Soft amber
        type = Color(0xFF8EB6D6),       // Soft slate blue
        annotation = Color(0xFFC9A0C7)  // Soft dusty plum
    )

    private val HASH_COMMENT_LANGS = setOf(
        "py", "python", "sh", "bash", "zsh", "shell", "yaml", "yml", "toml", "rb", "ruby", "r", "perl", "dockerfile", "makefile"
    )
    private val DASH_COMMENT_LANGS = setOf("sql", "lua", "haskell", "hs")
    private val MARKUP_LANGS = setOf("html", "htm", "xml", "svg", "jsx", "tsx", "vue")

    private val COMMON_KEYWORDS = setOf(
        "if", "else", "for", "while", "do", "when", "switch", "case", "default", "break", "continue",
        "return", "yield", "try", "catch", "finally", "throw", "throws", "raise", "except", "with", "as",
        "in", "is", "not", "and", "or", "true", "false", "null", "nil", "none", "None", "True", "False",
        "val", "var", "let", "const", "final", "static", "lateinit", "by", "lazy",
        "fun", "function", "def", "fn", "func", "async", "await", "suspend", "inline", "operator", "infix",
        "class", "interface", "object", "struct", "enum", "sealed", "data", "record", "trait", "impl", "type", "typealias",
        "public", "private", "protected", "internal", "open", "abstract", "override", "companion", "export", "import", "from", "package", "using", "namespace", "mod", "pub", "use", "crate",
        "new", "this", "super", "self", "Self", "it", "typeof", "instanceof", "sizeof", "mut", "ref", "move", "match", "where", "extends", "implements",
        "select", "SELECT", "from", "FROM", "where", "WHERE", "join", "JOIN", "left", "LEFT", "inner", "INNER",
        "on", "ON", "group", "GROUP", "order", "ORDER", "limit", "LIMIT", "insert", "INSERT", "into", "INTO",
        "update", "UPDATE", "set", "SET", "delete", "DELETE", "create", "CREATE", "table", "TABLE", "values", "VALUES",
        "distinct", "DISTINCT", "having", "HAVING", "union", "UNION", "all", "ALL", "asc", "ASC", "desc", "DESC"
    )

    fun highlight(code: String, language: String?, dark: Boolean): AnnotatedString {
        if (code.isEmpty() || code.length > MAX_HIGHLIGHT_CHARS) return AnnotatedString(code)
        val lang = language?.trim()?.lowercase().orEmpty()
        if (lang == "text" || lang == "txt" || lang == "plain" || lang == "plaintext") {
            return AnnotatedString(code)
        }
        val palette = if (dark) DarkPalette else LightPalette
        val useHashComment = lang in HASH_COMMENT_LANGS
        val useDashComment = lang in DASH_COMMENT_LANGS
        val isJson = lang == "json" || lang == "jsonc"
        val isMarkup = lang in MARKUP_LANGS

        return buildAnnotatedString {
            append(code)
            val n = code.length
            var i = 0
            while (i < n) {
                val c = code[i]
                // 1. Block comments /* ... */ or <!-- ... -->
                if (c == '/' && i + 1 < n && code[i + 1] == '*') {
                    val end = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    val style = if (containsCjkOrFullwidth(code.substring(i, end))) {
                        SpanStyle(color = palette.comment)
                    } else {
                        SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)
                    }
                    addStyle(style, i, end)
                    i = end
                    continue
                }
                if (isMarkup && c == '<' && code.startsWith("<!--", i)) {
                    val end = code.indexOf("-->", i + 4).let { if (it < 0) n else it + 3 }
                    val style = if (containsCjkOrFullwidth(code.substring(i, end))) {
                        SpanStyle(color = palette.comment)
                    } else {
                        SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)
                    }
                    addStyle(style, i, end)
                    i = end
                    continue
                }
                // 2. Line comments: //, #, --
                if ((c == '/' && i + 1 < n && code[i + 1] == '/') ||
                    (useHashComment && c == '#') ||
                    (useDashComment && c == '-' && i + 1 < n && code[i + 1] == '-')
                ) {
                    val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                    val style = if (containsCjkOrFullwidth(code.substring(i, end))) {
                        SpanStyle(color = palette.comment)
                    } else {
                        SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)
                    }
                    addStyle(style, i, end)
                    i = end
                    continue
                }
                // 3. Strings ("...", '...', `...`) including triple quotes
                if (c == '"' || c == '\'' || c == '`') {
                    val triple = (c == '"' || c == '\'') && i + 2 < n && code[i + 1] == c && code[i + 2] == c
                    val end = if (triple) {
                        val marker = if (c == '"') "\"\"\"" else "'''"
                        code.indexOf(marker, i + 3).let { if (it < 0) n else it + 3 }
                    } else {
                        var j = i + 1
                        while (j < n) {
                            val ch = code[j]
                            if (ch == '\\' && c != '`') {
                                j += 2
                                continue
                            }
                            if (ch == c) {
                                j++
                                break
                            }
                            if (ch == '\n' && c != '`') break
                            j++
                        }
                        j.coerceAtMost(n)
                    }
                    // In JSON, keys before ':' get keyword/type ink to distinguish from string values.
                    val isJsonKey = isJson && c == '"' && run {
                        var k = end
                        while (k < n && (code[k] == ' ' || code[k] == '\t')) k++
                        k < n && code[k] == ':'
                    }
                    addStyle(
                        SpanStyle(color = if (isJsonKey) palette.type else palette.string),
                        i,
                        end
                    )
                    i = end
                    continue
                }
                // 4. Annotations / decorators (@Composable, @Override)
                if (c == '@' && i + 1 < n && (code[i + 1].isLetter() || code[i + 1] == '_')) {
                    var j = i + 2
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_' || code[j] == '.')) j++
                    addStyle(SpanStyle(color = palette.annotation), i, j)
                    i = j
                    continue
                }
                // 5. Markup tag names (<div, </span)
                if (isMarkup && c == '<' && i + 1 < n && (code[i + 1].isLetter() || code[i + 1] == '/')) {
                    val startTag = if (code[i + 1] == '/') i + 2 else i + 1
                    var j = startTag
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '-' || code[j] == ':')) j++
                    if (j > startTag) {
                        addStyle(SpanStyle(color = palette.keyword, fontWeight = FontWeight.Medium), startTag, j)
                        i = j
                        continue
                    }
                }
                // 6. Numbers (int, float, hex)
                if (c.isDigit() && (i == 0 || !code[i - 1].isLetterOrDigit() && code[i - 1] != '_')) {
                    var j = i + 1
                    if (c == '0' && j < n && (code[j] == 'x' || code[j] == 'X')) {
                        j++
                        while (j < n && (code[j].isDigit() || code[j] in 'a'..'f' || code[j] in 'A'..'F' || code[j] == '_')) j++
                    } else {
                        while (j < n && (code[j].isDigit() || code[j] == '.' || code[j] == '_')) j++
                        if (j < n && (code[j] == 'L' || code[j] == 'f' || code[j] == 'F' || code[j] == 'u' || code[j] == 'U')) j++
                    }
                    addStyle(SpanStyle(color = palette.number), i, j)
                    i = j
                    continue
                }
                // 7. Identifiers: keywords & PascalCase types
                if (c.isLetter() || c == '_') {
                    var j = i + 1
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                    val word = code.substring(i, j)
                    when {
                        word in COMMON_KEYWORDS -> addStyle(
                            SpanStyle(color = palette.keyword, fontWeight = FontWeight.Medium),
                            i,
                            j
                        )
                        word.length >= 2 && word[0].isUpperCase() && word.any { it.isLowerCase() } -> addStyle(
                            SpanStyle(color = palette.type),
                            i,
                            j
                        )
                    }
                    i = j
                    continue
                }
                i++
            }
        }
    }
}
