package com.adong.adchat.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize

/** Size of this Activity or dialog window, including when a tablet is resized or split. */
@Composable
internal fun asterWindowSize(): DpSize {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) {
        DpSize(size.width.coerceAtLeast(1).toDp(), size.height.coerceAtLeast(1).toDp())
    }
}
