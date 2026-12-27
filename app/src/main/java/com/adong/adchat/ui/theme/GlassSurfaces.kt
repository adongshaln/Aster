package com.adong.adchat.ui.theme

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** Dialogs belong to a different render tree. Request compositor blur on that window only.
 * Devices with cross-window blur turned off keep a sufficiently dense surface.
 */
@Composable
internal fun asterSheetColor(): Color {
    val glass = LocalAsterGlass.current ?: return Canvas
    val wm = LocalView.current.context.getSystemService(WindowManager::class.java)
    val blurred = Build.VERSION.SDK_INT >= 31 && wm?.isCrossWindowBlurEnabled == true
    return if (blurred) glass.tint.copy(alpha = .63f + glass.frost.opacity * .38f) else glass.fallbackTint
}

@Composable
internal fun FrostWindow() {
    val glass = LocalAsterGlass.current ?: return
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    val radius = with(LocalDensity.current) { (14f + glass.frost.blur).dp.roundToPx() }
    DisposableEffect(window, radius) {
        val restore = if (Build.VERSION.SDK_INT >= 31) blurBehind(window, radius) else null
        onDispose { restore?.invoke() }
    }
    // The sheet has its own system bar appearance, independent of the activity.
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !glass.dark
            isAppearanceLightNavigationBars = !glass.dark
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    }
}

@RequiresApi(31)
private fun blurBehind(window: Window, radius: Int): () -> Unit {
    val flag = WindowManager.LayoutParams.FLAG_BLUR_BEHIND
    val wasSet = window.attributes.flags and flag != 0
    val original = window.attributes.blurBehindRadius
    window.attributes = window.attributes.apply { blurBehindRadius = radius }
    window.addFlags(flag)
    return {
        if (!wasSet) window.clearFlags(flag)
        window.attributes = window.attributes.apply { blurBehindRadius = original }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AsterSheetHandle(width: Dp = 32.dp) {
    FrostWindow()
    val tint = if (LocalAsterGlass.current != null) MutedInk.copy(alpha = .46f) else Hairline
    BottomSheetDefaults.DragHandle(width = width, height = 4.dp, color = tint)
}

/** Small controls may sit on another glass pane. Tint that surface instead of sampling it again. */
@Composable
internal fun Modifier.liquidControl(shape: Shape, primary: Boolean = false): Modifier {
    val glass = LocalAsterGlass.current ?: return this
    val edge = if (primary) Color.White.copy(alpha = .38f) else glass.stroke
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val shine = Brush.verticalGradient(listOf(
            Color.White.copy(alpha = if (primary) .19f else .075f),
            Color.Transparent, Color.Black.copy(alpha = if (primary) .09f else .03f)
        ))
        val stroke = Stroke(1.6.dp.toPx())
        val outline = Brush.linearGradient(
            0f to edge, .40f to edge.copy(alpha = .08f), .68f to edge.copy(alpha = .16f), 1f to edge,
            start = Offset.Zero, end = Offset(size.width * .80f, size.height)
        )
        onDrawWithContent {
            clipPath(path) {
                drawRect(shine)
                drawPath(path, outline, style = stroke)
            }
            drawContent()
        }
    }
}
