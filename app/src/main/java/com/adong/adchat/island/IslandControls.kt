package com.adong.adchat.island

import android.content.Context
import android.os.Build
import android.view.View
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/** Only focusable overlay windows can own Back. Non-focusable ring touches never intercept it. */
internal fun View.registerOverlayBack(onBack: () -> Unit): (() -> Unit)? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val dispatcher = findOnBackInvokedDispatcher() ?: return null
    val callback = OnBackInvokedCallback { onBack() }
    dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
    return { dispatcher.unregisterOnBackInvokedCallback(callback) }
}

/** Let Android dispatch clicks, accessibility and focus. Only animate the native pressed state. */
internal fun islandActionLabel(context: Context, pressedScale: Float, motion: () -> Boolean): TextView =
    object : TextView(context) {
        override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
        override fun setPressed(pressed: Boolean) {
            val changed = isPressed != pressed
            super.setPressed(pressed)
            if (!changed || !isAttachedToWindow) return
            animate().cancel()
            if (!motion()) {
                scaleX = 1f
                scaleY = 1f
                return
            }
            val end = if (pressed) pressedScale else 1f
            animate().scaleX(end).scaleY(end).setDuration(IslandSpring.BUTTON_MS)
                .setInterpolator { IslandSpring.progress(it) }.start()
        }

        override fun onDetachedFromWindow() {
            animate().cancel()
            scaleX = 1f
            scaleY = 1f
            super.onDetachedFromWindow()
        }
    }
