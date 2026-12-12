package com.adong.adchat.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.adong.adchat.ui.theme.Hairline
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.components.AsterPillButton
import com.adong.adchat.ui.components.AsterTextField
import com.adong.adchat.ui.theme.MutedInk

@Composable
internal fun LibrarySearch(
    query: String,
    onQuery: (String) -> Unit,
    hint: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AsterTextField(
            query, onQuery, Modifier.fillMaxWidth(), placeholder = hint,
            showClearButton = true, clearContentDescription = "清空搜索",
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = MutedInk, modifier = Modifier.size(19.dp)) }
        )
        if (options.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { index, label ->
                    AsterPillButton(label, { onSelect(index) }, compact = true, selected = selected == index)
                }
            }
        }
    }
}

/** Split from actual available space, including split-screen and floating windows. */
internal fun toolPaneWidth(width: Dp): Dp? =
    if (width < 780.dp) null else (width * 0.44f).coerceIn(352.dp, 508.dp)

/** One scroll on a phone. On tablets keep the editor and its action in reach while browsing results. */
@Composable
internal fun ToolPanes(
    paneWidth: Dp?,
    editorState: LazyListState,
    resultState: LazyListState,
    editor: LazyListScope.() -> Unit,
    results: LazyListScope.() -> Unit,
    action: @Composable () -> Unit = {}
) {
    val insets = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp)
    val spacing = Arrangement.spacedBy(14.dp)
    Row(Modifier.fillMaxSize()) {
        Column(if (paneWidth != null) Modifier.width(paneWidth) else Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("tool-editor"),
                state = editorState, contentPadding = insets, verticalArrangement = spacing
            ) {
                editor()
                if (paneWidth == null) results()
            }
            action()
        }
        if (paneWidth != null) {
            VerticalDivider(color = Hairline)
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight().testTag("tool-results"),
                state = resultState, contentPadding = insets, verticalArrangement = spacing,
                content = results
            )
        }
    }
}
