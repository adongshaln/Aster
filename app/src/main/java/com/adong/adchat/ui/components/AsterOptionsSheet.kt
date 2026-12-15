package com.adong.adchat.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.launch

private val LocalSheetFinish = compositionLocalOf<((() -> Unit) -> Unit)?> { null }

/** Run a destination change after the sheet has left, including during a gesture. */
@Composable
internal fun rememberSheetAction(action: () -> Unit): () -> Unit {
    val finish = LocalSheetFinish.current
    val latest by rememberUpdatedState(action)
    // A task or search result may move to another index while the sheet is sliding away.
    // Keep the action for the item that was under the user's finger.
    return remember(finish) { { if (finish == null) latest() else finish(latest) } }
}

/** A single scrollable options surface for compact screens, large fonts and keyboards. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AsterOptionsSheet(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    headerIcon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var dismissing by remember { mutableStateOf(false) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val motion = LocalAsterMotionEnabled.current
    val finish: (() -> Unit) -> Unit = remember(sheetState, motion) {
        { action ->
            if (!dismissing) {
                dismissing = true
                scope.launch {
                    if (motion) runCatching { sheetState.hide() }
                    action()
                }
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = {
            if (!dismissing) {
                dismissing = true
                latestOnDismiss()
            }
        },
        sheetState = sheetState,
        // The sheet's own surface follows the slide offset. An outer background stays at the top.
        containerColor = LocalAsterGlass.current?.fallbackTint ?: Canvas,
        shape = AsterShape.sheet,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 32.dp, height = 4.dp, color = Hairline) }
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            AsterSheetHeader(title, subtitle, headerIcon) { finish { latestOnDismiss() } }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .asterSheetBodyGestures()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompositionLocalProvider(LocalSheetFinish provides finish) { content() }
        }
    }
}
