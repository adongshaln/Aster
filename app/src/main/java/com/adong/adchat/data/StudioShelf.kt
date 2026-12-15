package com.adong.adchat.data

import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Never serialize a reference image, a URI, selected service or credential with the canvas. */
@Immutable
internal data class StudioDraft(
    val prompt: String = "",
    val size: String = "1024x1024",
    val style: String = "原始"
) {
    val ratio: String get() = when (size) {
        "1536x1024" -> "3:2"
        "1024x1536" -> "2:3"
        "1024x1024" -> "1:1"
        else -> size
    }

    internal fun encode() = JSONObject().put("prompt", prompt).put("style", style).put("size", size)

    companion object {
        fun read(item: JSONObject) = StudioDraft(item.getString("prompt"), item.getString("size"), item.getString("style"))
    }
}

internal class StudioShelf(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.applicationContext.getSharedPreferences("aster_studio_v1", Context.MODE_PRIVATE)
    private var saveJob: Job? = null
    private var dirty = false
    var draft by mutableStateOf(runCatching { StudioDraft.read(JSONObject(prefs.getString("drawing", "")!!)) }
        .getOrDefault(StudioDraft()))
        private set
    var saved by mutableStateOf(readSaved(context))
        private set

    fun reload(context: Context) { saved = readSaved(context) }

    fun update(next: StudioDraft) {
        if (draft == next) return
        draft = next
        dirty = true
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(350L)
            flush()
        }
    }

    fun flush() {
        if (!dirty) return
        prefs.edit().putString("drawing", draft.encode().toString()).apply()
        dirty = false
    }

    fun save(): Boolean {
        if (draft.prompt.isBlank() || draft in saved || saved.size >= 24 || draft.prompt.length > 16_000) return false
        persist(listOf(draft) + saved)
        return true
    }

    fun remove(item: StudioDraft) = persist(saved - item)

    private fun persist(items: List<StudioDraft>) {
        prefs.edit().putString("recipes", encoded(items)).apply()
        saved = items
    }

    companion object {
        fun readSaved(context: Context): List<StudioDraft> = runCatching {
            val prefs = context.getSharedPreferences("aster_studio_v1", Context.MODE_PRIVATE)
            val array = JSONArray(prefs.getString("recipes", "[]"))
            List(array.length()) { StudioDraft.read(array.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        private fun encoded(items: List<StudioDraft>) = JSONArray(items.map { it.encode() }).toString()

        fun replaceSaved(context: Context, items: List<StudioDraft>) {
            require(items.size <= 24)
            val preferences = context.getSharedPreferences("aster_studio_v1", Context.MODE_PRIVATE)
            check(preferences.edit().putString("recipes", encoded(items)).commit())
        }
    }
}
