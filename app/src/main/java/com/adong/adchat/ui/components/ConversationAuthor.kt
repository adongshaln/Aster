package com.adong.adchat.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.*

@Composable
fun ConversationAuthor(error: Boolean = false, name: String = "Aster", badge: String? = null) {
    Row(
        modifier = Modifier.padding(bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = if (error) Danger.copy(alpha = 0.14f) else AccentSoft.copy(alpha = 0.88f),
            shape = CircleShape,
            border = BorderStroke(0.8.dp, if (error) Danger.copy(alpha = 0.3f) else Accent.copy(alpha = 0.22f))
        ) {
            AsterMark(
                modifier = Modifier
                    .padding(4.dp)
                    .size(13.5.dp),
                tint = if (error) Danger else Accent
            )
        }
        Text(
            text = name,
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = if (error) Danger else Ink.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
        if (badge != null) Text(
            text = badge,
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MutedInk
        )
    }
}
