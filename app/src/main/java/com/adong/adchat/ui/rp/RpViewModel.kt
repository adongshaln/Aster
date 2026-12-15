package com.adong.adchat.ui.rp

import android.app.Application
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.hasValidBaseUrl
import com.adong.adchat.data.invalidExtraHeaderLines
import com.adong.adchat.ui.screens.missingCredential
import com.adong.adchat.data.ApiRepository
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.ChatPreflightException
import com.adong.adchat.data.ContextTokenEstimate
import com.adong.adchat.data.ModelContextPolicy
import com.adong.adchat.data.character.WorldBookEntry
import com.adong.adchat.data.rp.RpLorebook
import com.adong.adchat.data.rp.prompt.RpBudgetExceeded
import com.adong.adchat.data.rp.prompt.RpPromptStats
import com.adong.adchat.data.ChatUsageRecord
import com.adong.adchat.data.ChatUsageStore
import com.adong.adchat.data.TokenUsage
import com.adong.adchat.data.rp.RpMemoryState
import com.adong.adchat.data.ConfigStore
import com.adong.adchat.data.PromptInjectionRuntime
import com.adong.adchat.data.PromptInjectionStore
import com.adong.adchat.data.SkillRuntime
import com.adong.adchat.data.TavernPreset
import com.adong.adchat.data.TavernPresetStore
import com.adong.adchat.data.TavernPresetSummary
import com.adong.adchat.data.TavernRegexScript
import com.adong.adchat.data.contextLimits
import com.adong.adchat.data.usesAnthropicMessages
import com.adong.adchat.data.usesResponses
import com.adong.adchat.data.rp.RpAuthorsNote
import com.adong.adchat.data.rp.RpCardExtensions
import com.adong.adchat.data.rp.RpChatOps
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.data.rp.RpGenerationType
import com.adong.adchat.data.rp.RpHelperActions
import com.adong.adchat.data.rp.RpHelperMessage
import com.adong.adchat.data.rp.RpHelperMessageUpdate
import com.adong.adchat.data.rp.RpHelperScript
import com.adong.adchat.data.rp.RpMemory
import com.adong.adchat.data.rp.RpMemoryStore
import com.adong.adchat.data.rp.RpMessage
import com.adong.adchat.data.rp.RpOpenings
import com.adong.adchat.data.rp.RpPendingReply
import com.adong.adchat.data.rp.RpPersona
import com.adong.adchat.data.rp.RpPersonaContext
import com.adong.adchat.data.rp.RpPersonaStore
import com.adong.adchat.data.rp.RpPersonaLibrary
import com.adong.adchat.data.rp.RpReadingContext
import com.adong.adchat.data.rp.RpPromptRequest
import com.adong.adchat.data.rp.RpResolvedPersona
import com.adong.adchat.data.rp.RpSession
import com.adong.adchat.data.rp.RpSessionVariables
import com.adong.adchat.data.rp.RpStore
import com.adong.adchat.data.rp.RpSwipe
import com.adong.adchat.data.rp.RpSwipeResult
import com.adong.adchat.data.rp.RpVarScope
import com.adong.adchat.data.rp.helper.RpMvu
import com.adong.adchat.data.rp.helper.RpTavernHelper
import com.adong.adchat.data.rp.prompt.RpMacroContext
import com.adong.adchat.data.rp.prompt.RpMacros
import com.adong.adchat.data.rp.prompt.RpPromptEngine
import com.adong.adchat.data.rp.prompt.RpPromptOptions
import com.adong.adchat.data.rp.prompt.RpRegex
import com.adong.adchat.data.character.CharacterCardFile
import com.adong.adchat.data.summary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** A restored story or a deleted service must be rebound explicitly. A configured
 * local server may accept anonymous requests, and a session can override its model. */
internal fun RpSession.storyProfile(profiles: List<ApiProfile>): ApiProfile? {
    if (profileId.isBlank() || model.isBlank()) return null
    val profile = profiles.firstOrNull { it.id == profileId } ?: return null
    return profile.takeIf { it.acceptsStoryRequests() }
}

private fun ApiProfile.acceptsStoryRequests(): Boolean =
    hasValidBaseUrl() && !missingCredential && invalidExtraHeaderLines().isEmpty()

/**
 * RP session lifecycle + generation with SillyTavern semantics: swipes, continue, impersonate,
 * edit/hide/branch, personas, Author's Note, preset/world-info prompt assembly (RpPromptEngine),
 * ingest regex, native MVU before a reply is shown, and the tavern_helper host for card frontends.
 * Nothing runs at app startup; call [ensureLoaded] when entering the RP surface.
 */
class RpViewModel(application: Application) : AndroidViewModel(application) {
    private val cardDeskLazy = lazy { RpCardDesk(getApplication(), viewModelScope) }
    internal val cardDesk by cardDeskLazy
    private val storeLazy = lazy { RpStore(application) }
    private val store: RpStore by storeLazy

    internal val transferStore: RpStore get() = store

    internal fun acceptRestored(copies: List<RpSession>) {
        if (copies.isEmpty() || !loadStarted.get()) return
        val missing = copies.filter { it.id !in sessionsMirror.keys }
        sessions.addAll(0, missing)
        missing.forEach { sessionsMirror[it.id] = it }
        if (activeSessionId == null && sessions.isNotEmpty()) switchActiveSession(sessions.first().id)
    }
    private val memoryStore by lazy { RpMemoryStore(application) }
    private val usageStore by lazy { ChatUsageStore(application) }
    internal val saveFailed get() = store.saveFailed
    internal val legacyRetained get() = store.legacyRetained
    fun retrySave() = store.retrySave()
    fun flushPendingSaves() {
        if (cardDeskLazy.isInitialized()) cardDesk.flush()
        if (storeLazy.isInitialized()) viewModelScope.launch { store.flushAsync() }
    }

    private val configStore by lazy { ConfigStore(application) }
    private val api by lazy { ApiRepository(skillLoader = SkillRuntime.persistent(application)) }
    private val tavernPresetStore by lazy { TavernPresetStore(application) }
    private val injectionStore by lazy { PromptInjectionStore(application) }
    val personaStore by lazy { RpPersonaStore(application) }
    val lorebookStore by lazy { com.adong.adchat.data.rp.RpLorebookStore.shared(application) }
    private var lorebookListenerRegistered = false
    private val lorebookChangeListener: () -> Unit = {
        viewModelScope.launch { refreshLorebooksAsync() }
    }
    var lorebooks by mutableStateOf<List<com.adong.adchat.data.rp.RpLorebook>>(emptyList())
        private set
    var globalLorebookIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var lorebookRevision by mutableIntStateOf(0)
        private set

    val sessions = mutableStateListOf<RpSession>()
    var activeSessionId by mutableStateOf<String?>(null)
        private set
    val tavernPresets = mutableStateListOf<TavernPresetSummary>()
    var tavernRegexEnabled by mutableStateOf(true)
        private set
    /** Built-in Prompt Template (EJS) processing for prompts and rendering. */
    var templatesEnabled by mutableStateOf(true)
        private set
    private var personaLibrary by mutableStateOf(RpPersonaLibrary())
    val personas: List<RpPersona> get() = personaLibrary.personas
    internal val readingContext: RpReadingContext get() = RpReadingContext(personaLibrary, fallbackUserName)

    var generating by mutableStateOf(false)
        private set
    var generatingSessionId by mutableStateOf<String?>(null)
        private set
    var generationType by mutableStateOf(RpGenerationType.Normal)
        private set
    var streamingContent by mutableStateOf("")
        private set
    var streamingReasoning by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Composer draft owned here so /setinput and impersonate can fill it. */
    private val drafts = androidx.compose.runtime.mutableStateMapOf<String, String>()
    var draft: String
        get() = activeSessionId?.let { drafts[it] }.orEmpty()
        set(value) {
            val id = activeSessionId ?: return
            if (drafts[id] == value) return
            if (value.isEmpty()) drafts.remove(id) else drafts[id] = value
            store.saveDraft(id, value)
        }
    /** Bumped to move focus into the composer (edit & resend, impersonate). */
    var draftFocusRequest by mutableIntStateOf(0)
        private set

    fun loadDraftForEdit(text: String) {
        draft = text
        draftFocusRequest++
    }
    /** Activated world-info entry names of the last request (debug view). */
    var lastWorldEntries by mutableStateOf<List<String>>(emptyList())
        private set
    internal var lastContext by mutableStateOf<RpContextSummary?>(null)
        private set

    private var generationJob: Job? = null
    private val memoryJobs = mutableMapOf<String, Job>()
    private val helpers = mutableMapOf<String, RpTavernHelper>()
    /** Thread-safe mirror of [sessions] for Chromium JavaBridge & background threads (never read SnapshotStateList off-main). */
    private val sessionsMirror = ConcurrentHashMap<String, RpSession>()
    /** Read from the main thread, Chromium's bridge thread and Default; one store per session+card. */
    private val variableStores = ConcurrentHashMap<String, RpSessionVariables>()
    private var presetCache: Pair<String?, TavernPreset?>? = null
    private val loadStarted = AtomicBoolean(false)
    @Volatile private var regexMutated = false
    @Volatile private var templatesMutated = false
    @Volatile private var fallbackUserNameSnapshot = ""
    @Volatile private var activeSessionIdSnapshot: String? = null
    var memoryBusy by mutableStateOf(false)
        private set
    var memoryStatus by mutableStateOf("")
        private set

    val activeSession: RpSession?
        get() = sessions.firstOrNull { it.id == activeSessionId }

    internal val isStoreInitialized: Boolean get() = storeLazy.isInitialized()

    /** Idempotently loads persisted RP sessions, presets, personas and lorebooks off the main thread. */
    fun ensureLoaded() {
        if (!loadStarted.compareAndSet(false, true)) return
        viewModelScope.launch {
            val (savedRegex, savedTemplates) = withContext(Dispatchers.IO) {
                val prefs = getApplication<Application>().getSharedPreferences(PREFS, 0)
                prefs.getBoolean(KEY_REGEX, true) to prefs.getBoolean(KEY_TEMPLATES, true)
            }
            if (!regexMutated) tavernRegexEnabled = savedRegex
            if (!templatesMutated) templatesEnabled = savedTemplates
            val fallback = withContext(Dispatchers.IO) { configStore.load().userName }
            fallbackUserName = fallback
            fallbackUserNameSnapshot = fallback
            val loaded = store.load().map { session ->
                withContext(Dispatchers.IO) { personaStore.migrateLegacy(session, fallback) }.also { migrated ->
                    if (migrated !== session) store.save(migrated)
                }
            }
            val restoredDrafts = withContext(Dispatchers.IO) {
                loaded.associate { it.id to store.loadDraft(it.id) }
            }
            val missing = loaded.filter { stored -> sessions.none { it.id == stored.id } }
            missing.forEach { session ->
                restoredDrafts[session.id]?.takeIf(String::isNotEmpty)?.let { drafts[session.id] = it }
            }
            personaLibrary = withContext(Dispatchers.IO) { personaStore.library() }
            sessions.addAll(missing)
            missing.forEach { sessionsMirror.putIfAbsent(it.id, it) }
            if (activeSessionId == null) {
                val firstId = sessions.firstOrNull()?.id
                activeSessionId = firstId
                activeSessionIdSnapshot = firstId
            }
            refreshPresets()
            lorebookStore.addChangeListener(lorebookChangeListener)
            lorebookListenerRegistered = true
            refreshLorebooksAsync()
        }
    }

    private suspend fun refreshPresets() {
        val list = withContext(Dispatchers.IO) { runCatching { tavernPresetStore.list() }.getOrDefault(emptyList()) }
        tavernPresets.clear()
        tavernPresets.addAll(list.map { it.summary() })
        presetCache = null
    }

    fun availableProfiles(): List<ApiProfile> = configStore.load().profiles

    /** Resolves the active chat route so a new session inherits the user's current service/model. */
    fun defaultRoute(): Pair<ApiProfile?, String> {
        val config = configStore.load()
        val profile = config.profiles.firstOrNull { it.id == config.activeChatProfileId } ?: config.profiles.firstOrNull()
        return profile to profile?.chatModel.orEmpty()
    }

    /** Set when a new session should open its setup sheet (drawer "新建剧情"). */
    var setupRequest by mutableIntStateOf(0)
        private set

    /** Centralized cleanup whenever [activeSessionId] changes (select, create, branch, delete). */
    private fun switchActiveSession(nextId: String?) {
        val previousId = activeSessionId
        if (previousId != nextId) pendingJump = null
        if (previousId != null && previousId != nextId) {
            memoryJobs.remove(previousId)?.cancel()
        }
        activeSessionId = nextId
        activeSessionIdSnapshot = nextId
        error = null
        memoryBusy = nextId != null && memoryJobs[nextId]?.isActive == true
        memoryStatus = ""
        lastWorldEntries = emptyList()
        lastContext = null
    }

    fun consumeSetupRequest() { setupRequest = 0 }

    fun requestNewSession() {
        if (generating) return
        ensureLoaded()
        setupRequest++
    }

    fun startNewSession(config: RpConfig = RpConfig()) {
        if (generating) return
        ensureLoaded()
        val (profile, model) = defaultRoute()
        val ready = profile?.takeIf { model.isNotBlank() && it.acceptsStoryRequests() }
        createSession(config, ready?.id.orEmpty(), if (ready == null) "" else model)
    }

    internal var pendingJump by mutableStateOf<Pair<String, Long>?>(null)
        private set

    internal fun jumpTo(sessionId: String, messageId: Long): Boolean {
        val target = sessions.firstOrNull { it.id == sessionId } ?: return false
        if (target.messages.none { it.id == messageId }) return false
        if (sessionId != activeSessionId && !selectSession(sessionId)) return false
        pendingJump = sessionId to messageId
        return true
    }

    internal fun clearJump(target: Pair<String, Long>) {
        if (pendingJump == target) pendingJump = null
    }

    internal fun bookmark(messageId: Long) {
        if (generating) return
        val session = activeSession ?: return
        val index = session.indexOf(messageId)
        if (index < 0) return
        val messages = session.messages.toMutableList()
        messages[index] = messages[index].toggleBookmark()
        updateSession(session.copy(messages = messages))
    }

    fun selectSession(id: String): Boolean {
        ensureLoaded()
        if (generating) {
            error = "正在生成回复，请等待完成或先停止后再切换剧情"
            return false
        }
        if (activeSessionId != id) {
            switchActiveSession(id)
        } else {
            error = null
        }
        viewModelScope.launch {
            val fallback = withContext(Dispatchers.IO) { configStore.load().userName }
            fallbackUserName = fallback
            fallbackUserNameSnapshot = fallback
        }
        return true
    }

    fun createSession(config: RpConfig, profileId: String, model: String) {
        if (generating) return
        ensureLoaded()
        val now = System.currentTimeMillis()
        val session = RpSession(
            title = config.card.name.ifBlank { "新剧情" },
            createdAt = now,
            updatedAt = now,
            config = config,
            messages = listOfNotNull(RpOpenings.greetingMessage(config, model, now)),
            profileId = profileId,
            model = model
        )
        sessions.add(0, session)
        sessionsMirror[session.id] = session
        switchActiveSession(session.id)
        store.save(session)
        saveCardBook(session)
        seedInitialVariables(session)
    }

    fun deleteSession(id: String) {
        if (generating && (activeSessionId == id || generatingSessionId == id)) return
        ensureLoaded()
        memoryJobs.remove(id)?.cancel()
        memoryStore.clear(id)
        helpers.remove(id)?.close()
        variableStores.keys.filter { it.startsWith(id + "\u0000") }.forEach { variableStores.remove(it)?.deleteSession() }
        sessions.removeAll { it.id == id }
        sessionsMirror.remove(id)
        drafts.remove(id)
        store.delete(id)
        cardDesk.forgetSession(id)
        if (activeSessionId == id) switchActiveSession(sessions.firstOrNull()?.id)
    }

    internal suspend fun flushCardSession(): Boolean {
        store.flushAsync()
        return !store.saveFailed.value
    }

    fun updateActiveConfig(draft: RpConfig) {
        val session = activeSession ?: return
        // The setup sheet edits the card only; the preset is chosen in its own picker and may have
        // changed while the sheet was open, so the live value always wins.
        val config = draft.copy(presetId = session.config.presetId, userPersona = session.config.userPersona)
        val reconciled = RpOpenings.reconcile(session, config)
        val cardChanged = session.cardKey != reconciled.cardKey ||
            session.config.card.extensionsRaw != config.card.extensionsRaw
        updateSession(
            reconciled.copy(
                title = if (session.title.isBlank() || session.title == "新剧情" || session.title == session.config.card.name)
                    config.card.name.ifBlank { session.title } else session.title,
                // A different card must be re-approved before its scripts/regex run.
                cardRegexAllowed = if (cardChanged) null else reconciled.cardRegexAllowed,
                cardScriptsAllowed = if (cardChanged) null else reconciled.cardScriptsAllowed,
                updatedAt = System.currentTimeMillis()
            )
        )
        if (cardChanged) activeSession?.let { helpers[it.id]?.setScripts(helperScripts(it)) }
        activeSession?.let(::saveCardBook)
        if (reconciled.pristine) seedInitialVariables(activeSession ?: return)
    }

    /* ---------------- world books ---------------- */

    private suspend fun refreshLorebooksAsync() {
        val (books, globals) = withContext(Dispatchers.IO) {
            lorebookStore.list() to lorebookStore.globalIds()
        }
        lorebooks = books
        globalLorebookIds = globals
        lorebookRevision++
    }

    /** The card's embedded book is kept in the library as an optional book (ST "import card lorebook"). */
    private fun saveCardBook(session: RpSession) {
        val card = session.config.card
        if (card.worldBook.entries.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                lorebookStore.saveCardBook(session.cardKey, card.name, card.worldBook)
            }
            refreshLorebooksAsync()
        }
    }

    /** Imports a SillyTavern world book (native lorebook JSON, character_book, or a whole card). */
    suspend fun importLorebook(bytes: ByteArray, fileName: String, bindToChat: Boolean): String {
        ensureLoaded()
        val saved = withContext(Dispatchers.IO) {
            val parsed = com.adong.adchat.data.rp.RpLorebookStore.parseFile(bytes.toString(Charsets.UTF_8), fileName)
            lorebookStore.save(parsed)
        }
        withContext(Dispatchers.Main) {
            refreshLorebooksAsync()
            if (bindToChat) setChatLorebook(saved.id, true)
        }
        return saved.name
    }

    internal suspend fun createLorebook(sessionId: String, name: String, first: WorldBookEntry) {
        val saved = withContext(Dispatchers.IO) { lorebookStore.createBook(name, first) }
        refreshLorebooksAsync()
        if (sessionId == activeSessionId) setChatLorebook(saved.id, true)
    }

    internal suspend fun editLorebookEntry(book: RpLorebook, index: Int?, value: WorldBookEntry?) {
        withContext(Dispatchers.IO) {
            lorebookStore.editEntry(book.id, index, index?.let { book.book.entries[it] }, value)
        }
        refreshLorebooksAsync()
    }

    fun setGlobalLorebook(id: String, enabled: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { lorebookStore.setGlobal(id, enabled) }
            refreshLorebooksAsync()
        }
    }

    fun setChatLorebook(id: String, bound: Boolean) {
        val session = activeSession ?: return
        val ids = session.chatLorebookIds.toMutableList().apply { remove(id); if (bound) add(id) }
        updateSession(session.copy(chatLorebookIds = ids))
    }

    fun setCardBookEnabled(enabled: Boolean) {
        val session = activeSession ?: return
        updateSession(session.copy(cardBookEnabled = enabled))
    }

    fun deleteLorebook(id: String) {
        sessions.filter { id in it.chatLorebookIds }.forEach { updateSession(it.copy(chatLorebookIds = it.chatLorebookIds - id)) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { lorebookStore.delete(id) }
            refreshLorebooksAsync()
        }
    }

    fun renameLorebook(id: String, name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val book = lorebookStore.get(id) ?: return@withContext
                lorebookStore.save(book.copy(name = name.trim().ifBlank { book.name }))
            }
            refreshLorebooksAsync()
        }
    }

    /** Toggles one entry of a library book (ST entry "disable"). */
    fun setLorebookEntryEnabled(id: String, index: Int, enabled: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                lorebookStore.setEntriesEnabled(id) { i, entry -> if (i == index) enabled else entry.enabled }
            }
            refreshLorebooksAsync()
        }
    }

    /** Batch-enables or disables all entries of a library book in one atomic disk write. */
    fun setLorebookAllEntriesEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                lorebookStore.setEntriesEnabled(id) { _, _ -> enabled }
            }
            refreshLorebooksAsync()
        }
    }

    fun worldBookKey(session: RpSession): String =
        "$lorebookRevision:${session.cardBookEnabled}:${session.chatLorebookIds.joinToString(",")}:${session.personaId.orEmpty()}:${resolvedPersona(session)?.persona?.lorebook.orEmpty()}"

    private fun activeWorldBook(session: RpSession): com.adong.adchat.data.character.WorldBook =
        activeWorldBookForBridge(session)

    private fun activeWorldBookForBridge(session: RpSession): com.adong.adchat.data.character.WorldBook {
        val persona = resolvedPersonaForBridge(session).persona.lorebook
        return com.adong.adchat.data.rp.RpLorebookStore.merge(lorebookStore.activeBooks(session, persona))
    }

    /* ---------------- presets ---------------- */

    /* ---- preset editing (edits apply per preset, never to the file) ---- */

    var presetConfiguration by mutableStateOf<com.adong.adchat.data.TavernPresetConfiguration?>(null)
        private set
    var presetBusy by mutableStateOf(false)
        private set
    var presetError by mutableStateOf<String?>(null)
        private set

    /** Loads the editable configuration of the active session's preset (null when none selected). */
    fun openPresetEditor(): Boolean {
        val id = activeSession?.config?.presetId ?: return false
        presetError = null
        presetConfiguration = runCatching { tavernPresetStore.configuration(id) }.getOrNull()
        return presetConfiguration != null
    }

    fun closePresetEditor() { presetConfiguration = null }

    private fun mutatePreset(errorMessage: String, mutation: (String) -> Unit) {
        val id = presetConfiguration?.id ?: return
        if (presetBusy) return
        presetBusy = true
        presetError = null
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { mutation(id) }
                val updated = withContext(Dispatchers.IO) { tavernPresetStore.configuration(id) }
                presetConfiguration = updated
                refreshPresets()
            }.onFailure { presetError = it.message ?: errorMessage }
            presetBusy = false
        }
    }

    fun setPresetPromptEnabled(identifier: String, enabled: Boolean) =
        mutatePreset("更新提示词模块失败") { tavernPresetStore.setPromptEnabled(it, identifier, enabled) }

    fun setPresetPromptContent(identifier: String, content: String) =
        mutatePreset("保存提示词内容失败") { tavernPresetStore.setPromptContent(it, identifier, content) }

    fun setPresetRegexScriptEnabled(index: Int, enabled: Boolean) =
        mutatePreset("更新正则脚本失败") { tavernPresetStore.setRegexScriptEnabled(it, index, enabled) }

    fun resetPresetConfiguration() = mutatePreset("恢复预设默认失败") { tavernPresetStore.resetConfiguration(it) }

    fun setPreset(id: String?) {
        val session = activeSession ?: return
        updateSession(session.copy(config = session.config.copy(presetId = id)))
    }

    fun setSessionPinned(id: String, value: Boolean) { sessionById(id)?.let { updateSession(it.copy(pinned = value)) } }
    fun setSessionFavorite(id: String, value: Boolean) { sessionById(id)?.let { updateSession(it.copy(favorite = value)) } }
    fun setSessionArchived(id: String, value: Boolean) { sessionById(id)?.let { updateSession(it.copy(archived = value)) } }
    fun setSessionTags(id: String, tags: List<String>) { sessionById(id)?.let { updateSession(it.copy(tags = tags)) } }

    /** Drawer rows: RP save files presented in the chat conversation shape. */
    private val drawerRows by androidx.compose.runtime.derivedStateOf {
        val context = readingContext
        sessions.map { s ->
            com.adong.adchat.data.Conversation(
                id = s.id, title = s.title.ifBlank { s.config.card.name.ifBlank { "未命名剧情" } },
                messages = s.messages.takeLast(1).map { message ->
                    // The drawer shows 180 characters. Do not run the full card presenter
                    // or include private thought blocks when creating this short row.
                    val row = message.toChatMessage()
                    val prefix = row.content.take(1024)
                    val body = if (message.isUser || message.isError || '<' !in prefix && '＜' !in prefix) prefix
                        else com.adong.adchat.data.character.ThoughtParser.split(prefix, true).body
                    row.copy(content = if (message.isError) body else context.names(s).display(body))
                },
                createdAt = s.createdAt, updatedAt = s.updatedAt, profileId = s.profileId, model = s.model,
                pinned = s.pinned, archived = s.archived, favorite = s.favorite, tags = s.tags
            )
        }
    }
    fun drawerConversations(): List<com.adong.adchat.data.Conversation> = drawerRows

    fun renameSession(id: String, title: String) {
        val session = sessionById(id) ?: return
        updateSession(session.copy(title = title.trim().ifBlank { session.title }))
    }

    /** Imports a SillyTavern chat-completion preset and selects it for the active chat. */
    suspend fun importPreset(bytes: ByteArray, fileName: String): TavernPreset {
        ensureLoaded()
        val preset = withContext(Dispatchers.IO) {
            tavernPresetStore.importPreset(bytes.inputStream(), fileName)
        }
        refreshPresets()
        val imported = withContext(Dispatchers.IO) {
            tavernPresetStore.list().firstOrNull { it.id == preset.id } ?: preset
        }
        activeSession?.let { updateSession(it.copy(config = it.config.copy(presetId = imported.id))) }
        return imported
    }

    /** Resolves the session's selected Tavern preset (with user configuration applied). Cached. */
    fun presetFor(config: RpConfig): TavernPreset? {
        val id = config.presetId ?: return null
        presetCache?.let { (cachedId, preset) -> if (cachedId == id) return preset }
        val preset = runCatching { tavernPresetStore.list().firstOrNull { it.id == id } }.getOrNull()
        presetCache = id to preset
        return preset
    }

    fun setActiveProfileModel(profileId: String, model: String) {
        val session = activeSession ?: return
        updateSession(session.copy(profileId = profileId, model = model, updatedAt = System.currentTimeMillis()))
    }

    fun setInjectionEnabled(enabled: Boolean) {
        val session = activeSession ?: return
        updateSession(session.copy(injectionEnabled = enabled))
    }

    fun setMemoryEnabled(enabled: Boolean) {
        val session = activeSession ?: return
        updateSession(session.copy(memoryEnabled = enabled))
        if (enabled) maybeScheduleMemory(session.id) else {
            memoryJobs.remove(session.id)?.cancel()
            if (session.id == activeSessionId) {
                memoryBusy = false
                memoryStatus = ""
            }
        }
    }

    fun setAuthorsNote(note: RpAuthorsNote) {
        val session = activeSession ?: return
        updateSession(session.copy(authorsNote = note, updatedAt = System.currentTimeMillis()))
    }

    /** Records consent for the card's regex scripts and tavern_helper scripts. */
    fun setCardPermissions(regex: Boolean, scripts: Boolean) {
        val session = activeSession ?: return
        updateSession(session.copy(cardRegexAllowed = regex, cardScriptsAllowed = scripts))
        helpers[session.id]?.setScripts(helperScripts(activeSession ?: return))
    }

    fun memorySummaryFor(sessionId: String): String? = memoryStore.summary(sessionId)

    suspend fun memoryPreview(session: RpSession): RpMemoryState? = withContext(Dispatchers.Default) {
        memoryStore.state(session.id)?.takeIf { RpMemory.isValid(it, session.messages) }
    }

    fun reviseMemory(sessionId: String, original: RpMemoryState, value: String): Boolean {
        val session = activeSession ?: return false
        val text = value.trim()
        if (session.id != sessionId || !session.memoryEnabled || memoryBusy || generating ||
            text.length !in 1..3000 || memoryStore.state(sessionId) != original ||
            !RpMemory.isValid(original, session.messages)
        ) return false
        memoryStore.saveState(sessionId, original.copy(summary = text))
        memoryStatus = "已保存修改 · ${text.length} 字"
        return true
    }

    fun summarizeNow() {
        val session = activeSession ?: return
        if (!session.memoryEnabled || memoryBusy || generating) return
        memoryStatus = "暂无需要整理的新消息"
        maybeScheduleMemory(session.id)
    }

    fun clearMemory(sessionId: String) {
        memoryJobs.remove(sessionId)?.cancel()
        memoryStore.clear(sessionId)
        if (sessionId == activeSessionId) {
            memoryBusy = false
            memoryStatus = "剧情摘要已清空"
        }
    }

    fun updateTemplatesEnabled(enabled: Boolean) {
        templatesMutated = true
        templatesEnabled = enabled
        getApplication<Application>().getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_TEMPLATES, enabled).apply()
    }

    fun setRegexEnabled(enabled: Boolean) {
        regexMutated = true
        tavernRegexEnabled = enabled
        getApplication<Application>().getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_REGEX, enabled).apply()
    }

    /** Parses a Tavern character card (JSON/PNG/charx) into a config with the raw card, keeping the preset. */
    fun parseCard(bytes: ByteArray): RpConfig {
        val imported = CharacterCardFile.parseForEditing(bytes)
        val currentPresetId = activeSessionIdSnapshot?.let { sessionSnapshotById(it)?.config?.presetId }
        return RpConfig.fromImported(imported.copy(card = imported.rawCard), presetId = currentPresetId)
    }

    suspend fun parseCardAsync(bytes: ByteArray): RpConfig {
        ensureLoaded()
        return withContext(Dispatchers.Default) { parseCard(bytes) }
    }

    fun clearError() {
        error = null
    }

    fun reportError(message: String) {
        error = message
    }

    /* ---------------- personas ---------------- */

    /** Settings user name; read once (and on session switch) instead of decoding the config per call. */
    private var fallbackUserName by mutableStateOf("")

    private fun resolvedPersonaForBridge(session: RpSession): RpResolvedPersona =
        personaStore.resolve(session, fallbackUserNameSnapshot)

    private fun userNameForBridge(session: RpSession?): String =
        session?.let { resolvedPersonaForBridge(it).persona.name } ?: fallbackUserNameSnapshot.ifBlank { RpPersona.DEFAULT_NAME }

    fun resolvedPersona(session: RpSession? = activeSession): RpResolvedPersona? =
        session?.let { personaStore.resolve(it, fallbackUserName) }

    fun userName(): String = resolvedPersona()?.persona?.name ?: fallbackUserName.ifBlank { RpPersona.DEFAULT_NAME }

    /** Composition-safe {{user}} name: recomputed only when the session, persona or library changes. */
    val cachedUserName: String by androidx.compose.runtime.derivedStateOf {
        activeSession?.let { readingContext.names(it).user } ?: fallbackUserName.ifBlank { RpPersona.DEFAULT_NAME }
    }

    fun savePersona(persona: RpPersona, makeDefault: Boolean = false) {
        personaStore.upsert(persona)
        if (makeDefault || personaStore.library().defaultId == null) personaStore.setDefault(persona.id)
        personaLibrary = personaStore.library()
    }

    fun deletePersona(id: String) {
        personaStore.delete(id)
        personaLibrary = personaStore.library()
        sessions.filter { it.personaId == id }.forEach { updateSession(it.copy(personaId = null)) }
    }

    fun setDefaultPersona(id: String) {
        personaStore.setDefault(id)
        personaLibrary = personaStore.library()
    }

    /** Locks a persona to the active chat (null = follow card connection / default). */
    fun lockPersona(id: String?) {
        val session = activeSession ?: return
        updateSession(session.copy(personaId = id))
    }

    fun connectPersonaToCard(id: String, connected: Boolean) {
        val session = activeSession ?: return
        personaStore.connect(id, session.cardKey, connected)
        personaLibrary = personaStore.library()
    }

    /* ---------------- chat actions ---------------- */

    /** Returns false when nothing was sent (keep the draft). */
    fun sendMessage(text: String): Boolean {
        val trimmed = text.trim()
        if (generating) return false
        val session = activeSession ?: return false
        val route = route(session) ?: return false
        if (trimmed.isEmpty()) {
            // ST: an empty send continues the story from the current chat.
            if (session.messages.isNotEmpty()) launchGeneration(withRoute(session, route), RpGenerationType.Normal)
            return true
        }
        val stored = RpRegex.ingest(trimmed, "user", regexScripts(session), macroContext(session))
        val base = RpChatOps.removeTrailingError(session) ?: session
        val withUser = withRoute(RpChatOps.append(base, "user", stored, name = userName()), route).copy(tainted = true)
        updateSession(withUser)
        helpers[withUser.id]?.emitEvent("message_sent", withUser.messages.lastIndex)
        launchGeneration(withUser, RpGenerationType.Normal, RpPendingInput(session, text))
        return true
    }

    /** Resumes after a failure or a stopped generation that left the chat ending on the user. */
    fun resumeGeneration() {
        if (generating) return
        val session = activeSession ?: return
        val base = RpChatOps.removeTrailingError(session) ?: session
        val route = route(base) ?: return
        updateSession(base)
        launchGeneration(withRoute(base, route), RpGenerationType.Normal)
    }

    /** ST swipe: left cycles, right past the end generates a new alternative. */
    /** Horizontal drags and the chooser are navigation only. They must never start a request. */
    fun chooseSwipe(id: Long, index: Int) {
        if (generating) return
        val current = activeSession ?: return
        if (!RpChatOps.swipeable(current, id)) return
        val selected = RpChatOps.selectSwipe(current, id, index) ?: return
        applySwipe(current, selected)
    }

    private fun applySwipe(previous: RpSession, selected: RpSession) {
        val greeting = selected.messages.size == 1
        updateSession(if (greeting) selected.copy(tainted = previous.tainted) else selected)
        helpers[previous.id]?.let {
            it.emitEvent("message_swiped", selected.messages.lastIndex)
            if (greeting) it.emitEvent("character_first_message_selected", selected.messages.first().currentIndex)
        }
        if (greeting) seedInitialVariables(activeSession ?: return)
    }

    fun swipe(direction: Int) {
        if (generating) return
        val session = activeSession ?: return
        when (val result = RpChatOps.swipe(session, direction)) {
            is RpSwipeResult.Moved -> applySwipe(session, result.session)
            RpSwipeResult.NeedsGeneration -> {
                val route = route(session) ?: return
                launchGeneration(withRoute(session, route), RpGenerationType.Swipe)
            }
            RpSwipeResult.None -> Unit
        }
    }

    /** Regenerate keeps the old reply as a swipe (ST "regenerate" on the last message = new swipe). */
    fun regenerateLast() {
        if (generating) return
        val session = activeSession ?: return
        val last = session.messages.lastOrNull() ?: return
        if (last.isError || last.isUser) return resumeGeneration()
        val route = route(session) ?: return
        launchGeneration(withRoute(session, route), RpGenerationType.Swipe)
    }

    fun retryLast() = resumeGeneration()

    fun continueLast() {
        if (generating) return
        val session = activeSession ?: return
        val last = session.messages.lastOrNull() ?: return
        if (last.isUser || last.isError) return resumeGeneration()
        val route = route(session) ?: return
        launchGeneration(withRoute(session, route), RpGenerationType.Continue)
    }

    fun impersonate() {
        if (generating) return
        val session = activeSession ?: return
        val route = route(session) ?: return
        launchGeneration(withRoute(session, route), RpGenerationType.Impersonate)
    }

    fun deleteSwipe() {
        if (generating) return
        val session = activeSession ?: return
        val last = session.messages.lastOrNull() ?: return
        val deleted = last.currentIndex
        val updated = RpChatOps.deleteSwipe(session, last.id) ?: return
        variables(session).onSwipeDeleted(last.id, deleted)
        updateSession(updated)
        helpers[session.id]?.emitEvent("message_swipe_deleted", session.messages.lastIndex)
    }

    fun editMessage(id: Long, text: String): Boolean {
        if (generating || text.isBlank()) return false
        val session = activeSession ?: return false
        val message = session.messages.firstOrNull { it.id == id } ?: return false
        val stored = RpRegex.ingest(text, message.role, regexScripts(session), macroContext(session), isEdit = true)
        val updated = RpChatOps.edit(session, id, stored) ?: return false
        updateSession(updated)
        helpers[session.id]?.let { it.emitEvent("message_edited", session.indexOf(id)); it.touch(id) }
        return true
    }

    fun setHidden(id: Long, hidden: Boolean) {
        val session = activeSession ?: return
        RpChatOps.setHidden(session, listOf(id), hidden)?.let(::updateSession)
    }

    fun deleteMessage(id: Long) {
        if (generating) return
        val session = activeSession ?: return
        val index = session.indexOf(id)
        val (updated, removed) = RpChatOps.delete(session, id) ?: return
        variables(session).dropFloors(removed)
        updateSession(updated)
        helpers[session.id]?.emitEvent("message_deleted", index)
    }

    /** Removes the given message and everything after it (edit & resend). */
    fun truncateFromMessage(id: Long) {
        if (generating) return
        val session = activeSession ?: return
        val index = session.indexOf(id)
        val (updated, removed) = RpChatOps.truncateFrom(session, id) ?: return
        variables(session).dropFloors(removed)
        updateSession(updated)
        helpers[session.id]?.emitEvent("message_deleted", index)
    }

    /** Copies the chat up to [id] into a new session and switches to it. */
    fun branchFrom(id: Long) {
        if (generating) return
        val session = activeSession ?: return
        val branch = RpChatOps.branch(session, id) ?: return
        variables(session).copyTo(variables(branch), branch.messages.map { it.id })
        sessions.add(0, branch)
        sessionsMirror[branch.id] = branch
        store.save(branch)
        switchActiveSession(branch.id)
    }

    fun stopGeneration() {
        generationJob?.cancel()
    }

    /* ---------------- helper host ---------------- */

    /** Card frontends may run scripts only after the user allowed them for this session. */
    fun scriptsAllowed(session: RpSession): Boolean = session.cardScriptsAllowed == true

    fun helperScripts(session: RpSession): List<RpHelperScript> =
        if (!scriptsAllowed(session)) emptyList()
        else RpCardExtensions.helperScripts(session.config.card, null)

    /** Needs consent: the card ships regex scripts or tavern_helper scripts and the user was not asked. */
    fun needsCardConsent(session: RpSession): Boolean {
        val card = session.config.card
        val hasRegex = RpCardExtensions.scripts(card).isNotEmpty()
        val hasScripts = RpCardExtensions.helperScripts(card, null).any { it.content.isNotBlank() }
        return (hasRegex && session.cardRegexAllowed == null) || (hasScripts && session.cardScriptsAllowed == null)
    }

    fun helperFor(session: RpSession): RpTavernHelper = helpers.getOrPut(session.id) {
        sessionsMirror.putIfAbsent(session.id, session)
        RpTavernHelper(
            sessionId = session.id,
            variables = object : com.adong.adchat.data.rp.RpVariableStore {
                override fun table(scope: RpVarScope, messageId: Long?, swipeId: Int, scriptId: String?) =
                    variables(sessionSnapshotById(session.id) ?: session).table(scope, messageId, swipeId, scriptId)
                override fun replace(scope: RpVarScope, table: JSONObject, messageId: Long?, swipeId: Int, scriptId: String?) =
                    variables(sessionSnapshotById(session.id) ?: session).replace(scope, table, messageId, swipeId, scriptId)
            },
            actions = HelperActions(session.id),
            scope = viewModelScope,
            macros = { text -> sessionSnapshotById(session.id)?.let { RpMacros.expand(text, macroContextForBridge(it)) } ?: text },
            card = { JSONObject(sessionSnapshotById(session.id)?.config?.card?.toJson() ?: "{}") },
            worldEntries = {
                JSONArray(sessionSnapshotById(session.id)?.let(::activeWorldBookForBridge)?.entries.orEmpty().map { it.toJson() })
            },
            storage = object : RpTavernHelper.Storage {
                override fun read() = variables(sessionSnapshotById(session.id) ?: session).storage()
                override fun write(values: JSONObject) = variables(sessionSnapshotById(session.id) ?: session).replaceStorage(values)
            }
        ).also { it.setScripts(helperScripts(session)) }
    }

    /** Display-side regex scripts (preset + consented card scripts). */
    fun regexScripts(session: RpSession): List<TavernRegexScript> =
        if (!tavernRegexEnabled) emptyList()
        else RpRegex.scripts(presetFor(session.config), session.config.card, session.cardRegexAllowed == true)

    fun macroContext(session: RpSession, persona: RpPersonaContext? = null): RpMacroContext {
        val card = session.config.card
        val p = persona ?: resolvedPersona(session)?.toContext() ?: RpPersonaContext(name = RpPersona.DEFAULT_NAME)
        return buildMacroContext(session, p)
    }

    private fun macroContextForBridge(session: RpSession, persona: RpPersonaContext? = null): RpMacroContext {
        val p = persona ?: resolvedPersonaForBridge(session).toContext()
        return buildMacroContext(session, p)
    }

    private fun buildMacroContext(session: RpSession, persona: RpPersonaContext): RpMacroContext {
        val card = session.config.card
        val store = variables(session)
        return RpMacroContext(
            user = persona.name, char = card.macroName, persona = persona.description,
            description = card.description, personality = card.personality, scenario = card.scenario,
            mesExamples = card.mesExample, charPrompt = card.systemPrompt, charJailbreak = card.postHistory,
            charDepthPrompt = card.depthPrompt?.prompt.orEmpty(), creatorNotes = card.creatorNotes,
            charVersion = card.characterVersion, messages = session.promptMessages(), model = session.model,
            variables = store, chatId = session.id,
            messageVariables = { latestFloorVariables(session) }
        )
    }

    private fun latestFloorVariables(session: RpSession): JSONObject? {
        val store = variables(session)
        val (id, swipe) = store.latestFloor(sessionSnapshotById(session.id)?.messages ?: session.messages) { it.length() > 0 } ?: return null
        return store.table(RpVarScope.Message, id, swipe)
    }

    private fun variables(session: RpSession): RpSessionVariables {
        val current = sessionSnapshotById(session.id) ?: session
        val key = current.id + "\u0000" + current.cardKey
        return variableStores.computeIfAbsent(key) {
            // A card change re-keys the Character scope; drop the previous store of this session.
            variableStores.keys.removeIf { it.startsWith(current.id + "\u0000") && it != key }
            RpSessionVariables(getApplication(), current.id, current.cardKey).also {
                it.migrateLegacy(RpSessionVariables.legacyFile(getApplication(), current.id), current.messages)
            }
        }
    }

    private fun sessionById(id: String): RpSession? = sessions.firstOrNull { it.id == id }

    private fun sessionSnapshotById(id: String): RpSession? = sessionsMirror[id]

    private inner class HelperActions(private val sessionId: String) : RpHelperActions {
        private fun session() = sessionById(sessionId)
        private fun snapshot() = sessionSnapshotById(sessionId)

        override fun messages(): List<RpHelperMessage> = snapshot()?.messages.orEmpty().mapIndexed { index, m ->
            RpHelperMessage(index, m.id, m.role, m.name, m.content, m.safeSwipes.map { it.content }, m.currentIndex, m.hidden)
        }

        override fun setMessages(updates: List<RpHelperMessageUpdate>) {
            if (generating) return
            var current = session() ?: return
            updates.forEach { update ->
                val message = current.messages.getOrNull(update.index) ?: return@forEach
                update.swipeId?.let { swipe ->
                    if (message.swipeCount > swipe) RpChatOps.selectSwipe(current, message.id, swipe)?.let { current = it }
                }
                update.content?.let { text -> RpChatOps.edit(current, message.id, text)?.let { current = it } }
                update.hidden?.let { hidden -> RpChatOps.setHidden(current, listOf(message.id), hidden)?.let { current = it } }
            }
            updateSession(current)
            updates.forEach { helpers[sessionId]?.emitEvent("message_updated", it.index) }
        }

        override fun createMessages(items: List<Pair<String, String>>, insertBefore: Int?) {
            if (generating) return
            val current = session() ?: return
            val created = items.map { (role, text) ->
                RpMessage(role = role.ifBlank { "assistant" }, name = if (role == "user") userName() else current.config.card.macroName,
                    swipes = listOf(RpSwipe(text)))
            }
            updateSession(RpChatOps.insert(current, created, insertBefore).copy(tainted = true))
        }

        override fun deleteMessages(indices: List<Int>) {
            if (generating) return
            val current = session() ?: return
            val ids = indices.mapNotNull { current.messages.getOrNull(it)?.id }
            val (updated, removed) = RpChatOps.deleteMany(current, ids) ?: return
            variables(current).dropFloors(removed)
            updateSession(updated)
        }

        override fun sendUser(text: String) {
            if (generating) return
            val current = session() ?: return
            if (text.isBlank()) return
            updateSession(RpChatOps.append(current, "user", text, name = userName()).copy(tainted = true))
            helpers[sessionId]?.emitEvent("message_sent", (session()?.messages?.lastIndex ?: 0))
        }

        override fun sendAs(role: String, name: String, text: String) {
            if (generating) return
            val current = session() ?: return
            if (text.isBlank()) return
            val r = when (role) { "comment" -> "system"; "user", "assistant", "system" -> role; else -> "assistant" }
            updateSession(RpChatOps.append(current, r, text, name = name.ifBlank { current.config.card.macroName }).copy(tainted = true))
        }

        override fun trigger() {
            if (generating || sessionId != activeSessionId) return
            val current = session() ?: return
            val route = route(current) ?: return
            launchGeneration(withRoute(current, route), RpGenerationType.Normal)
        }

        override fun setInput(text: String) {
            if (sessionId == activeSessionId) draft = text
        }

        override fun toast(text: String) {
            if (text.isNotBlank()) Toast.makeText(getApplication(), text.take(200), Toast.LENGTH_SHORT).show()
        }

        override fun context(): JSONObject {
            val current = snapshot()
            return JSONObject()
                .put("name1", userNameForBridge(current))
                .put("name2", current?.config?.card?.macroName.orEmpty())
                .put("characterId", current?.cardKey.orEmpty())
                .put("chatId", sessionId)
                .put("groupId", JSONObject.NULL)
                .put("onlineStatus", current?.model.orEmpty())
                .put("mainApi", "openai")
        }

        override suspend fun generate(prompt: String, options: JSONObject): String {
            val current = session() ?: return ""
            val route = route(current) ?: return ""
            return runCatching { quietGenerate(current, route, prompt, raw = options.optBoolean("raw")) }.getOrDefault("")
        }
    }

    /* ---------------- generation ---------------- */

    private data class Route(val profile: ApiProfile, val model: String)

    fun setReasoningEffort(effort: String) {
        val session = activeSession ?: return
        updateSession(session.copy(reasoningEffort = effort))
    }

    /** The session's effort, falling back to the service profile's own setting without disk I/O when profiles are supplied. */
    fun reasoningEffortFor(session: RpSession, profiles: List<ApiProfile>? = null): String =
        session.reasoningEffort.ifBlank {
            (profiles ?: availableProfiles()).firstOrNull { it.id == session.profileId }?.reasoningEffort.orEmpty()
        }

    /** Folds the preset's in-chat system messages into a shape the selected protocol accepts. */
    private fun sendable(route: Route, prepared: com.adong.adchat.data.rp.RpPromptResult, type: RpGenerationType): com.adong.adchat.data.rp.prompt.RpPromptPostProcess.Result {
        val strict = route.profile.usesAnthropicMessages(route.model) || route.profile.usesResponses(route.model) ||
            route.model.contains("gemini", ignoreCase = true) || route.model.contains("claude", ignoreCase = true)
        val mode = if (strict) com.adong.adchat.data.rp.prompt.RpPromptPostProcess.Mode.Strict else com.adong.adchat.data.rp.prompt.RpPromptPostProcess.Mode.Lenient
        val prefill = type == RpGenerationType.Continue || prepared.messages.lastOrNull()?.role == "assistant"
        return com.adong.adchat.data.rp.prompt.RpPromptPostProcess.apply(prepared.systemPrompt, prepared.messages, mode, prefill)
    }

    internal fun sanitizeRpProfile(profile: ApiProfile, reasoningEffort: String = ""): ApiProfile =
        profile.copy(
            reasoningEffort = reasoningEffort.ifBlank { profile.reasoningEffort },
            webSearchEnabled = false,
            fileCreationEnabled = false
        )

    internal fun resolveRouteProfile(session: RpSession): ApiProfile? =
        session.storyProfile(configStore.load().profiles)?.let { sanitizeRpProfile(it, session.reasoningEffort) }

    private fun route(session: RpSession): Route? {
        val profile = resolveRouteProfile(session)
        if (profile == null) {
            error = "请先在顶部连接或选择这段剧情使用的模型"
            return null
        }
        return Route(profile, session.model)
    }

    private fun withRoute(session: RpSession, route: Route) =
        session.copy(profileId = route.profile.id, model = route.model, updatedAt = System.currentTimeMillis())

    private suspend fun buildPrompt(
        session: RpSession, type: RpGenerationType, route: Route, quietPrompt: String = "",
        extraTokens: Int = 0, onContext: ((RpPromptStats) -> Unit)? = null
    ): com.adong.adchat.data.rp.RpPromptResult {
        val regexOn = tavernRegexEnabled
        val tplOn = templatesEnabled
        return withContext(Dispatchers.Default) {
            val preset = presetFor(session.config)
            val persona = resolvedPersonaForBridge(session).toContext()
            val memory = if (session.memoryEnabled) memoryStore.validState(session.id, session.messages) else null
            val history = when (type) {
                RpGenerationType.Swipe -> RpChatOps.swipeBase(session)
                else -> session.promptMessages()
            }
            val activeBook = activeWorldBookForBridge(session)
            val request = RpPromptRequest(
                card = session.config.card,
                messages = history,
                persona = persona,
                authorsNote = session.authorsNote,
                preset = preset,
                regexEnabled = regexOn,
                type = type,
                variables = variables(session),
                timedState = session.timedWorldInfo,
                worldBook = activeBook.let { if (tplOn) com.adong.adchat.data.rp.template.RpPromptTemplate.scanBook(it) else it },
                memorySummary = memory?.summary.orEmpty(),
                coveredUntilId = memory?.coveredUntilId,
                inputBudgetTokens = route.profile.contextLimits(route.model)?.inputTokens,
                modelName = route.model,
                quietPrompt = quietPrompt
            )
            val displayScripts = if (!regexOn) emptyList() else RpRegex.scripts(preset, session.config.card, session.cardRegexAllowed == true)
            val result = RpPromptEngine.build(
                request,
                RpPromptOptions(
                    chatId = session.id, regexScripts = displayScripts, messageVariables = { latestFloorVariables(session) },
                    requestOverhead = ModelContextPolicy.REQUEST_OVERHEAD + extraTokens, onContext = onContext
                )
            )
            if (!tplOn) return@withContext result
            if (!com.adong.adchat.data.rp.template.RpPromptTemplate.active(activeBook, result.messages, result.systemPrompt)) return@withContext result
            val (system, messages) = com.adong.adchat.data.rp.template.RpPromptTemplate.generate(
                result.systemPrompt, result.messages, templateContext(session, com.adong.adchat.data.rp.template.RpTplStage.Generate, type.wire, route.model)
            )
            result.copy(systemPrompt = system, messages = messages)
        }
    }

    /** Context for Prompt Template evaluation; message floor = [messageIndex]'s floor, else the latest. */
    fun templateContext(
        session: RpSession,
        stage: com.adong.adchat.data.rp.template.RpTplStage,
        generationType: String = "",
        model: String = session.model,
        messageIndex: Int? = null
    ): com.adong.adchat.data.rp.template.RpTplContext {
        val current = sessionSnapshotById(session.id) ?: session
        val macroCtx = macroContextForBridge(current)
        val target = messageIndex?.let { current.messages.getOrNull(it) } ?: current.messages.lastOrNull()
        return com.adong.adchat.data.rp.template.RpTplContext(
            stage = stage,
            variables = variables(current),
            messages = current.promptMessages(),
            worldBook = activeWorldBookForBridge(current),
            userName = macroCtx.user,
            charName = macroCtx.char,
            chatId = current.id,
            model = model,
            generationType = generationType,
            messageIndex = messageIndex,
            messageFloor = target?.let { it.id to it.currentIndex },
            isUser = target?.isUser == true,
            isSystem = target?.role == "system",
            macros = { RpMacros.expand(it, macroCtx) },
            characterJson = { JSONObject(current.config.card.toJson()) }
        )
    }

    /**
     * Built presentations of displayed messages. Items leaving and re-entering the list while scrolling
     * reuse these instead of re-running regex, macros, templates and HTML parsing on the main thread.
     */
    private val presentationCache = object : LinkedHashMap<String, com.adong.adchat.data.character.ProsePresentation>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.adong.adchat.data.character.ProsePresentation>?) = size > 160
    }

    fun presentation(
        session: RpSession,
        index: Int,
        content: String,
        role: String,
        depth: Int,
        regexScripts: List<TavernRegexScript>,
        macros: RpMacroContext,
        revision: Int
    ): com.adong.adchat.data.character.ProsePresentation {
        val key = listOf(
            session.id, index, role, depth, revision, templatesEnabled, worldBookKey(session),
            System.identityHashCode(regexScripts), System.identityHashCode(macros),
            content.hashCode(), content.length
        ).joinToString("|")
        synchronized(presentationCache) { presentationCache[key] }?.let { return it }
        val built = com.adong.adchat.data.rp.RpPresentation.build(renderTemplate(session, index, content), role, depth, regexScripts, macros)
        synchronized(presentationCache) { presentationCache[key] = built }
        return built
    }

    /** Render-stage template pass for one displayed message (display only). */
    fun renderTemplate(session: RpSession, index: Int, content: String): String {
        if (!templatesEnabled) return content
        val book = activeWorldBook(session)
        if (!RpTemplateQuick.needs(content, book)) return content
        return com.adong.adchat.data.rp.template.RpPromptTemplate.render(
            content, templateContext(session, com.adong.adchat.data.rp.template.RpTplStage.Render, messageIndex = index)
        )
    }

    /** A regeneration, an impersonation, and a summary call each consume a distinct request. */
    private fun recordUsage(id: String, route: Route, usage: TokenUsage) {
        val record = ChatUsageRecord(
            id = "rp:${java.util.UUID.randomUUID()}",
            conversationId = id, createdAt = System.currentTimeMillis(),
            profileName = route.profile.name, model = route.model, usage = usage, mode = "rp"
        )
        viewModelScope.launch {
            if (!usageStore.record(record)) error = "本次用量记录未能保存"
        }
    }

    private suspend fun quietGenerate(session: RpSession, route: Route, prompt: String, raw: Boolean): String {
        val prepared = if (raw) null else buildPrompt(session, RpGenerationType.Quiet, route, quietPrompt = RpMacros.expand(prompt, macroContextForBridge(session)))
        val wire = prepared?.let { sendable(route, it, RpGenerationType.Quiet) }
        val result = api.streamChat(
            profile = route.profile,
            model = route.model,
            systemPrompt = wire?.systemPrompt.orEmpty(),
            history = wire?.messages ?: listOf(ChatMessage(role = "user", content = prompt)),
            cacheKey = "rp-quiet-${session.id}",
            trimHistory = false,
            skillsAllowed = false,
            generationOptions = prepared?.generationOptions ?: com.adong.adchat.data.ChatGenerationOptions(),
            onDelta = {}
        )
        recordUsage(session.id, route, result.usage)
        return result.text
    }

    private fun launchGeneration(
        base: RpSession, type: RpGenerationType, pending: RpPendingInput? = null
    ) {
        val route = route(base) ?: return
        error = null
        streamingContent = ""
        streamingReasoning = ""
        generating = true
        generatingSessionId = base.id
        generationType = type
        updateSession(base)
        val helper = helpers[base.id]
        helper?.emitEvent("generation_started", type.wire, JSONObject(), false)
        generationJob = viewModelScope.launch {
            val contentBuffer = StringBuilder()
            val reasoningBuffer = StringBuilder()
            val startedAt = System.currentTimeMillis()
            val separator = withContext(Dispatchers.IO) { presetFor(base.config)?.continuePostfix ?: "" }
            var checkpointBase = base
            try {
                val injection = withContext(Dispatchers.IO) {
                    val stylePack = if (injectionStore.isNarrativeStylePackEnabled()) {
                        injectionStore.loadNarrativeStylePack()
                    } else null
                    val preset = if (base.injectionEnabled) {
                        injectionStore.loadPreset()
                    } else {
                        com.adong.adchat.data.PromptInjectionDefaults.builtInNyGeminiPreset
                    }
                    PromptInjectionRuntime.resolveEffectivePreset(
                        injectionEnabled = base.injectionEnabled,
                        preset = preset,
                        stylePack = stylePack
                    )
                }
                val extraTokens = withContext(Dispatchers.Default) { rpStyleTokens(injection) }
                var stats: RpPromptStats? = null
                val prepared = buildPrompt(base, type, route, extraTokens = extraTokens, onContext = { stats = it })
                val wire = sendable(route, prepared, type)
                val estimatedTokens = withContext(Dispatchers.Default) {
                    ModelContextPolicy.REQUEST_OVERHEAD.toLong() + extraTokens + ContextTokenEstimate.text(wire.systemPrompt) +
                        wire.messages.sumOf { ContextTokenEstimate.message(it).toLong() }
                }
                val budget = route.profile.contextLimits(route.model)?.inputTokens
                if (budget != null && estimatedTokens > budget) {
                    throw RpBudgetExceeded("本轮输入和展开的设定已超出上下文，尚未发送。请缩短输入或精简设定。")
                }
                lastContext = stats?.let {
                    RpContextSummary(it, route.model, estimatedTokens, budget, injection?.enabledCount ?: 0)
                }
                lastWorldEntries = prepared.activatedWorldEntries
                sessionById(base.id)?.let { current ->
                    val updated = current.copy(timedWorldInfo = prepared.timedState)
                    updateSession(updated)
                    checkpointBase = updated
                }
                var lastUiPushMs = Long.MIN_VALUE
                var lastHelperPushMs = Long.MIN_VALUE
                var lastCheckpointMs = Long.MIN_VALUE
                var pushedReasoning = false
                var pushedContent = false
                val result = api.streamChat(
                    profile = route.profile,
                    model = route.model,
                    systemPrompt = wire.systemPrompt,
                    history = wire.messages,
                    cacheKey = "rp-${base.id}",
                    trimHistory = false,
                    skillsAllowed = false,
                    generationOptions = prepared.generationOptions,
                    injectionPreset = injection,
                    onReasoning = { delta ->
                        reasoningBuffer.append(delta)
                        val now = System.nanoTime() / 1_000_000L
                        if (!pushedReasoning || lastUiPushMs == Long.MIN_VALUE || now - lastUiPushMs >= 55L) {
                            lastUiPushMs = now
                            pushedReasoning = true
                            val reasoningSnap = reasoningBuffer.toString()
                            withContext(Dispatchers.Main.immediate) {
                                streamingReasoning = reasoningSnap
                            }
                        }
                    },
                    onDelta = { delta ->
                        contentBuffer.append(delta)
                        val now = System.nanoTime() / 1_000_000L
                        val needUi = !pushedContent || lastUiPushMs == Long.MIN_VALUE || now - lastUiPushMs >= 55L
                        val needHelper = helper != null && (lastHelperPushMs == Long.MIN_VALUE || now - lastHelperPushMs >= 100L)
                        val needCheckpoint = type != RpGenerationType.Impersonate &&
                            (lastCheckpointMs == Long.MIN_VALUE || now - lastCheckpointMs >= 1_500L)
                        if (needUi || needHelper || needCheckpoint) {
                            val contentSnap = contentBuffer.toString()
                            val reasoningSnap = if (needUi || needCheckpoint) reasoningBuffer.toString() else ""
                            if (needUi) {
                                lastUiPushMs = now
                                pushedContent = true
                                withContext(Dispatchers.Main.immediate) {
                                    streamingContent = contentSnap
                                    streamingReasoning = reasoningSnap
                                }
                            }
                            if (needHelper) {
                                lastHelperPushMs = now
                                helper?.emitEvent("stream_token_received", contentSnap)
                            }
                            if (needCheckpoint && contentSnap.isNotBlank()) {
                                lastCheckpointMs = now
                                val sessionSnap = withContext(Dispatchers.Main.immediate) {
                                    sessionById(base.id)
                                } ?: checkpointBase
                                store.checkpoint(
                                    sessionSnap,
                                    RpPendingReply(type, contentSnap, reasoningSnap, route.model, startedAt, separator)
                                )
                            }
                        }
                    }
                )
                recordUsage(base.id, route, result.usage)
                val finalContent = contentBuffer.toString()
                val finalReasoning = reasoningBuffer.toString()
                withContext(Dispatchers.Main.immediate) {
                    streamingContent = finalContent
                    streamingReasoning = finalReasoning
                }
                val swipe = RpSwipe(
                    content = result.text.ifBlank { finalContent },
                    reasoning = result.reasoning.ifBlank { finalReasoning },
                    model = route.model,
                    usage = result.usage,
                    startedAt = startedAt,
                    finishedAt = System.currentTimeMillis(),
                    interrupted = !result.outputComplete
                )
                commitReply(base.id, type, swipe, separator)
                maybeScheduleMemory(base.id)
            } catch (cancelled: CancellationException) {
                val partial = contentBuffer.toString()
                val partialReasoning = reasoningBuffer.toString()
                if (partial.isNotBlank()) {
                    commitReply(
                        base.id,
                        type,
                        RpSwipe(
                            partial,
                            partialReasoning,
                            route.model,
                            startedAt = startedAt,
                            finishedAt = System.currentTimeMillis(),
                            interrupted = true
                        ),
                        separator
                    )
                } else {
                    sessionById(base.id)?.let(store::save)
                }
                helper?.emitEvent("generation_stopped")
            } catch (failure: Exception) {
                if (failure is RpBudgetExceeded || failure is ChatPreflightException) {
                    val current = sessionById(base.id)
                    val restored = if (current != null && pending != null && current.id == activeSessionId)
                        pending.restore(current, base, draft) else null
                    if (restored != null) {
                        draft = restored.second
                        updateSession(restored.first)
                        draftFocusRequest++
                    } else if (current != null) {
                        updateSession(current.copy(timedWorldInfo = base.timedWorldInfo))
                    }
                    lastContext = null
                    lastWorldEntries = emptyList()
                    error = failure.message ?: "本轮超出上下文，尚未发送。请缩短输入或精简设定。"
                    return@launch
                }
                val message = failure.message ?: "生成失败"
                error = message
                val partial = contentBuffer.toString()
                val partialReasoning = reasoningBuffer.toString()
                if (partial.isNotBlank()) {
                    commitReply(
                        base.id,
                        type,
                        RpSwipe(
                            partial,
                            partialReasoning,
                            route.model,
                            startedAt = startedAt,
                            finishedAt = System.currentTimeMillis(),
                            interrupted = true
                        ),
                        separator
                    )
                } else {
                    // ST shows swipe/continue failures as a toast and keeps the reply; only a fresh turn leaves an error floor.
                    if (type == RpGenerationType.Normal) {
                        sessionById(base.id)?.let { updateSession(RpChatOps.appendError(it, message)) }
                    } else {
                        sessionById(base.id)?.let(store::save)
                    }
                }
            } finally {
                generating = false
                generatingSessionId = null
                streamingContent = ""
                streamingReasoning = ""
                generationJob = null
                helper?.emitEvent("generation_ended", sessionById(base.id)?.messages?.lastIndex ?: 0)
            }
        }
    }

    /**
     * Stores a finished reply. The order matches SillyTavern: ingest regex, then MVU commands update
     * the new floor's variables BEFORE the message becomes visible, so a card's status bar renders
     * the new values on its first frame; finally message_received fans out to every frame.
     */
    private fun commitReply(sessionId: String, type: RpGenerationType, swipe: RpSwipe, separator: String) {
        val current = sessionById(sessionId) ?: return
        if (type == RpGenerationType.Impersonate) {
            val text = swipe.content.trim()
            if (sessionId == activeSessionId) {
                loadDraftForEdit(text)
            }
            helpers[sessionId]?.emitEvent("impersonate_ready", text)
            return
        }
        val scripts = regexScripts(current)
        val ctx = macroContext(current)
        val ingested = swipe.copy(content = RpRegex.ingest(swipe.content, "assistant", scripts, ctx))
        val committed = when (type) {
            RpGenerationType.Swipe -> RpChatOps.addSwipe(current, ingested)
            RpGenerationType.Continue -> RpChatOps.continueWith(stripPlaceholder(current), ingested.content, separator, ingested)
                ?: RpChatOps.appendReply(current, ingested, name = current.config.card.macroName)
            else -> RpChatOps.appendReply(RpChatOps.removeTrailingError(current) ?: current, ingested, name = current.config.card.macroName)
        }.copy(tainted = true)
        val last = committed.messages.lastOrNull()
        val final = if (last != null && !last.isUser) applyMvu(committed, last) else committed
        updateSession(final)
        val index = final.messages.lastIndex
        helpers[sessionId]?.let { helper ->
            last?.let { helper.touch(it.id) }
            helper.emitEvent(if (type == RpGenerationType.Swipe) "message_swiped" else "message_received", index)
            helper.emitEvent("character_message_rendered", index)
        }
    }

    private fun stripPlaceholder(session: RpSession): RpSession {
        val last = session.messages.lastOrNull() ?: return session
        if (!last.content.contains(RpMvu.PLACEHOLDER)) return session
        val cleaned = last.withContent(last.content.replace(RpMvu.PLACEHOLDER, "").trimEnd())
        return session.copy(messages = session.messages.dropLast(1) + cleaned)
    }

    /** Separator the Continue commit uses, so the streaming preview matches the stored text. */
    fun continueSeparator(session: RpSession): String = presetFor(session.config)?.continuePostfix ?: ""

    /** Native MagVarUpdate: baseline = nearest earlier floor with MVU data; writes the new floor. */
    private fun applyMvu(session: RpSession, message: RpMessage): RpSession {
        val store = variables(session)
        val index = session.indexOf(message.id)
        val earlier = session.messages.take(index)
        val baseline = store.latestFloor(earlier) { RpMvu.isMvuData(it) }?.let { (id, swipe) -> store.table(RpVarScope.Message, id, swipe) }
            ?: store.table(RpVarScope.Message, message.id, message.currentIndex).takeIf { RpMvu.isMvuData(it) }
        val content = RpMacros.expand(message.content, macroContext(session))
        val result = RpMvu.process(content, baseline)
        result.variables?.let { store.replace(RpVarScope.Message, it, message.id, message.currentIndex) }
            ?: baseline?.let { if (!store.hasFloor(message.id, message.currentIndex)) store.replace(RpVarScope.Message, it, message.id, message.currentIndex) }
        if (result.variables != null) {
            helpers[session.id]?.let { helper ->
                helper.emitEvent("mag_variable_update_started", result.variables, false)
                helper.emitEvent("mag_variable_update_ended", result.variables, baseline ?: JSONObject())
            }
        }
        if (result.displayContent == message.content || baseline == null && result.variables == null) return session
        val edited = message.withContent(result.displayContent)
        return session.copy(messages = session.messages.map { if (it.id == message.id) edited else it })
    }

    /** initvar seeding: world-book [initvar] entries + greeting blocks become floor 0's MVU data. */
    private fun seedInitialVariables(session: RpSession) {
        val first = session.messages.firstOrNull()?.takeIf { it.role == "assistant" } ?: return
        val tplOn = templatesEnabled
        viewModelScope.launch(Dispatchers.Default) {
            val activeBook = activeWorldBookForBridge(session)
            val entries = activeBook.entries.filter { it.comment.contains("[initvar]", ignoreCase = true) }.map { it.content }
            val ctx = macroContextForBridge(session)
            val initial = RpMvu.initial(entries, first.content) { RpMacros.expand(it, ctx) }
            // Prompt Template [InitialVariables]: a variable tree merged at the top of floor 0.
            if (tplOn) com.adong.adchat.data.rp.template.RpPromptTemplate.initialVariables(activeBook) { RpMacros.expand(it, ctx) }
                ?.let { tree -> tree.keys().forEach { k -> if (!initial.has(k)) initial.put(k, tree.opt(k)) } }
            if (initial.length() == 0) return@launch
            val store = variables(session)
            store.replace(RpVarScope.Message, initial, first.id, first.currentIndex)
            withContext(Dispatchers.Main) {
                helpers[session.id]?.let { it.touch(first.id); it.emitEvent("mag_variable_initialized", initial, 0) }
            }
        }
    }

    /** Schedules a layered-summary batch only for the active, memory-enabled session; never at startup. */
    private fun maybeScheduleMemory(sessionId: String) {
        val session = sessionById(sessionId) ?: return
        if (!session.memoryEnabled || sessionId != activeSessionId) return
        if (memoryJobs[sessionId]?.isActive == true) return
        val snapshot = session.messages
        if (snapshot.size < RpMemory.MIN_MESSAGES) return
        // Planning belongs to the cancellable job too. Clearing memory, switching sessions or
        // disabling summaries must also cancel work still computing a large prefix hash.
        scheduleMemoryTask(sessionId) {
            val plan = withContext(Dispatchers.Default) {
                RpMemory.plan(snapshot, memoryStore.state(sessionId))
            } ?: return@scheduleMemoryTask null
            val current = sessionById(sessionId) ?: return@scheduleMemoryTask null
            if (current.messages !== snapshot) return@scheduleMemoryTask null
            val route = route(current) ?: return@scheduleMemoryTask null
            RpMemory.summarize(api, route.profile, route.model, memoryStore, sessionId, plan,
                onUsage = { usage -> recordUsage(sessionId, route, usage) }
            ) { sessionSnapshotById(sessionId)?.messages.orEmpty() }
        }
    }

    internal fun scheduleMemoryTask(sessionId: String, runner: suspend () -> String?): Job? {
        val session = sessionById(sessionId) ?: return null
        if (!session.memoryEnabled || sessionId != activeSessionId) return null
        if (memoryJobs[sessionId]?.isActive == true) return null
        val previousStatus = memoryStatus
        memoryBusy = true
        memoryStatus = "正在整理剧情摘要…"
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            try {
                val summary = runner()
                if (memoryJobs[sessionId] === myJob && sessionId == activeSessionId) {
                    memoryStatus = if (summary != null) "剧情摘要已更新 · ${summary.length} 字" else previousStatus
                }
            } catch (cancelled: CancellationException) {
                if (memoryJobs[sessionId] === myJob && sessionId == activeSessionId) {
                    memoryStatus = ""
                }
            } catch (failure: Exception) {
                if (memoryJobs[sessionId] === myJob && sessionId == activeSessionId) {
                    memoryStatus = "摘要整理失败：${failure.message ?: "未知错误"}"
                }
            } finally {
                if (memoryJobs[sessionId] === myJob) {
                    memoryJobs.remove(sessionId)
                    if (sessionId == activeSessionId) {
                        memoryBusy = false
                    }
                }
            }
        }
        memoryJobs[sessionId] = job
        job.start()
        return job
    }

    internal fun hasActiveMemoryJob(sessionId: String): Boolean = memoryJobs[sessionId]?.isActive == true

    internal fun setGeneratingForTest(active: Boolean, sessionId: String? = activeSessionId) {
        generating = active
        generatingSessionId = if (active) sessionId else null
    }

    private fun updateSession(updated: RpSession) {
        val index = sessions.indexOfFirst { it.id == updated.id }
        if (index >= 0) sessions[index] = updated else sessions.add(updated)
        sessionsMirror[updated.id] = updated
        store.save(updated)
    }

    override fun onCleared() {
        if (cardDeskLazy.isInitialized()) cardDesk.flush()
        if (lorebookListenerRegistered) {
            lorebookStore.removeChangeListener(lorebookChangeListener)
            lorebookListenerRegistered = false
        }
        generationJob?.cancel()
        memoryJobs.values.forEach { it.cancel() }
        memoryJobs.clear()
        helpers.values.forEach { it.close() }
        helpers.clear()
        if (storeLazy.isInitialized()) runCatching { store.close() }
        super.onCleared()
    }

    private companion object {
        const val PREFS = "aster_rp_settings"
        const val KEY_REGEX = "regex_enabled"
        const val KEY_TEMPLATES = "templates_enabled"
    }
}

/** Cheap gate so plain messages skip the render pass. */
private object RpTemplateQuick {
    fun needs(content: String, book: com.adong.adchat.data.character.WorldBook): Boolean =
        content.contains("<%") || content.contains("&lt;%") || book.entries.any { e ->
            e.enabled && com.adong.adchat.data.rp.template.RpPromptTemplate.classify(e)?.kind.let {
                it == com.adong.adchat.data.rp.template.RpPromptTemplate.Kind.RenderBefore ||
                    it == com.adong.adchat.data.rp.template.RpPromptTemplate.Kind.RenderAfter
            }
        }
}
