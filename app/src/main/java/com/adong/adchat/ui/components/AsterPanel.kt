package com.adong.adchat.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adong.adchat.ui.theme.*

/** A bounded editing surface. The destination action runs once the close animation settles. */
@Composable
internal fun AsterPanel(
    onDismiss: () -> Unit,
    consumeBack: () -> Boolean = { false },
    secure: Boolean = false,
    fullScreen: Boolean = false,
    content: @Composable (finish: (() -> Unit) -> Unit) -> Unit
) {
    val motion = LocalAsterMotionEnabled.current
    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
    val latestDismiss by rememberUpdatedState(onDismiss)
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun finish(action: () -> Unit) {
        if (afterClose != null) return
        afterClose = action
        visibility.targetState = false
    }
    fun requestBack() {
        if (afterClose == null && !consumeBack()) finish {}
    }
    LaunchedEffect(visibility.currentState, visibility.isIdle, afterClose) {
        val action = afterClose ?: return@LaunchedEffect
        if (!visibility.currentState && visibility.isIdle) {
            latestDismiss()
            action()
        }
    }

    Dialog(onDismissRequest = ::requestBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = if (secure) androidx.compose.ui.window.SecureFlagPolicy.SecureOn
                else androidx.compose.ui.window.SecureFlagPolicy.Inherit)) {
        if (!fullScreen) FrostWindow()
        Box(Modifier.fillMaxSize().then(if (fullScreen) Modifier else Modifier.statusBarsPadding().imePadding()), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.matchParentSize().clickable(
                indication = null, interactionSource = remember { MutableInteractionSource() },
                onClickLabel = "关闭面板", onClick = ::requestBack
            ))
            AnimatedVisibility(
                visibleState = visibility,
                enter = if (motion) fadeIn(AsterSpring.editorial()) +
                    slideInVertically(AsterSpring.spatial()) { it / 8 } else EnterTransition.None,
                exit = if (motion) fadeOut(AsterSpring.fadeOutSpec()) +
                    slideOutVertically(tween(150)) { it / 8 } else ExitTransition.None
            ) {
                val size = if (fullScreen) Modifier.fillMaxSize()
                    else Modifier.widthIn(max = 700.dp).heightIn(max = 860.dp).fillMaxSize()
                Surface(size.pageFold(this, 7f, vertical = true),
                    shape = if (fullScreen) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = if (fullScreen) Canvas else asterSheetColor(), contentColor = Ink, border = if (fullScreen) null else BorderStroke(1.dp, Hairline)) {
                    Box(if (fullScreen) Modifier else Modifier.navigationBarsPadding()) { content(::finish) }
                }
            }
        }
    }
}
