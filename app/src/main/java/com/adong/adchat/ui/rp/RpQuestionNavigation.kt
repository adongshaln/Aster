package com.adong.adchat.ui.rp

import com.adong.adchat.data.rp.RpMessage

internal fun rpNavigationAnchors(messages: List<RpMessage>): List<Int> =
    messages.mapIndexedNotNull { index, message ->
        index.takeIf { !message.hidden && (message.isUser || index == 0) }
    }
