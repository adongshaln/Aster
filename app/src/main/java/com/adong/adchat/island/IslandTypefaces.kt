package com.adong.adchat.island

import android.content.Context
import android.graphics.Typeface

/**
 * Editorial serif & clean sans-serif typefaces for Star Island overlays, matching Aster's
 * reading-serif + UI-sans typography hierarchy.
 */
internal object IslandTypefaces {
    val regular: Typeface = Typeface.create("serif", Typeface.NORMAL)
    val bold: Typeface = Typeface.create("serif", Typeface.BOLD)
    val uiRegular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val uiMedium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val uiBold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    @Suppress("UNUSED_PARAMETER")
    fun title(context: Context): Typeface = bold
}
