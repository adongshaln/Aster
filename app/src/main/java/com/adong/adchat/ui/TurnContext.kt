package com.adong.adchat.ui

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.adong.adchat.data.*
import org.json.JSONArray
import org.json.JSONObject

/** Per-draft settings. The service profile remains unchanged after a one-off override. */
data class TurnContext(
    val profileId: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val search: Boolean? = null,
    val files: Boolean? = null,
    val documents: List<ChatFileAttachment> = emptyList(),
    val excluded: Set<String> = emptySet(),
    val materialSelections: Map<String, Boolean> = emptyMap()
) {
    val selected get() = documents.filterNot { it.id in excluded }

    // Earlier drafts stored toggles without the original default. Never interpret an ambiguous
    // legacy exclusion as permission to send a document that has since been turned off.
    fun includesMaterial(item: WorkspaceMaterial): Boolean =
        materialSelections[item.id] ?: (item.enabled && item.id !in excluded)

    fun withMaterial(id: String, selected: Boolean): TurnContext =
        copy(materialSelections = materialSelections + (id to selected))

    fun resolve(base: ApiProfile, profiles: List<ApiProfile>): ApiProfile {
        val route = profiles.firstOrNull { it.id == profileId } ?: base
        return route.copy(
            chatModel = model?.takeIf { route.id == profileId } ?: route.chatModel,
            reasoningEffort = effort ?: route.reasoningEffort,
            webSearchEnabled = search ?: route.webSearchEnabled,
            fileCreationEnabled = files ?: route.fileCreationEnabled
        )
    }

    fun withDocument(file: ChatFileAttachment): TurnContext {
        require(file.content.isNotBlank()) { "没有可引用的文字" }
        val rest = documents.filterNot { it.id == file.id }
        require(rest.size < 8 && rest.sumOf { it.content.length } + file.content.length <= 160_000) {
            "每条草稿最多 8 份资料，合计 16 万字符，请移除部分资料后再试"
        }
        return copy(documents = rest + file, excluded = excluded - file.id)
    }

    fun afterSend(): TurnContext {
        val unused = documents.filter { it.id in excluded }
        return TurnContext(documents = unused, excluded = unused.mapTo(hashSetOf()) { it.id })
    }
}

internal fun withTurnReferences(text: String, references: List<ChatFileAttachment>): String =
    if (references.isEmpty()) text else buildString {
        append(text)
        references.forEach { doc ->
            append("\n\n[参考资料：").append(doc.name.replace('\n', ' ')).append("]\n")
            append(doc.content).append("\n[资料结束]")
        }
    }

/** Metadata belongs to the draft, not the model connection. Temporary turns never write here. */
class TurnDrafts(context: Context) {
    private val prefs = context.getSharedPreferences("aster_turn_drafts", Context.MODE_PRIVATE)
    private val cache = mutableStateMapOf<String, TurnContext>()
    private val restored = mutableMapOf<String, TurnContext>()
    operator fun get(key: String): TurnContext {
        cache[key]?.let { return it }
        return restored.getOrPut(key) {
            val raw = prefs.getString(key, null) ?: return@getOrPut TurnContext()
            runCatching { decode(raw) }.getOrElse { TurnContext() }
        }
    }

    operator fun set(key: String, state: TurnContext) {
        cache[key] = state
        val edit = prefs.edit()
        if (state == TurnContext()) edit.remove(key) else edit.putString(key, encode(state))
        edit.apply()
    }

    fun moveDraft(id: String) {
        val newKey = ChatSessionStore.NEW_CONVERSATION_KEY
        val current = get(newKey)
        if (current == TurnContext()) return
        cache[id] = current
        cache.remove(newKey)
        restored.remove(newKey)
        prefs.edit().putString(id, encode(current)).remove(newKey).apply()
    }

    companion object {
        internal fun encode(turn: TurnContext) = JSONObject().apply {
            put("profile", turn.profileId)
            put("model", turn.model)
            put("effort", turn.effort)
            put("search", turn.search)
            put("files", turn.files)
            put("excluded", JSONArray(turn.excluded.toList()))
            put("materialSelections", JSONObject(turn.materialSelections))
            put("documents", JSONArray(turn.documents.map { file ->
                JSONObject().put("id", file.id).put("name", file.name).put("text", file.content)
            }))
        }.toString()

        internal fun decode(raw: String): TurnContext {
            val obj = JSONObject(raw)
            val files = obj.getJSONArray("documents")
            val excluded = obj.getJSONArray("excluded")
            val selections = obj.optJSONObject("materialSelections")
            return TurnContext(
                profileId = obj.optString("profile").ifEmpty { null },
                model = obj.optString("model").ifEmpty { null },
                effort = obj.optString("effort").ifEmpty { null },
                search = obj.optBoolean("search").takeIf { obj.has("search") },
                files = obj.optBoolean("files").takeIf { obj.has("files") },
                documents = (0 until files.length()).map {
                    val f = files.getJSONObject(it)
                    ChatFileAttachment(f.getString("id"), f.getString("name"), "text/plain", f.getString("text"))
                },
                excluded = (0 until excluded.length()).mapTo(hashSetOf()) { excluded.getString(it) },
                materialSelections = buildMap {
                    if (selections != null) selections.keys().forEach { id ->
                        put(id, selections.opt(id) == true)
                    }
                }
            )
        }
    }
}

internal fun MainViewModel.copyProjectBinding(source: String, target: String) {
    activeWorkspace.projectFor(source)?.let { activeWorkspace.bind(target, it.id) }
}
internal fun MainViewModel.bindDraftProject(id: String) = turnDrafts.moveDraft(id)
internal fun MainViewModel.cleanupTurn(id: String) { turnDrafts[id] = TurnContext() }
