package com.adong.adchat.ui.components

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

internal fun sheetBodyNestedScrollBlocker(): NestedScrollConnection = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(0f, available.y)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(0f, available.y)
}

/**
 * Applies to the body below the sheet header. LazyColumn, verticalScroll and LazyRow handle
 * their own scrolling first. The nested scroll connection absorbs unused vertical deltas and
 * fling velocity before they reach ModalBottomSheet. The draggable catches vertical drags
 * on static content after touch slop, leaving horizontal gestures and control taps available.
 */
@Composable
internal fun Modifier.asterSheetBodyGestures(): Modifier =
    nestedScroll(remember { sheetBodyNestedScrollBlocker() })
        .draggable(state = rememberDraggableState {}, orientation = Orientation.Vertical)
