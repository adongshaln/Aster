package com.adong.adchat.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adong.adchat.data.*
import com.adong.adchat.data.rp.RpLorebook
import com.adong.adchat.data.rp.RpLorebookStore
import com.adong.adchat.data.character.WorldBook
import com.adong.adchat.ui.markdown.COVER_IMAGE_INSTRUCTION
import com.adong.adchat.ui.markdown.NARRATIVE_NAME_MARK_INSTRUCTION
import com.adong.adchat.ui.markdown.stripNameMarks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class ConnectionPhase { Idle, Testing, Success, Error }
enum class ImageGenerationPhase { Idle, AnalyzingManga, UploadingReference, Rendering, Saving }
enum class ImageWorkflow { Standard, MangaTranslation }

@Immutable
data class ImageTaskUiState(
    val id: String,
    val startedAt: Long,
    val phase: ImageGenerationPhase,
    val mangaTranslation: Boolean,
    val referenceCount: Int,
    val imageCount: Int,
    val title: String = "",
    val model: String = "",
    val completed: Int = 0,
    val total: Int = 0
)

@Immutable
data class FailedImageTask(
    val task: ImageTaskUiState,
    val message: String,
    val deliveryUncertain: Boolean,
    val failedCount: Int
)

private data class ImageRetrySpec(
    val taskId: String,
    val signature: String,
    val profileId: String,
    val model: String,
    val analysisProfileId: String,
    val analysisModel: String,
    val prompt: String,
    val size: String,
    val style: String,
    val manga: Boolean,
    val target: MangaTranslationTarget,
    val references: List<ReferenceImageAttachment>,
    val requestKey: String?,
    val needsPagePlan: Boolean
)

@Immutable
data class ConnectionUiState(
    val phase: ConnectionPhase = ConnectionPhase.Idle,
    val title: String = "尚未验证",
    val detail: String = "测试连接后读取模型列表",
    val latencyMs: Long? = null,
    val modelCount: Int = 0
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ConfigStore(application)
    private val repository = ApiRepository(skillLoader = SkillRuntime.persistent(application))
    private val conversationStore = ConversationStore(application)
    internal val hasUnreadableChats get() = conversationStore.unreadableFileCount > 0
    private val privacy = application.getSharedPreferences("aster_privacy", android.content.Context.MODE_PRIVATE)
    var screenProtected by mutableStateOf(privacy.getBoolean("screen", false))
        private set
    fun changeScreenProtection(enabled: Boolean) {
        privacy.edit().putBoolean("screen", enabled).apply()
        screenProtected = enabled
    }
    private val chatSessionStore = ChatSessionStore(application)
    internal val turnDrafts = TurnDrafts(application)
    internal val activeWorkspace by lazy { WorkspaceStore.get(getApplication<Application>()) }
    val activeProject get() = if (isTemporaryChat) null else activeWorkspace.projectFor(activeConversationId)
    val turn: TurnContext get() = if (isTemporaryChat) TurnContext() else turnDrafts[currentChatKey()]
    val turnProfile: ApiProfile get() = turn.resolve(chatProfile, profiles)
    val projectMaterials get() = activeProject?.materials.orEmpty().filter(turn::includesMaterial)

    private fun projectPrompt(): String = activeProject?.contextText(projectMaterials.mapTo(hashSetOf()) { it.id }).orEmpty()

    fun updateTurn(transform: (TurnContext) -> TurnContext) {
        if (isTemporaryChat) return
        val key = currentChatKey()
        clearInputSuggestion()
        turnDrafts[key] = transform(turnDrafts[key])
    }

    fun selectTurnModel(profileId: String, model: String) {
        if (isTemporaryChat) return selectChatModel(profileId, model)
        updateTurn { it.copy(profileId = profileId, model = model, effort = null, search = null, files = null) }
        // TurnSummary shows the active override without covering the conversation.
    }

    val exclusiveSearch get() = !turnProfile.usesResponses() &&
        turnProfile.chatModel.isDedicatedChatSearchModel() && searchBackendConfig(turnProfile) == null

    fun toggleTurnSearch(enabled: Boolean) = updateTurn {
        it.copy(search = enabled, files = if (enabled && exclusiveSearch) false else it.files)
    }

    fun toggleTurnFiles(enabled: Boolean) = updateTurn {
        it.copy(files = enabled, search = if (enabled && exclusiveSearch) false else it.search)
    }

    fun appendReference(file: ChatFileAttachment): Boolean {
        if (isTemporaryChat || !conversationsLoaded) {
            notice = "请在普通对话中添加资料"
            return false
        }
        return runCatching {
            updateTurn { it.withDocument(file.copy(mimeType = "text/plain")) }
            true
        }.getOrElse { notice = it.message; false }
    }

    fun referenceWork(file: ChatFileAttachment) {
        if (file.encoding == "utf-8") {
            appendReference(file)
            return
        }
        if (isTemporaryChat || isChatAttachmentLoading) return
        val key = currentChatKey()
        isChatAttachmentLoading = true
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) { com.adong.adchat.ui.workspace.workspacePreview(getApplication(), file) }
                if (key == currentChatKey()) appendReference(file.copy(content = text, encoding = "utf-8"))
            } catch (e: Exception) { notice = e.message ?: "无法提取内容" }
            finally { isChatAttachmentLoading = false }
        }
    }

    fun startProjectChat(project: WorkspaceProject): Boolean {
        if (!conversationsLoaded || isChatAttachmentLoading || isTemporaryChat) {
            notice = "请先结束临时对话或等待加载完成"
            return false
        }
        val route = profiles.firstOrNull { it.id == project.profileId }
        if (project.profileId.isNotBlank() && route == null) {
            notice = "项目指定的服务已移除，请先重新选择"
            return false
        }
        val profile = route ?: defaultChatProfile
        val chat = Conversation(title = "新对话", messages = emptyList(), profileId = profile.id,
            model = project.model.ifBlank { profile.chatModel })
        activeWorkspace.bind(chat.id, project.id)
        conversations.add(0, chat)
        selectConversation(chat.id)
        sortAndSaveConversations()
        return true
    }
    private val usageStore = ChatUsageStore(application)
    val usageRecords: List<ChatUsageRecord> get() = usageStore.records
    private val pendingDeletedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    var conversationsLoaded by mutableStateOf(false)
        private set
    var isTemporaryChat by mutableStateOf(false)
        private set
    private var temporaryChatId: String? = null
    private var temporaryRoute by mutableStateOf<ConversationRoute?>(null)
    private val artworkStore = ArtworkStore(application)
    private val chatIllustrationStore = ArtworkStore(application, "chat-illustrations")
    private val promptInjectionStore = PromptInjectionStore(application)
    private val lorebookStore by lazy { RpLorebookStore.shared(application) }
    var lorebooks by mutableStateOf<List<RpLorebook>>(emptyList())
        private set
    var chatGlobalLorebookIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var chatWorldBookPlacement by mutableStateOf(ChatWorldBookPlacement.BeforeHistory)
        private set
    var lorebookRevision by mutableIntStateOf(0)
        private set
    private var lorebooksLoaded = false
    private var lorebooksLoadJob: Job? = null
    private val lorebookSaveJobs = mutableMapOf<String, Job>()
    private val pendingLorebookSaves = mutableMapOf<String, RpLorebook>()
    private val lorebookChangeListener: () -> Unit = {
        viewModelScope.launch {
            if (pendingLorebookSaves.isEmpty()) {
                refreshLorebooksFromStore()
            }
        }
    }
    var promptInjectionEnabled by mutableStateOf(false)
        private set
    var promptInjectionPreset by mutableStateOf(PromptInjectionDefaults.builtInNyGeminiPreset)
        private set
    var narrativeStylePackEnabled by mutableStateOf(false)
        private set
    var narrativeStylePackVariant by mutableStateOf(NarrativeStyleVariant.DEFAULT)
        private set
    var narrativeStylePack by mutableStateOf<NarrativeStylePack?>(null)
        private set
    private var promptInjectionEnabledMutated = false
    private var promptInjectionPresetMutationVersion = 0L
    private var narrativeStylePackEnabledMutated = false
    private var narrativeStylePackVariantMutated = false
    private var promptInjectionLoaded = false
    private var promptInjectionLoadJob: Job? = null
    private var artworksLoaded = false
    private var artworksMutatedBeforeLoad = false
    private val deletedArtworkIdsBeforeLoad = hashSetOf<Long>()
    private var artworksLoadJob: Job? = null
    private val chatImageCacheDir by lazy { File(getApplication<Application>().cacheDir, CHAT_IMAGE_CACHE_DIR) }
    private val chatImageCacheLock = Any()
    private val sessionSaveLock = Any()
    private val conversationSaveLock = Any()
    private val artworkSaveLock = Any()
    private val conversationSaveRevision = AtomicLong(0L)
    private val persistedConversationRevision = AtomicLong(0L)
    private val artworkSaveRevision = AtomicLong(0L)
    private val persistedArtworkRevision = AtomicLong(0L)
    @Volatile private var latestConversationSnapshot: List<Conversation>? = null
    @Volatile private var latestArtworkSnapshot: List<GeneratedImage>? = null
    /** One-shot warning for API keys that could not be decrypted and must be filled in again. */
    var keyReentryWarning by mutableStateOf<String?>(null)
        private set
    @Volatile private var pendingStreamRecoveryClearId: Long? = null
    private val chatDrafts = linkedMapOf<String, String>()
    private var lastActiveChatKey = ChatSessionStore.NEW_CONVERSATION_KEY
    private var sessionSaveJob: Job? = null
    private var systemPromptSaveJob: Job? = null

    val messages = mutableStateListOf<ChatMessage>()
    val images = mutableStateListOf<GeneratedImage>()
    val conversations = mutableStateListOf<Conversation>()
    var activeConversationId by mutableStateOf<String?>(null)
        private set
    /** Pending message scroll target set by drawer search jump (Wave 2A) and consumed by ChatScreen. */
    var pendingScrollToMessageId by mutableStateOf<Long?>(null)
    private var newConversationIllustrationsEnabled by mutableStateOf(false)
    val chatIllustrationsEnabled: Boolean
        get() = if (isTemporaryChat) false else activeConversationId?.let { id -> conversations.firstOrNull { it.id == id }?.illustrationsEnabled }
            ?: newConversationIllustrationsEnabled
    private var newConversationLorebookIds by mutableStateOf<List<String>>(emptyList())
    val activeConversationLorebookIds: List<String>
        get() = activeConversationId?.let { id -> conversations.firstOrNull { it.id == id }?.lorebookIds }
            ?: newConversationLorebookIds
    val activeChatLorebookIds: List<String>
        get() = if (isTemporaryChat) emptyList() else (activeConversationLorebookIds + chatGlobalLorebookIds + activeProject?.lorebookIds.orEmpty()).distinct()

    var appConfig by mutableStateOf(store.load())
        private set

    /** API profiles whose stored key could not be decrypted and must be filled in again. */
    var profilesWithUndecryptableKeys by mutableStateOf(store.profilesWithUndecryptableKeys())
        private set

    val modelCache = mutableStateMapOf<String, List<ApiModel>>()
    val connectionStates = mutableStateMapOf<String, ConnectionUiState>()
    private val profileTestJobs = mutableMapOf<String, Job>()
    private val profileTestEpochs = mutableMapOf<String, Long>()
    var chatInput by mutableStateOf("")
        private set
    val chatAttachments = mutableStateListOf<ChatImageAttachment>()
    var isChatAttachmentLoading by mutableStateOf(false)
        private set

    init {
        appConfig.profiles.forEach { profile ->
            if (profile.cachedModels.isNotEmpty()) {
                modelCache[profile.id] = profile.cachedModels
                connectionStates[profile.id] = ConnectionUiState(
                    phase = ConnectionPhase.Idle,
                    title = "已缓存 ${profile.cachedModels.size} 个模型",
                    detail = "模型列表来自上次同步，可随时重新测试",
                    latencyMs = profile.lastLatencyMs,
                    modelCount = profile.cachedModels.size
                )
            }
        }
        viewModelScope.launch { restoreConversations() }
        artworksLoadJob = viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { artworkStore.load() }
            mergeLoadedArtworks(loaded)
        }
        promptInjectionLoadJob = viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val enabled = promptInjectionStore.isEnabled()
                val preset = promptInjectionStore.loadPreset()
                val styleEnabled = promptInjectionStore.isNarrativeStylePackEnabled()
                val styleVariant = promptInjectionStore.narrativeStylePackVariant()
                val stylePack = promptInjectionStore.loadNarrativeStylePack(styleVariant)
                PromptInjectionInitState(enabled, preset, styleEnabled, styleVariant, stylePack)
            }
            if (!promptInjectionEnabledMutated) promptInjectionEnabled = loaded.enabled
            if (promptInjectionPresetMutationVersion == 0L) promptInjectionPreset = loaded.preset
            if (!narrativeStylePackEnabledMutated) narrativeStylePackEnabled = loaded.styleEnabled
            if (!narrativeStylePackVariantMutated) {
                narrativeStylePackVariant = loaded.styleVariant
                narrativeStylePack = loaded.stylePack
            }
            promptInjectionLoaded = true
        }
        lorebooksLoadJob = viewModelScope.launch {
            lorebookStore.addChangeListener(lorebookChangeListener)
            refreshLorebooksFromStore()
            lorebooksLoaded = true
        }
        if (profilesWithUndecryptableKeys.isNotEmpty()) {
            keyReentryWarning = "检测到 ${profilesWithUndecryptableKeys.size} 个 API 配置的密钥无法解密（重装应用或签名变化导致），请在设置中重新填写 API Key"
        }
    }

    /** Restore on IO, then publish the selected conversation, drafts and attachments together.
     * Chat actions and session writes stay disabled until the complete snapshot is ready. */
    private suspend fun restoreConversations() {
        val (stored, session) = withContext(Dispatchers.IO) {
            conversationStore.load() to chatSessionStore.load()
        }
        val routed = stored.map { conversation ->
            val route = resolveConversationRoute(conversation, profiles, appConfig.activeChatProfileId)
            if (conversation.profileId == route.profileId && conversation.model == route.model) conversation
            else conversation.copy(profileId = route.profileId, model = route.model)
        }
        conversations.addAll(routed)
        newConversationIllustrationsEnabled = session.newConversationIllustrationsEnabled
        newConversationLorebookIds = session.newConversationLorebookIds
        chatDrafts.putAll(session.drafts)
        val initial = when {
            !session.hasSavedSession -> routed.firstOrNull()
            session.lastActiveKey == ChatSessionStore.NEW_CONVERSATION_KEY -> null
            else -> routed.firstOrNull { it.id == session.lastActiveKey } ?: routed.firstOrNull()
        }
        activeConversationId = initial?.id
        messages.addAll(initial?.messages.orEmpty())
        lastActiveChatKey = currentChatKey()
        chatInput = chatDrafts[lastActiveChatKey].orEmpty()
        chatAttachments.addAll(chatSessionStore.draftImages(lastActiveChatKey))
        conversationsLoaded = true
        if (routed != stored) scheduleConversationSave(routed)
        if (conversationStore.unreadableFileCount > 0) {
            notice = "有 ${conversationStore.unreadableFileCount} 个历史文件无法读取，已保留原件"
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                val sources = routed.asSequence().flatMap { it.messages.asSequence() }
                    .mapNotNull { it.illustration?.source }.toSet()
                chatIllustrationStore.pruneCache(sources)
            }
        }
        if (!usageStore.restore(routed)) notice = "本地用量统计暂时无法更新"
    }

    fun consumeKeyReentryWarning() {
        keyReentryWarning = null
    }

    private val studioLazy = lazy { StudioShelf(application, viewModelScope) }
    internal val studio: StudioShelf by studioLazy
    private var translationPrompt by mutableStateOf("")
    private var translationSize by mutableStateOf("1024x1536")
    var drawPrompt: String
        get() = if (imageWorkflow == ImageWorkflow.MangaTranslation) translationPrompt else studio.draft.prompt
        set(value) {
            if (imageWorkflow == ImageWorkflow.MangaTranslation) translationPrompt = value
            else studio.update(studio.draft.copy(prompt = value))
        }
    var imageSize: String
        get() = if (imageWorkflow == ImageWorkflow.MangaTranslation) translationSize else studio.draft.size
        set(value) {
            if (imageWorkflow == ImageWorkflow.MangaTranslation) translationSize = value
            else studio.update(studio.draft.copy(size = value))
        }
    var imageStyle: String
        get() = if (imageWorkflow == ImageWorkflow.MangaTranslation) "原始" else studio.draft.style
        set(value) {
            if (imageWorkflow == ImageWorkflow.Standard) studio.update(studio.draft.copy(style = value))
        }
    var imageWorkflow by mutableStateOf(ImageWorkflow.Standard)
        private set
    var mangaTranslationTarget by mutableStateOf(MangaTranslationTarget.SimplifiedChinese)
        private set
    private class CanvasReferences {
        val selected = mutableStateListOf<ReferenceImageAttachment>()
        val originals = linkedMapOf<String, ReferenceImageInput>()
        val analysis = linkedMapOf<String, ReferenceImageInput>()
    }
    private val drawingReferences = CanvasReferences()
    private val translationReferences = CanvasReferences()
    private val currentReferences get() = if (imageWorkflow == ImageWorkflow.Standard) drawingReferences else translationReferences
    val referenceImages get() = currentReferences.selected
    private val referenceImageInputs get() = currentReferences.originals
    private val referenceAnalysisInputs get() = currentReferences.analysis
    var isReferenceLoading by mutableStateOf(false)
        private set
    var generatingConversationId by mutableStateOf<String?>(null)
        private set
    val isChatLoading: Boolean get() = generatingConversationId != null
    val isViewingGeneration: Boolean get() = isChatLoading && (isTemporaryChat || generatingConversationId == activeConversationId)
    private var generationReply: ChatMessage? = null
    private var generatingProfileId: String? = null

    fun returnToGeneratingConversation() {
        if (!isTemporaryChat) generatingConversationId?.let(::selectConversation)
    }
    var inputSuggestion by mutableStateOf<String?>(null)
        private set
    internal val waitingForUser: Boolean get() = generationQuestion != null
    private var generationQuestion by mutableStateOf<AskUserPrompt?>(null)
    val pendingQuestion: AskUserPrompt? get() = generationQuestion.takeIf { isViewingGeneration }
    var questionDraft by mutableStateOf("")
        private set
    private var questionAwaiting: CompletableDeferred<String>? = null
    private var chatJob: Job? = null
    private var suggestionJob: Job? = null
    private data class InputSuggestionSource(val conversationKey: String, val messageId: Long, val profile: ApiProfile)
    private var inputSuggestionSource: InputSuggestionSource? = null
    private val titleSummaryJobs = mutableMapOf<String, Job>()
    private data class IllustrationTask(val conversationId: String, val messageId: Long, val job: Job)
    private val illustrationJobs = mutableStateMapOf<String, IllustrationTask>()
    internal val activeIllustrationTargets get() = illustrationJobs.values.map { it.conversationId to it.messageId }
    private var chatStopRequested = false
    private val imageTaskStates = mutableStateMapOf<String, ImageTaskUiState>()
    private val imageTaskJobs = linkedMapOf<String, Job>()
    val activeImageTasks: List<ImageTaskUiState> get() = imageTaskStates.values.sortedByDescending { it.startedAt }
    val failedImageTasks = mutableStateListOf<FailedImageTask>()
    private val retrySpecs = mutableMapOf<String, ImageRetrySpec>()
    private val fetchingOriginals = mutableStateMapOf<Long, Boolean>()
    fun isFetchingOriginal(id: Long): Boolean = fetchingOriginals[id] == true
    private val manuallyStoppedImageTasks = hashSetOf<String>()
    private val imageRequestSlots = Semaphore(MAX_CONCURRENT_IMAGE_COUNT)
    private val artworkIoSlots = Semaphore(2)
    private val mangaRetryPlans = linkedMapOf<String, MangaTranslationRetryPlan>()
    private val mangaAnalysisCache = linkedMapOf<String, MangaTranslationAnalysis>()
    private val activeImageSignatures = hashSetOf<String>()
    private val latestImageTask: ImageTaskUiState?
        get() = imageTaskStates.values.maxByOrNull(ImageTaskUiState::startedAt)
    val isImageLoading: Boolean get() = imageTaskStates.isNotEmpty()
    val activeImageTaskCount: Int get() = imageTaskStates.size
    val activeImageCount: Int
        get() = imageTaskStates.values.sumOf { state -> remainingActiveImages(state.imageCount, state.completed) } + illustrationJobs.size
    val maxConcurrentImageCount: Int get() = MAX_CONCURRENT_IMAGE_COUNT
    val canStartImageTask: Boolean get() = activeImageCount < MAX_CONCURRENT_IMAGE_COUNT
    val imageGenerationPhase: ImageGenerationPhase get() = latestImageTask?.phase ?: ImageGenerationPhase.Idle
    val imageGenerationStartedAt: Long get() = latestImageTask?.startedAt ?: 0L
    val imageBatchCompleted: Int get() = latestImageTask?.completed ?: 0
    val imageBatchTotal: Int get() = latestImageTask?.total ?: 0
    val activeImageTaskIsManga: Boolean get() = latestImageTask?.mangaTranslation == true
    val activeImageTaskReferenceCount: Int get() = latestImageTask?.referenceCount ?: 0
    var imageError by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    fun showNotice(message: String) {
        notice = message
    }

    val profiles: List<ApiProfile> get() = appConfig.profiles
    /** Settings edits the default route; the chat toolbar edits the current conversation. */
    val defaultChatProfile: ApiProfile get() = appConfig.chatProfile()
    val chatProfile: ApiProfile
        get() {
            if (isTemporaryChat) {
                val route = temporaryRoute ?: return appConfig.chatProfile()
                val profile = profiles.firstOrNull { it.id == route.profileId } ?: return appConfig.chatProfile()
                return profile.copy(chatModel = route.model)
            }
            val conversation = activeConversationId?.let { id -> conversations.firstOrNull { it.id == id } }
            val route = resolveConversationRoute(conversation, profiles, appConfig.activeChatProfileId)
            val profile = profiles.firstOrNull { it.id == route.profileId } ?: appConfig.chatProfile()
            return if (route.model == profile.chatModel) profile else profile.copy(chatModel = route.model)
        }
    val imageProfile: ApiProfile get() = appConfig.imageProfile()
    val chatIllustrationProfile: ApiProfile? get() = appConfig.chatIllustrationProfile()
    var pendingIllustrationServiceEdit by mutableStateOf<ApiProfile?>(null)
        private set
    val searchProfile: ApiProfile get() = appConfig.searchProfile()
    val suggestionProfile: ApiProfile get() = appConfig.suggestionProfile()
    val allowXSearch: Boolean get() = appConfig.allowXSearch
    private fun searchBackendConfig(activeChat: ApiProfile = chatProfile): SearchBackendConfig? {
        val chatModel = activeChat.chatModel.trim()
        val configuredProfile = appConfig.searchProfile()
        val configuredModel = configuredProfile.searchModel.trim()
        // Gemini 与 DeepSeek 默认始终先由模型自己发起极速并发搜索，避免慢速双模型中转瓶颈
        if (chatModel.isGeminiModel() || chatModel.isDeepSeekModel()) {
            return SearchBackendConfig(
                profile = if (configuredModel.isNotBlank() && appConfig.allowXSearch) configuredProfile else activeChat,
                model = configuredModel.takeIf { it.isNotBlank() && appConfig.allowXSearch } ?: chatModel,
                allowXSearch = appConfig.allowXSearch && configuredModel.isNotBlank(),
                directSearch = true
            )
        }
        if (configuredModel.isNotBlank()) {
            val useDirect = configuredModel.isGeminiModel() || configuredModel.isDeepSeekModel()
            return SearchBackendConfig(configuredProfile, configuredModel, appConfig.allowXSearch, directSearch = useDirect)
        }
        if (!activeChat.usesResponses(chatModel) && chatModel.isNotBlank() && !chatModel.isDedicatedChatSearchModel()) {
            return SearchBackendConfig(activeChat, chatModel, allowXSearch = false, directSearch = true)
        }
        return null
    }
    val mangaAnalysisProfile: ApiProfile
        get() {
            val profile = appConfig.mangaAnalysisProfile()
            val model = profile.mangaAnalysisModel.ifBlank { profile.chatModel }
            return if (model == profile.mangaAnalysisModel) profile else profile.copy(mangaAnalysisModel = model)
        }

    val activeMangaTranslationPrompt: String
        get() = MangaTranslationPrompt.build(mangaTranslationTarget)

    fun activateMangaTranslation(target: MangaTranslationTarget = mangaTranslationTarget) {
        if (isReferenceLoading) return
        if (studioLazy.isInitialized()) studio.flush()
        mangaTranslationTarget = target
        imageWorkflow = ImageWorkflow.MangaTranslation
        imageSize = referenceImages.firstOrNull()?.let { canvasSizeForReference(it.width, it.height) } ?: "1024x1536"
        drawPrompt = MangaTranslationPrompt.build(target)
        imageError = null
        notice = if (referenceImages.isEmpty()) {
            "漫画翻译模式已启用，请添加 1–20 张漫画原图"
        } else {
            "漫画翻译模式已启用，可并发处理 ${referenceImages.size} 张"
        }
    }

    fun selectMangaTranslationTarget(target: MangaTranslationTarget) {
        activateMangaTranslation(target)
    }

    fun exitMangaTranslation() {
        if (isReferenceLoading) return
        imageWorkflow = ImageWorkflow.Standard
        imageError = null
        notice = if (studio.draft.prompt.isNotBlank()) "已恢复绘图草稿" else "已返回普通绘图"
    }

    internal fun useStudioDraft(draft: StudioDraft) {
        if (isReferenceLoading) return
        imageWorkflow = ImageWorkflow.Standard
        studio.update(draft)
        imageError = null
    }

    fun modelsFor(profileId: String): List<ApiModel> = modelCache[profileId] ?: profiles.firstOrNull { it.id == profileId }?.cachedModels.orEmpty()
    fun connectionFor(profileId: String): ConnectionUiState = connectionStates[profileId] ?: ConnectionUiState()

    fun createBlankProfile(): ApiProfile = ApiProfile(
        id = UUID.randomUUID().toString(), name = "新 API", baseUrl = "https://", chatModel = "", imageModel = ""
    )

    fun createOpenAiProfile(): ApiProfile = ApiProfile(
        id = UUID.randomUUID().toString(), name = "OpenAI GPT-5.6", baseUrl = "https://api.openai.com",
        chatModel = "gpt-5.6-sol", imageModel = "gpt-image-1",
        reasoningEffort = "high", promptCacheEnabled = true, promptCacheMode = "adaptive"
    )

    fun createLocalProfile(): ApiProfile = ApiProfile(
        id = UUID.randomUUID().toString(), name = "本地服务", baseUrl = "http://10.0.2.2:8000",
        chatModel = "", imageModel = ""
    )

    private fun sanitizeProfile(profile: ApiProfile): ApiProfile {
        val normalized = profile.normalized()
        val original = profiles.firstOrNull { it.id == profile.id }
        // Only an explicit certificate choice may add an anchor. Editing, duplicating and
        // importing profiles must not be able to attach one to an unrelated address.
        return if (original?.baseUrl == normalized.baseUrl) normalized.copy(
            serverTrust = original.serverTrust, reviewLegacyCertificate = original.reviewLegacyCertificate
        ) else normalized.copy(serverTrust = null, reviewLegacyCertificate = false)
    }

    fun saveProfile(profile: ApiProfile): Boolean = commitProfile(sanitizeProfile(profile))

    private fun commitProfile(cleaned: ApiProfile): Boolean {
        if (cleaned.id == suggestionProfile.id || cleaned.id == chatProfile.id) clearInputSuggestion()
        invalidateProfileTest(cleaned.id)
        val previous = appConfig.profiles.firstOrNull { it.id == cleaned.id }
        val exists = previous != null
        val connectionChanged = previous != null && !previous.normalized().hasSameTestConnection(cleaned)
        val profiles = if (exists) appConfig.profiles.map { if (it.id == cleaned.id) cleaned else it } else appConfig.profiles + cleaned
        val next = appConfig.copy(profiles = profiles)
        systemPromptSaveJob?.cancel()
        if (!store.save(next)) {
            notice = "暂时无法安全保存凭据，请解锁设备后重试。原配置已保留"
            return false
        }
        appConfig = next
        profilesWithUndecryptableKeys = store.profilesWithUndecryptableKeys()
        if (cleaned.cachedModels.isNotEmpty()) modelCache[cleaned.id] = cleaned.cachedModels else modelCache.remove(cleaned.id)
        if (connectionChanged && cleaned.cachedModels.isEmpty()) connectionStates[cleaned.id] = ConnectionUiState(title = "等待重新测试", detail = "连接参数已更新")
        else if (connectionStates[cleaned.id]?.phase == ConnectionPhase.Testing) {
            connectionStates[cleaned.id] = ConnectionUiState(
                title = if (cleaned.cachedModels.isEmpty()) "尚未验证" else "已缓存 ${cleaned.cachedModels.size} 个模型",
                detail = "配置已保存，可重新测试连接",
                latencyMs = cleaned.lastLatencyMs,
                modelCount = cleaned.cachedModels.size
            )
        }
        notice = if (exists) "已更新 ${cleaned.name}" else "已添加 ${cleaned.name}"
        return true
    }

    fun duplicateProfile(profileId: String) {
        val source = profiles.firstOrNull { it.id == profileId } ?: return
        saveProfile(source.copy(id = UUID.randomUUID().toString(), name = "${source.name} 副本"))
    }

    fun deleteProfile(profileId: String) {
        if (profiles.size <= 1) { notice = "至少需要保留一个 API 配置"; return }
        if (generatingProfileId == profileId) {
            notice = "当前对话正在使用此 API，请等待生成完成后再删除"
            return
        }
        if (profileId == suggestionProfile.id || profileId == chatProfile.id) clearInputSuggestion()
        invalidateProfileTest(profileId)
        val affectedConversationIds = conversations
            .filter { conversation ->
                resolveConversationRoute(conversation, profiles, appConfig.activeChatProfileId).profileId == profileId
            }
            .mapTo(hashSetOf()) { it.id }
        val remaining = profiles.filterNot { it.id == profileId }
        val fallbackProfile = remaining.first()
        appConfig = appConfig.copy(
            profiles = remaining,
            activeChatProfileId = if (appConfig.activeChatProfileId == profileId) fallbackProfile.id else appConfig.activeChatProfileId,
            activeImageProfileId = if (appConfig.activeImageProfileId == profileId) fallbackProfile.id else appConfig.activeImageProfileId,
            activeChatIllustrationProfileId = if (appConfig.activeChatIllustrationProfileId == profileId) "" else appConfig.activeChatIllustrationProfileId,
            activeMangaAnalysisProfileId = if (appConfig.activeMangaAnalysisProfileId == profileId) fallbackProfile.id else appConfig.activeMangaAnalysisProfileId,
            activeSearchProfileId = if (appConfig.activeSearchProfileId == profileId) fallbackProfile.id else appConfig.activeSearchProfileId
        )
        if (affectedConversationIds.isNotEmpty()) {
            conversations.indices.forEach { index ->
                val conversation = conversations[index]
                if (conversation.id in affectedConversationIds) {
                    conversations[index] = conversation.copy(
                        profileId = fallbackProfile.id,
                        model = fallbackProfile.chatModel
                    )
                }
            }
            scheduleConversationSave(conversations.toList())
        }
        modelCache.remove(profileId); connectionStates.remove(profileId)
        persist()
        // 历史对话被改路由到另一个配置算重大副作用，不能只说「已删除」。
        notice = if (affectedConversationIds.isNotEmpty()) {
            "API 配置已删除；${affectedConversationIds.size} 个使用它的对话已改用「${fallbackProfile.name}」· ${fallbackProfile.chatModel.ifBlank { "未选择模型" }}"
        } else {
            "API 配置已删除"
        }
    }

    fun selectChatProfile(profileId: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        if (isChatLoading) { notice = "请等待当前回复完成后再切换 API"; return }
        val model = if (chatProfile.id == profileId) chatProfile.chatModel else profile.chatModel
        bindCurrentConversationRoute(profile, model)
    }

    fun selectDefaultChatProfile(profileId: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        if (appConfig.activeChatProfileId == profile.id) return
        appConfig = appConfig.copy(activeChatProfileId = profile.id)
        persist()
        notice = "新对话与星岛默认使用 ${profile.name}"
    }

    fun selectDefaultChatModel(profileId: String, model: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        val selected = model.trim().takeIf { it.isNotBlank() } ?: return
        updateProfile(profile.id) { it.copy(chatModel = selected) }
        appConfig = appConfig.copy(activeChatProfileId = profile.id)
        persist()
        notice = "新对话与星岛默认使用 ${profile.name} · $selected"
    }

    fun selectImageProfile(profileId: String) {
        if (profiles.none { it.id == profileId }) return
        appConfig = appConfig.copy(activeImageProfileId = profileId)
        persist(); notice = "绘图已切换到 ${imageProfile.name}"
    }

    fun selectChatIllustrationProfile(profileId: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        appConfig = appConfig.copy(activeChatIllustrationProfileId = profile.id)
        persist()
        notice = "剧情插图服务已切换到 ${profile.name}"
    }

    fun requestIllustrationServiceEditor(createNew: Boolean = false) {
        val existing = if (createNew) null else chatIllustrationProfile
        pendingIllustrationServiceEdit = existing
            ?: createBlankProfile().copy(name = "剧情插图服务", imageModel = CHAT_ILLUSTRATION_MODEL)
    }

    fun consumeIllustrationServiceEditor() { pendingIllustrationServiceEdit = null }

    fun selectSearchProfile(profileId: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        appConfig = appConfig.copy(activeSearchProfileId = profileId)
        persist(); notice = "联网搜索后端已切换到 ${profile.name}"
    }

    fun selectSearchModel(profileId: String, model: String) {
        if (profiles.none { it.id == profileId }) return
        val selected = model.trim()
        updateProfile(profileId) { it.copy(searchModel = selected) }
        appConfig = appConfig.copy(activeSearchProfileId = profileId)
        persist()
        notice = if (selected.isBlank()) "已切换为模型自主极速搜索" else "辅助搜索模型已设置为 $selected"
    }

    fun selectSuggestionProfile(profileId: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        if (suggestionProfile.id != profileId) clearInputSuggestion()
        appConfig = appConfig.copy(activeSuggestionProfileId = profileId)
        persist(); notice = "输入建议已切换到 ${profile.name}"
    }

    fun selectSuggestionModel(profileId: String, model: String) {
        if (profiles.none { it.id == profileId }) return
        val selected = model.trim()
        if (suggestionProfile.id != profileId || suggestionProfile.suggestionModel != selected) clearInputSuggestion()
        updateProfile(profileId) { it.copy(suggestionModel = selected) }
        appConfig = appConfig.copy(activeSuggestionProfileId = profileId)
        persist(); notice = if (selected.isBlank()) "已关闭输入建议" else "输入建议模型已设置为 $selected"
    }

    fun setAllowXSearch(enabled: Boolean) {
        appConfig = appConfig.copy(allowXSearch = enabled)
        persist(); notice = if (enabled) "已允许联网后端使用 X Search" else "已关闭 X Search"
    }

    internal fun setServerTrust(profileId: String, expectedBaseUrl: String, trust: ServerTrust?): Boolean {
        val profile = profiles.firstOrNull { it.id == profileId && it.baseUrl == expectedBaseUrl }
        if (profile == null || (trust != null && trust.origin != profile.trustOrigin())) {
            notice = "服务地址已变更，请重新选择证书"
            return false
        }
        return commitProfile(profile.copy(serverTrust = trust, reviewLegacyCertificate = false, lastLatencyMs = null))
    }

    fun setModelContextWindow(profileId: String, model: String, window: Int) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        val id = model.trim().takeIf { it.isNotEmpty() } ?: return
        val limits = com.adong.adchat.data.ContextWindowPresets.apply(profile.modelContexts[id], window)
        if (profile.modelContexts[id] == limits) return
        updateProfile(profileId) { it.copy(modelContexts = it.modelContexts + (id to limits)) }
        persist()
        notice = "${com.adong.adchat.data.ContextWindowPresets.label(window)} 上下文已保存，下一次请求生效"
    }

    fun selectChatModel(profileId: String, model: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        val selectedModel = model.trim()
        if (selectedModel.isBlank()) return
        if (isChatLoading) { notice = "请等待当前回复完成后再切换模型"; return }
        bindCurrentConversationRoute(profile, selectedModel)
    }

    fun selectImageModel(profileId: String, model: String) {
        updateProfile(profileId) { it.copy(imageModel = model) }
        if (appConfig.activeImageProfileId != profileId) selectImageProfile(profileId) else persist()
    }

    fun selectMangaAnalysisModel(profileId: String, model: String) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        val selectedModel = model.trim()
        if (selectedModel.isBlank()) return
        updateProfile(profile.id) { it.copy(mangaAnalysisModel = selectedModel) }
        appConfig = appConfig.copy(activeMangaAnalysisProfileId = profile.id)
        persist()
        notice = "漫画辅助模型已切换到 ${profile.name} · $selectedModel"
    }

    fun setChatReasoningEffort(effort: String) {
        val normalized = effort.trim().takeIf { it in REASONING_EFFORTS } ?: REASONING_DEFAULT
        updateProfile(chatProfile.id) { it.copy(reasoningEffort = normalized) }
        persist()
    }

    /** 上下文长度与输出上限一起设置；window 为 null 表示恢复默认。 */
    fun setModelContextLimits(profileId: String, model: String, limits: ModelContextLimits?) {
        val profile = profiles.firstOrNull { it.id == profileId } ?: return
        val id = model.trim().takeIf { it.isNotEmpty() } ?: return
        if (profile.modelContexts[id] == limits) return
        updateProfile(profileId) { it.copy(modelContexts = if (limits == null) it.modelContexts - id else it.modelContexts + (id to limits)) }
        persist()
        notice = if (limits == null) {
            "已恢复默认上下文，下一次请求生效"
        } else {
            "上下文 ${ContextWindowPresets.label(limits.windowTokens)} · 输出 ${limits.outputTokens} Token 已保存，下一次请求生效"
        }
    }

    private data class PromptInjectionInitState(
        val enabled: Boolean,
        val preset: PromptInjectionPreset,
        val styleEnabled: Boolean,
        val styleVariant: NarrativeStyleVariant,
        val stylePack: NarrativeStylePack
    )

    /** Per dispatch only. Never attach prompt text to a persisted reply or reuse it on retry. */
    private data class ChatInjection(val preset: PromptInjectionPreset?, val style: NarrativeStylePack?)

    private fun currentChatInjection(): ChatInjection {
        val style = narrativeStylePack.takeIf { narrativeStylePackEnabled }
        return ChatInjection(
            PromptInjectionRuntime.resolveEffectivePreset(promptInjectionEnabled, promptInjectionPreset, style),
            style
        )
    }

    /** Immutable snapshot captured on the main thread for off-thread context estimation. */
    data class ContextUsageInput(
        val profile: ApiProfile,
        val systemPrompt: String,
        val messages: List<ChatMessage>,
        val draft: String = "",
        val draftAttachments: List<ChatImageAttachment> = emptyList(),
        val worldBooks: List<WorldBook> = emptyList(),
        val worldBookPlacement: ChatWorldBookPlacement = ChatWorldBookPlacement.BeforeHistory,
        val userName: String = "",
        val promptInjectionEnabled: Boolean = false,
        val promptInjectionPreset: PromptInjectionPreset? = null,
        val narrativeStylePack: NarrativeStylePack? = null
    )

    fun captureContextUsageInput(
        draft: String = "",
        draftAttachments: List<ChatImageAttachment> = emptyList()
    ): ContextUsageInput = ContextUsageInput(
        profile = turnProfile,
        systemPrompt = listOf(appConfig.systemPrompt, projectPrompt()).filter(String::isNotBlank).joinToString("\n\n"),
        messages = messages.toList(),
        draft = withTurnReferences(draft, turn.selected),
        draftAttachments = draftAttachments.toList(),
        worldBooks = activeChatWorldBooks(),
        worldBookPlacement = chatWorldBookPlacement,
        userName = appConfig.userName,
        promptInjectionEnabled = !isTemporaryChat && promptInjectionEnabled,
        promptInjectionPreset = promptInjectionPreset.takeUnless { isTemporaryChat },
        narrativeStylePack = if (!isTemporaryChat && narrativeStylePackEnabled) narrativeStylePack else null
    )

    fun computeContextUsage(input: ContextUsageInput) = estimateChatContext(input)

    /**
     * 输入框上的上下文进度。按真实会发送的内容估算：系统提示、历史（含被省略的整轮）、
     * 正在输入的草稿与图片、请求开销，并与该模型已配置的输入预算对比。
     */
    fun contextUsage(
        draft: String = "",
        draftAttachments: List<ChatImageAttachment> = emptyList()
    ): ContextUsage = computeContextUsage(captureContextUsageInput(draft, draftAttachments))

    fun setChatWebSearchEnabled(enabled: Boolean) {
        val profile = chatProfile
        val dedicatedOnly = !profile.usesResponses() && profile.chatModel.isDedicatedChatSearchModel() && searchBackendConfig() == null
        updateProfile(profile.id) {
            it.copy(
                webSearchEnabled = enabled,
                fileCreationEnabled = if (enabled && dedicatedOnly) false else it.fileCreationEnabled
            )
        }
        persist()
    }

    fun setChatFileCreationEnabled(enabled: Boolean) {
        val profile = chatProfile
        val dedicatedOnly = !profile.usesResponses() && profile.chatModel.isDedicatedChatSearchModel() && searchBackendConfig() == null
        updateProfile(profile.id) {
            it.copy(
                fileCreationEnabled = enabled,
                webSearchEnabled = if (enabled && dedicatedOnly) false else it.webSearchEnabled
            )
        }
        persist()
    }

    fun updateSystemPrompt(value: String) {
        if (appConfig.systemPrompt == value) return
        appConfig = appConfig.copy(systemPrompt = value)
        val snapshot = appConfig
        systemPromptSaveJob?.cancel()
        systemPromptSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(260)
            store.save(snapshot)
        }
    }

    /** 切换是否启用回车键直接发送消息；关闭时回车用于换行。 */
    fun setEnterToSend(enabled: Boolean) {
        if (appConfig.enterToSend == enabled) return
        appConfig = appConfig.copy(enterToSend = enabled)
        persist()
    }

    /** 首启询问称呼的填写；标记弹窗完成，之后不再打扰。 */
    fun setUserName(value: String) {
        appConfig = appConfig.copy(userName = value.trim().take(24), userNamePromptDone = true); persist()
    }

    /** 跳过首启称呼弹窗。 */
    fun skipUserNamePrompt() {
        if (!appConfig.userNamePromptDone) {
            appConfig = appConfig.copy(userNamePromptDone = true); persist()
        }
    }

    /** 切换主题；未知取值一律回到浅色，与持久化解码规则一致。 */
    fun setThemeMode(mode: String) {
        val normalized = mode.takeIf { it == THEME_MODE_DARK || it == THEME_MODE_SYSTEM } ?: THEME_MODE_ASTER
        if (appConfig.themeMode == normalized) return
        appConfig = appConfig.copy(themeMode = normalized)
        persist()
    }

    /** 切换主题家族；未知取值一律回到纸墨，与持久化解码规则一致。 */
    fun setThemeFamily(family: String) {
        val normalized = family.takeIf { it == THEME_FAMILY_LIQUID } ?: THEME_FAMILY_PAPER
        if (appConfig.themeFamily == normalized) return
        appConfig = appConfig.copy(themeFamily = normalized)
        persist()
    }

    fun setBillingCurrency(currency: String) {
        val normalized = currency.takeIf {
            it in setOf(BILLING_CURRENCY_CNY, BILLING_CURRENCY_USD, BILLING_CURRENCY_OFF)
        } ?: BILLING_CURRENCY_CNY
        if (appConfig.billingCurrency == normalized) return
        appConfig = appConfig.copy(billingCurrency = normalized)
        persist()
    }

    fun setCustomBillingRows(rows: List<String>, currency: String) {
        val cleaned = rows.map(String::trim).filter(String::isNotBlank).take(CUSTOM_BILLING_ROWS_MAX)
        val unit = if (currency == BILLING_CURRENCY_USD) BILLING_CURRENCY_USD else BILLING_CURRENCY_CNY
        if (appConfig.customBillingRows == cleaned && appConfig.customBillingCurrency == unit) return
        appConfig = appConfig.copy(customBillingRows = cleaned, customBillingCurrency = unit)
        persist()
    }

    fun testProfile(profile: ApiProfile, onUpdatedDraft: ((ApiProfile) -> Unit)? = null) {
        val tested = sanitizeProfile(profile)
        val epoch = invalidateProfileTest(tested.id)
        val savedAtStart = profiles.firstOrNull { it.id == tested.id }?.normalized()
        fun isCurrentTest(): Boolean {
            if (profileTestEpochs[tested.id] != epoch) return false
            val current = profiles.firstOrNull { it.id == tested.id }?.normalized()
            val expected = if (onUpdatedDraft == null) tested else savedAtStart
            return if (expected == null) current == null else current?.hasSameTestConnection(expected) == true
        }
        val invalidHeaders = tested.invalidExtraHeaderLines()
        val validationError = when {
            !tested.hasValidBaseUrl() -> "Base URL 需要包含完整的 http:// 或 https:// 主机地址"
            invalidHeaders.isNotEmpty() -> "额外请求头格式错误，请按每行一个名称和值填写"
            else -> null
        }
        onUpdatedDraft?.invoke(tested)
        if (!isCurrentTest()) return
        if (validationError != null) {
            connectionStates[tested.id] = ConnectionUiState(ConnectionPhase.Error, "配置不完整", validationError)
            return
        }
        connectionStates[tested.id] = ConnectionUiState(ConnectionPhase.Testing, "正在连接", "验证认证并获取模型列表…")
        val startedAt = SystemClock.elapsedRealtime()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = repository.fetchModels(tested)
                if (!isCurrentTest()) return@launch
                modelCache[tested.id] = result.models
                connectionStates[tested.id] = ConnectionUiState(
                    ConnectionPhase.Success,
                    "连接成功",
                    if (result.models.isEmpty()) "服务可访问，但模型列表为空" else "已同步 ${result.models.size} 个模型",
                    result.latencyMs,
                    result.models.size
                )
                if (onUpdatedDraft == null) {
                    updateProfile(tested.id) { mergeProfileTestResult(it, tested, result.models, result.latencyMs) }
                    persist()
                }
                notice = "${tested.name} 已获取 ${result.models.size} 个模型"
                onUpdatedDraft?.invoke(mergeProfileTestResult(tested, tested, result.models, result.latencyMs))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!isCurrentTest()) return@launch
                val raw = generateSequence<Throwable>(error) { it.cause }.joinToString(" ") { it.message.orEmpty() }
                val modelsEndpointUnavailable = raw.contains("HTTP 404", true) || raw.contains("HTTP 405", true)
                if (modelsEndpointUnavailable) {
                    val latency = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                    connectionStates[tested.id] = ConnectionUiState(
                        ConnectionPhase.Success,
                        "服务可访问",
                        "模型列表接口不可用，请手动填写模型 ID",
                        latency,
                        0
                    )
                    if (onUpdatedDraft == null) {
                        updateProfile(tested.id) { it.copy(lastLatencyMs = latency) }
                        persist()
                    }
                    notice = "${tested.name} 已连通，需手动填写模型"
                    onUpdatedDraft?.invoke(tested.copy(lastLatencyMs = latency))
                } else {
                    connectionStates[tested.id] = ConnectionUiState(ConnectionPhase.Error, "连接失败", friendlyError(error))
                }
            } finally {
                if (profileTestEpochs[tested.id] == epoch) profileTestJobs.remove(tested.id)
            }
        }
        profileTestJobs[tested.id] = job
        job.start()
    }

    private fun invalidateProfileTest(profileId: String): Long {
        val epoch = (profileTestEpochs[profileId] ?: 0L) + 1L
        profileTestEpochs[profileId] = epoch
        profileTestJobs.remove(profileId)?.cancel()
        return epoch
    }

    private fun ApiProfile.hasSameTestConnection(other: ApiProfile): Boolean =
        baseUrl == other.baseUrl && apiKey == other.apiKey && modelsPath == other.modelsPath &&
            extraHeaders == other.extraHeaders && apiFormat == other.apiFormat && serverTrust == other.serverTrust

    private fun mergeProfileTestResult(current: ApiProfile, tested: ApiProfile, models: List<ApiModel>, latency: Long): ApiProfile {
        val chatCandidate = models.firstOrNull { !it.id.isImageLike() }?.id
        val imageCandidate = models.firstOrNull { it.id.isImageLike() }?.id
        // Model selection may change independently while the connection test is running.
        fun fillUnchangedBlank(currentModel: String, testedModel: String, candidate: String?): String =
            if (testedModel.isBlank() && currentModel == testedModel) candidate ?: currentModel else currentModel
        return current.copy(
            cachedModels = models,
            lastLatencyMs = latency,
            chatModel = fillUnchangedBlank(current.chatModel, tested.chatModel, chatCandidate),
            imageModel = fillUnchangedBlank(current.imageModel, tested.imageModel, imageCandidate),
            mangaAnalysisModel = fillUnchangedBlank(current.mangaAnalysisModel, tested.mangaAnalysisModel, chatCandidate)
        )
    }

    fun discardProfileDraft(profileId: String) {
        invalidateProfileTest(profileId)
        val saved = profiles.firstOrNull { it.id == profileId }
        if (saved == null) {
            modelCache.remove(profileId)
            connectionStates.remove(profileId)
            return
        }
        if (saved.cachedModels.isNotEmpty()) {
            modelCache[profileId] = saved.cachedModels
            connectionStates[profileId] = ConnectionUiState(
                phase = ConnectionPhase.Idle,
                title = "已缓存 ${saved.cachedModels.size} 个模型",
                detail = "已恢复保存前的连接信息",
                latencyMs = saved.lastLatencyMs,
                modelCount = saved.cachedModels.size
            )
        } else {
            modelCache.remove(profileId)
            connectionStates[profileId] = ConnectionUiState()
        }
    }

    fun testActiveRoutes() {
        testProfile(chatProfile)
        if (imageProfile.id != chatProfile.id) testProfile(imageProfile)
        if (mangaAnalysisProfile.id != chatProfile.id && mangaAnalysisProfile.id != imageProfile.id) testProfile(mangaAnalysisProfile)
        if (searchProfile.searchModel.isNotBlank() && searchProfile.id !in setOf(chatProfile.id, imageProfile.id, mangaAnalysisProfile.id)) testProfile(searchProfile)
    }

    fun exportProfiles(includeApiKeys: Boolean): String = encodeProfiles(profiles, includeApiKeys)

    fun importProfiles(json: String): Result<Int> = runCatching {
        require(json.length <= 2 * 1024 * 1024) { "配置过大，请拆分后再导入" }
        val root = JSONObject(json)
        require(root.optString("format") == "adchat-profiles-v1") { "不是有效的 Aster 配置文件" }
        val array = root.optJSONArray("profiles") ?: throw IllegalArgumentException("配置中没有 profiles")
        val imported = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val baseUrl = item.optString("baseUrl").trim().trimEnd('/')
                if (!ApiProfile(baseUrl = baseUrl).hasValidBaseUrl()) continue
                add(ApiProfile(
                    id = UUID.randomUUID().toString(),
                    name = item.optString("name").ifBlank { "导入的 API" },
                    baseUrl = baseUrl,
                    apiKey = item.optString("apiKey"),
                    modelsPath = item.optString("modelsPath").ifBlank { "/v1/models" },
                    chatPath = item.optString("chatPath").ifBlank { "/v1/chat/completions" },
                    responsesPath = item.optString("responsesPath").ifBlank { "/v1/responses" },
                    reasoningEffort = item.optString("reasoningEffort").ifBlank { "medium" },
                    autoResumeStream = item.optBoolean("autoResumeStream", true),
                    promptCacheEnabled = item.optBoolean("promptCacheEnabled", true),
                    promptCacheMode = item.optString("promptCacheMode").ifBlank { "implicit" },
                    webSearchEnabled = item.optBoolean("webSearchEnabled", false),
                    fileCreationEnabled = item.optBoolean("fileCreationEnabled", false),
                    imagePath = item.optString("imagePath").ifBlank { "/v1/images/generations" },
                    imageEditPath = item.optString("imageEditPath").ifBlank { "/v1/images/edits" },
                    imageApiMode = item.optString("imageApiMode").ifBlank { IMAGE_API_MODE_AUTO },
                    modelContexts = com.adong.adchat.data.ModelContextSettings.decode(item.optJSONObject("modelContexts")),
                    chatModel = item.optString("chatModel"),
                    imageModel = item.optString("imageModel"),
                    mangaAnalysisModel = item.optString("mangaAnalysisModel"),
                    searchModel = item.optString("searchModel"),
                    suggestionModel = item.optString("suggestionModel"),
                    extraHeaders = item.optString("extraHeaders"),
                    apiFormat = item.optString("apiFormat").ifBlank { com.adong.adchat.data.API_FORMAT_OPENAI },
                    messagesPath = item.optString("messagesPath").ifBlank { "/v1/messages" }
                ))
            }
        }
        require(imported.isNotEmpty()) { "没有找到可导入的有效 API 配置" }
        val next = appConfig.copy(profiles = profiles + imported)
        systemPromptSaveJob?.cancel()
        require(store.save(next)) { "暂时无法安全保存凭据，原配置已保留。请解锁设备后重试" }
        appConfig = next
        profilesWithUndecryptableKeys = store.profilesWithUndecryptableKeys()
        // 导出时没勾「包含 API Key」导入回来就是空 Key，等到第一次 401 才发现太晚。
        val withoutKey = imported.count { it.apiKey.isBlank() }
        notice = if (withoutKey > 0) {
            "已导入 ${imported.size} 个 API 配置，其中 $withoutKey 个未包含 API Key，请在编辑中补齐"
        } else {
            "已导入 ${imported.size} 个 API 配置"
        }
        imported.size
    }
    private suspend fun awaitPromptInjectionLoaded() {
        if (!promptInjectionLoaded) {
            promptInjectionLoadJob?.join()
        }
    }

    fun setChatPromptInjectionEnabled(enabled: Boolean) {
        promptInjectionEnabledMutated = true
        promptInjectionStore.setEnabled(enabled)
        promptInjectionEnabled = enabled
    }

    fun updateNarrativeStylePackEnabled(enabled: Boolean) {
        narrativeStylePackEnabledMutated = true
        promptInjectionStore.setNarrativeStylePackEnabled(enabled)
        narrativeStylePackEnabled = enabled
        if (enabled && narrativeStylePack == null) {
            narrativeStylePack = promptInjectionStore.loadNarrativeStylePack(narrativeStylePackVariant)
        }
    }

    fun updateNarrativeStylePackVariant(variant: NarrativeStyleVariant) {
        narrativeStylePackVariantMutated = true
        promptInjectionStore.setNarrativeStylePackVariant(variant)
        narrativeStylePackVariant = variant
        narrativeStylePack = promptInjectionStore.loadNarrativeStylePack(variant)
    }

    fun togglePromptInjectionEntry(entryId: String) {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.toggleEntry(entryId)
        if (!promptInjectionEnabled) {
            promptInjectionEnabledMutated = true
            promptInjectionStore.setEnabled(true)
            promptInjectionEnabled = true
        }
    }

    fun updatePromptInjectionEntry(
        entryId: String,
        name: String,
        role: String,
        position: String,
        content: String,
        depth: Int = 0
    ) {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.updateEntryContent(entryId, name, role, position, content, depth)
        notice = "已保存注入条目"
    }

    fun addPromptInjectionEntry(
        name: String,
        role: String,
        position: String,
        content: String,
        depth: Int = 0
    ) {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.addEntry(name, role, position, content, depth)
        notice = "已添加注入条目"
    }

    fun movePromptInjectionEntry(entryId: String, delta: Int) {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.moveEntry(entryId, delta)
    }

    fun deletePromptInjectionEntry(entryId: String) {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.deleteEntry(entryId)
        notice = "已删除注入条目"
    }

    fun setPromptInjectionOptions(
        pureMode: Boolean,
        zeroWidthObfuscation: Boolean,
        preserveSystemPrompt: Boolean = promptInjectionPreset.preserveSystemPrompt,
        recentHistoryWindow: Int = promptInjectionPreset.recentHistoryWindow
    ) {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.setOptions(
            pureMode = pureMode,
            zeroWidthObfuscation = zeroWidthObfuscation,
            preserveSystemPrompt = preserveSystemPrompt,
            recentHistoryWindow = recentHistoryWindow
        )
    }

    fun applyPromptInjectionProfile(profile: InjectionModeProfile) {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.applyModeProfile(profile)
        notice = "已切换为「${profile.title}」策略"
    }

    fun exportPromptInjectionJson(): String = promptInjectionStore.exportPresetJson()

    fun importPromptInjectionJson(rawJson: String): Boolean {
        val result = promptInjectionStore.importPresetJson(rawJson)
        return result.fold(
            onSuccess = { imported ->
                promptInjectionPresetMutationVersion++
                promptInjectionPreset = imported
                notice = "已导入预设「${imported.name}」（共 ${imported.entries.size} 项）"
                true
            },
            onFailure = { error ->
                notice = "导入失败：${error.message ?: "JSON 格式无效"}"
                false
            }
        )
    }

    fun resetPromptInjectionPreset() {
        promptInjectionPresetMutationVersion++
        promptInjectionPreset = promptInjectionStore.resetToDefault()
        notice = "已重置 Ny-Gemini 越狱演示预设为默认状态"
    }

    fun refreshPromptInjectionAnchors() {
        PromptInjectionRuntime.clearSessionHeaders()
        notice = "已刷新隧道会话锚点，下次发送将使用全新会话指纹"
    }

    /* ---------------- shared world books (Chat) ---------------- */

    private suspend fun refreshLorebooksFromStore() {
        val (books, chatGlobals, placementWire) = withContext(Dispatchers.IO) {
            Triple(lorebookStore.list(), lorebookStore.chatGlobalIds(), lorebookStore.chatPlacement())
        }
        lorebooks = books
        chatGlobalLorebookIds = chatGlobals
        chatWorldBookPlacement = ChatWorldBookPlacement.fromWire(placementWire)
        lorebookRevision++
    }

    private suspend fun awaitLorebooksLoaded() {
        if (!lorebooksLoaded) {
            lorebooksLoadJob?.join()
        }
    }

    fun activeChatWorldBooks(): List<WorldBook> {
        val byId = lorebooks.associateBy { it.id }
        return activeChatLorebookIds.filterNot { it in turn.excluded }.mapNotNull { byId[it]?.book }
    }

    /** Lightweight activation preview for the Prompt Injection sheet and Chat tools summary. */
    fun activeChatWorldBookPreview(): ChatWorldBookActivation {
        val books = activeChatWorldBooks()
        if (books.isEmpty()) return ChatWorldBookActivation()
        return ChatWorldBookEngine.activate(
            books = books,
            history = messages.toList(),
            userName = appConfig.userName,
            placement = chatWorldBookPlacement,
            inputBudgetTokens = chatProfile.contextLimits(chatProfile.chatModel)?.inputTokens
        )
    }

    suspend fun importLorebook(bytes: ByteArray, fileName: String, bindToChat: Boolean = true): String {
        awaitLorebooksLoaded()
        val saved = withContext(Dispatchers.IO) {
            val parsed = RpLorebookStore.parseFile(bytes.toString(Charsets.UTF_8), fileName)
            lorebookStore.save(parsed)
        }
        refreshLorebooksFromStore()
        if (bindToChat) setConversationLorebook(saved.id, true)
        return saved.name
    }

    fun setConversationLorebook(bookId: String, bound: Boolean) {
        if (!conversationsLoaded || isTemporaryChat) return
        val id = activeConversationId
        if (id == null) {
            val next = newConversationLorebookIds.toMutableList().apply { remove(bookId); if (bound) add(bookId) }
            newConversationLorebookIds = next
            lorebookRevision++
            scheduleSessionSave(immediate = true)
        } else {
            val index = conversations.indexOfFirst { it.id == id }
            if (index < 0) return
            val next = conversations[index].lorebookIds.toMutableList().apply { remove(bookId); if (bound) add(bookId) }
            conversations[index] = conversations[index].copy(lorebookIds = next)
            lorebookRevision++
            scheduleConversationSave(conversations.toList())
        }
    }

    fun setChatGlobalLorebook(bookId: String, enabled: Boolean) {
        val next = chatGlobalLorebookIds.toMutableSet().apply { if (enabled) add(bookId) else remove(bookId) }
        chatGlobalLorebookIds = next
        lorebookRevision++
        viewModelScope.launch(Dispatchers.IO) {
            lorebookStore.setChatGlobal(bookId, enabled)
        }
    }

    fun updateChatWorldBookPlacement(placement: ChatWorldBookPlacement) {
        if (chatWorldBookPlacement == placement) return
        chatWorldBookPlacement = placement
        lorebookRevision++
        viewModelScope.launch(Dispatchers.IO) {
            lorebookStore.setChatPlacement(placement.wire)
        }
    }

    fun renameLorebook(bookId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        lorebookSaveJobs.remove(bookId)?.cancel()
        pendingLorebookSaves.remove(bookId)
        lorebooks = lorebooks.map { if (it.id == bookId) it.copy(name = trimmed) else it }
        lorebookRevision++
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val existing = lorebookStore.get(bookId) ?: return@withContext
                lorebookStore.save(existing.copy(name = trimmed))
            }
            refreshLorebooksFromStore()
        }
    }

    fun deleteLorebook(bookId: String) {
        lorebookSaveJobs.remove(bookId)?.cancel()
        pendingLorebookSaves.remove(bookId)
        if (bookId in newConversationLorebookIds) {
            newConversationLorebookIds = newConversationLorebookIds - bookId
            scheduleSessionSave(immediate = true)
        }
        var convChanged = false
        for (i in conversations.indices) {
            if (bookId in conversations[i].lorebookIds) {
                conversations[i] = conversations[i].copy(lorebookIds = conversations[i].lorebookIds - bookId)
                convChanged = true
            }
        }
        if (convChanged) scheduleConversationSave(conversations.toList())
        chatGlobalLorebookIds = chatGlobalLorebookIds - bookId
        lorebooks = lorebooks.filterNot { it.id == bookId }
        lorebookRevision++
        viewModelScope.launch(Dispatchers.IO) {
            lorebookStore.delete(bookId)
        }
    }

    /** Optimistically flips one entry and coalesces disk serialization so rapid blue-light picking stays smooth. */
    fun setLorebookEntryEnabled(bookId: String, index: Int, enabled: Boolean) {
        val target = lorebooks.firstOrNull { it.id == bookId } ?: return
        val entries = target.book.entries
        if (index !in entries.indices || entries[index].enabled == enabled) return
        val updatedEntries = entries.toMutableList().apply { this[index] = this[index].copy(enabled = enabled) }
        val updatedBook = target.copy(book = target.book.copy(entries = updatedEntries))
        lorebooks = lorebooks.map { if (it.id == bookId) updatedBook else it }
        lorebookRevision++
        scheduleLorebookSave(updatedBook)
    }

    /** Batch-enables or disables all entries in one book (single atomic write). */
    fun setLorebookAllEntriesEnabled(bookId: String, enabled: Boolean) {
        val target = lorebooks.firstOrNull { it.id == bookId } ?: return
        val updatedEntries = target.book.entries.map { if (it.enabled == enabled) it else it.copy(enabled = enabled) }
        val updatedBook = target.copy(book = target.book.copy(entries = updatedEntries))
        lorebooks = lorebooks.map { if (it.id == bookId) updatedBook else it }
        lorebookRevision++
        scheduleLorebookSave(updatedBook, immediate = true)
    }

    private fun scheduleLorebookSave(book: RpLorebook, immediate: Boolean = false) {
        pendingLorebookSaves[book.id] = book
        lorebookSaveJobs.remove(book.id)?.cancel()
        lorebookSaveJobs[book.id] = viewModelScope.launch(Dispatchers.IO) {
            if (!immediate) delay(220)
            lorebookStore.save(book)
            withContext(Dispatchers.Main) {
                if (pendingLorebookSaves[book.id] === book) {
                    pendingLorebookSaves.remove(book.id)
                }
                lorebookSaveJobs.remove(book.id)
            }
        }
    }

    private fun flushPendingLorebookSavesBlocking() {
        val snapshot = pendingLorebookSaves.values.toList()
        lorebookSaveJobs.values.forEach { it.cancel() }
        lorebookSaveJobs.clear()
        pendingLorebookSaves.clear()
        snapshot.forEach { lorebookStore.save(it) }
    }

    fun updateChatInput(value: String) {
        if (!conversationsLoaded) return
        chatInput = value
        // 建议只服务于空输入框：一旦用户动手改输入内容，预测即作废（含在途请求）。
        clearInputSuggestion()
        if (isTemporaryChat) return
        val key = currentChatKey()
        if (value.isBlank()) chatDrafts.remove(key) else chatDrafts[key] = value
        scheduleSessionSave()
    }

    fun attachChatDocument(uri: Uri) {
        if (!conversationsLoaded || isTemporaryChat || isChatAttachmentLoading || isViewingGeneration) return
        clearInputSuggestion()
        val conversation = activeConversationId
        isChatAttachmentLoading = true
        viewModelScope.launch {
            try {
                val (name, text) = withContext(Dispatchers.IO) { DocumentImport.readContent(getApplication(), uri) }
                check(activeConversationId == conversation) { "对话已切换，请在目标对话重新选择文件" }
                if (appendReference(ChatFileAttachment(name = name, mimeType = "text/plain", content = text))) {
                    notice = "已加入本轮资料 · ${text.length} 字符"
                }
            } catch (e: Exception) { notice = e.message ?: "文件读取失败" }
            finally { isChatAttachmentLoading = false }
        }
    }

    fun attachChatImages(uris: List<Uri>) {
        if (!conversationsLoaded || isChatAttachmentLoading || isViewingGeneration) return
        val temporary = isTemporaryChat
        clearInputSuggestion()
        val remaining = (MAX_CHAT_IMAGES - chatAttachments.size).coerceAtLeast(0)
        if (remaining == 0) {
            notice = "最多添加 $MAX_CHAT_IMAGES 张图片"
            return
        }
        val existingUris = chatAttachments.mapTo(hashSetOf()) { it.uri }
        val candidates = uris.asSequence()
            .distinctBy(Uri::toString)
            .filterNot { it.toString() in existingUris }
            .take(remaining)
            .toList()
        // 已经跳出上限的部分要说出来，否则用户只看到「已添加 2 张」，以为剩下的也在路上。
        val skipped = uris.asSequence().distinctBy(Uri::toString)
            .filterNot { it.toString() in existingUris }.count() - candidates.size
        if (candidates.isEmpty()) {
            if (skipped > 0) notice = "另 $skipped \u5f20\u8d85\u51fa $MAX_CHAT_IMAGES \u5f20\u4e0a\u9650\uff0c\u672a\u6dfb\u52a0"
            return
        }
        val conversation = activeConversationId
        isChatAttachmentLoading = true
        viewModelScope.launch {
            val results = withContext(Dispatchers.IO) {
                candidates.map { uri -> runCatching { loadChatImage(uri, cache = !temporary) } }
            }
            val loaded = results.mapNotNull(Result<ChatImageAttachment>::getOrNull)
            val failures = results.count(Result<ChatImageAttachment>::isFailure)
            if (activeConversationId != conversation) {
                isChatAttachmentLoading = false
                notice = "对话已切换，请在目标对话重新选择图片"
                return@launch
            }
            loaded.forEach { attachment ->
                if (!temporary) persistReadPermission(attachment.uri)
                chatAttachments += attachment
            }
            if (!temporary) chatSessionStore.saveDraftImages(currentChatKey(), chatAttachments)
            isChatAttachmentLoading = false
            notice = when {
                loaded.isNotEmpty() && failures > 0 -> "已添加 ${loaded.size} 张图片，$failures 张读取失败"
                loaded.isNotEmpty() && skipped > 0 -> "已添加 ${loaded.size} 张图片，另 $skipped 张超出 $MAX_CHAT_IMAGES 张上限未添加"
                loaded.isNotEmpty() -> "已添加 ${loaded.size} 张图片"
                else -> "图片读取失败，请重新选择"
            }
        }
    }

    fun removeChatImage(id: String) {
        chatAttachments.indexOfFirst { it.id == id }
            .takeIf { it >= 0 }
            ?.let { index ->
                chatAttachments.removeAt(index)
                if (!isTemporaryChat) chatSessionStore.saveDraftImages(currentChatKey(), chatAttachments)
            }
    }

    fun sendMessage(textOverride: String? = null, attachmentsOverride: List<ChatImageAttachment>? = null) {
        submitMessage(textOverride, attachmentsOverride = attachmentsOverride)
    }

    private fun submitMessage(
        textOverride: String?,
        assistantSeed: ChatMessage? = null,
        systemNote: Boolean = false,
        attachmentsOverride: List<ChatImageAttachment>? = null,
        referenceOverride: List<ChatFileAttachment> = emptyList(),
        retry: Resubmission? = null
    ) {
        if (!conversationsLoaded) return
        val temporary = isTemporaryChat
        val fromComposer = textOverride == null
        val snapshot = retry?.reply?.requestSelection
        val currentTurn = if (fromComposer) turn else TurnContext()
        val references = if (fromComposer) currentTurn.selected else referenceOverride
        val text = (textOverride ?: chatInput).trim().ifBlank { if (references.isEmpty()) "" else "请阅读所附资料。" }
        val project = activeProject
        val materialIds = snapshot?.materials ?: if (fromComposer) projectMaterials.map { it.id }
            else project?.materials.orEmpty().filter { it.enabled }.map { it.id }
        val projectContext = project?.contextText(materialIds.toSet()).orEmpty()
        val bookIds = snapshot?.books ?: activeChatLorebookIds.filterNot { it in currentTurn.excluded }
        val attachments = attachmentsOverride ?: if (fromComposer) chatAttachments.toList() else emptyList()
        if ((text.isEmpty() && attachments.isEmpty()) || isChatLoading || isChatAttachmentLoading) return
        // 发送即作废上一条建议：在途请求直接取消，建议条也不能撑到新回复生成期间。
        clearInputSuggestion()
        val route = retry?.profile ?: currentTurn.resolve(chatProfile, profiles)
        val profile = if (temporary) route.copy(promptCacheEnabled = false) else route
        val selectedService = currentTurn.profileId ?: temporaryRoute?.profileId
        if (selectedService != null && selectedService != profile.id) {
            notice = "临时选择的服务已移除，请重新选择模型"
            return
        }
        if (!profile.hasValidBaseUrl() || profile.chatModel.isBlank()) {
            notice = "请先连接服务，草稿已保留"
            return
        }
        val model = profile.chatModel
        val delegatedSearch = if (profile.webSearchEnabled) searchBackendConfig(profile) else null
        val requestProtocol = when {
            profile.usesAnthropicMessages() -> "Anthropic Messages"
            profile.usesResponses() -> "OpenAI Responses"
            else -> "OpenAI-compatible Chat Completions"
        }
        // A file-preserving regeneration may already have opened a branch. Consume a one-off
        // choice on its original draft only, leaving unsent text, files and exclusions intact.
        retry?.draftKey?.let { key ->
            turnDrafts[key] = turnDrafts[key].copy(
                profileId = null, model = null, effort = null, search = null, files = null
            )
        }
        if (fromComposer) {
            if (!temporary && currentTurn != TurnContext()) turnDrafts[currentChatKey()] = currentTurn.afterSend()
            clearCurrentDraft()
            chatAttachments.clear()
        }
        messages += ChatMessage(
            role = "user",
            content = text,
            attachments = attachments,
            references = references,
            isContinuation = systemNote
        )
        persistCurrentConversation()
        val illustrationConversationId = requireNotNull(temporaryChatId ?: activeConversationId)
        val illustrateReply = chatIllustrationsEnabled
        val illustrationImageProfile = chatIllustrationProfile
        val illustrationCreativeContext = appConfig.systemPrompt.take(6_000)
        val history = messages.toList()
        val requestMessages = if (references.isEmpty()) history else history.dropLast(1) +
            history.last().copy(content = withTurnReferences(text, references))
        val assistantId = ChatMessageIds.next()
        val streamingMessage = ChatMessage(
            id = assistantId, role = "assistant", content = "", isStreaming = true,
            profileName = profile.name, model = model,
            requestSelection = ChatRequestSelection.capture(
                profile, project, materialIds, bookIds,
                retryWithTurnModel = retry?.oneOff ?: (currentTurn.profileId != null)
            ),
            requestProtocol = requestProtocol,
            reasoningEffort = profile.reasoningEffort,
            requestWebSearchEnabled = profile.webSearchEnabled,
            requestFileCreationEnabled = profile.fileCreationEnabled,
            delegatedSearchProfileName = delegatedSearch?.profile?.name.orEmpty(),
            delegatedSearchModel = delegatedSearch?.model.orEmpty(),
            xSearchEnabled = if (delegatedSearch != null) delegatedSearch.allowXSearch else null,
            previousContent = assistantSeed?.previousContent.orEmpty(),
            previousReasoning = assistantSeed?.previousReasoning.orEmpty()
        )
        messages += streamingMessage
        val recoveryConversationId = illustrationConversationId
        val recoveryBase = conversations.firstOrNull { it.id == recoveryConversationId }
        val systemPrompt = listOf(
            appConfig.systemPrompt,
            projectContext,
            NARRATIVE_NAME_MARK_INSTRUCTION,
            COVER_IMAGE_INSTRUCTION.takeIf { profile.webSearchEnabled }.orEmpty()
        ).filter(String::isNotBlank).joinToString("\n\n")
        val searchBackend = searchBackendConfig(profile)
        // Bind prompts to the same submission as the model, before any history or image I/O.
        val injectionAtSend = if (!temporary && promptInjectionLoaded) currentChatInjection() else null
        val userName = appConfig.userName
        val worldPlacement = chatWorldBookPlacement
        val requestCacheKey = "adchat-$recoveryConversationId"
        generatingConversationId = recoveryConversationId
        generatingProfileId = profile.id
        generationReply = streamingMessage
        // Streaming data belongs to the request, even when a different chat is on screen.
        fun replaceReply(transform: (ChatMessage) -> ChatMessage) {
            val next = generationReply?.takeIf { it.id == assistantId }?.let(transform) ?: return
            generationReply = next
            if (isViewingGeneration) replaceMessage(assistantId) { next }
        }
        chatStopRequested = false
        chatJob = viewModelScope.launch {
            val streamed = StringBuilder()
            val reasoned = StringBuilder()
            var lastUiPushAt = 0L
            var lastRecoveryAt = 0L
            var checkpointEnabled = !temporary
            var lastReasoningPushAt = 0L
            var automaticRecoveryCount = 0
            var summarizeTitle = false

            // The last user turn can still be in the asynchronous save queue. Capture its full
            // conversation route here, including metadata independent of a single-turn model.
            suspend fun checkpoint(now: Long) {
                if (!checkpointEnabled || recoveryBase == null ||
                    (lastRecoveryAt != 0L && now - lastRecoveryAt < STREAM_RECOVERY_INTERVAL_MS)) return
                if (streamed.isBlank() && reasoned.isBlank()) return
                lastRecoveryAt = now
                val partial = streamingMessage.copy(
                    content = streamed.toString(),
                    reasoning = reasoned.toString(),
                    isStreaming = false,
                    isInterrupted = true,
                    streamRecoveryCount = automaticRecoveryCount
                )
                try {
                    withContext(Dispatchers.IO) {
                        conversationStore.saveStreamRecovery(
                            recoveryBase.copy(messages = history + partial, updatedAt = System.currentTimeMillis())
                        )
                    }
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    checkpointEnabled = false
                    withContext(Dispatchers.Main.immediate) {
                        notice = "本次回复无法保存断点，生成将继续，请检查本机剩余空间"
                    }
                }
            }
            try {
                val injection = if (temporary) null else injectionAtSend ?: run {
                    awaitPromptInjectionLoaded()
                    currentChatInjection()
                }
                val activeStylePack = injection?.style
                awaitLorebooksLoaded()
                val activeBooks = bookIds.mapNotNull { id -> lorebooks.firstOrNull { it.id == id }?.book }
                val worldBudgetTokens = profile.contextLimits(model)?.inputTokens?.let {
                    (it - (activeStylePack?.estimatedTokens ?: 0)).coerceAtLeast(1024)
                }
                val worldActivation = withContext(Dispatchers.Default) {
                    ChatWorldBookEngine.activate(
                        books = activeBooks,
                        history = history,
                        userName = userName,
                        placement = worldPlacement,
                        inputBudgetTokens = worldBudgetTokens
                    )
                }
                if (worldActivation.omittedByBudget > 0) {
                    notice = "世界书已激活 ${worldActivation.activatedNames.size} 条，另有 ${worldActivation.omittedByBudget} 条因超出上下文预算未注入"
                }
                val preflightSystem = if (worldActivation.isEmpty && (activeStylePack == null || activeStylePack.isEmpty)) {
                    systemPrompt
                } else {
                    listOf(
                        systemPrompt,
                        PromptInjectionRuntime.formatWorldInfoBlock(worldActivation.entries),
                        activeStylePack?.combinedContent.orEmpty()
                    )
                        .filter(String::isNotBlank)
                        .joinToString("\n\n")
                }
                val preparedHistory = withContext(Dispatchers.IO) {
                    prepareChatHistory(requestMessages, preflightSystem, profile.contextLimits(model), cacheImages = !temporary)
                }
                if (preparedHistory.skippedUnavailableImages > 0) {
                    notice = "历史消息中有 ${preparedHistory.skippedUnavailableImages} 张图片已失效，已自动跳过并继续发送"
                }
                val requestHistory = preparedHistory.history
                val result = repository.streamChat(
                    profile = profile,
                    model = model,
                    systemPrompt = systemPrompt,
                    history = requestHistory,
                    cacheKey = requestCacheKey,
                    skillsAllowed = !temporary,
                    projectSkills = project?.skillSources.orEmpty().toSet(),
                    searchBackend = searchBackend,
                    injectionPreset = injection?.preset,
                    worldEntries = worldActivation.entries,
                    userName = userName.ifBlank { "User" },
                    onContextTrim = { count -> withContext(Dispatchers.Main) { notice = "本次已省略最早的 $count 轮对话以适配模型上下文；本地记录仍保留。" } },
                    onRecovery = { event ->
                        automaticRecoveryCount = maxOf(automaticRecoveryCount, event.attempt)
                        withContext(Dispatchers.Main.immediate) {
                            replaceReply {
                                it.copy(
                                    isRecovering = event.reconnecting,
                                    streamRecoveryCount = automaticRecoveryCount
                                )
                            }
                        }
                    },
                    onToolActivity = { activity ->
                        withContext(Dispatchers.Main.immediate) {
                            replaceReply { message ->
                                val activities = message.toolActivities.toMutableList()
                                val index = activities.indexOfFirst { it.id == activity.id }
                                if (index >= 0) activities[index] = activity else activities += activity
                                message.copy(toolActivities = activities)
                            }
                        }
                    },
                    onAskUser = { prompt -> awaitQuestion(prompt) },
                    onReasoning = { chunk ->
                        reasoned.append(chunk)
                        val now = SystemClock.elapsedRealtime()
                        if (lastReasoningPushAt == 0L || now - lastReasoningPushAt >= REASONING_UI_INTERVAL_MS) {
                            lastReasoningPushAt = now
                            val snapshot = reasoned.toString()
                            withContext(Dispatchers.Main.immediate) {
                                replaceReply { it.copy(reasoning = snapshot, isStreaming = true) }
                            }
                        }
                        checkpoint(now)
                    }
                ) { delta ->
                    streamed.append(delta)
                    val now = SystemClock.elapsedRealtime()
                    if (lastUiPushAt == 0L || now - lastUiPushAt >= streamUiIntervalMs(streamed.length)) {
                        lastUiPushAt = now
                        val snapshot = streamed.toString()
                        withContext(Dispatchers.Main.immediate) {
                            replaceReply { it.copy(content = snapshot, isStreaming = true) }
                        }
                    }
                    checkpoint(now)
                }
                replaceReply {
                    it.copy(
                        content = result.text,
                        // 续传场景下 result.reasoning 只含续传部分，保留界面上较长的那份思考记录。
                        reasoning = if (result.reasoning.length >= reasoned.length) result.reasoning else reasoned.toString(),
                        isStreaming = false,
                        isInterrupted = !result.outputComplete,
                        isStopped = false,
                        isRecovering = false,
                        streamRecoveryCount = maxOf(automaticRecoveryCount, result.usage.streamRecoveryCount),
                        usage = result.usage,
                        citations = result.citations,
                        generatedFiles = result.generatedFiles.map { file ->
                            ChatFileAttachment(name = file.name, mimeType = file.mimeType, content = file.content, encoding = file.encoding)
                        },
                        toolActivities = result.toolActivities
                    )
                }
                if (!temporary) {
                    val usage = ChatUsageRecord(
                        id = "chat:$recoveryConversationId:$assistantId",
                        conversationId = recoveryConversationId,
                        createdAt = System.currentTimeMillis(),
                        profileName = profile.name, model = model, usage = result.usage
                    )
                    viewModelScope.launch {
                        val saved = withContext(NonCancellable) { usageStore.record(usage) }
                        if (!saved) notice = "本次用量未能保存，请检查本机剩余空间"
                    }
                }
                summarizeTitle = result.outputComplete && !temporary
                if (!result.outputComplete) notice = "回复未确认完整结束，已保留内容，可继续生成。"
            } catch (error: Throwable) {
                val partial = streamed.toString().trimEnd()
                val reasonedText = reasoned.toString().trimEnd()
                when {
                    chatStopRequested -> {
                        if (partial.isBlank() && reasonedText.isBlank()) {
                            generationReply = assistantSeed?.copy(illustration = null, isStreaming = false)
                            notice = "\u5df2\u505c\u6b62\u751f\u6210"
                        } else {
                            replaceReply {
                                it.copy(
                                    content = partial,
                                    reasoning = reasonedText.ifBlank { it.reasoning },
                                    isError = false,
                                    isStreaming = false,
                                    isInterrupted = false,
                                    isStopped = true,
                                    isRecovering = false,
                                    streamRecoveryCount = automaticRecoveryCount
                                )
                            }
                            notice = "\u5df2\u505c\u6b62\u751f\u6210\uff0c\u5e76\u4fdd\u7559\u5168\u90e8\u5df2\u751f\u6210\u5185\u5bb9"
                        }
                    }
                    error is CancellationException -> {
                        if (partial.isNotBlank() || reasonedText.isNotBlank()) {
                            replaceReply {
                                it.copy(
                                    content = partial,
                                    reasoning = reasonedText.ifBlank { it.reasoning },
                                    isError = false,
                                    isStreaming = false,
                                    isInterrupted = true,
                                    isStopped = false,
                                    isRecovering = false,
                                    streamRecoveryCount = automaticRecoveryCount
                                )
                            }
                        }
                        throw error
                    }
                    partial.isNotBlank() || reasonedText.isNotBlank() -> {
                        replaceReply {
                            it.copy(
                                content = partial,
                                reasoning = reasonedText.ifBlank { it.reasoning },
                                isError = false,
                                isStreaming = false,
                                isInterrupted = true,
                                isStopped = false,
                                isRecovering = false,
                                streamRecoveryCount = automaticRecoveryCount
                            )
                        }
                        notice = if (automaticRecoveryCount > 0) {
                            "\u5b89\u5168\u7eed\u4f20\u540e\u4ecd\u4e2d\u65ad\uff0c\u5df2\u4fdd\u7559\u5168\u90e8\u5df2\u751f\u6210\u5185\u5bb9"
                        } else {
                            "\u6d41\u5f0f\u8fde\u63a5\u4e2d\u65ad\uff0c\u5df2\u4fdd\u7559\u5168\u90e8\u5df2\u751f\u6210\u5185\u5bb9"
                        }
                    }
                    else -> {
                        val anthropicApi = profile.usesAnthropicMessages(model)
                        val protocol = when {
                            anthropicApi -> "Messages"
                            profile.usesResponses(model) -> "Responses"
                            else -> "Chat Completions"
                        }
                        val endpoint = when {
                            anthropicApi -> profile.messagesPath
                            profile.usesResponses(model) -> profile.responsesPath
                            else -> profile.chatPath
                        }
                        replaceReply {
                            it.copy(
                                content = if (error is ChatPreflightException) friendlyError(error) else
                                    friendlyError(error) + "\n\n[$model · $protocol · ${profile.baseUrl.trimEnd('/')}$endpoint]",
                                failedBeforeDispatch = error is ChatPreflightException,
                                isError = true,
                                isStreaming = false,
                                isInterrupted = false,
                                isStopped = false,
                                isRecovering = false,
                                streamRecoveryCount = automaticRecoveryCount
                            )
                        }
                    }
                }
            } finally {
                replaceReply { message ->
                    message.copy(toolActivities = message.toolActivities.map { activity ->
                        if (activity.status == TOOL_STATUS_RUNNING) {
                            activity.copy(
                                label = "${activity.label.removePrefix("正在").removePrefix("等待模型")}未完成",
                                status = TOOL_STATUS_FAILED
                            )
                        } else activity
                    })
                }
                finishGeneration(recoveryConversationId, assistantId, temporary)
                generatingConversationId = null
                generatingProfileId = null
                generationReply = null
                chatStopRequested = false
                chatJob = null
                // 只在流式请求自然跑完时预测下一句；出错、停止、取消的收尾不触发。
                if (summarizeTitle) {
                    if (illustrateReply && conversations.firstOrNull { it.id == illustrationConversationId }?.illustrationsEnabled == true) {
                        if (illustrationImageProfile != null) {
                            startChatIllustration(illustrationConversationId, assistantId, profile, illustrationImageProfile, illustrationCreativeContext)
                        } else notice = "请在剧情插图设置中单独配置绘图服务"
                    }
                    if (activeConversationId == recoveryConversationId) scheduleInputSuggestion()
                    scheduleTitleSummary(recoveryConversationId, profile)
                }
            }
        }
    }

    private fun finishGeneration(owner: String, assistantId: Long, temporary: Boolean) {
        val index = conversations.indexOfFirst { it.id == owner }
        val existing = conversations.getOrNull(index)
        if (!temporary && existing == null) return
        // Start from the latest stored prefix so concurrent illustration and metadata changes survive.
        val completed = existing?.messages?.toMutableList()
            ?: messages.filterNot { it.id == assistantId }.toMutableList()
        val reply = generationReply?.takeUnless { it.isStreaming }
        if (reply != null) {
            completed += reply
        } else if (completed.lastOrNull()?.isContinuation == true) {
            completed.removeAt(completed.lastIndex)
            if (completed.lastOrNull()?.role == "assistant") {
                completed[completed.lastIndex] = completed.last().copy(isStopped = true, isInterrupted = false)
            }
        }
        if (isViewingGeneration && messages.toList() != completed) {
            messages.clear()
            messages.addAll(completed)
        }
        if (existing != null) {
            conversations[index] = existing.copy(messages = completed, updatedAt = System.currentTimeMillis())
            sortAndSaveConversations(clearRecoveryMessageId = assistantId)
        }
    }

    /** 回复结束后后台预测用户的下一句输入；切换会话/再次发送时旧的预测直接作废。 */
    private fun scheduleInputSuggestion() {
        clearInputSuggestion()
        val profile = suggestionProfile
        if (chatInput.isNotEmpty() || chatAttachments.isNotEmpty() || isChatAttachmentLoading || profile.suggestionModel.isBlank()) return
        val history = InputSuggester.buildSuggestHistory(messages.toList())
        if (history.isEmpty()) return
        val source = InputSuggestionSource(currentChatKey(), messages.last().id, profile)
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = try {
                    withTimeoutOrNull(10_000) { repository.suggestNextMessage(profile, profile.suggestionModel, history) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (isActive && isCurrentSuggestionSource(source)) {
                    val suggestion = InputSuggester.cleanSuggestion(result, history)
                    inputSuggestionSource = source.takeIf { suggestion != null }
                    inputSuggestion = suggestion
                }
            } finally {
                if (suggestionJob === coroutineContext[Job]) suggestionJob = null
            }
        }
        suggestionJob = job
        job.start()
    }

    /** 空输入框的预测文字由发送键提交，与普通用户输入走同一条发送路径。 */
    fun sendInputSuggestion() {
        val suggestion = validInputSuggestion() ?: return
        updateChatInput(suggestion)
        sendMessage()
    }

    fun acceptSuggestion() {
        val suggestion = validInputSuggestion() ?: return
        updateChatInput(suggestion)
    }

    private fun validInputSuggestion(): String? {
        val source = inputSuggestionSource ?: return null
        if (!isCurrentSuggestionSource(source)) {
            clearInputSuggestion()
            return null
        }
        return InputSuggester.cleanSuggestion(inputSuggestion, InputSuggester.buildSuggestHistory(messages.toList()))
    }

    private fun isCurrentSuggestionSource(source: InputSuggestionSource): Boolean =
        currentChatKey() == source.conversationKey && messages.lastOrNull()?.id == source.messageId &&
            suggestionProfile.matchesSuggestionRequest(source.profile) && source.profile.suggestionModel.isNotBlank() &&
            chatInput.isEmpty() && chatAttachments.isEmpty() && !isChatLoading && !isChatAttachmentLoading

    // Cache refreshes or the chat's effort slider do not change a completed suggestion request.
    private fun ApiProfile.matchesSuggestionRequest(other: ApiProfile): Boolean =
        id == other.id && baseUrl == other.baseUrl && apiKey == other.apiKey &&
            extraHeaders == other.extraHeaders && apiFormat == other.apiFormat &&
            chatPath == other.chatPath && responsesPath == other.responsesPath &&
            messagesPath == other.messagesPath && suggestionModel == other.suggestionModel

    private fun clearInputSuggestion() {
        suggestionJob?.cancel()
        suggestionJob = null
        inputSuggestionSource = null
        inputSuggestion = null
    }

    fun exportGeneratedFile(file: ChatFileAttachment, target: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    resolver.openOutputStream(target, "w")?.use { output ->
                        output.write(file.bytes())
                    } ?: throw IllegalStateException("无法打开目标文件")
                }
            }.onSuccess {
                notice = "已保存 ${file.name}"
            }.onFailure { error ->
                notice = "保存失败：${error.message ?: "未知错误"}"
            }
        }
    }

    fun stopGeneration() {
        if (!isChatLoading) return
        chatStopRequested = true
        questionAwaiting?.cancel()
        chatJob?.cancel(CancellationException("User stopped generation"))
    }

    fun setChatIllustrationsEnabled(enabled: Boolean) {
        if (!conversationsLoaded || isTemporaryChat) return
        val profile = chatIllustrationProfile
        if (enabled && (profile == null || !profile.hasValidBaseUrl() || profile.apiKey.isBlank())) {
            notice = "请先配置剧情插图服务的地址与密钥，模型固定为 $CHAT_ILLUSTRATION_MODEL"
            return
        }
        val id = activeConversationId
        if (id == null) {
            newConversationIllustrationsEnabled = enabled
            scheduleSessionSave(immediate = true)
        } else {
            val index = conversations.indexOfFirst { it.id == id }
            if (index < 0) return
            conversations[index] = conversations[index].copy(illustrationsEnabled = enabled)
            if (!enabled) {
                messages.filter { it.illustration?.isRunning == true }.forEach { cancelChatIllustration(it.id) }
            }
            scheduleConversationSave(conversations.toList())
        }
    }

    private fun illustrationMessage(conversationId: String, messageId: Long): ChatMessage? =
        if (activeConversationId == conversationId) messages.firstOrNull { it.id == messageId }
        else conversations.firstOrNull { it.id == conversationId }?.messages?.firstOrNull { it.id == messageId }

    private fun setChatIllustration(
        conversationId: String, messageId: Long, image: ChatIllustration, expectedId: String? = image.id
    ): Boolean {
        val message = illustrationMessage(conversationId, messageId) ?: return false
        if (!ChatIllustrationPlanner.eligible(message) || ChatIllustrationPlanner.revision(message) != image.sourceRevision ||
            message.illustration?.id != expectedId) return false
        val index = conversations.indexOfFirst { it.id == conversationId }
        if (index < 0) return false
        if (activeConversationId == conversationId) replaceMessage(messageId) { it.copy(illustration = image) }
        val conversation = conversations[index]
        conversations[index] = conversation.copy(messages = conversation.messages.map {
            if (it.id == messageId) it.copy(illustration = image) else it
        })
        scheduleConversationSave(conversations.toList())
        return true
    }

    private fun startChatIllustration(
        conversationId: String, messageId: Long, textProfile: ApiProfile, drawingProfile: ApiProfile,
        creativeContext: String, retry: ChatIllustration? = null
    ) {
        val message = illustrationMessage(conversationId, messageId) ?: return
        if (!ChatIllustrationPlanner.eligible(message) || message.illustration?.isRunning == true) return
        if (retry == null && message.illustration != null) return
        if (retry != null && (retry.status == IllustrationStatus.Complete ||
                retry.sourceRevision != ChatIllustrationPlanner.revision(message))) return
        val snapshot = if (activeConversationId == conversationId) messages.toList()
            else conversations.firstOrNull { it.id == conversationId }?.messages ?: return
        val sourceIndex = snapshot.indexOfFirst { it.id == messageId }
        if (sourceIndex < 0) return
        val history = snapshot.take(sourceIndex + 1)
        var image = retry?.copy(
            id = UUID.randomUUID().toString(), error = "", status = IllustrationStatus.Queued,
            textProfileId = if (retry.prompt.isBlank()) textProfile.id else retry.textProfileId,
            textModel = if (retry.prompt.isBlank()) textProfile.chatModel else retry.textModel
        )
            ?: ChatIllustration(
                sourceRevision = ChatIllustrationPlanner.revision(message),
                textProfileId = textProfile.id, textModel = textProfile.chatModel,
                imageProfileId = drawingProfile.id, creativeContext = creativeContext
            )
        if (!setChatIllustration(conversationId, messageId, image, expectedId = retry?.id)) return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var cachedSource: String? = null
            var delivered = false
            fun update(next: ChatIllustration) {
                coroutineContext.ensureActive()
                if (!setChatIllustration(conversationId, messageId, next)) throw CancellationException("Illustration source changed")
                image = next
            }
            try {
                require(drawingProfile.hasValidBaseUrl() && drawingProfile.apiKey.isNotBlank()) { "请配置原绘图渠道与密钥后重试" }
                if (image.prompt.isBlank()) {
                    update(image.copy(status = IllustrationStatus.Planning))
                    awaitPromptInjectionLoaded()
                    val activeInjection = if (promptInjectionEnabled) promptInjectionPreset else null
                    val plan = repository.planChatIllustration(
                        profile = textProfile,
                        model = image.textModel,
                        history = history,
                        creativeContext = image.creativeContext,
                        injectionPreset = activeInjection
                    )
                    update(image.copy(title = plan.title, focus = plan.focus, prompt = plan.prompt, status = IllustrationStatus.Queued))
                }
                imageRequestSlots.withPermit {
                    update(image.copy(status = IllustrationStatus.Generating))
                    val sources = repository.generateImage(
                        profile = drawingProfile.copy(imageApiMode = IMAGE_API_MODE_OPENAI),
                        model = CHAT_ILLUSTRATION_MODEL, prompt = image.prompt, size = "1024x1024",
                        requestKey = "aster-chat-illustration-${image.id}"
                    )
                    update(image.copy(status = IllustrationStatus.Saving))
                    // A completed chat image must be local: temporary provider URLs can expire.
                    // NonCancellable hands the path back even if cancellation occurs during disk IO,
                    // allowing the finally block to remove an undelivered file.
                    cachedSource = withContext(Dispatchers.IO + NonCancellable) {
                        chatIllustrationStore.cacheSource(sources.first())
                    }
                    update(image.copy(status = IllustrationStatus.Complete, source = cachedSource!!))
                    delivered = true
                }
            } catch (cancelled: CancellationException) {
                setChatIllustration(conversationId, messageId, image.copy(status = IllustrationStatus.Cancelled))
                throw cancelled
            } catch (error: Exception) {
                val detail = when {
                    image.status == IllustrationStatus.Planning ->
                        "画面提示词提炼失败（${textProfile.name} · ${image.textModel}）：${friendlyError(error)}"
                    image.status == IllustrationStatus.Generating && imageDeliveryMayBeUncertain(error) ->
                        "图片响应未确认；服务端可能仍在处理，请稍后确认再重试"
                    image.status == IllustrationStatus.Generating -> "绘图失败：${friendlyError(error)}"
                    else -> friendlyError(error)
                }
                setChatIllustration(conversationId, messageId, image.copy(status = IllustrationStatus.Failed, error = detail))
            } finally {
                if (!delivered) cachedSource?.let { source ->
                    withContext(Dispatchers.IO + NonCancellable) {
                        chatIllustrationStore.delete(GeneratedImage(prompt = "", source = source))
                    }
                }
                if (illustrationJobs[image.id]?.job === coroutineContext[Job]) illustrationJobs.remove(image.id)
            }
        }
        illustrationJobs[image.id] = IllustrationTask(conversationId, messageId, job)
        job.start()
    }

    fun cancelChatIllustration(messageId: Long) {
        val id = activeConversationId ?: return
        val image = illustrationMessage(id, messageId)?.illustration?.takeIf { it.isRunning } ?: return
        setChatIllustration(id, messageId, image.copy(status = IllustrationStatus.Cancelled))
        illustrationJobs.remove(image.id)?.job?.cancel()
    }

    fun retryChatIllustration(messageId: Long) {
        val id = activeConversationId ?: return
        val image = illustrationMessage(id, messageId)?.illustration ?: return
        if (image.isRunning || image.status == IllustrationStatus.Complete) return
        // A manual retry is a new request: use the route and credentials of the conversation
        // being retried, rather than reviving an old card's chat service or model.
        val textProfile = chatProfile
        val drawingProfile = profiles.firstOrNull { it.id == image.imageProfileId }
        if (drawingProfile == null) {
            notice = "原生成渠道已删除，请先恢复对应配置"
            return
        }
        startChatIllustration(id, messageId, textProfile, drawingProfile, image.creativeContext, image)
    }

    fun saveChatIllustration(messageId: Long) {
        val image = messages.firstOrNull { it.id == messageId }?.illustration
            ?.takeIf { it.status == IllustrationStatus.Complete } ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    chatIllustrationStore.saveToGallery(GeneratedImage(prompt = image.prompt, source = image.source))
                }
                notice = "插图已保存到相册"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                notice = "保存失败：${friendlyError(error)}"
            }
        }
    }

    private fun discardChatIllustrations(discarded: List<ChatMessage>) {
        val discardedImages = discarded.mapNotNull { it.illustration }
        if (discardedImages.isEmpty()) return
        val retainedSources = sequence {
            yieldAll(messages)
            for (conversation in conversations) {
                // The active conversation's stored snapshot still contains the removed messages.
                if (conversation.id != activeConversationId) yieldAll(conversation.messages)
            }
            deletedChats.forEach { yieldAll(it.chat.messages) }
        }.mapNotNull { it.illustration?.source }.toSet()
        discardedImages.forEach { image ->
            illustrationJobs.remove(image.id)?.job?.cancel()
            if (image.source.startsWith("file://") && image.source !in retainedSources) viewModelScope.launch(Dispatchers.IO) {
                chatIllustrationStore.delete(GeneratedImage(prompt = image.prompt, source = image.source))
            }
        }
    }

    fun updateQuestionDraft(value: String) { questionDraft = value }

    fun chooseQuestionOption(option: String) {
        if (option == ASK_USER_CUSTOM_OPTION) return
        questionAwaiting?.complete(option)
    }

    fun submitQuestionDraft() {
        val text = questionDraft.trim()
        if (text.isBlank()) return
        questionAwaiting?.complete(text)
    }

    private suspend fun awaitQuestion(prompt: AskUserPrompt): String {
        val deferred = CompletableDeferred<String>()
        withContext(Dispatchers.Main.immediate) {
            questionDraft = ""
            generationQuestion = prompt
            questionAwaiting = deferred
        }
        return try {
            deferred.await()
        } finally {
            withContext(NonCancellable) {
                withContext(Dispatchers.Main.immediate) {
                    if (questionAwaiting === deferred) {
                        generationQuestion = null
                        questionAwaiting = null
                        questionDraft = ""
                    }
                }
            }
        }
    }

    private data class Resubmission(
        val reply: ChatMessage,
        val profile: ApiProfile,
        val oneOff: Boolean,
        val draftKey: String?
    )

    /** Resolve while the original conversation and its draft are still active, before removing
     * either message or branching for generated files. Never use a fallback for a missing service. */
    private fun prepareResubmission(messageId: Long): Resubmission? {
        if (!conversationsLoaded || isChatLoading || isChatAttachmentLoading) return null
        val reply = messages.lastOrNull()?.takeIf {
            it.id == messageId && it.role == "assistant" && !it.isStreaming
        } ?: return null
        val selection = reply.requestSelection
        val original = selection?.let { saved -> profiles.firstOrNull { it.id == saved.profileId } }
        if (selection != null && (original == null || !selection.matches(original, activeProject))) {
            notice = "原服务或项目资料已变更，请检查后再发送，原回复已保留"
            return null
        }
        val base = chatProfile
        val pending = turn
        val draftKey = if (pending.profileId != null) currentChatKey() else null
        val keepTurnModel = selection?.retryWithTurnModel == true
        val sameModel = selection?.profileId == base.id && reply.model == base.chatModel
        val route = when {
            draftKey != null -> pending
            // Preserve prior tool permissions on an unchanged route. A newly selected model
            // gets its own settings, never the previous provider's tool flags or reasoning level.
            keepTurnModel || sameModel -> TurnContext(
                profileId = selection?.profileId, model = reply.model,
                effort = reply.reasoningEffort, search = reply.requestWebSearchEnabled,
                files = reply.requestFileCreationEnabled
            )
            else -> TurnContext()
        }
        val profile = route.resolve(base, profiles)
        val expectedService = route.profileId ?: temporaryRoute?.profileId
        if (!profile.hasValidBaseUrl() || profile.chatModel.isBlank() ||
            (expectedService != null && profile.id != expectedService)) {
            notice = "请先连接服务并选择模型，原回复已保留"
            return null
        }
        return Resubmission(reply, profile, draftKey != null || keepTurnModel, draftKey)
    }

    fun regenerateMessage(messageId: Long) {
        val retry = prepareResubmission(messageId) ?: return
        repeatQuestion(retry, keepPrevious = true)
    }

    private fun repeatQuestion(retry: Resubmission, keepPrevious: Boolean) {
        val assistant = retry.reply
        val userIndex = messages.indexOfLast { it.role == "user" }
        val user = messages.getOrNull(userIndex) ?: return
        if (user.content.isBlank() && user.attachments.isEmpty() && user.references.isEmpty()) return
        val seed = if (keepPrevious) assistant.copy(
            previousContent = assistant.content, previousReasoning = assistant.reasoning
        ) else assistant
        if (!isTemporaryChat && (assistant.illustration != null || assistant.generatedFiles.isNotEmpty())) {
            persistCurrentConversation()
            val source = conversations.firstOrNull { it.id == activeConversationId } ?: return
            openBranch(source, messages.take(userIndex))
            notice = "已在分支中重新生成，原文件和插图留在原对话"
        } else {
            messages.removeAt(messages.lastIndex)
            messages.removeAt(userIndex)
        }
        submitMessage(user.content, assistantSeed = seed, systemNote = user.isContinuation,
            attachmentsOverride = user.attachments, referenceOverride = user.references, retry = retry)
    }

    /** A local edit never consumes the composer, rewinds history, or dispatches a request. */
    fun editUserMessage(
        messageId: Long,
        text: String,
        conversationId: String? = activeConversationId,
        expectedText: String? = null
    ): Boolean {
        if (!conversationsLoaded || activeConversationId != conversationId || isViewingGeneration || isChatAttachmentLoading) return false
        val index = messages.indexOfFirst { it.id == messageId }
        val target = messages.getOrNull(index) ?: return false
        if (target.role != "user" || target.isContinuation || target.isStreaming || target.isError ||
            target.isRecovering || (expectedText != null && target.content != expectedText)) return false
        if (text.isBlank() && target.attachments.isEmpty() && target.references.isEmpty()) return false
        if (text == target.content) return true
        val edited = target.copy(content = text)
        messages[index] = edited
        clearInputSuggestion()
        if (!isTemporaryChat) {
            stashCurrentDraft()
            scheduleSessionSave(immediate = true)
            conversationId?.let { titleSummaryJobs.remove(it)?.cancel() }
            val sourceIndex = conversations.indexOfFirst { it.id == conversationId }
            if (sourceIndex < 0) persistCurrentConversation()
            else {
                val source = conversations[sourceIndex]
                conversations[sourceIndex] = source.copy(
                    messages = messages.filterNot { it.isStreaming },
                    updatedAt = System.currentTimeMillis()
                )
                sortAndSaveConversations()
            }
        }
        return true
    }

    fun retryMessage(messageId: Long) {
        val retry = prepareResubmission(messageId) ?: return
        val reply = retry.reply
        if (reply.isInterrupted || reply.isStopped) {
            messages[messages.lastIndex] = reply.copy(isInterrupted = false, isStopped = false)
            submitMessage("请从上一条回复中断的位置继续，直接续写，不要重复已生成的内容。",
                systemNote = true, retry = retry)
            return
        }
        if (reply.isError) repeatQuestion(retry, keepPrevious = false)
    }

    fun startTemporaryChat() {
        if (isTemporaryChat || !conversationsLoaded) return
        if (isChatLoading || isChatAttachmentLoading) {
            notice = "请先等待生成或附件读取完成"
            return
        }
        stashCurrentDraft()
        scheduleSessionSave(immediate = true)
        clearInputSuggestion()
        temporaryRoute = chatProfile.let { ConversationRoute(it.id, it.chatModel) }
        temporaryChatId = "temporary-${UUID.randomUUID()}"
        isTemporaryChat = true
        activeConversationId = null
        pendingScrollToMessageId = null
        chatAttachments.clear()
        messages.clear()
        chatInput = ""
    }

    internal val hasTemporaryContent: Boolean
        get() = isTemporaryChat && (chatInput.isNotEmpty() || messages.isNotEmpty() || chatAttachments.isNotEmpty())

    /** Only the explicit End control or a confirmed navigation can dispose of in-memory work. */
    private fun canLeaveTemporaryChat(): Boolean {
        if (!isTemporaryChat) return true
        if (hasTemporaryContent) {
            notice = "请先确认结束临时对话"
            return false
        }
        endTemporaryChat()
        return !isTemporaryChat
    }

    fun endTemporaryChat() {
        if (!isTemporaryChat) return
        if (isChatLoading || isChatAttachmentLoading) {
            notice = "请先停止生成或等待附件读取完成"
            return
        }
        clearInputSuggestion()
        val previous = conversations.firstOrNull { it.id == lastActiveChatKey }
        temporaryRoute = null
        temporaryChatId = null
        isTemporaryChat = false
        activeConversationId = previous?.id
        pendingScrollToMessageId = null
        lastActiveChatKey = currentChatKey()
        messages.clear()
        messages.addAll(previous?.messages.orEmpty())
        chatInput = chatDrafts[lastActiveChatKey].orEmpty()
        chatAttachments.clear()
        chatAttachments.addAll(chatSessionStore.draftImages(lastActiveChatKey))
        scheduleSessionSave(immediate = true)
    }

    /** Publishing new rows must leave the selected conversation, unsent input and scroll anchor alone. */
    internal fun acceptRestored(copies: List<Conversation>) {
        if (studioLazy.isInitialized()) studio.reload(getApplication())
        if (copies.isEmpty()) return
        val existing = conversations.mapTo(hashSetOf()) { it.id }
        val incoming = copies.filter { it.id !in existing }.map { chat ->
            val route = resolveConversationRoute(chat, profiles, appConfig.activeChatProfileId)
            chat.copy(profileId = route.profileId, model = route.model)
        }
        if (incoming.isNotEmpty()) {
            conversations.addAll(incoming)
            sortAndSaveConversations()
        }
    }

    fun newConversation() {
        if (!conversationsLoaded) return
        if (isTemporaryChat && (!canLeaveTemporaryChat() || activeConversationId == null)) return
        if (isChatAttachmentLoading) {
            notice = "\u6b63\u5728\u8bfb\u53d6\u9644\u4ef6\uff0c\u8bf7\u7b49\u8bfb\u53d6\u5b8c\u6210\u540e\u518d\u65b0\u5efa\u5bf9\u8bdd"
            return
        }
        stashCurrentDraft()
        clearInputSuggestion()
        pendingScrollToMessageId = null
        activeConversationId = null
        lastActiveChatKey = ChatSessionStore.NEW_CONVERSATION_KEY
        messages.clear()
        chatAttachments.clear()
        chatAttachments.addAll(chatSessionStore.draftImages(lastActiveChatKey))
        chatInput = chatDrafts[lastActiveChatKey].orEmpty()
        scheduleSessionSave(immediate = true)
        notice = when {
            chatInput.isBlank() && chatAttachments.isEmpty() -> null
            else -> "已恢复新对话草稿"
        }
    }

    fun clearChat() = newConversation()

    /**
     * Seamlessly hand off clipboard content (and any Star Island initial output) into a fresh
     * main-app conversation so the user can continue asking follow-up questions in depth.
     */
    fun startConversationFromStarIsland(
        source: String, result: String, actionLabel: String, history: List<ChatMessage> = emptyList()
    ): Boolean {
        if (!conversationsLoaded || isChatLoading || isChatAttachmentLoading || isTemporaryChat) return false
        val original = source.trim()
        if (original.isBlank()) return false
        val profile = defaultChatProfile
        val items = buildList {
            addAll(history.filter { it.role == "user" || it.role == "assistant" }.map { it.copy(id = ChatMessageIds.next()) })
            if (result.isNotBlank()) {
                add(ChatMessage(role = "user", content = "【星岛 · ${actionLabel.ifBlank { "快问" }}】\n$original"))
                add(ChatMessage(role = "assistant", content = result.trim(), profileName = profile.name, model = profile.chatModel))
            }
        }
        val chat = Conversation(title = original.lineSequence().first().take(32), messages = items,
            profileId = profile.id, model = profile.chatModel)
        conversations.add(0, chat)
        selectConversation(chat.id)
        if (result.isBlank()) updateChatInput(original)
        sortAndSaveConversations()
        notice = "已从星岛带入对话，原草稿已保留"
        return true
    }

    /** Legacy full-document export. Interactive exports use explicit privacy options. */
    fun buildConversationMarkdownExport(): Pair<String, ByteArray>? {
        if (isTemporaryChat || messages.isEmpty()) return null
        val title = conversations.firstOrNull { it.id == activeConversationId }?.title.orEmpty()
        val file = Transcript.chat(title, messages.toList()).file(
            TranscriptOptions(reasoning = true, references = true, models = true))
        return file.name to file.bytes()
    }

    fun selectConversation(id: String) {
        if (!conversationsLoaded || id == activeConversationId) return
        if (isTemporaryChat && (!canLeaveTemporaryChat() || id == activeConversationId)) return
        if (isChatAttachmentLoading) {
            notice = "\u6b63\u5728\u8bfb\u53d6\u9644\u4ef6\uff0c\u8bf7\u7b49\u8bfb\u53d6\u5b8c\u6210\u540e\u518d\u5207\u6362\u5bf9\u8bdd"
            return
        }
        conversations.firstOrNull { it.id == id }?.let { conversation ->
            stashCurrentDraft()
            clearInputSuggestion()
            pendingScrollToMessageId = null
            activeConversationId = id
            lastActiveChatKey = id
            messages.clear()
            messages.addAll(conversation.messages)
            if (id == generatingConversationId) generationReply?.let { messages += it }
            chatInput = chatDrafts[id].orEmpty()
            chatAttachments.clear()
            chatAttachments.addAll(chatSessionStore.draftImages(id))
            scheduleSessionSave(immediate = true)
        }
    }

    fun forkConversationFromMessage(messageId: Long): String? {
        if (!conversationsLoaded || isTemporaryChat) return null
        if (isViewingGeneration || isChatAttachmentLoading) {
            notice = "请等待当前回复或附件读取完成后再分叉"
            return null
        }
        val index = messages.indexOfFirst { it.id == messageId }
        val target = messages.getOrNull(index) ?: return null
        if (target.isContinuation || target.isStreaming || target.isError) return null

        if (conversations.none { it.id == activeConversationId }) persistCurrentConversation()
        val source = conversations.firstOrNull { it.id == activeConversationId } ?: return null
        return openBranch(source, messages.take(index + 1))
    }

    private fun openBranch(source: Conversation, prefix: List<ChatMessage>): String {
        messages.forEach { ChatMessageIds.observe(it.id) }
        val history = prefix.map { message ->
            message.copy(
                id = ChatMessageIds.next(),
                attachments = message.attachments.map { it.copy(bytes = it.bytes?.copyOf()) },
                citations = message.citations.toList(),
                generatedFiles = message.generatedFiles.toList(),
                toolActivities = message.toolActivities.toList(),
                isStreaming = false,
                isRecovering = false,
                illustration = message.illustration?.takeUnless { it.isRunning }
            )
        }
        val fork = Conversation(
            title = buildForkedConversationTitle(source.title, conversations.map { it.title }),
            messages = history, profileId = source.profileId, model = source.model,
            titleSummarized = true, tags = source.tags.toList(),
            illustrationsEnabled = source.illustrationsEnabled, lorebookIds = source.lorebookIds.toList()
        )
        val skills = SkillRuntime.persistent(getApplication())
        val selection = skills.selection("adchat-${source.id}")
        if (selection.isNotEmpty()) skills.select("adchat-${fork.id}", selection)
        copyProjectBinding(source.id, fork.id)

        stashCurrentDraft()
        clearInputSuggestion()
        pendingScrollToMessageId = null
        chatAttachments.clear()
        conversations.add(fork)
        sortAndSaveConversations()
        activeConversationId = fork.id
        lastActiveChatKey = fork.id
        messages.clear()
        messages.addAll(history)
        chatInput = ""
        scheduleSessionSave(immediate = true)
        notice = "已从此处分叉新对话"
        return fork.id
    }

    /** Switch to (or stay on) [conversationId] and ask ChatScreen to scroll directly to [messageId]. */
    fun openConversationAtMessage(conversationId: String, messageId: Long) {
        if (conversationId != activeConversationId) {
            selectConversation(conversationId)
            if (activeConversationId != conversationId) return
        }
        pendingScrollToMessageId = messageId
    }

    private data class DeletedChat(
        val chat: Conversation, val position: Int, val draft: String, val turn: TurnContext,
        val images: List<ChatImageAttachment>
    )

    internal data class DeleteReceipt(val token: Long, val message: String)
    internal var deleteReceipt by mutableStateOf<DeleteReceipt?>(null)
        private set
    private var deletedChats = emptyList<DeletedChat>()
    private var receiptNumber = 0L

    fun deleteConversation(id: String) = deleteConversations(listOf(id))

    /** One batch, one consistent snapshot, one undo operation. Never cancel an in-flight answer. */
    fun deleteConversations(ids: List<String>) {
        val targets = ids.toSet()
        val selected = conversations.mapIndexedNotNull { index, original ->
            val id = original.id
            if (id !in targets || id == generatingConversationId ||
                id == activeConversationId && isChatAttachmentLoading) return@mapIndexedNotNull null
            titleSummaryJobs.remove(id)?.cancel()
            val stable = original.copy(messages = original.messages.map { message ->
                val image = message.illustration
                if (image?.isRunning == true) {
                    illustrationJobs.remove(image.id)?.job?.cancel()
                    message.copy(illustration = image.copy(status = IllustrationStatus.Cancelled))
                } else message
            })
            DeletedChat(stable, index, chatDrafts[id].orEmpty(), turnDrafts[id],
                if (id == activeConversationId) chatAttachments.toList() else chatSessionStore.draftImages(id))
        }
        if (selected.isEmpty()) {
            if (targets.any { it == generatingConversationId || it == activeConversationId && isChatAttachmentLoading }) {
                notice = "当前任务尚未完成，请稍后再删除"
            }
            return
        }
        deletedChats = selected
        val removed = selected.mapTo(hashSetOf()) { it.chat.id }
        conversations.removeAll { it.id in removed }
        for (id in removed) {
            chatSessionStore.saveDraftImages(id, emptyList())
            chatDrafts.remove(id)
            pendingDeletedIds.add(id)
            cleanupTurn(id)
        }
        if (activeConversationId in removed) {
            activeConversationId = null
            lastActiveChatKey = ChatSessionStore.NEW_CONVERSATION_KEY
            pendingScrollToMessageId = null
            messages.clear()
            chatAttachments.clear()
            chatAttachments.addAll(chatSessionStore.draftImages(lastActiveChatKey))
            chatInput = chatDrafts[lastActiveChatKey].orEmpty()
            clearInputSuggestion()
        }
        scheduleConversationSave(conversations.toList())
        scheduleSessionSave(immediate = true)
        val text = if (removed.size == 1) "已删除对话" else "已删除 ${removed.size} 段对话"
        deleteReceipt = DeleteReceipt(++receiptNumber, text)
        notice = text
    }

    internal fun forgetDeletion(token: Long) {
        if (deleteReceipt?.token != token) return
        deletedChats = emptyList()
        deleteReceipt = null
    }

    fun undoDeleteConversation(token: Long? = deleteReceipt?.token) {
        if (token == null || token != deleteReceipt?.token) return
        val batch = deletedChats
        forgetDeletion(token)
        val existing = conversations.mapTo(hashSetOf()) { it.id }
        for (entry in batch) {
            val id = entry.chat.id
            if (!existing.add(id)) continue
            pendingDeletedIds.remove(id)
            conversations.add(entry.position.coerceAtMost(conversations.size), entry.chat)
            if (entry.draft.isNotBlank()) chatDrafts[id] = entry.draft
            turnDrafts[id] = entry.turn
            chatSessionStore.saveDraftImages(id, entry.images)
        }
        scheduleConversationSave(conversations.toList())
        scheduleSessionSave(immediate = true)
        notice = if (batch.size == 1) "已恢复对话" else "已恢复 ${batch.size} 段对话"
    }

    fun renameConversation(id: String, title: String) {
        val index = conversations.indexOfFirst { it.id == id }
        if (index < 0 || title.isBlank()) return
        titleSummaryJobs.remove(id)?.cancel()
        conversations[index] = conversations[index].copy(
            title = title.trim(),
            titleSummarized = true,
            updatedAt = System.currentTimeMillis()
        )
        sortAndSaveConversations()
    }

    fun setConversationPinned(id: String, pinned: Boolean) = updateConversationOrganization(id) { it.copy(pinned = pinned) }

    fun setConversationArchived(id: String, archived: Boolean) = updateConversationOrganization(id) { it.copy(archived = archived) }

    fun setConversationFavorite(id: String, favorite: Boolean) = updateConversationOrganization(id) { it.copy(favorite = favorite) }

    fun setConversationTags(id: String, tags: List<String>) = updateConversationOrganization(id) {
        it.copy(tags = tags.asSequence().map(String::trim).filter(String::isNotBlank).distinct().take(8).toList())
    }

    /** Organization metadata is intentionally kept out of updatedAt, which represents activity. */
    private fun updateConversationOrganization(id: String, update: (Conversation) -> Conversation) {
        val index = conversations.indexOfFirst { it.id == id }
        if (index < 0) return
        val current = conversations[index]
        val updated = update(current)
        if (updated == current) return
        conversations[index] = updated
        scheduleConversationSave(conversations.toList())
    }

    fun generateImage() = submitImageTask(null)

    fun retryImageTask(taskId: String) {
        val retry = retrySpecs[taskId] ?: return
        submitImageTask(retry)
    }

    fun dismissFailedImageTask(taskId: String) {
        retrySpecs.remove(taskId)
        failedImageTasks.removeAll { it.task.id == taskId }
    }

    /** A delivered page belongs to the user even when they stop the other pages in the batch. */
    private suspend fun saveDeliveredImages(
        sources: List<String>,
        toImage: (String) -> GeneratedImage
    ): List<String> = withContext(NonCancellable) {
        val cached = artworkIoSlots.withPermit {
            withContext(Dispatchers.IO) {
                sources.map { source ->
                    try { artworkStore.cacheSource(source) } catch (_: Exception) { source }
                }
            }
        }
        images.addAll(0, cached.map(toImage))
        persistArtworkSnapshot()
        cached
    }

    private fun submitImageTask(retry: ImageRetrySpec?) {
        val prompt = retry?.prompt ?: drawPrompt.trim()
        if (prompt.isEmpty()) return
        if (isReferenceLoading) {
            notice = "参考图仍在读取，请稍候"
            return
        }
        val mangaTranslation = retry?.manga ?: (imageWorkflow == ImageWorkflow.MangaTranslation)
        val profile = if (retry == null) imageProfile else profiles.firstOrNull { it.id == retry.profileId }
        val analysisProfile = if (retry == null || !mangaTranslation) mangaAnalysisProfile
            else profiles.firstOrNull { it.id == retry.analysisProfileId }
        if (profile == null || analysisProfile == null) {
            imageError = "原服务已移除，请重新选择模型后提交"
            return
        }
        val model = retry?.model ?: profile.imageModel
        val analysisModel = retry?.analysisModel ?: analysisProfile.mangaAnalysisModel
        if (!profile.hasValidBaseUrl() || model.isBlank()) {
            imageError = "请先选择已连接的绘图服务和模型"
            return
        }
        // A retry belongs to its original canvas even after switching workspaces.
        val source = if (mangaTranslation) translationReferences else drawingReferences
        val requestedReferences = retry?.references ?: source.selected.toList()
        if (requestedReferences.any { it !in source.selected || it.id !in source.originals }) {
            imageError = "原参考图已变更，请检查当前画布后重新提交"
            return
        }
        val selectedPages = requestedReferences.mapNotNull { attachment ->
            source.originals[attachment.id]?.let { input ->
                SelectedReferencePage(
                    attachment = attachment,
                    input = input,
                    analysisInput = source.analysis[attachment.id] ?: input
                )
            }
        }
        if (mangaTranslation && selectedPages.size !in 1..MAX_MANGA_IMAGES) {
            imageError = "漫画翻译需要添加 1–$MAX_MANGA_IMAGES 张清晰原图"
            return
        }
        if (mangaTranslation && analysisModel.isBlank()) {
            imageError = "请先选择支持图片输入的漫画辅助模型"
            return
        }
        val selectedReferenceInputs = selectedPages.map { it.input }
        val selectedAnalysisInputs = selectedPages.map { it.analysisInput }
        val targetSnapshot = retry?.target ?: mangaTranslationTarget
        val sizeSnapshot = retry?.size ?: imageSize
        val styleSnapshot = retry?.style ?: imageStyle
        val apiPrompt = if (mangaTranslation) {
            prompt
        } else {
            when (styleSnapshot) {
                "摄影" -> "$prompt，专业摄影，真实光影，高细节"
                "插画" -> "$prompt，精致数字插画，清晰构图"
                "电影" -> "$prompt，电影感画面，戏剧性光影，宽容度丰富"
                "动漫" -> "$prompt，精致动漫风格，细腻线条与色彩"
                else -> prompt
            }
        }
        val generatedStyle = if (mangaTranslation) "漫画翻译" else styleSnapshot
        val taskSignature = buildString {
            append(if (mangaTranslation) "manga" else "image").append('|')
                .append(profile.id).append('|').append(model).append('|')
                .append(apiPrompt).append('|').append(sizeSnapshot).append('|').append(styleSnapshot)
            if (mangaTranslation) {
                append('|').append(analysisProfile.id).append('|').append(analysisModel)
                    .append('|').append(targetSnapshot.name)
            }
            selectedPages.forEach { page ->
                val attachment = page.attachment
                append('|').append(attachment.id).append(':').append(attachment.size)
                    .append(':').append(attachment.width).append('x').append(attachment.height)
            }
        }
        if (taskSignature in activeImageSignatures) {
            notice = "相同任务已经在处理中，可继续编辑参数后提交下一项"
            return
        }

        val now = SystemClock.elapsedRealtime()
        val retryPlan = mangaRetryPlans[taskSignature]?.takeIf {
            mangaTranslation && it.reusableFor(taskSignature, selectedPages.size, now)
        }
        if (retry?.needsPagePlan == true && retryPlan == null) {
            imageError = "原批次重试已过期，请仅选择未完成的页面后重新提交"
            return
        }
        val requestedPageIndices = if (mangaTranslation) {
            retryPlan?.pageIndices ?: selectedPages.indices.toSet()
        } else {
            emptySet()
        }
        val requestedImageCount = if (mangaTranslation) requestedPageIndices.size else 1
        if (!canReserveImageCapacity(activeImageCount, requestedImageCount)) {
            imageError = "当前已有 $activeImageCount 张图片在处理中，本批需要 $requestedImageCount 张；全局并发上限为 $MAX_CONCURRENT_IMAGE_COUNT 张"
            return
        }
        val pageRequestKeys = if (mangaTranslation) {
            requestedPageIndices.associateWith { index -> retryPlan?.requestKeys?.get(index) ?: newImageRequestKey() }
        } else {
            emptyMap()
        }
        val mangaSeriesId = if (mangaTranslation) retryPlan?.seriesId ?: UUID.randomUUID().toString() else ""
        val mangaSeriesTotal = if (mangaTranslation) retryPlan?.seriesTotal ?: selectedPages.size else 0
        if (mangaTranslation) {
            mangaRetryPlans[taskSignature] = MangaTranslationRetryPlan(
                signature = taskSignature,
                pageIndices = requestedPageIndices,
                requestKeys = pageRequestKeys,
                createdAt = now,
                seriesId = mangaSeriesId,
                seriesTotal = mangaSeriesTotal
            )
        }

        val taskId = UUID.randomUUID().toString()
        val standardImageRequestKey = if (mangaTranslation) "" else retry?.requestKey ?: newImageRequestKey()
        val initialPhase = if (mangaTranslation) {
            ImageGenerationPhase.AnalyzingManga
        } else if (selectedReferenceInputs.isNotEmpty()) {
            ImageGenerationPhase.UploadingReference
        } else {
            ImageGenerationPhase.Rendering
        }
        imageError = null
        retrySpecs.values.filter { it.signature == taskSignature }.forEach { dismissFailedImageTask(it.taskId) }
        activeImageSignatures += taskSignature
        imageTaskStates[taskId] = ImageTaskUiState(
            id = taskId,
            startedAt = now,
            phase = initialPhase,
            mangaTranslation = mangaTranslation,
            referenceCount = selectedReferenceInputs.size,
            imageCount = requestedImageCount,
            title = if (mangaTranslation) "漫画翻译 · ${targetSnapshot.shortLabel}" else prompt,
            model = model,
            total = requestedImageCount
        )
        fun reportFailure(message: String, uncertain: Boolean = false, failed: Int = requestedImageCount) {
            val task = imageTaskStates[taskId] ?: return
            retrySpecs[taskId] = ImageRetrySpec(
                taskId, taskSignature, profile.id, model, analysisProfile.id, analysisModel, prompt,
                sizeSnapshot, styleSnapshot, mangaTranslation, targetSnapshot, requestedReferences,
                standardImageRequestKey.takeIf { uncertain }, mangaTranslation && taskSignature in mangaRetryPlans
            )
            failedImageTasks.add(0, FailedImageTask(task, message, uncertain, failed))
            if (failedImageTasks.size > 8) dismissFailedImageTask(failedImageTasks.last().task.id)
        }
        if (retryPlan != null) {
            notice = "仅重试上次未完成的 ${requestedPageIndices.size} 张漫画，其他任务可继续提交"
        } else if (activeImageTaskCount > 1) {
            notice = "任务已并行提交 · 当前共 $activeImageCount/$MAX_CONCURRENT_IMAGE_COUNT 张"
        }

        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var mangaAnalysisReady = !mangaTranslation
            try {
                if (mangaTranslation) {
                    updateImageTask(taskId) { it.copy(phase = ImageGenerationPhase.AnalyzingManga) }
                    val mangaAnalysis = mangaAnalysisCache[taskSignature] ?: try {
                        imageRequestSlots.withPermit {
                            repository.analyzeMangaTranslation(
                                profile = analysisProfile,
                                model = analysisModel,
                                target = targetSnapshot,
                                pages = selectedAnalysisInputs,
                                requestKey = "adchat-manga-analysis-$mangaSeriesId"
                            )
                        }.also { analysis -> mangaAnalysisCache[taskSignature] = analysis }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        mangaRetryPlans.remove(taskSignature)
                        reportFailure("辅助模型分析失败，尚未提交绘图。${friendlyError(error)}", imageDeliveryMayBeUncertain(error))
                        notice = "漫画理解未完成；该任务已结束，其他任务不受影响"
                        return@launch
                    }
                    mangaAnalysisReady = true
                    updateImageTask(taskId) { it.copy(phase = ImageGenerationPhase.UploadingReference) }
                    val pageResults = coroutineScope {
                        selectedPages.mapIndexedNotNull { index, page ->
                            if (index !in requestedPageIndices) return@mapIndexedNotNull null
                            async {
                                val attachment = page.attachment
                                val input = page.input
                                val pageSize = canvasSizeForReference(attachment.width, attachment.height)
                                val pageStartedAt = SystemClock.elapsedRealtime()
                                val requestKey = pageRequestKeys.getValue(index)
                                try {
                                    val sources = imageRequestSlots.withPermit {
                                        repository.generateImage(
                                            profile = profile,
                                            model = model,
                                            prompt = mangaAnalysis.imageEditPrompt(apiPrompt, index),
                                            size = pageSize,
                                            references = listOf(input),
                                            requestKey = requestKey
                                        )
                                    }
                                    val saved = saveDeliveredImages(sources) { source ->
                                        GeneratedImage(
                                            prompt = "漫画翻译 · ${targetSnapshot.shortLabel} · 第 ${index + 1} 张",
                                            source = source, size = pageSize, style = generatedStyle,
                                            profileName = profile.name, model = model,
                                            seriesId = mangaSeriesId, seriesIndex = index, seriesTotal = mangaSeriesTotal,
                                            seriesTitle = "漫画翻译 · ${targetSnapshot.shortLabel}"
                                        )
                                    }
                                    // A user stop may bypass awaitAll. Never resubmit a completed page.
                                    mangaRetryPlans[taskSignature]?.let { plan ->
                                        val remaining = plan.pageIndices - index
                                        if (remaining.isEmpty()) mangaRetryPlans.remove(taskSignature)
                                        else mangaRetryPlans[taskSignature] = plan.copy(pageIndices = remaining)
                                    }
                                    MangaTranslationPageResult(
                                        index = index, name = attachment.name, size = pageSize, sources = saved,
                                        requestKey = requestKey, durationMs = SystemClock.elapsedRealtime() - pageStartedAt
                                    )
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Throwable) {
                                    val deliveryUncertain = imageDeliveryMayBeUncertain(error)
                                    MangaTranslationPageResult(
                                        index = index,
                                        name = attachment.name,
                                        size = pageSize,
                                        errorMessage = safeMangaError(error, deliveryUncertain),
                                        requestKey = requestKey,
                                        deliveryUncertain = deliveryUncertain,
                                        durationMs = SystemClock.elapsedRealtime() - pageStartedAt
                                    )
                                } finally {
                                    updateImageTask(taskId) { state ->
                                        state.copy(completed = (state.completed + 1).coerceAtMost(state.total))
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                    val nextRetryPlan = nextMangaRetryPlan(
                        signature = taskSignature,
                        results = pageResults,
                        now = SystemClock.elapsedRealtime(),
                        seriesId = mangaSeriesId,
                        seriesTotal = mangaSeriesTotal,
                        newRequestKey = { newImageRequestKey() }
                    )
                    if (nextRetryPlan == null) mangaRetryPlans.remove(taskSignature)
                    else mangaRetryPlans[taskSignature] = nextRetryPlan
                    val orderedSuccesses = orderedMangaSuccesses(pageResults)
                    val failureSummary = mangaFailureSummary(pageResults)
                    val successfulPages = pageResults.count(MangaTranslationPageResult::successful)
                    if (orderedSuccesses.isEmpty()) {
                        reportFailure(failureSummary.ifBlank { "所有漫画页均翻译失败" },
                            pageResults.any(MangaTranslationPageResult::deliveryUncertain))
                        notice = if (pageResults.any(MangaTranslationPageResult::deliveryUncertain)) {
                            "请求可能已到达供应商；应用未自动重试，其他任务仍可继续"
                        } else {
                            "本次 ${pageResults.size} 张漫画均未完成，其他任务不受影响"
                        }
                        return@launch
                    }
                    if (failureSummary.isBlank()) {
                        notice = if (orderedSuccesses.all { it.second.startsWith("file://") }) {
                            "$successfulPages 张漫画已按顺序翻译完成"
                        } else "漫画已翻译，部分原图未能下载，可在作品卡片中重新获取"
                    } else {
                        notice = "已完成 $successfulPages/${pageResults.size} 张，失败页已说明"
                        reportFailure(failureSummary, pageResults.any(MangaTranslationPageResult::deliveryUncertain),
                            pageResults.size - successfulPages)
                    }
                } else {
                    val sources = imageRequestSlots.withPermit {
                        repository.generateImage(
                            profile = profile,
                            model = model,
                            prompt = apiPrompt,
                            size = sizeSnapshot,
                            references = selectedReferenceInputs,
                            requestKey = standardImageRequestKey
                        )
                    }
                    updateImageTask(taskId) { it.copy(phase = ImageGenerationPhase.Saving, completed = 1) }
                    val cachedSources = saveDeliveredImages(sources) { source ->
                        GeneratedImage(
                            prompt = prompt, source = source, size = sizeSnapshot, style = generatedStyle,
                            profileName = profile.name, model = model
                        )
                    }
                    notice = if (cachedSources.all { it.startsWith("file://") }) "图片已生成，原图已保存"
                        else "已生成，部分原图未能下载，可在作品卡片中重新获取"
                }
            } catch (error: Throwable) {
                when {
                    taskId in manuallyStoppedImageTasks -> notice = "已停止等待，服务端可能仍会完成该任务"
                    error is CancellationException -> throw error
                    else -> reportFailure(friendlyError(error), imageDeliveryMayBeUncertain(error))
                }
            } finally {
                if (mangaTranslation && !mangaAnalysisReady) mangaRetryPlans.remove(taskSignature)
                manuallyStoppedImageTasks.remove(taskId)
                activeImageSignatures.remove(taskSignature)
                imageTaskStates.remove(taskId)
                imageTaskJobs.remove(taskId)
            }
        }
        imageTaskJobs[taskId] = job
        job.start()
    }

    fun stopImageGeneration() {
        latestImageTask?.let { stopImageGeneration(it.id) }
    }

    fun stopImageGeneration(taskId: String) {
        val task = imageTaskStates[taskId] ?: return
        if (task.phase == ImageGenerationPhase.Saving) {
            notice = "正在保存已经生成的原图"
            return
        }
        manuallyStoppedImageTasks += task.id
        imageTaskJobs[task.id]?.cancel(CancellationException("User stopped image generation"))
    }

    fun deleteImage(imageId: Long) {
        val index = images.indexOfFirst { it.id == imageId }
        if (index < 0) {
            if (!artworksLoaded) {
                deletedArtworkIdsBeforeLoad += imageId
                artworksMutatedBeforeLoad = true
            }
            return
        }
        val image = images.removeAt(index)
        if (!artworksLoaded) {
            deletedArtworkIdsBeforeLoad += imageId
        }
        if (images.none { it.source == image.source }) {
            viewModelScope.launch(Dispatchers.IO) { artworkStore.delete(image) }
        }
        persistArtworkSnapshot()
        notice = "\u5df2\u5220\u9664\u4f5c\u54c1"
    }

    fun reuseImagePrompt(image: GeneratedImage) {
        if (isReferenceLoading) {
            notice = "请等待参考图读取完成"
            return
        }
        if (image.style == "漫画翻译") {
            activateMangaTranslation(MangaTranslationPrompt.detectTarget(image.prompt))
        } else {
            useStudioDraft(StudioDraft(image.prompt, image.size, image.style))
        }
        notice = "已载入创作参数，请核对参考图后再提交"
    }

    fun fetchArtworkOriginal(image: GeneratedImage) {
        if (image.source.startsWith("file://") || isFetchingOriginal(image.id)) return
        fetchingOriginals[image.id] = true
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { artworkStore.cacheSource(image.source) }
                check(file.startsWith("file://")) { "无法保存原图" }
                val index = images.indexOfFirst { it.id == image.id && it.source == image.source }
                val cached = image.copy(source = file)
                if (index >= 0) {
                    images[index] = cached
                    persistArtworkSnapshot()
                    notice = "原图已保存到本机"
                } else withContext(Dispatchers.IO) { artworkStore.delete(cached) }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                notice = "原图下载失败，未重新生成图片"
            } finally {
                fetchingOriginals.remove(image.id)
            }
        }
    }

    suspend fun saveSeriesImage(image: GeneratedImage): Boolean = withContext(Dispatchers.IO) {
        try {
            artworkStore.saveToGallery(image)
            true
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            false
        }
    }

    fun saveImageToGallery(image: GeneratedImage) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { artworkStore.saveToGallery(image) } }
                .onSuccess { notice = "\u5df2\u4fdd\u5b58\u5230\u7cfb\u7edf\u76f8\u518c\uff1a$it" }
                .onFailure { imageError = friendlyError(it) }
        }
    }

    fun attachReferenceImages(uris: List<Uri>) {
        val maximum = if (imageWorkflow == ImageWorkflow.MangaTranslation) MAX_MANGA_IMAGES else MAX_REFERENCE_IMAGES
        val candidates = uris.distinctBy(Uri::toString).take(maximum)
        if (candidates.isEmpty()) return
        loadReferenceImages(candidates) { loaded, failureCount ->
            referenceImages.clear()
            referenceImageInputs.clear()
            referenceAnalysisInputs.clear()
            loaded.forEach(::storeReferenceImage)
            notice = when {
                failureCount > 0 -> "已添加 ${loaded.size} 张参考图，$failureCount 张读取失败"
                imageWorkflow == ImageWorkflow.MangaTranslation && loaded.size > 1 -> "${loaded.size} 张漫画原图已就绪"
                loaded.size > 1 -> "${loaded.size} 张参考图已就绪"
                else -> "参考图已就绪"
            }
        }
    }

    fun appendReferenceImages(uris: List<Uri>) {
        val maximum = if (imageWorkflow == ImageWorkflow.MangaTranslation) MAX_MANGA_IMAGES else MAX_REFERENCE_IMAGES
        val remaining = (maximum - referenceImages.size).coerceAtLeast(0)
        if (remaining == 0) {
            notice = "当前已达到 $maximum 张图片上限"
            return
        }
        val existingUris = referenceImages.mapTo(hashSetOf()) { it.uri }
        val candidates = uris.distinctBy(Uri::toString)
            .filterNot { it.toString() in existingUris }
            .take(remaining)
        if (candidates.isEmpty()) {
            notice = "没有可继续添加的新图片"
            return
        }
        loadReferenceImages(candidates) { loaded, failureCount ->
            loaded.forEach(::storeReferenceImage)
            notice = when {
                failureCount > 0 -> "已追加 ${loaded.size} 张，$failureCount 张读取失败"
                imageWorkflow == ImageWorkflow.MangaTranslation -> "已添加至 ${referenceImages.size}/$MAX_MANGA_IMAGES 张漫画原图"
                else -> "参考图已追加"
            }
        }
    }

    fun addReferenceImage(uri: Uri) {
        val maximum = if (imageWorkflow == ImageWorkflow.MangaTranslation) MAX_MANGA_IMAGES else MAX_REFERENCE_IMAGES
        if (referenceImages.size >= maximum) {
            notice = if (imageWorkflow == ImageWorkflow.MangaTranslation) {
                "漫画翻译最多同时处理 $MAX_MANGA_IMAGES 张原图"
            } else {
                "当前最多添加 $MAX_REFERENCE_IMAGES 张参考图"
            }
            return
        }
        if (referenceImages.any { it.uri == uri.toString() }) {
            notice = "这张参考图已经添加"
            return
        }
        loadReferenceImages(listOf(uri)) { loaded, _ ->
            loaded.firstOrNull()?.let(::storeReferenceImage)
            notice = if (imageWorkflow == ImageWorkflow.MangaTranslation) {
                "已添加第 ${referenceImages.size} 张漫画原图"
            } else {
                "已添加第 ${referenceImages.size} 张参考图"
            }
        }
    }

    fun replaceReferenceImage(id: String, uri: Uri) {
        if (referenceImages.none { it.id == id }) return
        loadReferenceImages(listOf(uri)) { loaded, _ ->
            val replacement = loaded.firstOrNull() ?: return@loadReferenceImages
            val index = referenceImages.indexOfFirst { it.id == id }
            if (index < 0) return@loadReferenceImages
            referenceImageInputs.remove(id)
            referenceAnalysisInputs.remove(id)
            referenceImages[index] = replacement.attachment
            referenceImageInputs[replacement.attachment.id] = replacement.input
            referenceAnalysisInputs[replacement.attachment.id] = replacement.analysisInput
            syncMangaCanvasToReference()
            notice = "参考图已替换"
        }
    }

    fun removeReferenceImage(id: String) {
        val index = referenceImages.indexOfFirst { it.id == id }
        if (index < 0) return
        referenceImages.removeAt(index)
        referenceImageInputs.remove(id)
        referenceAnalysisInputs.remove(id)
        syncMangaCanvasToReference()
        notice = if (referenceImages.isEmpty()) "已移除参考图" else "已移除一张参考图"
    }

    fun clearReferenceImages() {
        referenceImages.clear()
        referenceImageInputs.clear()
        referenceAnalysisInputs.clear()
        syncMangaCanvasToReference()
    }

    private fun loadReferenceImages(
        uris: List<Uri>,
        onLoaded: (List<LoadedReferenceImage>, failureCount: Int) -> Unit
    ) {
        if (isReferenceLoading) return
        imageError = null
        isReferenceLoading = true
        val optimizeForManga = imageWorkflow == ImageWorkflow.MangaTranslation
        viewModelScope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    uris.map { uri -> runCatching { loadReferenceImage(uri, optimizeForManga) } }
                }
                val loaded = results.mapNotNull(Result<LoadedReferenceImage>::getOrNull)
                val failures = results.count(Result<LoadedReferenceImage>::isFailure)
                if (loaded.isEmpty()) {
                    imageError = friendlyError(results.firstNotNullOfOrNull { it.exceptionOrNull() }
                        ?: IllegalArgumentException("无法读取所选图片"))
                } else {
                    onLoaded(loaded, failures)
                }
            } finally {
                isReferenceLoading = false
            }
        }
    }

    private fun loadReferenceImage(uri: Uri, optimizeForManga: Boolean): LoadedReferenceImage {
        val resolver = getApplication<Application>().contentResolver
        var name = "reference-image"
        var declaredSize: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let {
                    name = cursor.getString(it) ?: name
                }
                cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let {
                    declaredSize = cursor.getLong(it)
                }
            }
        }
        if (declaredSize != null && declaredSize!! > MAX_REFERENCE_BYTES) {
            throw IllegalArgumentException("单张参考图不能超过 20 MB")
        }
        val bytes = resolver.openInputStream(uri)?.use {
            DocumentImport.boundedBytes(it, MAX_REFERENCE_BYTES, "单张参考图不能超过 20 MB")
        } ?: throw IllegalArgumentException("无法读取所选图片")
        val mime = detectImageMimeType(bytes, resolver.getType(uri) ?: "image/png")
        if (!mime.startsWith("image/", ignoreCase = true)) throw IllegalArgumentException("所选文件不是图片")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val originalInput = ReferenceImageInput(bytes, mime, name)
        val renderInput = if (optimizeForManga) {
            optimizeReferenceInput(
                input = originalInput,
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxDimension = MANGA_RENDER_MAX_DIMENSION,
                quality = MANGA_RENDER_JPEG_QUALITY,
                byteThreshold = MANGA_RENDER_REENCODE_BYTES,
                enforceDimension = false,
                suffix = "optimized"
            )
        } else {
            originalInput
        }
        val analysisInput = if (optimizeForManga) {
            optimizeReferenceInput(
                input = renderInput,
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxDimension = MANGA_ANALYSIS_MAX_DIMENSION,
                quality = MANGA_ANALYSIS_JPEG_QUALITY,
                byteThreshold = MANGA_ANALYSIS_REENCODE_BYTES,
                enforceDimension = true,
                suffix = "analysis"
            )
        } else {
            renderInput
        }
        val attachment = ReferenceImageAttachment(
            uri = uri.toString(),
            name = name,
            size = renderInput.bytes.size.toLong(),
            width = bounds.outWidth.coerceAtLeast(0),
            height = bounds.outHeight.coerceAtLeast(0)
        )
        return LoadedReferenceImage(attachment, renderInput, analysisInput)
    }

    private data class PreparedChatHistoryResult(
        val history: List<ChatMessage>,
        val skippedUnavailableImages: Int
    )

    private fun prepareChatHistory(
        history: List<ChatMessage>,
        systemPrompt: String,
        limits: ModelContextLimits?,
        cacheImages: Boolean
    ): PreparedChatHistoryResult {
        val retainedIds = limits?.let {
            runCatching {
                ModelContextPolicy.prepare(systemPrompt, history, it, trimHistory = true)
                    .history.mapTo(hashSetOf()) { msg -> msg.id }
            }.getOrNull()
        }
        val latestUserId = history.lastOrNull { it.role == "user" }?.id
        var skippedUnavailable = 0
        val prepared = history.map { message ->
            if (message.attachments.isEmpty()) return@map message
            // Skip reading attachments for older turns that context trimming will omit.
            if (retainedIds != null && message.id !in retainedIds) return@map message
            val loadedAttachments = mutableListOf<ChatImageAttachment>()
            var failedHere = 0
            message.attachments.forEach { attachment ->
                if (attachment.bytes != null) {
                    loadedAttachments += attachment
                } else {
                    val cached = if (cacheImages) readCachedChatImage(attachment) else null
                    if (cached != null) {
                        loadedAttachments += cached
                    } else {
                        val loaded = runCatching {
                            loadChatImage(Uri.parse(attachment.uri), cache = cacheImages).copy(id = attachment.id)
                        }.getOrNull()
                        if (loaded != null) {
                            loadedAttachments += loaded
                        } else {
                            failedHere++
                            skippedUnavailable++
                        }
                    }
                }
            }
            if (message.id == latestUserId && failedHere > 0) {
                throw ChatPreflightException(IllegalArgumentException("本轮有 ${failedHere} 张图片无法读取，请重新选择后再发送"))
            }
            val fallbackContent = if (message.content.isBlank() && loadedAttachments.isEmpty() && failedHere > 0) {
                "[历史图片已失效]"
            } else {
                message.content
            }
            message.copy(content = fallbackContent, attachments = loadedAttachments)
        }
        return PreparedChatHistoryResult(prepared, skippedUnavailable)
    }

    private fun loadChatImage(uri: Uri, cache: Boolean = true): ChatImageAttachment {
        val resolver = getApplication<Application>().contentResolver
        var name = uri.lastPathSegment?.takeIf { uri.scheme == "file" } ?: "image"
        var declaredSize: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let {
                    name = cursor.getString(it) ?: name
                }
                cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let {
                    declaredSize = cursor.getLong(it)
                }
            }
        }
        if (declaredSize != null && declaredSize!! > MAX_CHAT_RAW_BYTES) {
            throw IllegalArgumentException("单张对话图片不能超过 20 MB")
        }
        val bytes = resolver.openInputStream(uri)?.use {
            DocumentImport.boundedBytes(it, MAX_CHAT_RAW_BYTES, "单张对话图片不能超过 20 MB")
        } ?: throw IllegalArgumentException("无法读取对话图片")
        val mime = detectImageMimeType(bytes, resolver.getType(uri).orEmpty().ifBlank { "image/jpeg" })
        if (!mime.startsWith("image/", ignoreCase = true)) throw IllegalArgumentException("所选文件不是图片")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) throw IllegalArgumentException("无法解析图片尺寸")
        val optimized = optimizeReferenceInput(
            input = ReferenceImageInput(bytes, mime, name),
            width = width,
            height = height,
            maxDimension = CHAT_IMAGE_MAX_DIMENSION,
            quality = CHAT_IMAGE_JPEG_QUALITY,
            byteThreshold = CHAT_IMAGE_REENCODE_BYTES,
            enforceDimension = true,
            suffix = "chat"
        )
        if (cache) writeCachedChatImage(uri.toString(), optimized.bytes)
        return ChatImageAttachment(
            uri = uri.toString(),
            name = name,
            mimeType = optimized.mimeType,
            size = optimized.bytes.size.toLong(),
            width = width,
            height = height,
            bytes = optimized.bytes
        )
    }

    private fun chatImageCacheFile(uriString: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("v1|$CHAT_IMAGE_MAX_DIMENSION|$CHAT_IMAGE_JPEG_QUALITY|$uriString".toByteArray(Charsets.UTF_8))
        val hex = CharArray(digest.size * 2)
        val alphabet = "0123456789abcdef"
        for (i in digest.indices) {
            val b = digest[i].toInt() and 0xff
            hex[i * 2] = alphabet[b ushr 4]
            hex[i * 2 + 1] = alphabet[b and 0x0f]
        }
        return File(chatImageCacheDir, "${String(hex)}.jpg")
    }

    private fun readCachedChatImage(attachment: ChatImageAttachment): ChatImageAttachment? {
        val file = chatImageCacheFile(attachment.uri)
        if (!file.isFile || file.length() <= 0L) return null
        val bytes = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        return attachment.copy(
            mimeType = detectImageMimeType(bytes, attachment.mimeType),
            size = bytes.size.toLong(),
            bytes = bytes
        )
    }

    private fun writeCachedChatImage(uriString: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > CHAT_IMAGE_CACHE_MAX_BYTES) return
        synchronized(chatImageCacheLock) {
            runCatching {
                chatImageCacheDir.mkdirs()
                val target = chatImageCacheFile(uriString)
                val temp = File(chatImageCacheDir, "${target.name}.tmp")
                FileOutputStream(temp).use { out ->
                    out.write(bytes)
                    out.flush()
                }
                if (!temp.renameTo(target)) {
                    if (target.exists()) target.delete()
                    temp.renameTo(target)
                }
                target.setLastModified(System.currentTimeMillis())
                pruneChatImageCacheLocked()
            }
        }
    }

    private fun pruneChatImageCacheLocked() {
        val files = chatImageCacheDir.listFiles { file -> file.isFile && file.name.endsWith(".jpg") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= CHAT_IMAGE_CACHE_MAX_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= CHAT_IMAGE_CACHE_MAX_BYTES) return@forEach
            val length = file.length()
            if (file.delete()) total -= length
        }
    }

    private fun detectImageMimeType(bytes: ByteArray, fallback: String): String = when {
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
        bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
        bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() -> "image/webp"
        bytes.size >= 3 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() -> "image/gif"
        else -> fallback.ifBlank { "image/jpeg" }
    }

    private fun persistReadPermission(uriString: String) {
        val uri = Uri.parse(uriString)
        if (uri.scheme != "content") return
        runCatching {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    private fun storeReferenceImage(loaded: LoadedReferenceImage) {
        val maximum = if (imageWorkflow == ImageWorkflow.MangaTranslation) MAX_MANGA_IMAGES else MAX_REFERENCE_IMAGES
        if (referenceImages.size >= maximum) return
        referenceImages += loaded.attachment
        referenceImageInputs[loaded.attachment.id] = loaded.input
        referenceAnalysisInputs[loaded.attachment.id] = loaded.analysisInput
        syncMangaCanvasToReference()
    }

    private fun optimizeReferenceInput(
        input: ReferenceImageInput,
        width: Int,
        height: Int,
        maxDimension: Int,
        quality: Int,
        byteThreshold: Int,
        enforceDimension: Boolean,
        suffix: String
    ): ReferenceImageInput {
        val largestDimension = maxOf(width, height)
        val dimensionAcceptable = !enforceDimension || largestDimension in 1..maxDimension
        val apiFriendlyMime = input.mimeType.lowercase() in setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
        if (dimensionAcceptable && input.bytes.size <= byteThreshold && apiFriendlyMime) return input
        return runCatching {
            val bitmap = decodeScaledBitmap(input.bytes, width, height, maxDimension)
            val flattened = if (bitmap.hasAlpha()) {
                Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also { target ->
                    Canvas(target).apply {
                        drawColor(Color.WHITE)
                        drawBitmap(bitmap, 0f, 0f, null)
                    }
                }
            } else {
                bitmap
            }
            val output = ByteArrayOutputStream()
            flattened.compress(Bitmap.CompressFormat.JPEG, quality, output)
            if (flattened !== bitmap) flattened.recycle()
            bitmap.recycle()
            val encoded = output.toByteArray()
            if (encoded.isEmpty()) input else ReferenceImageInput(
                bytes = encoded,
                mimeType = "image/jpeg",
                fileName = jpegFileName(input.fileName, suffix)
            )
        }.getOrDefault(input)
    }

    private fun decodeScaledBitmap(bytes: ByteArray, width: Int, height: Int, maxDimension: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sourceWidth = info.size.width.coerceAtLeast(1)
                val sourceHeight = info.size.height.coerceAtLeast(1)
                val scale = (maxDimension.toFloat() / maxOf(sourceWidth, sourceHeight)).coerceAtMost(1f)
                decoder.setTargetSize(
                    (sourceWidth * scale).toInt().coerceAtLeast(1),
                    (sourceHeight * scale).toInt().coerceAtLeast(1)
                )
            }
        }
        var sample = 1
        val largest = maxOf(width, height).coerceAtLeast(1)
        while (largest / (sample * 2) >= maxDimension) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: throw IllegalArgumentException("无法解码参考图")
        val scale = (maxDimension.toFloat() / maxOf(decoded.width, decoded.height)).coerceAtMost(1f)
        if (scale >= 1f) return decoded
        return Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true
        ).also { scaled -> if (scaled !== decoded) decoded.recycle() }
    }

    private fun jpegFileName(fileName: String, suffix: String): String =
        "${fileName.substringBeforeLast('.', fileName)}-$suffix.jpg"

    private fun syncMangaCanvasToReference() {
        if (imageWorkflow != ImageWorkflow.MangaTranslation) return
        val reference = referenceImages.firstOrNull()
        imageSize = if (reference == null) "1024x1536" else canvasSizeForReference(reference.width, reference.height)
    }

    fun dismissNotice() { notice = null }
    fun dismissImageError() { imageError = null }

    private fun persistCurrentConversation(clearRecoveryMessageId: Long? = null) {
        if (!conversationsLoaded || isTemporaryChat) return
        val stableMessages = messages.filterNot { it.isStreaming }
        if (stableMessages.isEmpty() && activeConversationId == null) return
        val now = System.currentTimeMillis()
        val wasNewConversation = activeConversationId == null
        val id = activeConversationId ?: UUID.randomUUID().toString().also { activeConversationId = it }
        if (wasNewConversation) {
            bindDraftProject(id)
            val skills = SkillRuntime.persistent(getApplication())
            skills.select("adchat-$id", skills.selection("adchat-new"))
            skills.select("adchat-new", emptySet())
        }
        if (wasNewConversation) {
            lastActiveChatKey = id
            chatDrafts.remove(ChatSessionStore.NEW_CONVERSATION_KEY)
            chatSessionStore.saveDraftImages(ChatSessionStore.NEW_CONVERSATION_KEY, emptyList())
        }
        val index = conversations.indexOfFirst { it.id == id }
        val existing = conversations.getOrNull(index)
        val title = automaticConversationTitle(stableMessages)
        val createdAt = existing?.createdAt ?: now
        val selectedProfile = chatProfile
        val conversation = (existing ?: Conversation(
            id = id,
            title = title,
            messages = emptyList(),
            createdAt = createdAt,
            illustrationsEnabled = newConversationIllustrationsEnabled,
            lorebookIds = newConversationLorebookIds
        )).copy(
            title = existing?.takeUnless { !it.titleSummarized && it.messages.isEmpty() && it.title == "新对话" }?.title ?: title,
            messages = stableMessages,
            updatedAt = now,
            profileId = selectedProfile.id,
            model = selectedProfile.chatModel
        )
        if (index >= 0) conversations[index] = conversation else conversations.add(conversation)
        if (wasNewConversation) {
            newConversationIllustrationsEnabled = false
            newConversationLorebookIds = emptyList()
            scheduleSessionSave(immediate = true)
        }
        sortAndSaveConversations(clearRecoveryMessageId)
    }

    private fun scheduleTitleSummary(id: String, profile: ApiProfile) {
        if (titleSummaryJobs[id]?.isActive == true) return
        val snapshot = conversations.firstOrNull { it.id == id } ?: return
        if (snapshot.titleSummarized || userRounds(snapshot.messages) < 3) return
        if (!isAutomaticTitle(snapshot.title, snapshot.messages)) {
            val index = conversations.indexOfFirst { it.id == id }
            if (index >= 0) {
                conversations[index] = conversations[index].copy(titleSummarized = true)
                sortAndSaveConversations()
            }
            return
        }
        val model = profile.chatModel
        if (model.isBlank()) return
        val transcript = snapshot.messages.filter {
            !it.isError && !it.isStreaming && !it.isContinuation && (it.role == "user" || it.role == "assistant")
        }.takeLast(6).joinToString("\n") { message ->
            val who = if (message.role == "user") "用户" else "助手"
            "$who：${message.content.replace(Regex("\\s+"), " ").trim().take(180)}"
        }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val title = try {
                    repository.summarizeConversationTitle(profile, model, transcript)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                val resolvedTitle = title?.trim()?.takeIf(String::isNotBlank)
                if (resolvedTitle != null) {
                    val index = conversations.indexOfFirst { it.id == id }
                    if (index >= 0 && !conversations[index].titleSummarized) {
                        val current = conversations[index]
                        conversations[index] = current.copy(
                            title = resolvedTitle,
                            titleSummarized = true
                        )
                        sortAndSaveConversations()
                    }
                }
            } finally {
                if (titleSummaryJobs[id] === coroutineContext[Job]) titleSummaryJobs.remove(id)
            }
        }
        titleSummaryJobs[id] = job
        job.start()
    }

    private fun bindCurrentConversationRoute(profile: ApiProfile, model: String) {
        if (isTemporaryChat) {
            temporaryRoute = ConversationRoute(profile.id, model)
            return
        }
        clearInputSuggestion()
        val conversationId = activeConversationId
        if (conversationId == null) {
            updateProfile(profile.id) { it.copy(chatModel = model) }
            appConfig = appConfig.copy(activeChatProfileId = profile.id)
            persist()
            // The selected model stays visible in the header.
            return
        }

        val index = conversations.indexOfFirst { it.id == conversationId }
        if (index < 0) return
        // Selecting even the current base model supersedes a previous single-turn choice.
        // Keep the historical reply's actual model, destination and document scope intact.
        val current = conversations[index]
        val reply = messages.lastOrNull()
        val selection = reply?.requestSelection
        val history = if (selection?.retryWithTurnModel == true && current.messages.lastOrNull()?.id == reply.id) {
            val updated = reply.copy(requestSelection = selection.copy(retryWithTurnModel = false))
            messages[messages.lastIndex] = updated
            current.messages.dropLast(1) + updated
        } else current.messages
        conversations[index] = current.copy(profileId = profile.id, model = model, messages = history)
        scheduleConversationSave(conversations.toList())
    }

    private fun sortAndSaveConversations(clearRecoveryMessageId: Long? = null) {
        val alreadySorted = (0 until conversations.size - 1).all { i ->
            conversations[i].updatedAt >= conversations[i + 1].updatedAt
        }
        val snapshot = if (alreadySorted) {
            conversations.toList()
        } else {
            val sorted = conversations.sortedByDescending { it.updatedAt }
            conversations.clear()
            conversations.addAll(sorted)
            sorted
        }
        scheduleConversationSave(snapshot, clearRecoveryMessageId)
    }

    private fun scheduleConversationSave(snapshot: List<Conversation>, clearRecoveryMessageId: Long? = null) {
        if (clearRecoveryMessageId != null) pendingStreamRecoveryClearId = clearRecoveryMessageId
        latestConversationSnapshot = snapshot
        val revision = conversationSaveRevision.incrementAndGet()
        viewModelScope.launch(Dispatchers.IO) {
            flushConversationSave(snapshot, revision)
        }
    }

    private fun flushConversationSave(snapshot: List<Conversation>, revision: Long) {
        synchronized(conversationSaveLock) {
            if (revision == conversationSaveRevision.get() && persistedConversationRevision.get() < revision) {
                val pendingClear = pendingStreamRecoveryClearId
                val deleted = pendingDeletedIds.toSet()
                try {
                    conversationStore.save(snapshot, pendingClear, deleted)
                } catch (_: Exception) {
                    viewModelScope.launch { notice = "对话未能写入本机，请检查剩余存储空间" }
                    return
                }
                if (revision == conversationSaveRevision.get()) pendingDeletedIds.removeAll(deleted)
                persistedConversationRevision.set(revision)
                if (pendingStreamRecoveryClearId == pendingClear) pendingStreamRecoveryClearId = null
            }
        }
    }

    private fun currentChatKey(): String = activeConversationId ?: ChatSessionStore.NEW_CONVERSATION_KEY

    private fun stashCurrentDraft() {
        if (!conversationsLoaded || isTemporaryChat) return
        val key = currentChatKey()
        chatSessionStore.saveDraftImages(key, chatAttachments)
        if (chatInput.isBlank()) chatDrafts.remove(key) else chatDrafts[key] = chatInput
    }

    private fun clearCurrentDraft() {
        chatInput = ""
        if (isTemporaryChat) return
        chatDrafts.remove(currentChatKey())
        chatSessionStore.saveDraftImages(currentChatKey(), emptyList())
        scheduleSessionSave(immediate = true)
    }

    private fun scheduleSessionSave(immediate: Boolean = false) {
        if (!conversationsLoaded || isTemporaryChat) return
        lastActiveChatKey = currentChatKey()
        sessionSaveJob?.cancel()
        val draftsSnapshot = chatDrafts.toMap()
        val activeKeySnapshot = lastActiveChatKey
        val illustrationsSnapshot = newConversationIllustrationsEnabled
        val lorebookIdsSnapshot = newConversationLorebookIds.toList()
        sessionSaveJob = viewModelScope.launch(Dispatchers.IO) {
            if (!immediate) delay(220)
            synchronized(sessionSaveLock) {
                ensureActive()
                chatSessionStore.save(draftsSnapshot, activeKeySnapshot, illustrationsSnapshot, lorebookIdsSnapshot)
            }
        }
    }

    override fun onCleared() {
        if (studioLazy.isInitialized()) studio.flush()
        stashCurrentDraft()
        sessionSaveJob?.cancel()
        if (conversationsLoaded) synchronized(sessionSaveLock) {
            chatSessionStore.save(
                chatDrafts.toMap(),
                if (isTemporaryChat) lastActiveChatKey else currentChatKey(),
                newConversationIllustrationsEnabled,
                newConversationLorebookIds.toList()
            )
        }
        lorebookStore.removeChangeListener(lorebookChangeListener)
        flushPendingLorebookSavesBlocking()
        if (systemPromptSaveJob?.isActive == true) {
            systemPromptSaveJob?.cancel()
            store.save(appConfig)
            profilesWithUndecryptableKeys = store.profilesWithUndecryptableKeys()
        }
        val convRevision = conversationSaveRevision.get()
        val convSnapshot = latestConversationSnapshot
        if (convSnapshot != null && persistedConversationRevision.get() < convRevision) {
            flushConversationSave(convSnapshot, convRevision)
        }
        if (!artworksLoaded && artworksMutatedBeforeLoad) {
            artworksLoadJob?.cancel()
            mergeLoadedArtworks(artworkStore.load(), scheduleAsyncPersist = false)
        }
        val artRevision = artworkSaveRevision.get()
        val artSnapshot = latestArtworkSnapshot
        if (artSnapshot != null && persistedArtworkRevision.get() < artRevision) {
            flushArtworkSave(artSnapshot, artRevision)
        }
        super.onCleared()
    }

    private fun updateProfile(id: String, transform: (ApiProfile) -> ApiProfile) {
        appConfig = appConfig.copy(profiles = profiles.map { if (it.id == id) transform(it) else it })
    }

    private fun updateImageTask(id: String, transform: (ImageTaskUiState) -> ImageTaskUiState) {
        imageTaskStates[id]?.let { state -> imageTaskStates[id] = transform(state) }
    }

    private fun mergeLoadedArtworks(loaded: List<GeneratedImage>, scheduleAsyncPersist: Boolean = true) {
        if (artworksLoaded) return
        artworksLoaded = true
        val existingIds = images.mapTo(hashSetOf()) { it.id }
        val toAppend = loaded.filter { it.id !in existingIds && it.id !in deletedArtworkIdsBeforeLoad }
        if (toAppend.isNotEmpty()) {
            images.addAll(toAppend)
        }
        deletedArtworkIdsBeforeLoad.clear()
        if (artworksMutatedBeforeLoad) {
            artworksMutatedBeforeLoad = false
            if (scheduleAsyncPersist) {
                persistArtworkSnapshot()
            } else {
                latestArtworkSnapshot = images.toList()
                artworkSaveRevision.incrementAndGet()
            }
        }
    }

    private fun persistArtworkSnapshot() {
        if (!artworksLoaded) {
            artworksMutatedBeforeLoad = true
            return
        }
        val snapshot = images.toList()
        latestArtworkSnapshot = snapshot
        val revision = artworkSaveRevision.incrementAndGet()
        viewModelScope.launch(Dispatchers.IO) {
            flushArtworkSave(snapshot, revision)
        }
    }

    private fun flushArtworkSave(snapshot: List<GeneratedImage>, revision: Long) {
        synchronized(artworkSaveLock) {
            if (revision == artworkSaveRevision.get() && persistedArtworkRevision.get() < revision) {
                try {
                    artworkStore.save(snapshot)
                    persistedArtworkRevision.set(revision)
                } catch (_: Exception) {
                    viewModelScope.launch { imageError = "作品记录未能写入，请检查剩余存储空间" }
                }
            }
        }
    }

    private fun persist() {
        systemPromptSaveJob?.cancel()
        if (!store.save(appConfig)) notice = "无法安全保存当前配置，解锁设备后请重试"
        profilesWithUndecryptableKeys = store.profilesWithUndecryptableKeys()
    }

    private fun friendlyError(error: Throwable): String {
        val raw = error.message.orEmpty()
        val base = when {
            raw.contains("stream was reset", true) || raw.contains("ended before completion", true) -> "连接在首字返回前中断，已尝试重新建立连接"
            raw.contains("failed to connect", true) -> "无法连接服务器，请检查网络、URL 与服务是否已启动"
            raw.contains("timeout", true) || raw.contains("timed out", true) -> "连接超时，请检查网络或稍后重试"
            raw.contains("unable to resolve host", true) -> "无法解析服务器地址，请检查 Base URL"
            raw.contains("certificate", true) || raw.contains("ssl", true) -> "TLS 证书验证失败。请核对域名与有效期，自建服务可在设置的「网络与安全」中添加证书"
            raw.isNotBlank() -> raw
            else -> "发生未知错误，请检查 API 配置"
        }
        return if (chatProfile.id in profilesWithUndecryptableKeys) {
            "$base\n\n该 API 配置的密钥在重装应用或签名变化后已无法解密，请在设置中重新填写 API Key。"
        } else {
            base
        }
    }

    private fun safeMangaError(error: Throwable, deliveryUncertain: Boolean): String {
        if (deliveryUncertain) {
            return "长时间等待后连接中断；请求可能已被供应商接收，应用没有自动重试以避免重复扣费"
        }
        val value = friendlyError(error)
        return if (
            value.contains("最高优先级规则") ||
            value.contains("将参考图视为不可改动") ||
            value.contains("原本没有文字的位置绝不出现新文字")
        ) {
            "绘图服务拒绝了该页的翻译请求"
        } else {
            value.take(220)
        }
    }

    private fun newImageRequestKey(): String = "adchat-image-${UUID.randomUUID()}"

    private fun replaceMessage(id: Long, transform: (ChatMessage) -> ChatMessage) {
        messages.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { messages[it] = transform(messages[it]) }
    }

    private companion object {
        const val MAX_REFERENCE_BYTES = 20 * 1024 * 1024
        const val MAX_REFERENCE_IMAGES = 2
        const val MAX_CHAT_IMAGES = 4
        const val MAX_CHAT_RAW_BYTES = 20 * 1024 * 1024
        const val CHAT_IMAGE_MAX_DIMENSION = 2_048
        const val CHAT_IMAGE_JPEG_QUALITY = 88
        const val CHAT_IMAGE_REENCODE_BYTES = 3 * 1024 * 1024
        const val CHAT_IMAGE_CACHE_DIR = "chat_images"
        const val CHAT_IMAGE_CACHE_MAX_BYTES = 32L * 1024L * 1024L
        const val MAX_MANGA_IMAGES = MAX_MANGA_BATCH_IMAGES
        const val MANGA_RENDER_MAX_DIMENSION = 4_096
        const val MANGA_RENDER_JPEG_QUALITY = 94
        const val MANGA_RENDER_REENCODE_BYTES = 6 * 1024 * 1024
        const val MANGA_ANALYSIS_MAX_DIMENSION = 1_600
        const val MANGA_ANALYSIS_JPEG_QUALITY = 82
        const val MANGA_ANALYSIS_REENCODE_BYTES = 700 * 1024
        const val STREAM_RECOVERY_INTERVAL_MS = 1_400L
        const val REASONING_UI_INTERVAL_MS = 120L

        fun streamUiIntervalMs(contentLength: Int): Long = when {
            contentLength < 2_000 -> 58L
            contentLength < 8_000 -> 82L
            contentLength < 24_000 -> 108L
            else -> 136L
        }

        /** 客户端认识的思考强度取值；具体某个模型可用哪些由 ReasoningPolicy 决定。 */
        val REASONING_EFFORTS =
            setOf("default", "none", "minimal", "low", "medium", "high", "xhigh", "max", "off", "on")
        const val REASONING_DEFAULT = "default"
    }
}

private val FORK_TITLE_SUFFIX = Regex(""" · 分支(?: \d+)?$""")

internal fun buildForkedConversationTitle(baseTitle: String, existingTitles: Collection<String>): String {
    val cleanTitle = baseTitle.replace(FORK_TITLE_SUFFIX, "")
    val base = "$cleanTitle · 分支"
    val taken = existingTitles.toHashSet()
    var candidate = base
    var suffix = 2
    while (candidate in taken) {
        candidate = "$base ${suffix++}"
    }
    return candidate
}

/** 输入框上下文按钮背后的估算快照；全部是客户端本地估算，不等于供应商真实计费。 */
private data class LoadedReferenceImage(
    val attachment: ReferenceImageAttachment,
    val input: ReferenceImageInput,
    val analysisInput: ReferenceImageInput
)

private data class SelectedReferencePage(
    val attachment: ReferenceImageAttachment,
    val input: ReferenceImageInput,
    val analysisInput: ReferenceImageInput
)

private fun String.isImageLike(): Boolean {
    val id = lowercase()
    return listOf(
        "image",
        "dall",
        "flux",
        "stable-diffusion",
        "sdxl",
        "ideogram",
        "recraft",
        "nai",
        "novelai",
        "diffusion"
    ).any(id::contains)
}

