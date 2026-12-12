package com.adong.adchat.island

import android.graphics.RectF

/** Keyboard and TalkBack share the same bounds and minimum size as a finger selection.
 * Changing the rectangle never sends or confirms a screenshot. */
internal enum class CropAdjustment(val label: String, val isPreset: Boolean = false) {
    Center("选择中央区域", true),
    Top("选择上半屏", true),
    Bottom("选择下半屏", true),
    Left("向左移动"), Right("向右移动"), Up("向上移动"), Down("向下移动"),
    Narrower("减小宽度"), Wider("增加宽度"), Shorter("减小高度"), Taller("增加高度");

    val actionId get() = 0x7f0f0100 + ordinal

    fun applyTo(current: RectF, bounds: RectF, minimum: Float): RectF? {
        if (bounds.width() < minimum || bounds.height() < minimum || minimum <= 0f) return null
        if (isPreset || current.isEmpty) {
            val width = if (this == Center || !isPreset) (bounds.width() * 0.7f).coerceAtLeast(minimum) else bounds.width()
            val height = (bounds.height() * 0.5f).coerceAtLeast(minimum)
            val top = when (this) {
                Top -> bounds.top
                Bottom -> bounds.bottom - height
                else -> bounds.centerY() - height / 2
            }
            return RectF(bounds.centerX() - width / 2, top, bounds.centerX() + width / 2, top + height)
        }
        val width = (current.width() + when (this) {
            Narrower -> -minimum
            Wider -> minimum
            else -> 0f
        }).coerceIn(minimum, bounds.width())
        val height = (current.height() + when (this) {
            Shorter -> -minimum
            Taller -> minimum
            else -> 0f
        }).coerceIn(minimum, bounds.height())
        val dx = when (this) { Left -> -minimum; Right -> minimum; else -> 0f }
        val dy = when (this) { Up -> -minimum; Down -> minimum; else -> 0f }
        val left = (current.centerX() - width / 2 + dx).coerceIn(bounds.left, maxOf(bounds.left, bounds.right - width))
        val top = (current.centerY() - height / 2 + dy).coerceIn(bounds.top, maxOf(bounds.top, bounds.bottom - height))
        return RectF(left, top, left + width, top + height)
    }
}
