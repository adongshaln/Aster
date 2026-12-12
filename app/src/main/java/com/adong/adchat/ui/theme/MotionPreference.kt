package com.adong.adchat.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.components.AsterSwitch

/** The app may further reduce system motion. It never turns disabled system animations back on. */
internal class MotionPreference(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("aster_motion", Context.MODE_PRIVATE))

    var enabled: Boolean
        get() = !prefs.getBoolean(REDUCE, false)
        set(value) { prefs.edit().putBoolean(REDUCE, !value).apply() }

    /** Keep the listener strongly reachable until the owner disposes it. */
    fun observe(onChanged: (Boolean) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == REDUCE) onChanged(enabled)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onChanged(enabled)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private companion object { const val REDUCE = "reduce_motion" }
}

@Composable
private fun rememberMotionPreference(): MotionPreference {
    val context = LocalContext.current.applicationContext
    return remember(context) { MotionPreference(context) }
}

/** App preference only. Combine with rememberAsterMotionEnabled() at the root. */
@Composable
fun rememberMotionPreferenceEnabled(): Boolean {
    val preference = rememberMotionPreference()
    var enabled by remember(preference) { mutableStateOf(preference.enabled) }
    DisposableEffect(preference) {
        val dispose = preference.observe { enabled = it }
        onDispose(dispose)
    }
    return enabled
}

@Composable
fun MotionPreferenceRow() {
    val preference = rememberMotionPreference()
    val reduced = !rememberMotionPreferenceEnabled()
    val change: (Boolean) -> Unit = { preference.enabled = !it }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = reduced, role = Role.Switch, onValueChange = change)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("减弱动态效果", style = MaterialTheme.typography.titleSmall, color = Ink)
            Text(
                when {
                    reduced -> "减少页面、按钮和星岛的动效。"
                    !LocalAsterMotionEnabled.current -> "系统已关闭动画。"
                    else -> "跟随系统动画设置。"
                },
                style = MaterialTheme.typography.bodySmall, color = MutedInk
            )
        }
        AsterSwitch(checked = reduced, onCheckedChange = change, modifier = Modifier.clearAndSetSemantics { })
    }
}
