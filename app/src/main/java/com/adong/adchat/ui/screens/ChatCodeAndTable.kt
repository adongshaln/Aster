package com.adong.adchat.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.markdown.CodeSyntaxHighlighter
import com.adong.adchat.ui.markdown.MarkdownTable
import com.adong.adchat.ui.markdown.MarkdownTableAlignment
import com.adong.adchat.ui.markdown.markdownTableToTsv
import com.adong.adchat.ui.markdown.stripNameMarks
import com.adong.adchat.ui.theme.*

@Composable
internal fun CodeBlock(language: String?, code: String, selectable: Boolean, showCursor: Boolean) {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    var softWrap by remember { mutableStateOf(false) }
    val totalLines = remember(code) { code.count { it == '\n' } + 1 }
    val collapsible = selectable && totalLines > 28
    var collapsed by remember(collapsible) { mutableStateOf(collapsible) }
    val displayedCode = remember(code, collapsed, showCursor) {
        when {
            collapsed -> code.lineSequence().take(20).joinToString("\n") + "\n…"
            showCursor -> "$code  ▍"
            else -> code
        }
    }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1800)
            copied = false
        }
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    Surface(
        color = SurfaceInset,
        contentColor = Ink,
        shape = AsterShape.content,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (collapsible) Modifier.animateContentSize(AsterSpring.motion(motionEnabled) { AsterSpring.spatial() })
                else Modifier
            )
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    buildString {
                        append(language?.uppercase() ?: "CODE")
                        if (totalLines > 4) append(" · $totalLines 行")
                    },
                    color = MutedInk,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                val wrapInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = rememberAsterClick({ softWrap = !softWrap }),
                    interactionSource = wrapInteraction,
                    color = Color.Transparent,
                    contentColor = if (softWrap) AccentInk else MutedInk,
                    shape = AsterShape.icon,
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .appleSpringPressable(pressedScale = 0.93f, enableHaptics = false, interactionSource = wrapInteraction)
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.WrapText, "自动换行", Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(if (softWrap) "已换行" else "换行", style = MaterialTheme.typography.labelSmall)
                    }
                }
                val copyInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = rememberAsterClick({
                        if (safeCopyText(context, "code", code)) {
                            copied = true
                        }
                    }),
                    interactionSource = copyInteraction,
                    color = Color.Transparent,
                    contentColor = if (copied) AccentInk else MutedInk,
                    shape = AsterShape.icon,
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .appleSpringPressable(pressedScale = 0.93f, enableHaptics = false, interactionSource = copyInteraction)
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (copied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                            "复制代码",
                            Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (copied) "已复制" else "复制",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            val darkTheme = LocalThemeDark.current
            val highlightedCode = remember(displayedCode, language, darkTheme) {
                CodeSyntaxHighlighter.highlight(displayedCode, language, darkTheme)
            }
            val contentBlock: @Composable () -> Unit = {
                Text(
                    highlightedCode,
                    color = Ink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    softWrap = softWrap,
                    modifier = Modifier
                        .then(if (softWrap) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()))
                        .padding(start = 14.dp, end = 14.dp, bottom = if (collapsible) 4.dp else 14.dp, top = 4.dp)
                )
            }
            if (selectable) SelectionContainer { contentBlock() } else contentBlock()
            if (collapsible) {
                val expandInteraction = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clickable(
                            interactionSource = expandInteraction,
                            indication = null,
                            onClick = rememberAsterClick({ collapsed = !collapsed })
                        )
                        .appleSpringPressable(pressedScale = 0.97f, enableHaptics = false, interactionSource = expandInteraction)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (collapsed) "展开全部 $totalLines 行代码" else "收起长代码",
                        color = AccentInk,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                    )
                }
            }
        }
    }
}

@Composable
internal fun MarkdownTableBlock(table: MarkdownTable, selectable: Boolean, error: Boolean, streaming: Boolean) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val naturalWidths = remember(table) { estimateTableColumnWidths(table) }
        val dividerWidth = (table.columnCount - 1).coerceAtLeast(0).dp
        val naturalTotal = naturalWidths.fold(dividerWidth) { total, width -> total + width }
        val widths = if (naturalTotal < maxWidth) {
            val extraPerColumn = (maxWidth - naturalTotal) / table.columnCount.coerceAtLeast(1)
            naturalWidths.map { it + extraPerColumn }
        } else {
            naturalWidths
        }
        val totalWidth = widths.fold(dividerWidth) { total, width -> total + width }
        val horizontallyScrollable = totalWidth > maxWidth

        Surface(
            color = Surface,
            contentColor = if (error) Danger else Ink,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(0.6.dp, if (error) Danger.copy(alpha = .24f) else Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (horizontallyScrollable) "左右滑动查看" else "${table.rows.size} 行 · ${table.columnCount} 列",
                        modifier = Modifier.weight(1f), color = MutedInk,
                        style = MaterialTheme.typography.labelSmall
                    )
                    var tableCopied by remember(table) { mutableStateOf(false) }
                    LaunchedEffect(tableCopied) {
                        if (tableCopied) {
                            kotlinx.coroutines.delay(1600)
                            tableCopied = false
                        }
                    }
                    if (horizontallyScrollable) {
                        Icon(
                            Icons.Rounded.SwapHoriz,
                            contentDescription = "左右滑动查看完整表格",
                            tint = AccentInk,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                    }
                    AsterIconButton(
                        icon = if (tableCopied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                        contentDescription = if (tableCopied) "已复制表格" else "复制表格",
                        tint = if (tableCopied) AccentInk else MutedInk,
                        onClick = {
                            if (safeCopyText(context, "Aster 表格", markdownTableToTsv(table))) {
                                tableCopied = true
                            }
                        }
                    )
                }
                HorizontalDivider(color = Hairline)
                Column(
                    Modifier.horizontalScroll(scrollState).width(totalWidth)
                ) {
                    MarkdownTableRow(
                        cells = table.header,
                        widths = widths,
                        alignments = table.alignments,
                        header = true,
                        striped = false,
                        selectable = selectable,
                        error = error
                    )
                    if (table.rows.isNotEmpty()) HorizontalDivider(color = Hairline)
                    table.rows.forEachIndexed { rowIndex, row ->
                        MarkdownTableRow(
                            cells = row,
                            widths = widths,
                            alignments = table.alignments,
                            header = false,
                            striped = rowIndex % 2 == 1,
                            selectable = selectable,
                            error = error,
                            streaming = streaming && rowIndex == table.rows.lastIndex
                        )
                        if (rowIndex != table.rows.lastIndex) HorizontalDivider(color = Hairline.copy(alpha = .78f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownTableRow(
    cells: List<String>,
    widths: List<Dp>,
    alignments: List<MarkdownTableAlignment>,
    header: Boolean,
    striped: Boolean,
    selectable: Boolean,
    error: Boolean,
    streaming: Boolean = false
) {
    val liveColumn = if (streaming) cells.indexOfLast { it.isNotBlank() } else -1
    Row(
        Modifier.background(
            when {
                header && error -> DangerSoft
                header -> AccentSoft.copy(alpha = .58f)
                striped -> SurfaceInset
                else -> Surface
            }
        ).height(IntrinsicSize.Min)
    ) {
        widths.indices.forEach { columnIndex ->
            val value = cells.getOrElse(columnIndex) { "" }
            val display = value.ifBlank { "—" }
            val textAlign = when (alignments.getOrElse(columnIndex) { MarkdownTableAlignment.Start }) {
                MarkdownTableAlignment.Start -> TextAlign.Start
                MarkdownTableAlignment.Center -> TextAlign.Center
                MarkdownTableAlignment.End -> TextAlign.End
            }
            Box(
                Modifier.width(widths[columnIndex])
                    .defaultMinSize(minHeight = if (header) 46.dp else 44.dp)
                    .padding(horizontal = 11.dp, vertical = if (header) 11.dp else 10.dp),
                contentAlignment = Alignment.Center
            ) {
                ReadableText(
                    text = inlineMarkdown(display, streaming = columnIndex == liveColumn),
                    modifier = Modifier.fillMaxWidth(),
                    color = when {
                        error -> Danger
                        value.isBlank() -> MutedInk.copy(alpha = .72f)
                        else -> Ink
                    },
                    style = if (header) {
                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp, textAlign = textAlign)
                    } else {
                        MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp, textAlign = textAlign)
                    },
                    selectable = selectable,
                    error = error
                )
            }
            if (columnIndex != widths.lastIndex) {
                VerticalDivider(Modifier.fillMaxHeight(), color = Hairline.copy(alpha = .9f))
            }
        }
    }
}

private fun estimateTableColumnWidths(table: MarkdownTable): List<Dp> = table.header.indices.map { columnIndex ->
    val longestUnits = sequence {
        yield(table.header.getOrElse(columnIndex) { "" })
        table.rows.forEach { yield(it.getOrElse(columnIndex) { "" }) }
    }.maxOfOrNull(::tableTextVisualUnits) ?: 0f
    (36f + longestUnits.coerceAtMost(30f) * 7.1f).coerceIn(104f, 244f).dp
}

private fun tableTextVisualUnits(value: String): Float {
    val plain = stripNameMarks(value)
        .replace(Regex("[*_~`]"), "")
        .lineSequence()
        .maxByOrNull { it.length }
        .orEmpty()
    var units = 0f
    plain.forEach { char ->
        units += when {
            char.code >= 0x2E80 -> 1.78f
            char.isUpperCase() -> 1.08f
            char.isWhitespace() -> .56f
            else -> .92f
        }
    }
    return units
}
