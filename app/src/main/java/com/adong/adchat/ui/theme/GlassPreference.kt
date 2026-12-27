package com.adong.adchat.ui.theme

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

internal val LocalFrostPreference = staticCompositionLocalOf<FrostPreference?> { null }

@Stable
internal class FrostPreference(context: Context) {
    private val preferences = context.getSharedPreferences("aster_glass", Context.MODE_PRIVATE)
    var value by mutableStateOf(
        preferences.getString("frost", null)?.let { name -> GlassFrost.entries.firstOrNull { it.name == name } }
            ?: GlassFrost.Balanced
    )
        private set

    fun select(newValue: GlassFrost) {
        if (value == newValue) return
        value = newValue
        preferences.edit().putString("frost", newValue.name).apply()
    }
}

@Composable
internal fun rememberFrostPreference(): FrostPreference {
    val context = LocalContext.current.applicationContext
    return remember(context) { FrostPreference(context) }
}
