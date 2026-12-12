package com.adong.adchat.ui.clawd

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

internal enum class ClawdMode(val label: String, val showComposer: Boolean, val showGreeting: Boolean) {
    Normal("正常", true, true),
    Quiet("安静", false, true),
    Hidden("隐藏", false, false)
}

internal class ClawdModeStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("clawd_display", Context.MODE_PRIVATE)
    )

    fun load(): ClawdMode {
        val stored = preferences.getString(KEY_MODE, null)
        return ClawdMode.entries.firstOrNull { it.name == stored } ?: ClawdMode.Normal
    }

    fun save(mode: ClawdMode) {
        preferences.edit().putString(KEY_MODE, mode.name).apply()
    }

    fun observe(onChanged: (ClawdMode) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KEY_MODE) onChanged(load())
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onChanged(load())
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private companion object { const val KEY_MODE = "mode" }
}

@Composable
internal fun rememberClawdMode(): ClawdMode {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { ClawdModeStore(context) }
    var mode by remember(store) { mutableStateOf(store.load()) }
    DisposableEffect(store) {
        val unsubscribe = store.observe { mode = it }
        onDispose(unsubscribe)
    }
    return mode
}
