package com.adong.adchat.ui.rp

import com.adong.adchat.data.rp.RpMessage

internal fun rpNavigationAnchors(messages: List<RpMessage>): List<Int> =
    messages.mapIndexedNotNull { index, message ->
        index.takeIf { !message.hidden && (message.isUser || index == 0) }
    }

/** Avoid long animated traversals through media-heavy chapters. */
internal fun shouldAnimateRpJump(from: Int, to: Int, motionEnabled: Boolean): Boolean =
    motionEnabled && kotlin.math.abs(from - to) in 1..7
