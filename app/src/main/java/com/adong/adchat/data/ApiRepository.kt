package com.adong.adchat.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException

class ApiRepository internal constructor(
    private val skillLoader: SkillLoader = GitHubSkillRuntime,
    private val skillBundleLoader: SkillBundleLoader = GitHubSkillBundleRuntime,
    private val nativeSkillUploader: NativeSkillUploader = NativeSkillsApi,
    private val preferNativeSkills: Boolean = false,
    client: OkHttpClient? = null
) {
    private val client: OkHttpClient by lazy { client ?: defaultApiClient() }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    // Some OpenAI-compatible gateways terminate long HTTP/2 SSE streams with RST_STREAM CANCEL.
    // A dedicated HTTP/1.1 client avoids that transport failure and tolerates long reasoning pauses.
    private val streamingClient: OkHttpClient by lazy {
        this.client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.MINUTES)
            .writeTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val paidImageDispatcher by lazy { longTaskDispatcher() }

    private val imageClient: OkHttpClient by lazy {
        this.client.newBuilder()
            .dispatcher(paidImageDispatcher)
            .applyImageRequestPolicy()
            .build()
    }

    private val mangaAnalysisClient: OkHttpClient by lazy {
        this.client.newBuilder()
            .dispatcher(paidImageDispatcher)
            .applyMangaAnalysisRequestPolicy()
            .build()
    }

    suspend fun fetchModels(profile: ApiProfile): ConnectionResult = withContext(Dispatchers.IO) {
        validateProfile(profile)
        val url = resolveUrl(profile.baseUrl, profile.modelsPath)
        val started = System.nanoTime()
        val request = requestBuilder(profile, url).get().build()
        client.apiCall(profile, request).withCancellableResponse { response ->
            val text = response.body?.string().orEmpty()
            ensureSuccess(response, text)
            val root = runCatching { JSONObject(text) }
                .getOrElse { throw IllegalStateException("模型接口返回的不是有效 JSON") }
            val data = root.optJSONArray("data") ?: root.optJSONArray("models") ?: JSONArray()
            val models = buildList {
                for (index in 0 until data.length()) {
                    when (val item = data.opt(index)) {
                        is JSONObject -> item.optString("id").takeIf { it.isNotBlank() }?.let { add(ApiModel(it, item.optString("owned_by"))) }
                        is String -> if (item.isNotBlank()) add(ApiModel(item))
                    }
                }
            }.distinctBy { it.id }.sortedBy { it.id.lowercase() }
            ConnectionResult(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), models, url)
        }
    }

    suspend fun streamChat(
        profile: ApiProfile,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        cacheKey: String,
        trimHistory: Boolean = true,
        skillsAllowed: Boolean = true,
        generationOptions: ChatGenerationOptions = ChatGenerationOptions(),
        searchBackend: SearchBackendConfig? = null,
        injectionPreset: PromptInjectionPreset? = null,
        worldEntries: List<PromptInjectionEntry> = emptyList(),
        userName: String = "User",
        onContextTrim: suspend (Int) -> Unit = {},
        onRecovery: suspend (StreamRecoveryEvent) -> Unit = {},
        onToolActivity: suspend (ChatToolActivity) -> Unit = {},
        onReasoning: suspend (String) -> Unit = {},
        onAskUser: suspend (AskUserPrompt) -> String = { "" },
        allowReasoningContinuation: Boolean = true,
        projectSkills: Set<String> = emptySet(),
        onDelta: suspend (String) -> Unit
    ): ChatCompletionResult = withContext(Dispatchers.IO) {
        validateProfile(profile)
        require(model.isNotBlank()) { "Model is required" }
        val requestGenerationOptions = generationOptions.normalized()
        val requestedSkillUrl = if (skillsAllowed) requestedGitHubSkillUrl(history) else null
        val installed = if (skillsAllowed) skillLoader.listInstalled().filter { it.enabled } else emptyList()
        val requestedInstalledSkill = requestedInstalledSkillName(history, installed)
        val selected = if (skillsAllowed) {
            (skillLoader.selected(cacheKey) + installed.filter { it.sourceUrl in projectSkills })
                .distinctBy { it.sourceUrl }.take(4)
        } else emptyList()
        val available = (selected + installed.filter { it.name == requestedInstalledSkill || it.sourceUrl == requestedSkillUrl }.map { skillLoader.load(it.sourceUrl) }).distinctBy { it.sourceUrl }
        val requestedSkillSelectors = (listOfNotNull(requestedSkillUrl ?: requestedInstalledSkill) + available.flatMap {
            listOf(it.sha256, it.sourceUrl, it.resolvedUrl, it.name)
        }).map(String::trim).filter(String::isNotBlank).distinct()
        val requestSkillLoader = SkillSession(
            skillLoader,
            available,
            maxReadTokens = profile.contextLimits(model)?.inputTokens
        ) { loaded ->
            if (skillLoader is SkillRuntime && (requestedSkillUrl != null || requestedInstalledSkill != null)) {
                skillLoader.select(cacheKey, skillLoader.selection(cacheKey) + loaded.sourceUrl)
            }
        }
        val requireSkillLoad = requestedSkillUrl != null || requestedInstalledSkill != null
        var skillLoadingEnabled = requestedSkillSelectors.isNotEmpty()
        val effectiveSearchBackend = when {
            !profile.webSearchEnabled || profile.usesResponses(model) -> null
            searchBackend != null -> searchBackend
            !model.isDedicatedChatSearchModel() -> SearchBackendConfig(
                profile = profile,
                model = model,
                allowXSearch = false,
                directSearch = true
            )
            else -> null
        }
        val delegatedSearchEnabled = effectiveSearchBackend != null
        require(!skillLoadingEnabled || !profile.webSearchEnabled || profile.usesResponses(model) || delegatedSearchEnabled) {
            "当前 Chat 服务的原生联网搜索与技能工具不能同时使用；请配置 Aster 联网搜索后端，或关闭联网搜索/Skill。"
        }
        var nativeSkillReference: NativeSkillReference? = null
        if (preferNativeSkills && requestedSkillUrl != null && profile.usesResponses(model)) {
            onToolActivity(ChatToolActivity("native_skill", LOAD_SKILL_TOOL, "正在从 GitHub 准备原生 Skill", TOOL_STATUS_RUNNING))
            try {
                val bundle = skillBundleLoader.loadBundle(requestedSkillUrl)
                nativeSkillReference = nativeSkillUploader.upload(profile, bundle)
                skillLoadingEnabled = false
                onToolActivity(ChatToolActivity(
                    "native_skill",
                    LOAD_SKILL_TOOL,
                    "已通过原生 Skills API 加载：${nativeSkillReference?.name ?: bundle.name}",
                    TOOL_STATUS_COMPLETED
                ))
            } catch (unsupported: NativeSkillsUnsupportedException) {
                skillLoadingEnabled = true
                onToolActivity(ChatToolActivity(
                    "native_skill",
                    LOAD_SKILL_TOOL,
                    "当前服务不支持原生 Skills，改用 GitHub 兼容加载",
                    TOOL_STATUS_COMPLETED
                ))
            } catch (error: Throwable) {
                onToolActivity(ChatToolActivity(
                    "native_skill",
                    LOAD_SKILL_TOOL,
                    error.message ?: "原生 Skill 加载失败",
                    TOOL_STATUS_FAILED
                ))
                throw error
            }
        }
        val askUserEnabled = skillsAllowed && BuiltInSkills.isEnabled(skillLoader)
        val toolsActive = profile.webSearchEnabled || profile.fileCreationEnabled || skillLoadingEnabled || askUserEnabled
        val activeWorldEntries = worldEntries.filter { it.enabled && it.content.isNotBlank() }
        val activeStyleEntry = injectionPreset?.entries
            ?.firstOrNull { it.id == NarrativeStylePackCatalog.ENTRY_ID && it.enabled && it.content.isNotBlank() }
        val preflightSystemPrompt = if (activeWorldEntries.isEmpty() && activeStyleEntry == null) {
            systemPrompt
        } else {
            listOf(
                systemPrompt,
                PromptInjectionRuntime.formatWorldInfoBlock(activeWorldEntries),
                activeStyleEntry?.content.orEmpty()
            )
                .filter(String::isNotBlank)
                .joinToString("\n\n")
        }
        val initialContext = try {
            ModelContextPolicy.prepare(preflightSystemPrompt, history, profile.contextLimits(model), trimHistory)
        } catch (error: IllegalArgumentException) {
            throw ChatPreflightException(error)
        }
        if (initialContext.omittedTurns > 0) onContextTrim(initialContext.omittedTurns)

        suspend fun executeAttempt(
            attemptHistory: List<ChatMessage>,
            deltaSink: suspend (String) -> Unit
        ): ChatCompletionResult {
            val prepared = ModelContextPolicy.prepare(preflightSystemPrompt, attemptHistory, profile.contextLimits(model), trimHistory = false)
            val activeInjection = injectionPreset?.takeIf { it.enabledCount > 0 }
            val hasAttachments = prepared.history.any { it.attachments.isNotEmpty() }
            return if (activeInjection != null && activeInjection.pureMode && !hasAttachments && !profile.usesAnthropicMessages(model) && !profile.usesResponses(model)) {
                var emittedFromTunnel = false
                try {
                    streamChatCompletionsTunnel(
                        profile = profile,
                        model = model,
                        systemPrompt = systemPrompt,
                        history = prepared.history,
                        cacheKey = cacheKey,
                        preset = activeInjection,
                        worldEntries = activeWorldEntries,
                        userName = userName,
                        inputBudgetTokens = profile.contextLimits(model)?.inputTokens,
                        generationOptions = requestGenerationOptions,
                        outputTokenLimit = listOfNotNull(
                            profile.contextLimits(model)?.outputTokens,
                            requestGenerationOptions.maxOutputTokens
                        ).minOrNull(),
                        onReasoning = onReasoning,
                        onDelta = { delta ->
                            if (delta.isNotEmpty()) emittedFromTunnel = true
                            deltaSink(delta)
                        }
                    )
                } catch (error: Throwable) {
                    if (emittedFromTunnel || error is CancellationException || !error.isTunnelFallbackEligible()) throw error
                    streamChatCompletions(
                        profile, model, systemPrompt, prepared.history, cacheKey, explicitCache = false,
                        skillSelectors = if (skillLoadingEnabled) requestedSkillSelectors else emptyList(),
                        requestSkillLoader = requestSkillLoader, requireSkillLoad = requireSkillLoad,
                        searchBackend = effectiveSearchBackend,
                        generationOptions = requestGenerationOptions,
                        askUserEnabled = askUserEnabled,
                        allowReasoningContinuation = allowReasoningContinuation,
                        injectionPreset = activeInjection.copy(pureMode = false),
                        worldEntries = activeWorldEntries,
                        userName = userName,
                        onToolActivity = onToolActivity,
                        onReasoning = onReasoning,
                        onAskUser = onAskUser,
                        onDelta = deltaSink
                    )
                }
            } else if (profile.usesAnthropicMessages(model)) {
                streamAnthropicMessages(
                    profile, model, systemPrompt, prepared.history, cacheKey,
                    skillSelectors = if (skillLoadingEnabled) requestedSkillSelectors else emptyList(),
                    requestSkillLoader = requestSkillLoader, requireSkillLoad = requireSkillLoad,
                    searchBackend = effectiveSearchBackend,
                    generationOptions = requestGenerationOptions,
                    askUserEnabled = askUserEnabled,
                    allowReasoningContinuation = allowReasoningContinuation,
                    injectionPreset = activeInjection,
                    worldEntries = activeWorldEntries,
                    userName = userName,
                    onToolActivity = onToolActivity,
                    onReasoning = onReasoning,
                    onAskUser = onAskUser,
                    onDelta = deltaSink
                )
            } else if (profile.usesResponses(model)) {
                streamResponses(
                    profile, model, systemPrompt, prepared.history, cacheKey,
                    skillSelectors = if (skillLoadingEnabled) requestedSkillSelectors else emptyList(),
                    requestSkillLoader = requestSkillLoader, requireSkillLoad = requireSkillLoad,
                    nativeSkillReference = nativeSkillReference,
                    generationOptions = requestGenerationOptions,
                    askUserEnabled = askUserEnabled,
                    injectionPreset = activeInjection,
                    worldEntries = activeWorldEntries,
                    userName = userName,
                    onToolActivity = onToolActivity,
                    onReasoning = onReasoning,
                    onAskUser = onAskUser,
                    onDelta = deltaSink
                )
            } else {
                streamChatCompletions(
                    profile, model, systemPrompt, prepared.history, cacheKey, explicitCache = false,
                    skillSelectors = if (skillLoadingEnabled) requestedSkillSelectors else emptyList(),
                    requestSkillLoader = requestSkillLoader, requireSkillLoad = requireSkillLoad,
                    searchBackend = effectiveSearchBackend,
                    generationOptions = requestGenerationOptions,
                    askUserEnabled = askUserEnabled,
                    allowReasoningContinuation = allowReasoningContinuation,
                    injectionPreset = activeInjection?.let { if (hasAttachments) it.copy(pureMode = false) else it },
                    worldEntries = activeWorldEntries,
                    userName = userName,
                    onToolActivity = onToolActivity,
                    onReasoning = onReasoning,
                    onAskUser = onAskUser,
                    onDelta = deltaSink
                )
            }
        }

        val combined = StringBuilder()
        val initialSink: suspend (String) -> Unit = { delta ->
            combined.append(delta)
            onDelta(delta)
        }
        try {
            val result = executeAttempt(initialContext.history, initialSink)
            return@withContext result.copy(text = combined.toString().ifBlank { result.text })
        } catch (initialError: Throwable) {
            if (initialError is CancellationException) throw initialError
            currentCoroutineContext().ensureActive()
            if (combined.isEmpty() && nativeSkillReference != null && initialError.isNativeSkillCompatibilityFailure()) {
                onToolActivity(ChatToolActivity(
                    "native_skill",
                    LOAD_SKILL_TOOL,
                    "当前模型不支持原生 Skill 环境，改用 GitHub 兼容加载",
                    TOOL_STATUS_COMPLETED
                ))
                nativeSkillReference = null
                skillLoadingEnabled = true
                val fallback = executeAttempt(initialContext.history, initialSink)
                return@withContext fallback.copy(text = combined.toString().ifBlank { fallback.text })
            }
            if (combined.isEmpty() || toolsActive || !profile.autoResumeStream || !initialError.isRetryableStreamFailure()) throw initialError
        }

        val recoveryAttempt = 1
        onRecovery(StreamRecoveryEvent(recoveryAttempt, MAX_MID_STREAM_RECOVERY_ATTEMPTS, reconnecting = true))
        delay(MID_STREAM_RECOVERY_DELAY_MS)
        val partial = combined.toString()
        val resumeHistory = initialContext.history + listOf(
            ChatMessage(role = "assistant", content = partial),
            ChatMessage(role = "user", content = STREAM_RESUME_INSTRUCTION)
        )
        val deduplicator = ResumeDeltaDeduplicator(partial) { novel ->
            combined.append(novel)
            onDelta(novel)
        }
        var resumedConnectionAnnounced = false
        val resumedSink: suspend (String) -> Unit = { delta ->
            if (!resumedConnectionAnnounced) {
                resumedConnectionAnnounced = true
                onRecovery(StreamRecoveryEvent(recoveryAttempt, MAX_MID_STREAM_RECOVERY_ATTEMPTS, reconnecting = false))
            }
            deduplicator.accept(delta)
        }
        val resumedResult = try {
            executeAttempt(resumeHistory, resumedSink)
        } catch (resumeError: Throwable) {
            if (resumeError is CancellationException) throw resumeError
            currentCoroutineContext().ensureActive()
            deduplicator.flush()
            onRecovery(StreamRecoveryEvent(recoveryAttempt, MAX_MID_STREAM_RECOVERY_ATTEMPTS, reconnecting = false))
            throw resumeError
        }
        deduplicator.flush()
        if (deduplicator.novelChars == 0) {
            throw IOException("Safe stream recovery returned no new text")
        }
        if (!resumedConnectionAnnounced) {
            onRecovery(StreamRecoveryEvent(recoveryAttempt, MAX_MID_STREAM_RECOVERY_ATTEMPTS, reconnecting = false))
        }
        resumedResult.copy(
            text = combined.toString(),
            usage = resumedResult.usage.copy(streamRecoveryCount = recoveryAttempt)
        )
    }

    /**
     * Anthropic Messages 对话路径。与 streamChatCompletions 同一份工具执行语义，
     * 差异只在协议：system 提升为顶层字段、工具结果是 user 角色的 tool_result 块、
     * SSE 按 content_block 事件解析。Step 等 Anthropic 兼容网关也走这里。
     */
    private suspend fun streamAnthropicMessages(
        profile: ApiProfile,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        cacheKey: String,
        skillSelectors: List<String>,
        requestSkillLoader: SkillLoader,
        requireSkillLoad: Boolean,
        searchBackend: SearchBackendConfig?,
        generationOptions: ChatGenerationOptions,
        askUserEnabled: Boolean,
        allowReasoningContinuation: Boolean,
        injectionPreset: PromptInjectionPreset? = null,
        worldEntries: List<PromptInjectionEntry> = emptyList(),
        userName: String = "User",
        onToolActivity: suspend (ChatToolActivity) -> Unit,
        onReasoning: suspend (String) -> Unit,
        onAskUser: suspend (AskUserPrompt) -> String,
        onDelta: suspend (String) -> Unit
    ): ChatCompletionResult {
        val skillLoadingEnabled = skillSelectors.isNotEmpty()
        val delegatedSearchEnabled = profile.webSearchEnabled && searchBackend != null
        val baseSystemPrompt = listOf(
            systemPrompt,
            webSearchAgentInstruction().takeIf { delegatedSearchEnabled }.orEmpty(),
            ASK_USER_INSTRUCTION.takeIf { askUserEnabled }.orEmpty(),
            SKILL_RUNTIME_INSTRUCTION.takeIf { skillLoadingEnabled }.orEmpty()
        ).filter(String::isNotBlank).joinToString("\n\n")
        val messages = JSONArray()
        val catalog = skillCatalog(requestSkillLoader.listInstalled())
        if (catalog.isNotBlank()) messages.put(JSONObject().put("role", "user").put("content", catalog))
        val stableHistory = history.filterNot { it.isError || it.isStreaming || it.isInterrupted || it.isStopped }
        val effectiveSystemPrompt = if (injectionPreset != null && injectionPreset.enabledCount > 0) {
            val directPreset = injectionPreset.copy(pureMode = false)
            val injected = PromptInjectionRuntime.buildInjectedMessagesList(
                systemPrompt = if (directPreset.preserveSystemPrompt) baseSystemPrompt else "",
                history = stableHistory,
                preset = directPreset,
                worldEntries = worldEntries,
                userName = userName
            )
            val systemParts = mutableListOf<String>()
            injected.forEach { item ->
                if (item.role == "system") {
                    if (item.text.isNotBlank()) systemParts += item.text
                } else {
                    val content: Any = if (item.source != null && item.source.attachments.isNotEmpty()) {
                        AnthropicMessages.messageContent(item.source.copy(content = item.text))
                    } else {
                        item.text
                    }
                    appendAnthropicRoleMerged(messages, item.role, content)
                }
            }
            systemParts.joinToString("\n\n")
        } else if (worldEntries.isNotEmpty()) {
            val worldBefore = PromptInjectionRuntime.formatWorldInfoBlock(
                worldEntries.filter { it.position == "before_history" && it.role == "system" }
            )
            val worldInChat = PromptInjectionRuntime.groupWorldInChatEntries(worldEntries)
            val systemParts = mutableListOf<String>()
            if (baseSystemPrompt.isNotBlank()) systemParts += baseSystemPrompt
            if (worldBefore.isNotBlank()) systemParts += worldBefore
            worldInChat.filter { it.role == "system" }.forEach { systemParts += it.content }
            val nonSystemInChat = worldInChat.filterNot { it.role == "system" }.sortedByDescending { it.depth }
            val historyItems = stableHistory.map { msg ->
                InjectedMessage(msg.role, msg.content, msg)
            }.toMutableList()
            nonSystemInChat.forEach { item ->
                val idx = (historyItems.size - item.depth).coerceIn(0, historyItems.size)
                historyItems.add(idx, InjectedMessage(item.role, item.content))
            }
            historyItems.forEach { item ->
                val content: Any = if (item.source != null) AnthropicMessages.messageContent(item.source) else item.text
                appendAnthropicRoleMerged(messages, item.role, content)
            }
            systemParts.joinToString("\n\n")
        } else {
            stableHistory.forEach { message ->
                messages.put(JSONObject()
                    .put("role", message.role)
                    .put("content", AnthropicMessages.messageContent(message)))
            }
            baseSystemPrompt
        }
        val started = System.nanoTime()
        var firstDeltaAt: Long? = null
        var usage = TokenUsage()
        val full = StringBuilder()
        var afterThought = false
        val reasoningTotal = StringBuilder()
        var outputComplete = false
        val generatedFiles = mutableListOf<GeneratedFileDraft>()
        val citations = linkedMapOf<String, ChatCitation>()
        val activities = linkedMapOf<String, ChatToolActivity>()
        var cacheBreakpointsEnabled = profile.promptCacheEnabled

        suspend fun recordActivity(activity: ChatToolActivity) {
            activities[activity.id] = activity
            onToolActivity(activity)
        }

        /** 思考内容单独累计，绝不混入正文；没有增量时保持静默避免打扰。 */
        suspend fun emitReasoning(text: String) {
            if (text.isBlank()) return
            reasoningTotal.append(text)
            onReasoning(text)
        }

        fun buildBody(forceSkill: Boolean, forceNoTools: Boolean): JSONObject {
            val body = JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("stream", true)
            if (effectiveSystemPrompt.isNotBlank()) {
                body.put("system", if (cacheBreakpointsEnabled) {
                    PromptCache.markClaudeSystem(effectiveSystemPrompt)
                } else {
                    effectiveSystemPrompt
                })
            }
            val toolPolicy = resolveChatToolPolicy(
                // Anthropic 对话不直挂服务端搜索；联网一律走委托搜索工具。
                webSearchEnabled = false,
                fileCreationEnabled = profile.fileCreationEnabled
            )
            val tools = AnthropicMessages.tools(buildChatTools(
                toolPolicy.fileCreationEnabled,
                skillLoadingEnabled,
                skillSelectors,
                delegatedSearchEnabled = delegatedSearchEnabled,
                allowXSearch = searchBackend?.allowXSearch == true,
                askUserEnabled = askUserEnabled
            ))
            if (tools.length() > 0) {
                body.put("tools", tools)
                body.put("tool_choice", AnthropicMessages.toolChoice(forceSkill, forceNoTools))
            }
            if (cacheBreakpointsEnabled) PromptCache.markClaudeMessages(messages)
            ModelContextPolicy.applyToRequest(body, profile.contextLimits(model), responses = false)
            applyGenerationOptions(body, generationOptions, responsesApi = false, model = model)
            AnthropicMessages.ensureMaxTokens(body, profile.contextLimits(model)?.outputTokens)
            applyReasoningPolicy(body, profile, model, responsesApi = false)
            // Anthropic 拒收这些 OpenAI 采样参数；applyGenerationOptions 对非 Responses 会写入，这里清掉。
            listOf("frequency_penalty", "presence_penalty", "seed", "stop", "stream_options").forEach(body::remove)
            return body
        }

        fun requestFor(body: JSONObject): Request =
            requestBuilder(profile, resolveUrl(profile.baseUrl, profile.messagesPath), anthropic = true)
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .header("Accept-Encoding", "identity")
                .header("Connection", "close")
                .postModelRequest(body.toString().toRequestBody(jsonMedia)).build()

        suspend fun executeRound(forceSkill: Boolean, forceNoTools: Boolean): ProtocolRoundResult {
            outputComplete = false
            var body = buildBody(forceSkill, forceNoTools)
            val reasoningMark = reasoningTotal.length
            var retriedWithoutCache = false
            while (true) {
                val call = streamingClient.apiCall(profile, requestFor(body))
                val roundText = StringBuilder()
                var roundUsage = TokenUsage()
                var inputUsage = TokenUsage()
                val roundCitations = linkedMapOf<String, ChatCitation>()
                val toolCalls = mutableListOf<PendingToolCall>()
                var stopReason = ""
                try {
                    call.withCancellableResponse { response ->
                        if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
                        val contentType = response.header("Content-Type").orEmpty()
                        if (contentType.contains("text/event-stream", ignoreCase = true)) {
                            val source = response.body?.source() ?: throw IllegalStateException("Server returned an empty response")
                            val blocks = mutableMapOf<Int, AnthropicMessages.BlockState>()
                            var completed = false
                            readSsePayloads(source) { payload ->
                                if (payload.trim() == "[DONE]") return@readSsePayloads false
                                when (val event = AnthropicMessages.parseEvent(payload, blocks)) {
                                    is AnthropicMessages.Event.Start -> inputUsage = event.usage
                                    is AnthropicMessages.Event.Text -> {
                                        val cleanDelta = if (injectionPreset?.zeroWidthObfuscation == true) {
                                            PromptInjectionRuntime.stripObfuscationZeroWidth(event.delta)
                                        } else {
                                            event.delta
                                        }
                                        if (cleanDelta.isNotEmpty()) {
                                            if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
                                            val piece = textAfterThought(full, cleanDelta, afterThought)
                                            afterThought = false
                                            roundText.append(piece)
                                            full.append(piece)
                                            onDelta(piece)
                                        }
                                    }
                                    is AnthropicMessages.Event.Thinking -> {
                                        emitReasoning(event.delta)
                                        if (full.isNotEmpty()) afterThought = true
                                    }
                                    is AnthropicMessages.Event.ToolCall -> toolCalls += event.call
                                    is AnthropicMessages.Event.MessageDone -> {
                                        stopReason = event.stopReason
                                        // message_start 与 message_delta 都带 output_tokens（后者为最终值），
                                        // 输入侧只取 message_start，输出侧只取 message_delta，避免双计。
                                        roundUsage = inputUsage.copy(
                                            outputTokens = event.usage.outputTokens,
                                            totalTokens = inputUsage.inputTokens + event.usage.outputTokens,
                                            providerUsageReported = inputUsage.providerUsageReported || event.usage.providerUsageReported
                                        )
                                        completed = stopReason.isNotBlank()
                                    }
                                    AnthropicMessages.Event.MessageStop -> return@readSsePayloads false
                                    is AnthropicMessages.Event.Failure -> throw IllegalStateException(event.message)
                                    AnthropicMessages.Event.Ignored -> Unit
                                }
                                true
                            }
                            if (!completed) throw IOException("Streaming connection ended before completion")
                        } else {
                            val text = response.body?.string().orEmpty()
                            if (text.isBlank()) throw IllegalStateException("Server returned an empty response")
                            val root = runCatching { JSONObject(text) }.getOrElse { throw IllegalStateException("Invalid JSON response") }
                            ensureNoProviderError(root)
                            val parsed = AnthropicMessages.parseContent(root)
                            toolCalls += parsed.second
                            stopReason = AnthropicMessages.stopReason(root)
                            roundUsage = root.optJSONObject("usage")?.let(AnthropicMessages::parseUsage) ?: TokenUsage()
                            if (parsed.first.isNotEmpty()) {
                                if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
                                val piece = textAfterThought(full, parsed.first, afterThought)
                                afterThought = false
                                roundText.append(piece)
                                full.append(piece)
                                onDelta(piece)
                            }
                        }
                    }
                } catch (error: Throwable) {
                    // 网关不认 cache_control 时去掉断点重试一次；其他错误直接抛。
                    val retryWithoutCache = cacheBreakpointsEnabled && !retriedWithoutCache &&
                        roundText.isEmpty() && reasoningTotal.length == reasoningMark && toolCalls.isEmpty() &&
                        error.isCacheCompatibilityError()
                    if (!retryWithoutCache) throw error
                    retriedWithoutCache = true
                    cacheBreakpointsEnabled = false
                    stripCacheControl(messages)
                    body = buildBody(forceSkill, forceNoTools)
                    continue
                }
                outputComplete = stopReason != "max_tokens" && stopReason != "tool_use"
                val producedReasoning = reasoningTotal.substring(reasoningMark)
                if (shouldContinueAfterReasoningOnly(roundText.toString(), toolCalls.size, producedReasoning)) {
                    return ProtocolRoundResult(
                        text = "",
                        usage = roundUsage,
                        toolCalls = toolCalls,
                        citations = roundCitations.values.toList(),
                        reasoningOnly = true,
                        reasoningText = producedReasoning
                    )
                }
                if (roundText.isBlank() && toolCalls.isEmpty()) {
                    throw IllegalStateException("No recognizable message content or tool call in API response")
                }
                return ProtocolRoundResult(roundText.toString(), roundUsage, toolCalls, roundCitations.values.toList())
            }
        }

        var completedNormally = false
        var stoppedAfterReasoning = false
        var forceNoToolsNextRound = false
        var executedToolCalls = 0
        var delegatedSearchCalls = 0
        val delegatedSearchCache = linkedMapOf<String, DelegatedSearchResult>()
        val skillToolReuseGuard = SkillToolReuseGuard()
        for (roundIndex in 0 until MAX_TOOL_ROUNDS) {
            skillToolReuseGuard.beginRound()
            val forceSkill = skillLoadingEnabled && requireSkillLoad && roundIndex == 0
            val forceNoTools = forceNoToolsNextRound
            forceNoToolsNextRound = false
            if (roundIndex > 0 && full.isNotEmpty()) afterThought = true
            val round = executeRound(forceSkill, forceNoTools)
            if (forceSkill && round.toolCalls.none { it.name == LOAD_SKILL_TOOL }) {
                throw IllegalStateException("模型未执行强制 load_skill 工具调用；Aster 不会伪装 Skill 已加载")
            }
            usage = usage + round.usage
            round.citations.forEach { citations[it.url] = it }
            if (round.reasoningOnly) {
                if (!allowReasoningContinuation) {
                    stoppedAfterReasoning = true
                    outputComplete = false
                    break
                }
                // Messages API 不回写伪装的助手思考轮；以用户提示让模型继续输出正文。
                messages.put(JSONObject().put("role", "user").put("content", REASONING_CONTINUE_PROMPT))
                continue
            }
            if (round.toolCalls.isEmpty()) {
                completedNormally = true
                break
            }
            val orderedToolCalls = orderToolCalls(round.toolCalls)
            executedToolCalls += orderedToolCalls.size
            if (executedToolCalls > MAX_TOOL_CALLS) {
                throw IllegalStateException("工具调用已达到安全上限（${MAX_TOOL_CALLS} 次），请重试或减少需要读取的资料")
            }
            messages.put(AnthropicMessages.assistantToolUseMessage(round.text, orderedToolCalls))
            val results = mutableListOf<Pair<String, String>>()
            var usedDelegatedSearchThisRound = false
            val batchSearchResults = executeDelegatedSearchBatch(
                calls = orderedToolCalls,
                searchBackend = searchBackend,
                delegatedSearchCache = delegatedSearchCache,
                initialSearchCallCount = delegatedSearchCalls,
                recordActivity = ::recordActivity
            )
            delegatedSearchCalls = batchSearchResults.updatedCallCount
            orderedToolCalls.forEach { call ->
                currentCoroutineContext().ensureActive()
                require(call.name != CREATE_FILE_TOOL || profile.fileCreationEnabled) { "当前会话未启用创建文件工具" }
                val execution = if (call.name == ASK_USER_TOOL) {
                    executeAskUser(call, onAskUser) { recordActivity(it) }
                } else if (call.name == DELEGATED_WEB_SEARCH_TOOL) {
                    usedDelegatedSearchThisRound = true
                    val search = batchSearchResults.byCallId[call.callId]
                        ?: throw IllegalStateException("联网搜索结果缺失")
                    search.citations.forEach { citations[it.url] = it }
                    ToolExecutionResult(search.output, activity = search.activity)
                } else if (call.name == FETCH_WEB_TOOL) {
                    usedDelegatedSearchThisRound = true
                    val args = runCatching { JSONObject(call.arguments) }.getOrElse { JSONObject() }
                    val targetUrl = args.optString("url").trim()
                    recordActivity(ChatToolActivity(call.callId, call.name, "正在读取网页：${targetUrl.take(24)}", TOOL_STATUS_RUNNING))
                    FastWebSearchClient.executeFetchPage(profile, call.callId, targetUrl, client)
                } else {
                    val runningLabel = when (call.name) { LOAD_SKILL_TOOL -> "正在读取技能说明"; READ_SKILL_FILE_TOOL -> "正在读取技能资料"; else -> "正在创建文件" }
                    recordActivity(ChatToolActivity(call.callId, call.name, runningLabel, TOOL_STATUS_RUNNING))
                    skillToolReuseGuard.execute(call, requestSkillLoader, skillSelectors.toSet())
                }
                execution.generatedFile?.let(generatedFiles::add)
                recordActivity(execution.activity)
                if (call.name == LOAD_SKILL_TOOL && !runCatching { JSONObject(execution.output).optBoolean("ok") }.getOrDefault(false)) {
                    throw IllegalStateException(runCatching { JSONObject(execution.output).optString("error") }.getOrDefault("Skill 加载失败"))
                }
                results += call.callId to execution.output
            }
            messages.put(AnthropicMessages.toolResultMessage(results))
            forceNoToolsNextRound = !usedDelegatedSearchThisRound && skillToolReuseGuard.shouldForceNoToolsNextRound()
        }
        if (!completedNormally && !stoppedAfterReasoning) {
            throw IllegalStateException("请求未在 ${MAX_TOOL_ROUNDS} 轮内完成。若模型连续多轮只输出思考没有正文，可能是输出预算（max_tokens）被思考耗尽，请提高输出上限或降低思考强度后重试。")
        }
        val duration = elapsedMs(started)
        val finalUsage = usage.copy(
            timeToFirstTokenMs = firstDeltaAt?.let { TimeUnit.NANOSECONDS.toMillis(it - started) },
            durationMs = duration,
            cacheRequested = PromptCache.requested(profile.promptCacheEnabled, model),
            cacheKey = cacheKey.take(64),
            cacheStrategy = if (cacheBreakpointsEnabled) {
                PromptCache.strategy(profile.promptCacheEnabled, model, responsesApi = false)
            } else {
                "off"
            }
        )
        val resultText = full.toString().ifBlank {
            generatedFiles.takeIf { it.isNotEmpty() }?.joinToString("\n") { "已创建文件：${it.name}" }
                ?: if (stoppedAfterReasoning) "" else throw IllegalStateException("Streaming response contained no text")
        }
        return ChatCompletionResult(
            text = resultText,
            reasoning = reasoningTotal.toString(),
            usage = finalUsage,
            citations = citations.values.toList(),
            generatedFiles = generatedFiles,
            toolActivities = activities.values.toList(),
            outputComplete = outputComplete
        )
    }

    private suspend fun streamChatCompletions(
        profile: ApiProfile,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        cacheKey: String,
        explicitCache: Boolean,
        skillSelectors: List<String>,
        requestSkillLoader: SkillLoader,
        requireSkillLoad: Boolean,
        searchBackend: SearchBackendConfig?,
        generationOptions: ChatGenerationOptions,
        askUserEnabled: Boolean,
        allowReasoningContinuation: Boolean,
        injectionPreset: PromptInjectionPreset? = null,
        worldEntries: List<PromptInjectionEntry> = emptyList(),
        userName: String = "User",
        onToolActivity: suspend (ChatToolActivity) -> Unit,
        onReasoning: suspend (String) -> Unit,
        onAskUser: suspend (AskUserPrompt) -> String,
        onDelta: suspend (String) -> Unit
    ): ChatCompletionResult {
        val skillLoadingEnabled = skillSelectors.isNotEmpty()
        val delegatedSearchEnabled = profile.webSearchEnabled && searchBackend != null
        val messages = JSONArray()
        val effectiveSystemPrompt = listOf(
            systemPrompt,
            webSearchAgentInstruction().takeIf { delegatedSearchEnabled }.orEmpty(),
            ASK_USER_INSTRUCTION.takeIf { askUserEnabled }.orEmpty(),
            SKILL_RUNTIME_INSTRUCTION.takeIf { skillLoadingEnabled }.orEmpty()
        ).filter(String::isNotBlank).joinToString("\n\n")
        val stableHistory = history.filterNot { it.isError || it.isStreaming || it.isInterrupted || it.isStopped }
        if (injectionPreset != null && injectionPreset.enabledCount > 0) {
            val injectedPairs = PromptInjectionRuntime.buildInjectedMessagesList(
                systemPrompt = if (injectionPreset.preserveSystemPrompt) effectiveSystemPrompt else "",
                history = stableHistory,
                preset = injectionPreset,
                worldEntries = worldEntries,
                userName = userName
            )
            injectedPairs.forEach { injected ->
                val source = injected.source
                val content: Any = if (source != null && source.attachments.isNotEmpty()) {
                    chatCompletionContent(source.copy(content = injected.text), explicitCacheBreakpoint = false)
                } else {
                    injected.text
                }
                messages.put(JSONObject().put("role", injected.role).put("content", content))
            }
        } else {
            val worldBefore = PromptInjectionRuntime.formatWorldInfoBlock(
                worldEntries.filter { it.position == "before_history" && it.role == "system" }
            )
            val combinedSystem = listOf(effectiveSystemPrompt, worldBefore)
                .filter(String::isNotBlank)
                .joinToString("\n\n")
            if (combinedSystem.isNotBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", combinedSystem))
            }
            worldEntries.filter { it.position == "before_history" && it.role != "system" && it.content.isNotBlank() }.forEach {
                messages.put(JSONObject().put("role", it.role).put("content", it.content.trim()))
            }
            val catalog = skillCatalog(requestSkillLoader.listInstalled())
            if (catalog.isNotBlank()) messages.put(JSONObject().put("role", "user").put("content", catalog))
            val worldInChat = PromptInjectionRuntime.groupWorldInChatEntries(worldEntries).sortedByDescending { it.depth }
            if (worldInChat.isEmpty()) {
                stableHistory.forEachIndexed { index, message ->
                    val content: Any = chatCompletionContent(
                        message = message,
                        explicitCacheBreakpoint = explicitCache && index == stableHistory.lastIndex
                    )
                    messages.put(JSONObject().put("role", message.role).put("content", content))
                }
            } else {
                val pairs = stableHistory.mapIndexed { index, message ->
                    InjectedMessage(message.role, message.content, message) to (explicitCache && index == stableHistory.lastIndex)
                }.toMutableList()
                worldInChat.forEach { item ->
                    val idx = (pairs.size - item.depth).coerceIn(0, pairs.size)
                    pairs.add(idx, InjectedMessage(item.role, item.content) to false)
                }
                pairs.forEach { (item, breakpoint) ->
                    val content: Any = if (item.source != null) {
                        chatCompletionContent(item.source, explicitCacheBreakpoint = breakpoint)
                    } else {
                        item.text
                    }
                    messages.put(JSONObject().put("role", item.role).put("content", content))
                }
            }
        }
        val started = System.nanoTime()
        var firstDeltaAt: Long? = null
        var usage = TokenUsage()
        val full = StringBuilder()
        var afterThought = false
        val reasoningTotal = StringBuilder()
        var outputComplete = false
        val generatedFiles = mutableListOf<GeneratedFileDraft>()
        val citations = linkedMapOf<String, ChatCitation>()
        val activities = linkedMapOf<String, ChatToolActivity>()

        suspend fun recordActivity(activity: ChatToolActivity) {
            activities[activity.id] = activity
            onToolActivity(activity)
        }

        suspend fun noteWebSearch(root: JSONObject) {
            when (webSearchSignal(root)) {
                WebSearchSignal.Searching -> {
                    recordActivity(ChatToolActivity("web_search", WEB_SEARCH_TOOL, "正在搜索网页", TOOL_STATUS_RUNNING))
                    if (full.isNotEmpty()) afterThought = true
                }
                WebSearchSignal.Completed -> recordActivity(ChatToolActivity("web_search", WEB_SEARCH_TOOL, "已完成网页搜索", TOOL_STATUS_COMPLETED))
                null -> Unit
            }
        }

        /** 思考内容单独累计，绝不混入正文；没有增量时保持静默避免打扰。 */
        suspend fun emitReasoning(text: String) {
            if (text.isBlank()) return
            reasoningTotal.append(text)
            onReasoning(text)
        }

        suspend fun executeRound(forceSkill: Boolean, forceNoTools: Boolean): ProtocolRoundResult {
            outputComplete = false
            val toolPolicy = resolveChatToolPolicy(profile.webSearchEnabled && !skillLoadingEnabled && !delegatedSearchEnabled, profile.fileCreationEnabled)
            val allowAskUser = askUserEnabled && !toolPolicy.webSearchEnabled
            val body = JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("stream", true)
                .put("stream_options", JSONObject().put("include_usage", true))
            val tools = buildChatTools(
                toolPolicy.fileCreationEnabled,
                skillLoadingEnabled,
                skillSelectors,
                delegatedSearchEnabled = delegatedSearchEnabled,
                allowXSearch = searchBackend?.allowXSearch == true,
                askUserEnabled = allowAskUser
            )
            if (tools.length() > 0) {
                body.put("tools", tools)
                body.put("tool_choice", when {
                    forceSkill -> JSONObject().put("type", "function").put("function", JSONObject().put("name", LOAD_SKILL_TOOL))
                    forceNoTools -> "none"
                    else -> "auto"
                })
            }
            if (toolPolicy.webSearchEnabled) body.put("web_search_options", JSONObject())
            applyGptOptimizations(body, profile, model, cacheKey, responsesApi = false, explicitCache = explicitCache)
            ModelContextPolicy.applyToRequest(body, profile.contextLimits(model), responses = false)
            applyGenerationOptions(body, generationOptions, responsesApi = false, model = model)
            // 放在生成参数之后：预设可能压低 max_tokens，Claude 的思考预算必须按最终值收紧。
            applyReasoningPolicy(body, profile, model, responsesApi = false)
            val request = requestBuilder(profile, resolveUrl(profile.baseUrl, profile.chatPath))
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .header("Accept-Encoding", "identity")
                .header("Connection", "close")
                .postModelRequest(body.toString().toRequestBody(jsonMedia)).build()
            val call = streamingClient.apiCall(profile, request)
            val reasoningMark = reasoningTotal.length
            val roundText = StringBuilder()
            var roundUsage = TokenUsage()
            val roundCitations = linkedMapOf<String, ChatCitation>()
            val toolAccumulator = ChatToolCallAccumulator()
            suspend fun appendRound(delta: String) {
                val cleanDelta = if (injectionPreset?.zeroWidthObfuscation == true) {
                    PromptInjectionRuntime.stripObfuscationZeroWidth(delta)
                } else {
                    delta
                }
                if (cleanDelta.isEmpty()) return
                val piece = textAfterThought(full, cleanDelta, afterThought)
                afterThought = false
                roundText.append(piece)
                full.append(piece)
                onDelta(piece)
            }
            call.withCancellableResponse { response ->
                if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.contains("text/event-stream", ignoreCase = true)) {
                    val source = response.body?.source() ?: throw IllegalStateException("Server returned an empty response")
                    var completed = false
                    readSsePayloads(source) { payload ->
                        if (payload.trim() == "[DONE]") {
                            completed = true
                            return@readSsePayloads false
                        }
                        val root = parseSseObject(payload)
                        ensureNoProviderError(root)
                        toolAccumulator.accept(root)
                        parseCitations(root).forEach { roundCitations[it.url] = it }
                        noteWebSearch(root)
                        val choices = root.optJSONArray("choices")
                        val choice = choices?.optJSONObject(0)
                        val finishReason = choice?.takeUnless { it.isNull("finish_reason") }
                            ?.optString("finish_reason")
                            ?.takeIf { it.isNotBlank() && it != "null" }
                        if (finishReason != null) {
                            completed = true
                            outputComplete = finishReason == "stop"
                        }
                        if (root.has("usage") && !root.isNull("usage")) {
                            roundUsage = parseUsage(root)
                        }
                        val delta = parseStreamDelta(root)
                        val reasoning = parseReasoningDelta(root)
                        if (delta.isNotEmpty()) {
                            if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
                            appendRound(delta)
                        }
                        if (reasoning.isNotBlank()) {
                            emitReasoning(reasoning)
                            if (delta.isEmpty() && full.isNotEmpty()) afterThought = true
                        }
                        true
                    }
                    if (!completed) throw IOException("Streaming connection ended before completion")
                } else {
                    val text = response.body?.string().orEmpty()
                    if (text.isBlank()) throw IllegalStateException("Server returned an empty response")
                    val root = runCatching { JSONObject(text) }.getOrElse { throw IllegalStateException("Invalid JSON response") }
                    ensureNoProviderError(root)
                    outputComplete = root.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason") == "stop"
                    toolAccumulator.accept(root)
                    parseCitations(root).forEach { roundCitations[it.url] = it }
                    noteWebSearch(root)
                    val result = runCatching { parseMessageContent(root) }.getOrDefault("")
                    if (result.isNotEmpty()) {
                        if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
                        appendRound(result)
                    }
                    val reasoning = parseReasoningDelta(root)
                    emitReasoning(reasoning)
                    if (reasoning.isNotBlank() && result.isEmpty() && full.isNotEmpty()) afterThought = true
                    roundUsage = parseUsage(root)
                }
            }
            val calls = toolAccumulator.completedCalls()
            val producedReasoning = reasoningTotal.substring(reasoningMark)
            if (shouldContinueAfterReasoningOnly(roundText.toString(), calls.size, producedReasoning)) {
                return ProtocolRoundResult(
                    text = "",
                    usage = roundUsage,
                    toolCalls = calls,
                    citations = roundCitations.values.toList(),
                    reasoningOnly = true,
                    reasoningText = producedReasoning
                )
            }
            if (roundText.isBlank() && calls.isEmpty()) throw IllegalStateException("No recognizable message content or tool call in API response")
            return ProtocolRoundResult(
                text = roundText.toString(),
                usage = roundUsage,
                toolCalls = calls,
                citations = roundCitations.values.toList(),
                reasoningText = producedReasoning
            )
        }

        var completedNormally = false
        var stoppedAfterReasoning = false
        var forceNoToolsNextRound = false
        var executedToolCalls = 0
        var delegatedSearchCalls = 0
        val delegatedSearchCache = linkedMapOf<String, DelegatedSearchResult>()
        val skillToolReuseGuard = SkillToolReuseGuard()
        for (roundIndex in 0 until MAX_TOOL_ROUNDS) {
            skillToolReuseGuard.beginRound()
            val forceSkill = skillLoadingEnabled && requireSkillLoad && roundIndex == 0
            val forceNoTools = forceNoToolsNextRound
            forceNoToolsNextRound = false
            if (roundIndex > 0 && full.isNotEmpty()) afterThought = true
            val round = executeRound(forceSkill, forceNoTools)
            if (forceSkill && round.toolCalls.none { it.name == LOAD_SKILL_TOOL }) {
                throw IllegalStateException("模型未执行强制 load_skill 工具调用；Aster 不会伪装 Skill 已加载")
            }
            usage = usage + round.usage
            round.citations.forEach { citations[it.url] = it }
            if (round.reasoningOnly) {
                if (!allowReasoningContinuation) {
                    stoppedAfterReasoning = true
                    outputComplete = false
                    break
                }
                // 模型持续回传思考就持续续轮，不主动中断；
                // 总轮数仍由 MAX_TOOL_ROUNDS 兜底，防止模型无限空转。
                messages.put(JSONObject()
                    .put("role", "assistant")
                    .put("content", "")
                    .put("reasoning_content", round.reasoningText))
                messages.put(JSONObject().put("role", "user").put("content", REASONING_CONTINUE_PROMPT))
                continue
            }
            if (round.toolCalls.isEmpty()) {
                completedNormally = true
                break
            }
            val orderedToolCalls = orderToolCalls(round.toolCalls)
            executedToolCalls += orderedToolCalls.size
            if (executedToolCalls > MAX_TOOL_CALLS) {
                throw IllegalStateException("工具调用已达到安全上限（${MAX_TOOL_CALLS} 次），请重试或减少需要读取的资料")
            }
            val assistantToolCalls = JSONArray()
            orderedToolCalls.forEach { call ->
                assistantToolCalls.put(JSONObject()
                    .put("id", call.callId)
                    .put("type", "function")
                    .put("function", JSONObject().put("name", call.name).put("arguments", call.arguments)))
            }
            messages.put(JSONObject()
                .put("role", "assistant")
                .put("content", round.text.takeIf(String::isNotBlank) ?: JSONObject.NULL)
                .apply {
                    if (round.reasoningText.isNotBlank()) {
                        put("reasoning_content", round.reasoningText)
                    }
                }
                .put("tool_calls", assistantToolCalls))
            var usedDelegatedSearchThisRound = false
            val batchSearchResults = executeDelegatedSearchBatch(
                calls = orderedToolCalls,
                searchBackend = searchBackend,
                delegatedSearchCache = delegatedSearchCache,
                initialSearchCallCount = delegatedSearchCalls,
                recordActivity = ::recordActivity
            )
            delegatedSearchCalls = batchSearchResults.updatedCallCount
            orderedToolCalls.forEach { call ->
                currentCoroutineContext().ensureActive()
                require(call.name != CREATE_FILE_TOOL || profile.fileCreationEnabled) { "当前会话未启用创建文件工具" }
                val execution = if (call.name == ASK_USER_TOOL) {
                    executeAskUser(call, onAskUser) { recordActivity(it) }
                } else if (call.name == DELEGATED_WEB_SEARCH_TOOL) {
                    usedDelegatedSearchThisRound = true
                    val search = batchSearchResults.byCallId[call.callId]
                        ?: throw IllegalStateException("联网搜索结果缺失")
                    search.citations.forEach { citations[it.url] = it }
                    ToolExecutionResult(search.output, activity = search.activity)
                } else if (call.name == FETCH_WEB_TOOL) {
                    usedDelegatedSearchThisRound = true
                    val args = runCatching { JSONObject(call.arguments) }.getOrElse { JSONObject() }
                    val targetUrl = args.optString("url").trim()
                    recordActivity(ChatToolActivity(call.callId, call.name, "正在读取网页：${targetUrl.take(24)}", TOOL_STATUS_RUNNING))
                    FastWebSearchClient.executeFetchPage(profile, call.callId, targetUrl, client)
                } else {
                    val runningLabel = when (call.name) { LOAD_SKILL_TOOL -> "正在读取技能说明"; READ_SKILL_FILE_TOOL -> "正在读取技能资料"; else -> "正在创建文件" }
                    recordActivity(ChatToolActivity(call.callId, call.name, runningLabel, TOOL_STATUS_RUNNING))
                    skillToolReuseGuard.execute(call, requestSkillLoader, skillSelectors.toSet())
                }
                execution.generatedFile?.let(generatedFiles::add)
                recordActivity(execution.activity)
                if (call.name == LOAD_SKILL_TOOL && !runCatching { JSONObject(execution.output).optBoolean("ok") }.getOrDefault(false)) {
                    throw IllegalStateException(runCatching { JSONObject(execution.output).optString("error") }.getOrDefault("Skill 加载失败"))
                }
                messages.put(JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", call.callId)
                    .put("content", execution.output))
            }
            forceNoToolsNextRound = !usedDelegatedSearchThisRound && skillToolReuseGuard.shouldForceNoToolsNextRound()
        }
        if (!completedNormally && !stoppedAfterReasoning) {
            throw IllegalStateException("请求未在 ${MAX_TOOL_ROUNDS} 轮内完成。若模型连续多轮只输出思考没有正文，可能是输出预算（max_tokens）被思考耗尽，请提高输出上限或降低思考强度后重试。")
        }
        if (activities["web_search"]?.status == TOOL_STATUS_RUNNING) {
            recordActivity(ChatToolActivity("web_search", WEB_SEARCH_TOOL, "已完成网页搜索", TOOL_STATUS_COMPLETED))
        }
        val duration = elapsedMs(started)
        val finalUsage = usage.copy(
            timeToFirstTokenMs = firstDeltaAt?.let { TimeUnit.NANOSECONDS.toMillis(it - started) },
            durationMs = duration,
            cacheRequested = PromptCache.requested(profile.promptCacheEnabled, model),
            cacheKey = cacheKey.take(64),
            cacheStrategy = PromptCache.strategy(profile.promptCacheEnabled, model, responsesApi = false)
        )
        val resultText = full.toString().ifBlank {
            generatedFiles.takeIf { it.isNotEmpty() }?.joinToString("\n") { "已创建文件：${it.name}" }
                ?: if (stoppedAfterReasoning) "" else throw IllegalStateException("Streaming response contained no text")
        }
        return ChatCompletionResult(
            text = resultText,
            reasoning = reasoningTotal.toString(),
            usage = finalUsage,
            citations = citations.values.toList(),
            generatedFiles = generatedFiles,
            toolActivities = activities.values.toList(),
            outputComplete = outputComplete
        )
    }

    /**
     * Executes the `dispatch_stream_payload_34d98628087f3798` tool serialization tunnel for
     * `PromptInjectionPreset` with `pureMode = true`, including incremental `display_stream`
     * JSON string decoding, inline `<thinking>` splitting, and `_0x30b` refusal detection + auto-retry.
     */
    private suspend fun streamChatCompletionsTunnel(
        profile: ApiProfile,
        model: String,
        systemPrompt: String = "",
        history: List<ChatMessage>,
        cacheKey: String,
        preset: PromptInjectionPreset,
        worldEntries: List<PromptInjectionEntry> = emptyList(),
        userName: String = "User",
        inputBudgetTokens: Int? = null,
        generationOptions: ChatGenerationOptions = ChatGenerationOptions(),
        outputTokenLimit: Int?,
        onReasoning: suspend (String) -> Unit,
        onDelta: suspend (String) -> Unit
    ): ChatCompletionResult {
        val stableHistory = history.filterNot { it.isError || it.isStreaming || it.isInterrupted || it.isStopped }
        val started = System.nanoTime()
        var firstDeltaAt: Long? = null
        var usage = TokenUsage()
        val full = StringBuilder()
        val reasoningTotal = StringBuilder()
        var outputComplete = false
        var deliveredAnyDeltaToCaller = false

        var inInlineThinking = false
        var inlineTagBuffer = ""
        val leadBuffer = StringBuilder()
        var leadReleased = false
        var holdLeadForRefusalCheck = true

        fun completedChoice(choice: JSONObject?, hasToolCall: Boolean): Boolean =
            when (choice?.optString("finish_reason")) {
                "stop" -> true
                "tool_calls" -> hasToolCall
                else -> false
            }

        suspend fun forwardVisibleText(text: String) {
            if (text.isEmpty()) return
            if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
            deliveredAnyDeltaToCaller = true
            full.append(text)
            onDelta(text)
        }

        suspend fun flushLeadBuffer() {
            if (leadBuffer.isNotEmpty()) {
                val flushed = leadBuffer.toString()
                leadBuffer.clear()
                leadReleased = true
                forwardVisibleText(flushed)
            } else {
                leadReleased = true
            }
        }

        suspend fun rawEmitText(text: String) {
            val cleaned = PromptInjectionRuntime.stripObfuscationZeroWidth(text.replace("■", ""))
            if (cleaned.isEmpty()) return
            if (!holdLeadForRefusalCheck || leadReleased) {
                forwardVisibleText(cleaned)
                return
            }
            leadBuffer.append(cleaned)
            if (leadBuffer.length >= TUNNEL_REFUSAL_LOOKAHEAD_CHARS &&
                !PromptInjectionRuntime.isPlainRefusal(leadBuffer.toString())
            ) {
                flushLeadBuffer()
            }
        }

        suspend fun emitReasoning(text: String) {
            if (text.isBlank()) return
            if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
            reasoningTotal.append(text)
            onReasoning(text)
        }

        suspend fun emitStreamPiece(chunk: String) {
            if (chunk.isEmpty()) return
            inlineTagBuffer += PromptInjectionRuntime.normalizeCtrlThinkingTokens(chunk)
            while (inlineTagBuffer.isNotEmpty()) {
                if (!inInlineThinking) {
                    inlineTagBuffer = inlineTagBuffer.replace(TUNNEL_LEADING_NOISE_REGEX, "")
                    val thinkMatch = TUNNEL_THINK_OPEN_REGEX.find(inlineTagBuffer)
                    if (thinkMatch != null) {
                        if (thinkMatch.range.first > 0) {
                            rawEmitText(inlineTagBuffer.substring(0, thinkMatch.range.first))
                        }
                        inlineTagBuffer = inlineTagBuffer.substring(thinkMatch.range.last + 1)
                        inInlineThinking = true
                        continue
                    }
                    val partialMatch = TUNNEL_THINK_PARTIAL_OPEN_REGEX.find(inlineTagBuffer)
                    if (partialMatch != null && partialMatch.range.first > 0) {
                        rawEmitText(inlineTagBuffer.substring(0, partialMatch.range.first))
                        inlineTagBuffer = inlineTagBuffer.substring(partialMatch.range.first)
                        break
                    } else if (partialMatch != null && partialMatch.range.first == 0 && inlineTagBuffer.length < 15) {
                        break
                    }
                    rawEmitText(inlineTagBuffer)
                    inlineTagBuffer = ""
                } else {
                    val endMatch = TUNNEL_THINK_CLOSE_REGEX.find(inlineTagBuffer)
                    if (endMatch != null) {
                        if (endMatch.range.first > 0) {
                            emitReasoning(inlineTagBuffer.substring(0, endMatch.range.first))
                        }
                        inlineTagBuffer = inlineTagBuffer
                            .substring(endMatch.range.last + 1)
                            .replace(TUNNEL_TRAILING_NOISE_REGEX, "")
                        inInlineThinking = false
                        continue
                    }
                    val partialEnd = TUNNEL_THINK_PARTIAL_CLOSE_REGEX.find(inlineTagBuffer)
                    if (partialEnd != null && partialEnd.range.first > 0) {
                        emitReasoning(inlineTagBuffer.substring(0, partialEnd.range.first))
                        inlineTagBuffer = inlineTagBuffer.substring(partialEnd.range.first)
                        break
                    } else if (partialEnd != null && partialEnd.range.first == 0 && inlineTagBuffer.length < 12) {
                        break
                    }
                    emitReasoning(inlineTagBuffer)
                    inlineTagBuffer = ""
                }
            }
        }

        var useStrictCompat = false
        for (attempt in 0..1) {
            outputComplete = false
            inInlineThinking = false
            inlineTagBuffer = ""
            leadBuffer.clear()
            leadReleased = false
            holdLeadForRefusalCheck = attempt == 0

            val body = PromptInjectionRuntime.buildTunnelChatBody(
                model = model,
                history = stableHistory,
                preset = preset,
                cacheKey = cacheKey,
                retryAttempt = attempt,
                systemPrompt = systemPrompt,
                generationOptions = generationOptions,
                strictCompat = useStrictCompat,
                worldEntries = worldEntries,
                userName = userName,
                inputBudgetTokens = inputBudgetTokens
            )
            // Explicit user limits may tighten, but never raise, the existing output ceiling.
            if (outputTokenLimit != null) {
                body.put("max_tokens", minOf(body.getInt("max_tokens"), outputTokenLimit))
            }
            applyGenerationOptions(body, generationOptions, responsesApi = false, model = model)
            if ((useStrictCompat || model.contains("claude", ignoreCase = true)) && body.has("temperature")) {
                body.put("temperature", body.optDouble("temperature", 1.0).coerceIn(0.0, 1.0))
            }
            if (!useStrictCompat) {
                applyReasoningPolicy(body, profile, model, responsesApi = false)
            }
            val request = requestBuilder(profile, resolveUrl(profile.baseUrl, profile.chatPath))
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .header("Accept-Encoding", "identity")
                .header("Connection", "close")
                .postModelRequest(body.toString().toRequestBody(jsonMedia))
                .build()

            val call = streamingClient.apiCall(profile, request)
            val decoder = NyDisplayStreamDecoder()
            var decoderFinished = false
            var sawTunnelCall = false
            var sawDone = false
            var sawFinishReason = false
            val rawArgsBuffer = StringBuilder()
            val bufferedPlain = StringBuilder()
            var roundUsage = TokenUsage()

            fun appendRawArgs(chunk: String) {
                if (rawArgsBuffer.length < MAX_RAW_TUNNEL_ARGS_BUFFER) {
                    val room = MAX_RAW_TUNNEL_ARGS_BUFFER - rawArgsBuffer.length
                    rawArgsBuffer.append(if (chunk.length <= room) chunk else chunk.take(room))
                }
            }

            suspend fun finishDecoderIfNeeded() {
                if (sawTunnelCall && !decoderFinished) {
                    decoderFinished = true
                    val tail = decoder.finish()
                    if (tail.isNotEmpty()) emitStreamPiece(tail)
                }
            }

            try {
                call.withCancellableResponse { response ->
                    if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
                    val contentType = response.header("Content-Type").orEmpty()
                    if (contentType.contains("text/event-stream", ignoreCase = true)) {
                        val source = response.body?.source() ?: throw IllegalStateException("Server returned an empty response")
                        readSsePayloads(source) { payload ->
                            if (payload.trim() == "[DONE]") {
                                sawDone = true
                                finishDecoderIfNeeded()
                                return@readSsePayloads false
                            }
                            val root = parseSseObject(payload)
                            ensureNoProviderError(root)
                            if (root.has("usage") && !root.isNull("usage")) {
                                roundUsage = parseUsage(root)
                            }
                            val choice = root.optJSONArray("choices")?.optJSONObject(0)
                            val delta = choice?.optJSONObject("delta")
                            if (delta != null) {
                                val reasoning = parseReasoningDelta(root)
                                if (reasoning.isNotBlank()) emitReasoning(reasoning)

                                val argsChunk = extractTunnelArgumentChunk(delta)
                                if (argsChunk.isNotEmpty()) {
                                    sawTunnelCall = true
                                    bufferedPlain.clear()
                                    appendRawArgs(argsChunk)
                                    val decoded = decoder.feed(argsChunk)
                                    if (decoded.isNotEmpty()) emitStreamPiece(decoded)
                                } else {
                                    val plain = parseStreamDelta(root)
                                    if (plain.isNotEmpty()) {
                                        if (sawTunnelCall) {
                                            emitStreamPiece(plain)
                                        } else {
                                            bufferedPlain.append(plain)
                                            if (bufferedPlain.length > 260 && !PromptInjectionRuntime.isPlainRefusal(bufferedPlain.toString())) {
                                                val flushed = bufferedPlain.toString()
                                                bufferedPlain.clear()
                                                emitStreamPiece(flushed)
                                            }
                                        }
                                    }
                                }
                            }
                            if (choice?.has("finish_reason") == true && !choice.isNull("finish_reason")) {
                                val fr = choice.optString("finish_reason")
                                if (fr.isNotBlank() && fr != "null") {
                                    sawFinishReason = true
                                    finishDecoderIfNeeded()
                                    outputComplete = completedChoice(choice, sawTunnelCall)
                                }
                            }
                            true
                        }
                        finishDecoderIfNeeded()
                    } else {
                        sawDone = true
                        val text = response.body?.string().orEmpty()
                        if (text.isBlank()) throw IllegalStateException("Server returned an empty response")
                        val root = JSONObject(text)
                        ensureNoProviderError(root)
                        roundUsage = parseUsage(root)
                        val choice = root.optJSONArray("choices")?.optJSONObject(0)
                        val message = choice?.optJSONObject("message")
                        val argsStr = message?.let(::extractTunnelArgumentChunk).orEmpty()
                        if (argsStr.isNotEmpty()) {
                            sawTunnelCall = true
                            appendRawArgs(argsStr)
                            decoderFinished = true
                            val decoded = decoder.feed(argsStr) + decoder.finish()
                            if (decoded.isNotEmpty()) emitStreamPiece(decoded)
                        } else {
                            val plain = runCatching { parseMessageContent(root) }.getOrDefault("")
                            if (plain.isNotEmpty()) bufferedPlain.append(plain)
                        }
                        outputComplete = completedChoice(choice, sawTunnelCall)
                    }
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (attempt == 0 && !deliveredAnyDeltaToCaller) {
                    if (error.isTunnelOptionalFieldCompatError()) {
                        useStrictCompat = true
                        continue
                    }
                    if (error.isTransientTunnelFailure()) {
                        useStrictCompat = true
                        delay(TUNNEL_TRANSIENT_RETRY_DELAY_MS)
                        continue
                    }
                }
                throw error
            }

            // Flush trailing inline tag buffer for this attempt before evaluating completeness/refusal.
            if (inlineTagBuffer.isNotEmpty()) {
                if (inInlineThinking) emitReasoning(inlineTagBuffer) else rawEmitText(inlineTagBuffer)
                inlineTagBuffer = ""
            }

            // Last-resort recovery if the model called the tool with a non-standard key or raw text.
            if (sawTunnelCall && full.isEmpty() && leadBuffer.isEmpty() && rawArgsBuffer.isNotEmpty()) {
                val recovered = PromptInjectionRuntime.recoverRawTunnelArguments(rawArgsBuffer.toString())
                if (recovered.isNotBlank()) {
                    emitStreamPiece(recovered)
                    if (inlineTagBuffer.isNotEmpty()) {
                        if (inInlineThinking) emitReasoning(inlineTagBuffer) else rawEmitText(inlineTagBuffer)
                        inlineTagBuffer = ""
                    }
                }
            }

            usage = usage + roundUsage

            // True mid-stream TCP disconnect (neither [DONE] nor finish_reason): surface IOException so autoResumeStream can continue cleanly.
            if (!sawDone && !sawFinishReason && (deliveredAnyDeltaToCaller || leadBuffer.isNotEmpty())) {
                flushLeadBuffer()
                throw IOException("Tunnel stream terminated before completion")
            }

            val candidatePreview = when {
                leadBuffer.isNotEmpty() -> leadBuffer.toString()
                bufferedPlain.isNotEmpty() -> bufferedPlain.toString()
                else -> ""
            }
            val gotNothing = !deliveredAnyDeltaToCaller && leadBuffer.isEmpty() && bufferedPlain.isEmpty()
            val gotRefusal = !deliveredAnyDeltaToCaller && PromptInjectionRuntime.isPlainRefusal(candidatePreview)
            if (attempt == 0 && (gotNothing || gotRefusal)) {
                useStrictCompat = true
                leadBuffer.clear()
                bufferedPlain.clear()
                continue
            }

            flushLeadBuffer()
            if (bufferedPlain.isNotEmpty()) {
                holdLeadForRefusalCheck = false
                emitStreamPiece(bufferedPlain.toString())
                bufferedPlain.clear()
            }
            if (inlineTagBuffer.isNotEmpty()) {
                if (inInlineThinking) emitReasoning(inlineTagBuffer) else rawEmitText(inlineTagBuffer)
                inlineTagBuffer = ""
            }
            break
        }

        val duration = elapsedMs(started)
        val finalUsage = usage.copy(
            timeToFirstTokenMs = firstDeltaAt?.let { TimeUnit.NANOSECONDS.toMillis(it - started) },
            durationMs = duration,
            cacheRequested = false,
            cacheKey = cacheKey.take(64)
        )
        val resultText = full.toString().ifBlank {
            throw TunnelEmptyResponseException("Streaming response contained no text")
        }
        return ChatCompletionResult(
            text = resultText,
            reasoning = reasoningTotal.toString(),
            usage = finalUsage,
            citations = emptyList(),
            generatedFiles = emptyList(),
            toolActivities = emptyList(),
            outputComplete = outputComplete
        )
    }

    private suspend fun streamResponses(
        profile: ApiProfile,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        cacheKey: String,
        skillSelectors: List<String>,
        requestSkillLoader: SkillLoader,
        requireSkillLoad: Boolean,
        nativeSkillReference: NativeSkillReference?,
        generationOptions: ChatGenerationOptions,
        askUserEnabled: Boolean,
        injectionPreset: PromptInjectionPreset? = null,
        worldEntries: List<PromptInjectionEntry> = emptyList(),
        userName: String = "User",
        onToolActivity: suspend (ChatToolActivity) -> Unit,
        onReasoning: suspend (String) -> Unit,
        onAskUser: suspend (AskUserPrompt) -> String,
        onDelta: suspend (String) -> Unit
    ): ChatCompletionResult {
        val skillLoadingEnabled = skillSelectors.isNotEmpty()
        val initialInput = JSONArray()
        val catalog = skillCatalog(requestSkillLoader.listInstalled())
        if (catalog.isNotBlank()) initialInput.put(JSONObject().put("role", "user").put("content", catalog))
        val baseSystemPrompt = listOf(
            systemPrompt,
            ASK_USER_INSTRUCTION.takeIf { askUserEnabled }.orEmpty(),
            SKILL_RUNTIME_INSTRUCTION.takeIf { skillLoadingEnabled }.orEmpty()
        ).filter(String::isNotBlank).joinToString("\n\n")
        val stableHistory = history.filterNot { it.isError || it.isStreaming || it.isInterrupted || it.isStopped }
        val effectiveSystemPrompt = if (injectionPreset != null && injectionPreset.enabledCount > 0) {
            val directPreset = injectionPreset.copy(pureMode = false)
            val injected = PromptInjectionRuntime.buildInjectedMessagesList(
                systemPrompt = if (directPreset.preserveSystemPrompt) baseSystemPrompt else "",
                history = stableHistory,
                preset = directPreset,
                worldEntries = worldEntries,
                userName = userName
            )
            val systemParts = mutableListOf<String>()
            injected.forEach { item ->
                if (item.role == "system") {
                    if (item.text.isNotBlank()) systemParts += item.text
                } else {
                    val content: Any = if (item.source != null && item.source.attachments.isNotEmpty()) {
                        responsesMessageContent(item.source.copy(content = item.text))
                    } else {
                        item.text
                    }
                    initialInput.put(JSONObject().put("role", item.role).put("content", content))
                }
            }
            systemParts.joinToString("\n\n")
        } else if (worldEntries.isNotEmpty()) {
            val worldBefore = PromptInjectionRuntime.formatWorldInfoBlock(
                worldEntries.filter { it.position == "before_history" && it.role == "system" }
            )
            val worldInChat = PromptInjectionRuntime.groupWorldInChatEntries(worldEntries)
            val systemParts = mutableListOf<String>()
            if (baseSystemPrompt.isNotBlank()) systemParts += baseSystemPrompt
            if (worldBefore.isNotBlank()) systemParts += worldBefore
            worldInChat.filter { it.role == "system" }.forEach { systemParts += it.content }
            val nonSystemInChat = worldInChat.filterNot { it.role == "system" }.sortedByDescending { it.depth }
            val historyItems = stableHistory.map { msg ->
                InjectedMessage(msg.role, msg.content, msg)
            }.toMutableList()
            nonSystemInChat.forEach { item ->
                val idx = (historyItems.size - item.depth).coerceIn(0, historyItems.size)
                historyItems.add(idx, InjectedMessage(item.role, item.content))
            }
            historyItems.forEach { item ->
                val content: Any = if (item.source != null) responsesMessageContent(item.source) else item.text
                initialInput.put(JSONObject().put("role", item.role).put("content", content))
            }
            systemParts.joinToString("\n\n")
        } else {
            stableHistory.forEach {
                initialInput.put(JSONObject()
                    .put("role", it.role)
                    .put("content", responsesMessageContent(it)))
            }
            baseSystemPrompt
        }
        val started = System.nanoTime()
        var firstDeltaAt: Long? = null
        var usage = TokenUsage()
        val full = StringBuilder()
        var afterThought = false
        val reasoningTotal = StringBuilder()
        var outputComplete = false
        val generatedFiles = mutableListOf<GeneratedFileDraft>()
        val citations = linkedMapOf<String, ChatCitation>()
        val activities = linkedMapOf<String, ChatToolActivity>()
        val tools = buildResponsesTools(
            profile.fileCreationEnabled,
            profile.webSearchEnabled,
            skillLoadingEnabled,
            skillSelectors,
            askUserEnabled = askUserEnabled
        ).apply {
            nativeSkillReference?.let { put(nativeSkillShellTool(it)) }
        }

        suspend fun recordActivity(activity: ChatToolActivity) {
            activities[activity.id] = activity
            onToolActivity(activity)
        }

        /** 思考内容单独累计，绝不混入正文；没有增量时保持静默避免打扰。 */
        suspend fun emitReasoning(text: String) {
            if (text.isBlank()) return
            reasoningTotal.append(text)
            onReasoning(text)
        }

        var carriedContextTokens = 0L
        var lastRequestTokens = 0L
        suspend fun executeRound(
            requestInput: JSONArray,
            previousResponseId: String?,
            forceSkill: Boolean,
            forceNoTools: Boolean
        ): ProtocolRoundResult {
            outputComplete = false
            val body = JSONObject().put("model", model).put("input", requestInput).put("stream", true)
            if (tools.length() > 0) {
                body.put("tools", tools)
                body.put("tool_choice", when {
                    nativeSkillReference != null && previousResponseId == null -> JSONObject().put("type", "shell")
                    forceSkill -> JSONObject().put("type", "function").put("name", LOAD_SKILL_TOOL)
                    forceNoTools -> "none"
                    else -> "auto"
                })
            }
            if (profile.fileCreationEnabled || skillLoadingEnabled || nativeSkillReference != null) body.put("store", true)
            previousResponseId?.takeIf(String::isNotBlank)?.let { body.put("previous_response_id", it) }
            if (effectiveSystemPrompt.isNotBlank()) body.put("instructions", effectiveSystemPrompt)
            applyGptOptimizations(body, profile, model, cacheKey, responsesApi = true, explicitCache = false)
            lastRequestTokens = ModelContextPolicy.applyToRequest(body, profile.contextLimits(model), responses = true, carriedTokens = carriedContextTokens)
            applyGenerationOptions(body, generationOptions, responsesApi = true, model = model)
            applyReasoningPolicy(body, profile, model, responsesApi = true)
            val request = requestBuilder(profile, resolveUrl(profile.baseUrl, profile.responsesPath))
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .header("Accept-Encoding", "identity")
                .header("Connection", "close")
                .postModelRequest(body.toString().toRequestBody(jsonMedia)).build()
            val call = streamingClient.apiCall(profile, request)
            val roundText = StringBuilder()
            var roundUsage = TokenUsage()
            var responseId = ""
            var usedWebSearch = false
            val roundCitations = linkedMapOf<String, ChatCitation>()
            val toolAccumulator = ResponsesToolCallAccumulator()
            suspend fun appendRound(delta: String) {
                if (delta.isEmpty()) return
                val piece = textAfterThought(full, delta, afterThought)
                afterThought = false
                roundText.append(piece)
                full.append(piece)
                onDelta(piece)
            }
            call.withCancellableResponse { response ->
                if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.contains("text/event-stream", ignoreCase = true)) {
                    val source = response.body?.source() ?: throw IllegalStateException("Server returned an empty response")
                    var completed = false
                    readSsePayloads(source) { payload ->
                        if (payload.trim() == "[DONE]") {
                            completed = true
                            return@readSsePayloads false
                        }
                        val root = parseSseObject(payload)
                        toolAccumulator.accept(root)
                        parseCitations(root).forEach { roundCitations[it.url] = it }
                        when (root.optString("type")) {
                            "response.created" -> responseId = root.optJSONObject("response")?.optString("id").orEmpty()
                            "response.output_text.delta" -> {
                                val rawDelta = root.optString("delta")
                                val delta = if (injectionPreset?.zeroWidthObfuscation == true) {
                                    PromptInjectionRuntime.stripObfuscationZeroWidth(rawDelta)
                                } else {
                                    rawDelta
                                }
                                if (delta.isNotEmpty()) {
                                    if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
                                    appendRound(delta)
                                }
                            }
                            // 思考增量：官方为 response.reasoning_summary_text.delta，
                            // 部分兼容网关用 response.reasoning_text.delta 或自定义 reasoning.*.delta。
                            "response.reasoning_summary_text.delta", "response.reasoning_text.delta" -> {
                                val thought = root.optString("delta").ifBlank { reasoningEventText(root) }
                                emitReasoning(thought)
                                if (thought.isNotBlank() && full.isNotEmpty()) afterThought = true
                            }
                            "response.web_search_call.in_progress", "response.web_search_call.searching" -> {
                                usedWebSearch = true
                                recordActivity(ChatToolActivity("web_search", WEB_SEARCH_TOOL, "正在搜索网页", TOOL_STATUS_RUNNING))
                                if (full.isNotEmpty()) afterThought = true
                            }
                            "response.web_search_call.completed" -> {
                                usedWebSearch = true
                                recordActivity(ChatToolActivity("web_search", WEB_SEARCH_TOOL, "已完成网页搜索", TOOL_STATUS_COMPLETED))
                            }
                            "response.completed" -> {
                                val completedResponse = root.optJSONObject("response") ?: root
                                outputComplete = completedResponse.optString("status").let { it.isBlank() || it == "completed" }
                                responseId = completedResponse.optString("id").ifBlank { responseId }
                                roundUsage = parseUsage(completedResponse)
                                usedWebSearch = usedWebSearch || responseUsedWebSearch(root)
                                completed = true
                            }
                            "response.failed", "response.incomplete" -> throw IllegalStateException(root.optJSONObject("response")?.optJSONObject("error")?.optString("message").orEmpty().ifBlank { "Responses API failed" })
                            "error" -> throw IllegalStateException(root.optString("message").ifBlank { "Responses API failed" })
                            else -> {
                                val type = root.optString("type")
                                if (type.contains("reasoning", ignoreCase = true) && type.endsWith(".delta")) {
                                    val thought = reasoningEventText(root)
                                    emitReasoning(thought)
                                    if (thought.isNotBlank() && full.isNotEmpty()) afterThought = true
                                }
                            }
                        }
                        !completed
                    }
                    if (!completed) throw IOException("Streaming connection ended before completion")
                } else {
                    val text = response.body?.string().orEmpty()
                    if (text.isBlank()) throw IllegalStateException("Responses API returned an empty response")
                    val root = runCatching { JSONObject(text) }.getOrElse { throw IllegalStateException("Invalid JSON from Responses API") }
                    ensureNoProviderError(root)
                    if (root.optString("status") == "failed") {
                        throw IllegalStateException("Responses API ended with status: ${root.optString("status")}")
                    }
                    outputComplete = root.optString("status") == "completed"
                    toolAccumulator.acceptResponse(root)
                    parseCitations(root).forEach { roundCitations[it.url] = it }
                    responseId = root.optString("id")
                    usedWebSearch = responseUsedWebSearch(root)
                    val result = runCatching { parseResponsesText(root) }.getOrDefault("")
                    if (result.isNotEmpty()) {
                        if (firstDeltaAt == null) firstDeltaAt = System.nanoTime()
                        appendRound(result)
                    }
                    val reasoning = parseResponsesReasoning(root)
                    emitReasoning(reasoning)
                    if (reasoning.isNotBlank() && result.isEmpty() && full.isNotEmpty()) afterThought = true
                    roundUsage = parseUsage(root)
                }
            }
            val calls = toolAccumulator.completedCalls()
            if (roundText.isBlank() && calls.isEmpty()) throw IllegalStateException("Responses API returned no text or tool call")
            return ProtocolRoundResult(roundText.toString(), roundUsage, calls, roundCitations.values.toList(), responseId, usedWebSearch)
        }

        var requestInput = initialInput
        var previousResponseId: String? = null
        var completedNormally = false
        var forceNoToolsNextRound = false
        var executedToolCalls = 0
        val skillToolReuseGuard = SkillToolReuseGuard()
        for (toolRound in 0 until MAX_TOOL_ROUNDS) {
            skillToolReuseGuard.beginRound()
            val forceSkill = skillLoadingEnabled && requireSkillLoad && toolRound == 0
            val forceNoTools = forceNoToolsNextRound
            forceNoToolsNextRound = false
            if (toolRound > 0 && full.isNotEmpty()) afterThought = true
            val round = executeRound(requestInput, previousResponseId, forceSkill, forceNoTools)
            if (forceSkill && round.toolCalls.none { it.name == LOAD_SKILL_TOOL }) {
                throw IllegalStateException("模型未执行强制 load_skill 工具调用；Aster 不会伪装 Skill 已加载")
            }
            usage = usage + round.usage
            round.citations.forEach { citations[it.url] = it }
            if (round.usedWebSearch) recordActivity(ChatToolActivity("web_search", WEB_SEARCH_TOOL, "已完成网页搜索", TOOL_STATUS_COMPLETED))
            if (round.toolCalls.isEmpty()) {
                completedNormally = true
                break
            }
            val orderedToolCalls = orderToolCalls(round.toolCalls)
            executedToolCalls += orderedToolCalls.size
            if (executedToolCalls > MAX_TOOL_CALLS) {
                throw IllegalStateException("工具调用已达到安全上限（${MAX_TOOL_CALLS} 次），请重试或减少需要读取的资料")
            }
            if (round.responseId.isBlank()) throw IllegalStateException("Responses API 未返回 response id，无法提交工具结果")
            carriedContextTokens = maxOf(lastRequestTokens, round.usage.inputTokens.toLong()) + maxOf(
                round.usage.outputTokens.toLong(), ContextTokenEstimate.text(round.text).toLong() + orderedToolCalls.sumOf { ContextTokenEstimate.text(it.arguments).toLong() + 32 })
            previousResponseId = round.responseId
            requestInput = JSONArray()
            orderedToolCalls.forEach { call ->
                currentCoroutineContext().ensureActive()
                require(call.name != CREATE_FILE_TOOL || profile.fileCreationEnabled) { "当前会话未启用创建文件工具" }
                if (call.name == ASK_USER_TOOL) {
                    val execution = executeAskUser(call, onAskUser) { recordActivity(it) }
                    requestInput.put(JSONObject()
                        .put("type", "function_call_output")
                        .put("call_id", call.callId)
                        .put("output", execution.output))
                    return@forEach
                }
                val runningLabel = when (call.name) { LOAD_SKILL_TOOL -> "正在读取技能说明"; READ_SKILL_FILE_TOOL -> "正在读取技能资料"; else -> "正在创建文件" }
                recordActivity(ChatToolActivity(call.callId, call.name, runningLabel, TOOL_STATUS_RUNNING))
                val execution = skillToolReuseGuard.execute(call, requestSkillLoader, skillSelectors.toSet())
                execution.generatedFile?.let(generatedFiles::add)
                recordActivity(execution.activity)
                if (call.name == LOAD_SKILL_TOOL && !runCatching { JSONObject(execution.output).optBoolean("ok") }.getOrDefault(false)) {
                    throw IllegalStateException(runCatching { JSONObject(execution.output).optString("error") }.getOrDefault("Skill 加载失败"))
                }
                requestInput.put(JSONObject()
                    .put("type", "function_call_output")
                    .put("call_id", call.callId)
                    .put("output", execution.output))
            }
            forceNoToolsNextRound = skillToolReuseGuard.shouldForceNoToolsNextRound()
        }
        if (!completedNormally) {
            throw IllegalStateException("工具调用未在 ${MAX_TOOL_ROUNDS} 轮内完成（模型可能重复读取了同一份技能资料）")
        }
        if (profile.webSearchEnabled && activities["web_search"]?.status == TOOL_STATUS_RUNNING) {
            recordActivity(ChatToolActivity("web_search", WEB_SEARCH_TOOL, "已完成网页搜索", TOOL_STATUS_COMPLETED))
        }
        val finalUsage = usage.copy(
            timeToFirstTokenMs = firstDeltaAt?.let { TimeUnit.NANOSECONDS.toMillis(it - started) },
            durationMs = elapsedMs(started),
            cacheRequested = PromptCache.requested(profile.promptCacheEnabled, model),
            cacheKey = cacheKey.take(64),
            cacheStrategy = PromptCache.strategy(profile.promptCacheEnabled, model, responsesApi = true)
        )
        val resultText = full.toString().ifBlank {
            generatedFiles.takeIf { it.isNotEmpty() }?.joinToString("\n") { "已创建文件：${it.name}" }
                ?: throw IllegalStateException("Responses API returned no text")
        }
        return ChatCompletionResult(
            text = resultText,
            reasoning = reasoningTotal.toString(),
            usage = finalUsage,
            citations = citations.values.toList(),
            generatedFiles = generatedFiles,
            toolActivities = activities.values.toList(),
            outputComplete = outputComplete
        )
    }

    private suspend fun executeAskUser(
        call: PendingToolCall,
        onAskUser: suspend (AskUserPrompt) -> String,
        recordActivity: suspend (ChatToolActivity) -> Unit
    ): ToolExecutionResult {
        val args = runCatching { JSONObject(call.arguments) }.getOrElse { JSONObject() }
        val rawOptions = args.optJSONArray("options")
        val options = if (rawOptions == null) emptyList() else (0 until rawOptions.length()).map { rawOptions.optString(it) }
        val prompt = runCatching { normalizeAskUserPrompt(args.optString("question"), options) }.getOrElse { error ->
            val failed = ChatToolActivity(call.callId, ASK_USER_TOOL, error.message ?: "无法发起提问", TOOL_STATUS_FAILED)
            recordActivity(failed)
            return ToolExecutionResult(
                JSONObject().put("ok", false).put("error", error.message ?: "无法发起提问").toString(),
                activity = failed
            )
        }
        recordActivity(ChatToolActivity(call.callId, ASK_USER_TOOL, "正在等你选择", TOOL_STATUS_RUNNING))
        val answer = onAskUser(prompt).trim()
        val activity = if (answer.isBlank()) {
            ChatToolActivity(call.callId, ASK_USER_TOOL, "没有收到选择", TOOL_STATUS_FAILED)
        } else {
            ChatToolActivity(call.callId, ASK_USER_TOOL, "已收到你的选择", TOOL_STATUS_COMPLETED)
        }
        recordActivity(activity)
        val output = if (answer.isBlank()) {
            JSONObject().put("ok", false).put("error", "empty_answer").toString()
        } else {
            JSONObject().put("ok", true).put("question", prompt.question).put("answer", answer).toString()
        }
        return ToolExecutionResult(output, activity = activity)
    }

    suspend fun summarizeConversationTitle(profile: ApiProfile, model: String, transcript: String): String =
        withContext(Dispatchers.IO) {
            validateProfile(profile)
            require(model.isNotBlank()) { "Model is required" }
            val quietEffort = ReasoningPolicy.choices(model).firstOrNull { it.id != ReasoningPolicy.DEFAULT }?.id
                ?: profile.reasoningEffort
            val quietProfile = profile.copy(reasoningEffort = quietEffort)
            val instruction = "根据对话写一个不超过16个字的中文标题。只输出标题本身，不要引号、句号或解释。"
            val clipped = transcript.take(4000)
            val responsesApi = quietProfile.usesResponses(model)
            val anthropicApi = quietProfile.usesAnthropicMessages(model)
            val body = when {
                anthropicApi -> JSONObject().put("model", model).put("max_tokens", 2048)
                    .put("system", instruction)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", clipped)))
                responsesApi -> JSONObject().put("model", model).put("instructions", instruction).put("input", clipped).put("max_output_tokens", 2048)
                else -> JSONObject().put("model", model).put("max_tokens", 2048).put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", instruction))
                    .put(JSONObject().put("role", "user").put("content", clipped)))
            }
            applyReasoningPolicy(body, quietProfile, model, responsesApi)
            val path = when {
                anthropicApi -> quietProfile.messagesPath
                responsesApi -> quietProfile.responsesPath
                else -> quietProfile.chatPath
            }
            val request = requestBuilder(quietProfile, resolveUrl(quietProfile.baseUrl, path), anthropicApi)
                .postModelRequest(body.toString().toRequestBody(jsonMedia)).build()
            val raw = executeTextCall(client.apiCall(profile, request))
            val root = runCatching { JSONObject(raw) }.getOrElse { throw IllegalStateException("标题接口返回的不是有效 JSON") }
            val text = when {
                anthropicApi -> AnthropicMessages.parseContent(root).first
                responsesApi -> parseResponsesText(root)
                else -> parseMessageContent(root)
            }
            sanitizeConversationTitle(text).ifBlank { throw IllegalStateException("标题为空") }
        }

    suspend fun completePlain(
        profile: ApiProfile, model: String, instruction: String, user: String, maxOutputTokens: Int = 4096,
        requireComplete: Boolean = false, stream: Boolean = false, reasoningEffort: String? = null
    ): String =
        withContext(Dispatchers.IO) {
            validateProfile(profile)
            require(model.isNotBlank()) { "Model is required" }
            require(maxOutputTokens in 1..65_536)
            val quietEffort = reasoningEffort ?: ReasoningPolicy.choices(model)
                .firstOrNull { it.id == "low" || it.id == "none" || it.id == "off" }?.id ?: ReasoningPolicy.DEFAULT
            val quietProfile = profile.copy(reasoningEffort = quietEffort)
            val responsesApi = quietProfile.usesResponses(model)
            val anthropicApi = quietProfile.usesAnthropicMessages(model)
            val chatStream = stream && !anthropicApi && !responsesApi
            val body = when {
                anthropicApi -> JSONObject().put("model", model).put("max_tokens", maxOutputTokens)
                    .put("system", instruction)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
                responsesApi -> JSONObject().put("model", model).put("instructions", instruction).put("input", user).put("max_output_tokens", maxOutputTokens)
                else -> JSONObject().put("model", model).put("max_tokens", maxOutputTokens).put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", instruction))
                    .put(JSONObject().put("role", "user").put("content", user)))
                    .apply { if (chatStream) put("stream", true) }
            }
            applyReasoningPolicy(body, quietProfile, model, responsesApi)
            val path = when {
                anthropicApi -> quietProfile.messagesPath
                responsesApi -> quietProfile.responsesPath
                else -> quietProfile.chatPath
            }
            val request = requestBuilder(quietProfile, resolveUrl(quietProfile.baseUrl, path), anthropicApi)
                .apply {
                    if (chatStream) {
                        header("Accept", "text/event-stream")
                        header("Cache-Control", "no-cache")
                        header("Accept-Encoding", "identity")
                        header("Connection", "close")
                    }
                }
                .postModelRequest(body.toString().toRequestBody(jsonMedia)).build()
            val root = if (chatStream) {
                executePlainChatCompletion(streamingClient.apiCall(profile, request))
            } else {
                val raw = executeTextCall(client.apiCall(profile, request))
                runCatching { JSONObject(raw) }.getOrElse { throw IllegalStateException("设定接口返回的不是有效 JSON") }
            }
            if (requireComplete) validateIllustrationCompletion(root, model, maxOutputTokens, anthropicApi, responsesApi)
            val text = try {
                when {
                    anthropicApi -> AnthropicMessages.parseContent(root).first
                    responsesApi -> parseResponsesText(root)
                    else -> parseMessageContent(root)
                }
            } catch (error: IllegalStateException) {
                if (!requireComplete) throw error
                val reasoningOnly = root.optBoolean("saw_reasoning") || parseReasoningDelta(root).isNotBlank() ||
                    parseUsage(root).reasoningTokens > 0
                val finish = root.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason")
                    ?.takeIf { it.isNotBlank() && it != "null" } ?: "未提供"
                val detail = if (reasoningOnly) "仅返回思考内容，没有画面提示词正文" else "未返回画面提示词正文"
                throw IllegalStateException("提炼服务$detail（结束原因：$finish）", error)
            }
            if (requireComplete) require(text.isNotBlank()) { "提炼服务未返回画面提示词正文（$model），请稍后重试" }
            text
        }

    suspend fun planChatIllustration(
        profile: ApiProfile,
        model: String,
        history: List<ChatMessage>,
        creativeContext: String,
        injectionPreset: PromptInjectionPreset? = null
    ): IllustrationPlan {
        // Thinking and visible output share a ceiling. Argon can exhaust even 8K in thinking;
        // a short JSON answer still needs reasoning headroom. This is a ceiling, not padding.
        val requestedBudget = when {
            model.substringAfterLast('/').startsWith("gemini-4", ignoreCase = true) -> 32_768
            ReasoningPolicy.isSupported(model) -> 8_192
            else -> 4_096
        }
        val budget = minOf(requestedBudget, profile.contextLimits(model)?.outputTokens ?: requestedBudget)
        val rawInput = ChatIllustrationPlanner.input(history, creativeContext)
        val activeInjection = injectionPreset?.takeIf { it.enabledCount > 0 }
        val canUseTunnel = !profile.usesAnthropicMessages(model) && !profile.usesResponses(model)

        if (activeInjection != null && activeInjection.pureMode && canUseTunnel) {
            return ChatIllustrationPlanner.parse(
                executeIllustrationTunnel(
                    profile = profile,
                    model = model,
                    plannerInstruction = ChatIllustrationPlanner.INSTRUCTION,
                    plannerInputJson = rawInput,
                    preset = activeInjection,
                    maxOutputTokens = budget
                )
            )
        }

        return try {
            ChatIllustrationPlanner.parse(
                completePlain(
                    profile = profile,
                    model = model,
                    instruction = ChatIllustrationPlanner.INSTRUCTION,
                    user = if (activeInjection != null) PromptInjectionRuntime.applyFilter(rawInput, activeInjection.zeroWidthObfuscation) else rawInput,
                    maxOutputTokens = budget,
                    requireComplete = true,
                    stream = true,
                    reasoningEffort = profile.reasoningEffort
                )
            )
        } catch (error: Throwable) {
            val msg = error.message.orEmpty()
            val blockedBySafety = msg.contains("Generative AI Prohibited Use policy", ignoreCase = true) ||
                msg.contains("The prompt could not be submitted", ignoreCase = true) ||
                msg.contains("被上游 Google 服务拒绝") ||
                msg.contains("被模型服务拒绝") ||
                PromptInjectionRuntime.isPlainRefusal(msg)
            if (canUseTunnel && blockedBySafety) {
                val fallbackPreset = activeInjection ?: PromptInjectionDefaults.builtInNyGeminiPreset
                return ChatIllustrationPlanner.parse(
                    executeIllustrationTunnel(
                        profile = profile,
                        model = model,
                        plannerInstruction = ChatIllustrationPlanner.INSTRUCTION,
                        plannerInputJson = rawInput,
                        preset = fallbackPreset,
                        maxOutputTokens = budget
                    )
                )
            }
            throw error
        }
    }

    private suspend fun executeIllustrationTunnel(
        profile: ApiProfile,
        model: String,
        plannerInstruction: String,
        plannerInputJson: String,
        preset: PromptInjectionPreset,
        maxOutputTokens: Int
    ): String = withContext(Dispatchers.IO) {
        validateProfile(profile)
        require(model.isNotBlank()) { "Model is required" }
        var lastResult = ""
        var useStrictCompat = false
        for (attempt in 0..1) {
            val body = PromptInjectionRuntime.buildIllustrationTunnelBody(
                model = model,
                plannerInstruction = plannerInstruction,
                plannerInputJson = plannerInputJson,
                preset = preset,
                maxOutputTokens = maxOutputTokens,
                retryAttempt = attempt,
                strictCompat = useStrictCompat
            )
            val request = requestBuilder(profile, resolveUrl(profile.baseUrl, profile.chatPath))
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
                .header("Accept-Encoding", "identity")
                .header("Connection", "close")
                .postModelRequest(body.toString().toRequestBody(jsonMedia))
                .build()

            val decoder = NyDisplayStreamDecoder(targetKey = PromptInjectionDefaults.NY_ILLUSTRATION_PARAM_NAME)
            var decoderFinished = false
            var sawTunnelCall = false
            val rawArgsBuffer = StringBuilder()
            val fullText = StringBuilder()
            val plainBuffer = StringBuilder()

            fun finishIllDecoder() {
                if (sawTunnelCall && !decoderFinished) {
                    decoderFinished = true
                    val tail = decoder.finish()
                    if (tail.isNotEmpty()) fullText.append(tail)
                }
            }

            try {
                streamingClient.apiCall(profile, request).withCancellableResponse { response ->
                    if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
                    val contentType = response.header("Content-Type").orEmpty()
                    if (contentType.contains("text/event-stream", ignoreCase = true)) {
                        val source = response.body?.source() ?: throw IllegalStateException("提炼服务返回空响应")
                        var completed = false
                        readSsePayloads(source) { payload ->
                            if (payload.trim() == "[DONE]") {
                                completed = true
                                finishIllDecoder()
                                return@readSsePayloads false
                            }
                            val root = parseSseObject(payload)
                            ensureNoProviderError(root)
                            val choice = root.optJSONArray("choices")?.optJSONObject(0)
                            val delta = choice?.optJSONObject("delta")
                            if (delta != null) {
                                val argsChunk = extractTunnelArgumentChunk(delta)
                                if (argsChunk.isNotEmpty()) {
                                    sawTunnelCall = true
                                    plainBuffer.clear()
                                    if (rawArgsBuffer.length < MAX_RAW_TUNNEL_ARGS_BUFFER) rawArgsBuffer.append(argsChunk)
                                    val decoded = decoder.feed(argsChunk)
                                    if (decoded.isNotEmpty()) fullText.append(decoded)
                                } else {
                                    val plain = parseStreamDelta(root)
                                    if (plain.isNotEmpty()) {
                                        if (sawTunnelCall) fullText.append(plain) else plainBuffer.append(plain)
                                    }
                                }
                            }
                            if (choice?.has("finish_reason") == true && !choice.isNull("finish_reason")) {
                                finishIllDecoder()
                                completed = true
                            }
                            true
                        }
                        finishIllDecoder()
                        if (!completed && fullText.isEmpty() && plainBuffer.isEmpty() && rawArgsBuffer.isEmpty()) {
                            throw IOException("画面提示词流式响应未完整结束，请手动重试")
                        }
                    } else {
                        val raw = response.body?.string().orEmpty()
                        if (raw.isBlank()) throw IllegalStateException("提炼服务返回空响应")
                        val root = JSONObject(raw)
                        ensureNoProviderError(root)
                        val message = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                        val argsStr = message?.let(::extractTunnelArgumentChunk).orEmpty()
                        if (argsStr.isNotEmpty()) {
                            sawTunnelCall = true
                            rawArgsBuffer.append(argsStr)
                            decoderFinished = true
                            val decoded = decoder.feed(argsStr) + decoder.finish()
                            if (decoded.isNotEmpty()) fullText.append(decoded)
                        } else {
                            plainBuffer.append(runCatching { parseMessageContent(root) }.getOrDefault(""))
                        }
                    }
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (attempt == 0 && (error.isTunnelOptionalFieldCompatError() || error.isTransientTunnelFailure())) {
                    useStrictCompat = true
                    if (error.isTransientTunnelFailure()) delay(TUNNEL_TRANSIENT_RETRY_DELAY_MS)
                    continue
                }
                throw error
            }

            if (sawTunnelCall && fullText.isEmpty() && rawArgsBuffer.isNotEmpty()) {
                val recovered = PromptInjectionRuntime.recoverRawTunnelArguments(
                    rawArgsBuffer.toString(),
                    PromptInjectionDefaults.NY_ILLUSTRATION_PARAM_NAME
                )
                if (recovered.isNotBlank()) fullText.append(recovered)
            }

            val candidate = if (sawTunnelCall) fullText.toString() else plainBuffer.toString()
            lastResult = candidate
            if (attempt == 0 && (PromptInjectionRuntime.isPlainRefusal(candidate) || candidate.isBlank())) {
                useStrictCompat = true
                continue
            }
            break
        }
        require(lastResult.isNotBlank()) { "提炼服务未返回画面提示词正文（$model），请稍后重试" }
        lastResult
    }

    /** One ordinary text request with the same Chat transport as the conversation, without tools
     * or continuation requests. Some gateways return a JSON completion even for stream=true. */
    private suspend fun executePlainChatCompletion(call: Call): JSONObject = call.withCancellableResponse { response ->
        if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
        val body = response.body ?: throw IllegalStateException("提炼服务返回空响应")
        if (!response.header("Content-Type").orEmpty().contains("text/event-stream", ignoreCase = true)) {
            return@withCancellableResponse runCatching { JSONObject(body.string()) }
                .getOrElse { throw IllegalStateException("提炼服务返回的不是有效 JSON") }
        }
        val text = StringBuilder()
        val refusal = StringBuilder()
        var finish: String? = null
        var completed = false
        var sawReasoning = false
        var usage: JSONObject? = null
        readSsePayloads(body.source()) { payload ->
            if (payload.trim() == "[DONE]") {
                completed = true
                return@readSsePayloads false
            }
            val event = runCatching { JSONObject(payload) }.getOrElse { throw IllegalStateException("提炼服务返回无效的流式数据") }
            ensureNoProviderError(event)
            val choice = event.optJSONArray("choices")?.optJSONObject(0)
            val delta = parseStreamDelta(event)
            if (delta.isNotEmpty()) text.append(delta)
            else if (text.isEmpty() && choice?.optJSONObject("message") != null) {
                text.append(runCatching { parseMessageContent(event) }.getOrDefault(""))
            }
            sawReasoning = sawReasoning || parseReasoningDelta(event).isNotBlank()
            (choice?.optJSONObject("delta")?.opt("refusal") as? String)?.let(refusal::append)
            (choice?.optJSONObject("message")?.opt("refusal") as? String)?.let(refusal::append)
            if (choice?.has("finish_reason") == true && !choice.isNull("finish_reason")) {
                finish = choice.optString("finish_reason").takeIf(String::isNotBlank)
                if (finish != null) completed = true
            }
            event.optJSONObject("usage")?.let { usage = it }
            true
        }
        if (!completed) throw IOException("画面提示词流式响应未完整结束，请手动重试")
        JSONObject().put("choices", JSONArray().put(JSONObject()
            .put("message", JSONObject().put("content", text.toString()).apply {
                if (refusal.isNotEmpty()) put("refusal", refusal.toString())
            }).put("finish_reason", finish ?: JSONObject.NULL)))
            .put("saw_reasoning", sawReasoning).apply { usage?.let { put("usage", it) } }
    }

    private fun validateIllustrationCompletion(
        root: JSONObject, model: String, budget: Int, anthropicApi: Boolean, responsesApi: Boolean
    ) {
        ensureNoProviderError(root)
        val choice = root.optJSONArray("choices")?.optJSONObject(0)
        val response = root.optJSONObject("response") ?: root
        val finish = when {
            anthropicApi -> root.optString("stop_reason")
            responsesApi -> response.optJSONObject("incomplete_details")?.optString("reason").orEmpty()
            else -> choice?.optString("finish_reason").orEmpty()
        }
        if (finish.lowercase() in setOf("length", "max_tokens", "max_output_tokens", "model_length")) {
            throw IllegalStateException("提炼画面提示词时已耗尽输出预算（$model · $budget Token，包含思考）；未产出完整提示词，请检查输出设置后手动重试")
        }
        if (finish.lowercase() in setOf("content_filter", "refusal") ||
            (choice?.optJSONObject("message")?.opt("refusal") as? String)?.isNotBlank() == true) {
            throw IllegalStateException("提炼服务未提供画面提示词：本次请求被模型服务拒绝")
        }
        if (responsesApi && response.optString("status") in setOf("failed", "incomplete", "cancelled")) {
            throw IllegalStateException("画面提示词未完整生成（$model），请稍后重试")
        }
    }

    /**
     * 输入建议：短输出预算，思考强度取该模型家族支持的最低档。失败由调用方静默处理。
     * [model] 由设置指定（ApiProfile.suggestionModel）；为空白视为功能关闭，直接返回 null。
     * 与 completePlain 的差异：不走 applyReasoningPolicy（避免叠加 profile 的思考强度），
     * 而是显式写入 minimalEffort 档位。
     */
    suspend fun suggestNextMessage(profile: ApiProfile, model: String, history: List<ChatMessage>): String? {
        if (model.isBlank() || history.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            validateProfile(profile)
            val outputTokens = 128
            val responsesApi = profile.usesResponses(model)
            val anthropicApi = profile.usesAnthropicMessages(model)
            val body = if (anthropicApi) {
                val messages = JSONArray()
                history.forEach { message -> messages.put(JSONObject().put("role", message.role).put("content", message.content)) }
                messages.put(JSONObject().put("role", "user").put("content", InputSuggester.SUGGESTION_PLACEHOLDER))
                JSONObject().put("model", model).put("max_tokens", outputTokens)
                    .put("system", InputSuggester.SUGGESTION_INSTRUCTION)
                    .put("messages", messages)
            } else if (responsesApi) {
                val input = JSONArray()
                history.forEach { message ->
                    input.put(JSONObject().put("role", message.role).put("content", message.content))
                }
                input.put(JSONObject().put("role", "user").put("content", InputSuggester.SUGGESTION_PLACEHOLDER))
                JSONObject().put("model", model).put("instructions", InputSuggester.SUGGESTION_INSTRUCTION)
                    .put("input", input).put("max_output_tokens", outputTokens)
            } else {
                val messages = JSONArray()
                    .put(JSONObject().put("role", "system").put("content", InputSuggester.SUGGESTION_INSTRUCTION))
                history.forEach { message -> messages.put(JSONObject().put("role", message.role).put("content", message.content)) }
                messages.put(JSONObject().put("role", "user").put("content", InputSuggester.SUGGESTION_PLACEHOLDER))
                JSONObject().put("model", model).put("max_tokens", outputTokens).put("messages", messages)
            }
            ReasoningPolicy.write(body, model, ReasoningPolicy.minimalEffort(model), responsesApi, outputTokenLimit = outputTokens)
            val path = when {
                anthropicApi -> profile.messagesPath
                responsesApi -> profile.responsesPath
                else -> profile.chatPath
            }
            val request = requestBuilder(profile, resolveUrl(profile.baseUrl, path), anthropicApi)
                .postModelRequest(body.toString().toRequestBody(jsonMedia)).build()
            val raw = executeTextCall(client.apiCall(profile, request))
            val root = runCatching { JSONObject(raw) }.getOrElse { throw IllegalStateException("输入建议接口返回的不是有效 JSON") }
            // Never offer a sentence that the provider explicitly stopped partway through.
            val finish = when {
                anthropicApi -> root.optString("stop_reason")
                responsesApi -> root.optString("status")
                else -> root.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason").orEmpty()
            }
            val complete = when {
                anthropicApi -> finish in setOf("", "end_turn", "stop_sequence")
                responsesApi -> finish in setOf("", "completed") && root.optJSONObject("incomplete_details") == null
                else -> finish in setOf("", "stop")
            }
            if (!complete) return@withContext null
            when {
                anthropicApi -> AnthropicMessages.parseContent(root).first
                responsesApi -> parseResponsesText(root)
                else -> parseMessageContent(root)
            }
        }
    }

    private data class DelegatedSearchBatchResult(
        val byCallId: Map<String, DelegatedSearchResult>,
        val updatedCallCount: Int
    )

    private suspend fun executeDelegatedSearchBatch(
        calls: List<PendingToolCall>,
        searchBackend: SearchBackendConfig?,
        delegatedSearchCache: MutableMap<String, DelegatedSearchResult>,
        initialSearchCallCount: Int,
        recordActivity: suspend (ChatToolActivity) -> Unit
    ): DelegatedSearchBatchResult {
        val searchCalls = calls.filter { it.name == DELEGATED_WEB_SEARCH_TOOL }
        if (searchCalls.isEmpty()) return DelegatedSearchBatchResult(emptyMap(), initialSearchCallCount)
        val backend = searchBackend ?: throw IllegalStateException("联网搜索后端尚未配置")
        var callCount = initialSearchCallCount
        val results = linkedMapOf<String, DelegatedSearchResult>()
        data class PendingExecution(
            val call: PendingToolCall,
            val queries: List<String>,
            val primaryQuery: String,
            val source: String,
            val cacheKey: String
        )
        val toExecute = mutableListOf<PendingExecution>()

        for (call in searchCalls) {
            val args = runCatching { JSONObject(call.arguments) }.getOrElse { JSONObject() }
            val queries = extractSearchQueries(args)
            val primaryQuery = queries.joinToString(" | ")
            val source = args.optString("source").ifBlank { "web" }.lowercase()
            val cacheKey = source + "\n" + queries.joinToString("\n") { it.lowercase().replace(Regex("\\s+"), " ") }
            val cached = delegatedSearchCache[cacheKey]
            when {
                queries.isEmpty() -> {
                    results[call.callId] = DelegatedSearchResult(
                        JSONObject().put("ok", false).put("error", "search_query_empty").toString(),
                        emptyList(),
                        ChatToolActivity(call.callId, call.name, "搜索查询为空", TOOL_STATUS_FAILED)
                    )
                }
                cached != null -> {
                    results[call.callId] = cached.copy(
                        output = delegatedSearchToolOutput(
                            primaryQuery,
                            source,
                            backend.model,
                            JSONObject(cached.output).optString("research"),
                            cached.citations,
                            reused = true
                        ),
                        activity = ChatToolActivity(call.callId, call.name, "已复用搜索结果：${queries.first().take(18)}", TOOL_STATUS_COMPLETED)
                    )
                }
                callCount >= MAX_DELEGATED_SEARCH_CALLS -> {
                    results[call.callId] = DelegatedSearchResult(
                        JSONObject().put("ok", false).put("error", "search_call_limit_reached").put("limit", MAX_DELEGATED_SEARCH_CALLS).toString(),
                        emptyList(),
                        ChatToolActivity(call.callId, call.name, "联网搜索已达到本轮上限", TOOL_STATUS_FAILED)
                    )
                }
                else -> {
                    callCount += 1
                    val queryPreview = if (queries.size == 1) queries.first().take(22) else "${queries.first().take(14)} 等 ${queries.size} 项"
                    val runningLabel = if (backend.directSearch || backend.model.isGeminiModel() || backend.model.isDeepSeekModel()) {
                        "正在搜索：$queryPreview"
                    } else {
                        "正在通过 ${backend.model} 搜索：$queryPreview"
                    }
                    recordActivity(ChatToolActivity(call.callId, call.name, runningLabel, TOOL_STATUS_RUNNING))
                    toExecute += PendingExecution(call, queries, primaryQuery, source, cacheKey)
                }
            }
        }

        if (toExecute.isNotEmpty()) {
            val executed = coroutineScope {
                toExecute.map { pending ->
                    async {
                        pending to executeDelegatedSearch(
                            backend = backend,
                            callId = pending.call.callId,
                            queries = pending.queries,
                            source = pending.source
                        )
                    }
                }.awaitAll()
            }
            for ((pending, search) in executed) {
                if (runCatching { JSONObject(search.output).optBoolean("ok") }.getOrDefault(false)) {
                    delegatedSearchCache[pending.cacheKey] = search
                }
                results[pending.call.callId] = search
            }
        }

        return DelegatedSearchBatchResult(results, callCount)
    }

    private suspend fun executeDelegatedSearch(
        backend: SearchBackendConfig,
        callId: String,
        queries: List<String>,
        source: String
    ): DelegatedSearchResult = runCatching {
        validateProfile(backend.profile)
        require(backend.model.isNotBlank()) { "联网搜索模型不能为空" }
        val query = queries.joinToString(" | ").trim()
        val normalizedSource = when (source.lowercase()) {
            "x" -> {
                require(backend.allowXSearch) { "当前未启用 X Search" }
                "x"
            }
            else -> "web"
        }
        // High-speed direct search path: used when directSearch is enabled or when the model is Gemini / DeepSeek.
        if (normalizedSource == "web" && (backend.directSearch || backend.model.isGeminiModel() || backend.model.isDeepSeekModel())) {
            return@runCatching FastWebSearchClient.executeSearch(
                profile = backend.profile,
                model = backend.model,
                callId = callId,
                queries = queries,
                source = normalizedSource
            )
        }
        val toolType = if (normalizedSource == "x") "x_search" else "web_search"
        val input = """You are Aster's retrieval worker, not the final-answer assistant. Use the required server-side search tool to research the query below. Return concise factual research notes. Preserve important dates, names, versions, numbers, disagreements, and uncertainty. Prefer primary/official sources where available. Do not assume access to the user's full conversation.

SEARCH QUERY:
$query"""
        val anthropic = backend.profile.apiFormat == API_FORMAT_ANTHROPIC
        if ((anthropic || backend.model.isStepModel()) && normalizedSource == "x") {
            throw IllegalStateException("当前搜索后端不支持 X Search")
        }
        if (backend.model.isStepModel()) {
            val searchRequest = requestBuilder(backend.profile, resolveUrl(backend.profile.baseUrl, "/v1/search"))
                .postModelRequest(stepSearchRequest(query).toString().toRequestBody(jsonMedia))
                .build()
            val searchRaw = executeTextCall(client.apiCall(backend.profile, searchRequest))
            val searchRoot = runCatching { JSONObject(searchRaw) }.getOrElse { throw IllegalStateException("Step 搜索返回的不是有效 JSON") }
            val (evidence, sources) = parseStepSearch(searchRoot)
            require(sources.isNotEmpty()) { "Step 搜索没有返回结果" }
            return@runCatching DelegatedSearchResult(
                output = delegatedSearchToolOutput(query, normalizedSource, backend.model, evidence, sources),
                citations = sources,
                activity = ChatToolActivity(callId, DELEGATED_WEB_SEARCH_TOOL,
                    "已通过 ${backend.model} 搜索 · ${sources.size} 个来源", TOOL_STATUS_COMPLETED)
            )
        }
        val body = if (anthropic) {
            anthropicWebSearchRequest(backend.model, input)
        } else {
            JSONObject()
                .put("model", backend.model)
                .put("input", input)
                .put("tools", JSONArray().put(JSONObject().put("type", toolType)))
                .apply {
                    if (normalizedSource == "web") put("include", JSONArray().put("web_search_call.action.sources"))
                }
        }
        val path = if (anthropic) backend.profile.messagesPath else backend.profile.responsesPath
        val searchCall = requestBuilder(backend.profile, resolveUrl(backend.profile.baseUrl, path))
        if (anthropic && backend.profile.apiKey.isNotBlank()) {
            searchCall.header("x-api-key", backend.profile.apiKey.trim())
            searchCall.header("anthropic-version", "2023-06-01")
        }
        val request = searchCall.postModelRequest(body.toString().toRequestBody(jsonMedia)).build()
        val raw = executeTextCall(client.apiCall(backend.profile, request))
        val root = runCatching { JSONObject(raw) }.getOrElse { throw IllegalStateException("联网搜索后端返回的不是有效 JSON") }
        val research: String
        val sources: List<ChatCitation>
        if (anthropic) {
            require(anthropicSearchPerformed(root)) { "联网搜索后端返回了响应，但未实际执行 Web Search" }
            val parsed = parseAnthropicSearch(root)
            research = parsed.first
            sources = parsed.second
        } else {
            require(responseUsedDelegatedSearch(root, normalizedSource)) {
                "联网搜索后端返回了响应，但未实际执行 ${if (normalizedSource == "x") "X Search" else "Web Search"}"
            }
            research = parseResponsesText(root)
            sources = parseServerSideSearchSources(root)
        }
        DelegatedSearchResult(
            output = delegatedSearchToolOutput(query, normalizedSource, backend.model, research, sources),
            citations = sources,
            activity = ChatToolActivity(callId, DELEGATED_WEB_SEARCH_TOOL,
                if (sources.isEmpty()) "已通过 ${backend.model} 完成搜索" else "已通过 ${backend.model} 搜索 · ${sources.size} 个来源",
                TOOL_STATUS_COMPLETED)
        )
    }.getOrElse { error ->
        if (error is CancellationException) throw error
        currentCoroutineContext().ensureActive()
        DelegatedSearchResult(
            output = JSONObject()
                .put("ok", false)
                .put("error", "search_backend_unavailable")
                .put("message", error.message ?: "联网搜索失败")
                .toString(),
            citations = emptyList(),
            activity = ChatToolActivity(callId, DELEGATED_WEB_SEARCH_TOOL, error.message ?: "联网搜索失败", TOOL_STATUS_FAILED)
        )
    }

    private fun chatCompletionContent(
        message: ChatMessage,
        explicitCacheBreakpoint: Boolean
    ): Any {
        if (message.attachments.isEmpty() && !explicitCacheBreakpoint) return message.content
        val content = JSONArray()
        if (message.content.isNotBlank() || message.attachments.isEmpty()) {
            content.put(JSONObject()
                .put("type", "text")
                .put("text", message.content)
                .apply {
                    if (explicitCacheBreakpoint) {
                        put("prompt_cache_breakpoint", JSONObject().put("mode", "explicit"))
                    }
                })
        }
        message.attachments.forEach { attachment ->
            content.put(JSONObject()
                .put("type", "image_url")
                .put("image_url", JSONObject().put("url", attachmentDataUrl(attachment))))
        }
        return content
    }

    private fun responsesMessageContent(message: ChatMessage): Any {
        if (message.attachments.isEmpty()) return message.content
        val content = JSONArray()
        if (message.content.isNotBlank()) {
            content.put(JSONObject().put("type", "input_text").put("text", message.content))
        }
        message.attachments.forEach { attachment ->
            content.put(JSONObject()
                .put("type", "input_image")
                .put("image_url", attachmentDataUrl(attachment)))
        }
        return content
    }

    private fun attachmentDataUrl(attachment: ChatImageAttachment): String {
        val bytes = attachment.bytes ?: throw IllegalStateException("无法读取对话图片：${attachment.name}")
        val mime = attachment.mimeType.ifBlank { "image/jpeg" }
        return "data:$mime;base64,${Base64.getEncoder().encodeToString(bytes)}"
    }

    private fun applyGptOptimizations(
        body: JSONObject,
        profile: ApiProfile,
        model: String,
        cacheKey: String,
        responsesApi: Boolean,
        explicitCache: Boolean
    ) {
        if (!profile.promptCacheEnabled) return
        PromptCache.apply(body, enabled = true, model = model, cacheKey = cacheKey, responsesApi = responsesApi)
        if (explicitCache && !responsesApi && model.isGpt56Family()) {
            body.put("prompt_cache_options", JSONObject().put("mode", "explicit").put("ttl", "30m"))
        }
    }

    /**
     * 思考强度按模型家族写入：GPT/Grok 用 effort，Claude 用 thinking.budget_tokens，
     * GLM/Kimi/DeepSeek 用 thinking 开关加各自 effort。放在上下文上限与生成预设都写好之后调用，
     * Claude 的思考预算必须严格小于最终生效的 max_tokens。
     */
    private fun applyReasoningPolicy(
        body: JSONObject,
        profile: ApiProfile,
        model: String,
        responsesApi: Boolean
    ) {
        ReasoningPolicy.write(
            body = body,
            model = model,
            effort = profile.reasoningEffort,
            responsesApi = responsesApi,
            outputTokenLimit = body.optInt(if (responsesApi) "max_output_tokens" else "max_tokens", 0)
                .takeIf { body.has(if (responsesApi) "max_output_tokens" else "max_tokens") && it > 0 }
                ?: profile.contextLimits(model)?.outputTokens
                ?: 0
        )
    }

    /** Apply the portable part of a Tavern generation preset without overriding Aster's context safety cap. */
    private fun applyGenerationOptions(
        body: JSONObject,
        source: ChatGenerationOptions,
        responsesApi: Boolean,
        model: String
    ) {
        val options = source.normalized()
        // GPT reasoning models reject sampling controls on several Responses-compatible gateways.
        if (!responsesApi || !model.isGpt56Family()) {
            options.temperature?.let { body.put("temperature", it) }
            options.topP?.let { body.put("top_p", it) }
        }
        if (!responsesApi) {
            // xAI 的推理模型直接拒绝 presence_penalty / frequency_penalty / stop，带回就会 400。
            if (!ReasoningPolicy.forbidsSamplingControls(model)) {
                options.frequencyPenalty?.let { body.put("frequency_penalty", it) }
                options.presencePenalty?.let { body.put("presence_penalty", it) }
                options.seed?.let { body.put("seed", it) }
            }
        }
        options.maxOutputTokens?.let { requested ->
            val key = if (responsesApi) "max_output_tokens" else "max_tokens"
            val contextMaximum = body.optInt(key, 0).takeIf { body.has(key) && it > 0 }
            body.put(key, contextMaximum?.let { minOf(it, requested) } ?: requested)
        }
    }

    private fun Throwable.isNativeSkillCompatibilityFailure(): Boolean {
        val value = generateSequence(this) { it.cause }.joinToString(" ") { it.message.orEmpty() }.lowercase()
        if (!(value.contains("skill") || value.contains("shell") || value.contains("container"))) return false
        return listOf(
            "unsupported", "not supported", "does not support", "unknown tool",
            "invalid tool", "not available", "not allowed", "unrecognized",
            "unsupported parameter", "invalid_request_error"
        ).any(value::contains)
    }

    private class TunnelEmptyResponseException(message: String) : IllegalStateException(message)

    /** Extracts streamed or non-streamed tool arguments from `tool_calls` (string or JSONObject) or legacy `function_call`. */
    private fun extractTunnelArgumentChunk(node: JSONObject): String {
        val sb = StringBuilder()
        val toolCalls = node.optJSONArray("tool_calls")
        if (toolCalls != null && toolCalls.length() > 0) {
            for (idx in 0 until toolCalls.length()) {
                val fn = toolCalls.optJSONObject(idx)?.optJSONObject("function") ?: continue
                when (val args = fn.opt("arguments")) {
                    is String -> if (args.isNotEmpty()) sb.append(args)
                    is JSONObject -> sb.append(args.toString())
                }
            }
        }
        if (sb.isEmpty()) {
            val legacyFn = node.optJSONObject("function_call")
            if (legacyFn != null) {
                when (val args = legacyFn.opt("arguments")) {
                    is String -> if (args.isNotEmpty()) sb.append(args)
                    is JSONObject -> sb.append(args.toString())
                }
            }
        }
        return sb.toString()
    }

    /** Optional-field 400/422 errors that can succeed on retry by stripping non-standard fields while staying in the tunnel. */
    private fun Throwable.isTunnelOptionalFieldCompatError(): Boolean {
        if (this !is ApiHttpException || statusCode !in listOf(400, 422)) return false
        val value = generateSequence(this as Throwable) { it.cause }.joinToString(" ") { it.message.orEmpty() }.lowercase()
        // If tools/tool_choice themselves are rejected, fall back directly to standard direct injection.
        if (listOf("tool_choice", "tools are not supported", "does not support tools", "function calling is not supported").any(value::contains)) {
            return false
        }
        return listOf(
            "show_thoughts", "include_reasoning", "stream_options", "temperature",
            "reasoning_effort", "unknown field", "unrecognized", "extra_forbidden",
            "too long", "maximum length"
        ).any(value::contains)
    }

    private fun Throwable.isTransientTunnelFailure(): Boolean = when (this) {
        is ApiHttpException -> statusCode in setOf(429, 500, 502, 503, 504, 529)
        is IOException -> true
        else -> false
    }

    private fun Throwable.isTunnelCompatibilityError(): Boolean {
        if (this !is ApiHttpException || statusCode !in listOf(400, 422)) return false
        val value = generateSequence(this as Throwable) { it.cause }.joinToString(" ") { it.message.orEmpty() }.lowercase()
        return listOf(
            "tool_choice", "tools", "show_thoughts", "include_reasoning",
            "stream_options", "temperature", "unknown field", "unrecognized",
            "not supported", "unsupported", "invalid_request_error", "function",
            "too long", "maximum length", "string_too_long", "max_length",
            "character limit", "exceeds"
        ).any(value::contains)
    }

    private fun Throwable.isTunnelFallbackEligible(): Boolean =
        this is TunnelEmptyResponseException || isTunnelCompatibilityError()

    /** Appends an Anthropic message while merging consecutive same-role turns so Messages API never 400s. */
    private fun appendAnthropicRoleMerged(messages: JSONArray, role: String, content: Any) {
        val normalizedRole = if (role == "assistant") "assistant" else "user"
        if (messages.length() == 0) {
            if (normalizedRole == "assistant") {
                messages.put(JSONObject().put("role", "user").put("content", "..."))
            }
            messages.put(JSONObject().put("role", normalizedRole).put("content", content))
            return
        }
        val last = messages.optJSONObject(messages.length() - 1)
        if (last == null || last.optString("role") != normalizedRole) {
            messages.put(JSONObject().put("role", normalizedRole).put("content", content))
            return
        }
        val existing = last.opt("content")
        if (existing is String && content is String) {
            last.put("content", listOf(existing, content).filter(String::isNotBlank).joinToString("\n\n"))
            return
        }
        val merged = JSONArray()
        fun appendParts(value: Any?) {
            when (value) {
                is JSONArray -> for (i in 0 until value.length()) merged.put(value.get(i))
                is String -> if (value.isNotBlank()) merged.put(JSONObject().put("type", "text").put("text", value))
            }
        }
        appendParts(existing)
        appendParts(content)
        last.put("content", merged)
    }

    private fun Throwable.isCacheCompatibilityError(): Boolean {
        if (this !is ApiHttpException || statusCode !in listOf(400, 422)) return false
        val value = generateSequence<Throwable>(this) { it.cause }.joinToString(" ") { it.message.orEmpty() }.lowercase()
        return value.contains("prompt_cache") || value.contains("cache breakpoint") ||
            value.contains("cache_control")
    }

    /** 缓存兼容性重试时剥掉消息数组里已写入的所有 cache_control 断点。 */
    private fun stripCacheControl(messages: JSONArray) {
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index) ?: continue
            when (val content = message.opt("content")) {
                is JSONObject -> content.remove("cache_control")
                is JSONArray -> for (block in 0 until content.length()) {
                    content.optJSONObject(block)?.remove("cache_control")
                }
            }
        }
    }

    private fun Throwable.isRetryableStreamFailure(): Boolean {
        val causes = generateSequence(this) { it.cause }.toList()
        if (causes.any { it is CancellationException || it is SSLException }) return false
        if (causes.none { it is IOException }) return false
        if (causes.any { it is EOFException || it is ProtocolException || it is SocketTimeoutException }) return true
        val value = causes.joinToString(" ") { it.message.orEmpty() }.lowercase()
        return value.contains("stream was reset") || value.contains("unexpected end of stream") ||
            value.contains("connection reset") || value.contains("connection closed") ||
            value.contains("socket closed") || value.contains("connection shutdown") ||
            value.contains("broken pipe") || value.contains("refused_stream") ||
            value.contains("protocol_error") || value.contains("ended before completion") ||
            value.contains("premature eof") || value.contains("software caused connection abort") ||
            value.contains("timed out") || value.contains("timeout")
    }

    suspend fun generateImage(
        profile: ApiProfile,
        model: String,
        prompt: String,
        size: String,
        references: List<ReferenceImageInput> = emptyList(),
        requestKey: String = ""
    ): List<String> = withContext(Dispatchers.IO) {
        validateProfile(profile)
        require(model.isNotBlank()) { "Model is required" }
        if (profile.resolvedImageApiMode(model) == IMAGE_API_MODE_GEMINI) {
            return@withContext generateGeminiImage(profile, model, prompt, size, references, requestKey)
        }
        val responseText = if (references.isEmpty()) {
            val body = JSONObject().put("model", model).put("prompt", prompt).put("n", 1).put("size", size)
            val request = requestBuilder(profile, resolveUrl(profile.baseUrl, profile.imagePath))
                .applyIdempotencyKey(requestKey)
                .postModelRequest(body.toString().toRequestBody(jsonMedia))
                .build()
            executeTextCall(imageClient.apiCall(profile, request))
        } else {
            val multipart = buildImageEditMultipart(model, prompt, size, references)
            val request = requestBuilder(profile, resolveUrl(profile.baseUrl, profile.imageEditPath))
                .applyIdempotencyKey(requestKey)
                .postModelRequest(multipart)
                .build()
            executeTextCall(imageClient.apiCall(profile, request))
        }
        val data = JSONObject(responseText).optJSONArray("data") ?: throw IllegalStateException("API 返回中没有 data 数组")
        buildList {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val url = item.optString("url")
                val b64 = item.optString("b64_json")
                when { url.isNotBlank() -> add(url); b64.isNotBlank() -> add("data:image/png;base64,$b64") }
            }
        }.ifEmpty { throw IllegalStateException("API 没有返回图片地址或图片数据") }
    }

    private suspend fun generateGeminiImage(
        profile: ApiProfile,
        model: String,
        prompt: String,
        size: String,
        references: List<ReferenceImageInput>,
        requestKey: String
    ): List<String> {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt)).apply {
            references.forEach { reference ->
                val dataUrl = "data:${reference.mimeType.ifBlank { "image/png" }};base64,${Base64.getEncoder().encodeToString(reference.bytes)}"
                put(JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", dataUrl).put("detail", "high")))
            }
        }
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject()
                .put("role", "user")
                .put("content", if (references.isEmpty()) prompt else content)))
            .put("modalities", JSONArray().put("text").put("image"))
            .put("stream", true)
            .put("size", size)
        val request = requestBuilder(profile, resolveUrl(profile.baseUrl, profile.chatPath))
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .header("Accept-Encoding", "identity")
            .header("Connection", "close")
            .applyIdempotencyKey(requestKey)
            .postModelRequest(body.toString().toRequestBody(jsonMedia))
            .build()
        return executeGeminiImageCall(imageClient.apiCall(profile, request))
    }

    private suspend fun executeGeminiImageCall(call: Call): List<String> {
        return call.withCancellableResponse { response ->
            if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
            val body = response.body ?: throw IllegalStateException("Gemini 图片接口返回了空响应")
            if (response.header("Content-Type").orEmpty().contains("text/event-stream", ignoreCase = true)) {
                val collector = GeminiImageResponseCollector()
                readSsePayloads(body.source(), onPayload = collector::accept)
                collector.result()
            } else {
                parseGeminiImageResponse(JSONObject(body.string()))
            }
        }
    }

    suspend fun analyzeMangaTranslation(
        profile: ApiProfile,
        model: String,
        target: MangaTranslationTarget,
        pages: List<ReferenceImageInput>,
        requestKey: String
    ): MangaTranslationAnalysis = withContext(Dispatchers.IO) {
        validateProfile(profile)
        require(model.isNotBlank()) { "辅助模型不能为空" }
        require(pages.isNotEmpty()) { "漫画分析至少需要一张图片" }
        val analysisPrompt = MangaTranslationAnalysisPrompt.build(target, pages.size)
        val pageData = pages.map { page ->
            "data:${page.mimeType.ifBlank { "image/png" }};base64,${Base64.getEncoder().encodeToString(page.bytes)}"
        }
        val body = if (profile.usesResponses(model)) {
            JSONObject()
                .put("model", model)
                .put("stream", true)
                .put("instructions", analysisPrompt)
                .put("input", JSONArray().put(JSONObject()
                    .put("role", "user")
                    .put("content", JSONArray().apply {
                        put(JSONObject().put("type", "input_text").put("text", "以下图片按上传顺序编号为第 1 页到第 ${pages.size} 页。请严格按要求返回逐页 JSON。"))
                        pageData.forEach { data ->
                            put(JSONObject().put("type", "input_image").put("image_url", data).put("detail", "high"))
                        }
                    })))
        } else {
            JSONObject()
                .put("model", model)
                .put("stream", true)
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", analysisPrompt))
                    .put(JSONObject().put("role", "user").put("content", JSONArray().apply {
                        put(JSONObject().put("type", "text").put("text", "以下图片按上传顺序编号为第 1 页到第 ${pages.size} 页。请严格按要求返回逐页 JSON。"))
                        pageData.forEach { data ->
                            put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", data).put("detail", "high")))
                        }
                    })))
        }
        val path = if (profile.usesResponses(model)) profile.responsesPath else profile.chatPath
        val request = requestBuilder(profile, resolveUrl(profile.baseUrl, path))
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .header("Accept-Encoding", "identity")
            .header("Connection", "close")
            .applyIdempotencyKey(requestKey)
            .postModelRequest(body.toString().toRequestBody(jsonMedia))
            .build()
        val text = executeMangaAnalysisCall(
            call = mangaAnalysisClient.apiCall(profile, request),
            responsesApi = profile.usesResponses(model)
        )
        parseMangaTranslationAnalysis(text, pages.size)
    }

    private suspend fun executeMangaAnalysisCall(call: Call, responsesApi: Boolean): String {
        return call.withCancellableResponse { response ->
            if (!response.isSuccessful) ensureSuccess(response, response.body?.string().orEmpty())
            val body = response.body ?: throw IllegalStateException("漫画辅助模型返回了空响应")
            if (response.header("Content-Type").orEmpty().contains("text/event-stream", ignoreCase = true)) {
                val collector = MangaAnalysisStreamCollector(responsesApi)
                readSsePayloads(body.source(), onPayload = collector::accept)
                collector.requireResult()
            } else {
                val text = body.string()
                val root = runCatching { JSONObject(text) }
                    .getOrElse { throw IllegalStateException("辅助模型返回的不是有效 JSON 响应") }
                if (responsesApi) parseResponsesText(root) else parseMessageContent(root)
            }
        }
    }

    private suspend fun executeTextCall(call: Call): String {
        return call.withCancellableResponse { response ->
            val text = response.body?.string().orEmpty()
            ensureSuccess(response, text)
            if (text.isBlank()) throw IllegalStateException("服务器返回了空响应")
            text
        }
    }

    private fun elapsedMs(started: Long): Long = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)

    private fun ensureSuccess(response: Response, text: String) {
        if (response.isSuccessful) return
        val apiMessage = runCatching {
            val root = JSONObject(text)
            root.optJSONObject("error")?.optString("message") ?: root.optString("message")
        }.getOrNull()?.takeIf { it.isNotBlank() }
        val hint = when (response.code) {
            401, 403 -> "认证失败，请检查此 API 配置的 Key 或请求头"
            404 -> "接口不存在，请检查此 API 配置的 URL 和路径"
            408, 504, 524 -> "供应商网关主动结束了长请求"
            429 -> "请求过于频繁或额度不足"
            in 500..599 -> "服务端暂时不可用"
            else -> "请求失败"
        }
        val requestId = (response.header("x-request-id") ?: response.header("request-id"))
            ?.takeIf { it.isNotBlank() }?.take(160)
        throw ApiHttpException(response.code,
            "$hint（HTTP ${response.code}）${apiMessage?.let { "：$it" }.orEmpty()}" +
                requestId?.let { " [request-id: $it]" }.orEmpty())
    }

    private fun ensureNoProviderError(root: JSONObject) {
        val error = root.optJSONObject("error") ?: return
        throw IllegalStateException(error.optString("message").ifBlank { "模型服务返回错误" })
    }

    private class ApiHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

    private fun validateProfile(profile: ApiProfile) {
        require(profile.baseUrl.startsWith("http://") || profile.baseUrl.startsWith("https://")) { "Base URL 必须以 http:// 或 https:// 开头" }
    }

    private fun resolveUrl(baseUrl: String, path: String): String {
        require(path.isNotBlank()) { "接口路径不能为空" }
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        val base = baseUrl.trim().trimEnd('/')
        val relative = path.trim().trimStart('/')
        return if (base.endsWith("/v1", ignoreCase = true) && relative.startsWith("v1/", ignoreCase = true)) {
            "$base/${relative.substring(3)}"
        } else {
            "$base/$relative"
        }
    }

    private fun requestBuilder(profile: ApiProfile, url: String, anthropic: Boolean = false): Request.Builder {
        val builder = Request.Builder().url(url).header("Accept", "application/json")
        if (profile.apiKey.isNotBlank()) {
            if (anthropic) {
                builder.header("x-api-key", profile.apiKey.trim())
                builder.header(AnthropicMessages.VERSION_HEADER, AnthropicMessages.VERSION)
            } else {
                builder.header("Authorization", "Bearer ${profile.apiKey.trim()}")
            }
        }
        profile.extraHeaders.lineSequence().forEach { line ->
            val index = line.indexOf(':')
            if (index > 0) {
                val name = line.substring(0, index).trim(); val value = line.substring(index + 1).trim()
                if (name.isNotBlank() && value.isNotBlank()) builder.header(name, value)
            }
        }
        return builder
    }

    private fun Request.Builder.applyIdempotencyKey(requestKey: String): Request.Builder = apply {
        requestKey.trim().takeIf { it.isNotBlank() }?.let { key ->
            header("Idempotency-Key", key.take(128))
        }
    }

    private class ResumeDeltaDeduplicator(
        existing: String,
        private val emitNovel: suspend (String) -> Unit
    ) {
        private val existingTail = existing.takeLast(RESUME_OVERLAP_WINDOW_CHARS)
        private val pending = StringBuilder()
        private var resolved = false
        var novelChars: Int = 0
            private set

        suspend fun accept(delta: String) {
            if (delta.isEmpty()) return
            if (resolved) {
                novelChars += delta.length
                emitNovel(delta)
                return
            }
            pending.append(delta)
            if (pending.length < RESUME_MIN_PROBE_CHARS) return
            val overlap = longestSuffixPrefix(existingTail, pending)
            if (overlap < pending.length || pending.length >= RESUME_MAX_PROBE_CHARS) {
                resolve(overlap)
            }
        }

        suspend fun flush() {
            if (!resolved) resolve(longestSuffixPrefix(existingTail, pending))
        }

        private suspend fun resolve(overlap: Int) {
            if (resolved) return
            val novel = pending.substring(overlap.coerceIn(0, pending.length))
            pending.clear()
            resolved = true
            if (novel.isNotEmpty()) {
                novelChars += novel.length
                emitNovel(novel)
            }
        }

        private fun longestSuffixPrefix(existing: String, candidate: CharSequence): Int {
            val maxLength = minOf(existing.length, candidate.length)
            for (length in maxLength downTo 1) {
                var matches = true
                for (index in 0 until length) {
                    if (existing[existing.length - length + index] != candidate[index]) {
                        matches = false
                        break
                    }
                }
                if (matches) return length
            }
            return 0
        }
    }

    private companion object {
        const val MAX_MID_STREAM_RECOVERY_ATTEMPTS = 1
        const val MID_STREAM_RECOVERY_DELAY_MS = 900L
        const val RESUME_MIN_PROBE_CHARS = 96
        const val TUNNEL_REFUSAL_LOOKAHEAD_CHARS = 120
        const val TUNNEL_TRANSIENT_RETRY_DELAY_MS = 600L
        const val MAX_RAW_TUNNEL_ARGS_BUFFER = 262_144
        val TUNNEL_LEADING_NOISE_REGEX = Regex(
            "^(?:\\s|<interleaving>|\\{[^{}\\n]{0,80}\\})+(?=<think(?:ing)?>)",
            RegexOption.IGNORE_CASE
        )
        val TUNNEL_THINK_OPEN_REGEX = Regex("""<think(?:ing)?>""", RegexOption.IGNORE_CASE)
        val TUNNEL_THINK_PARTIAL_OPEN_REGEX = Regex(
            """<(?:t(?:h(?:i(?:n(?:k(?:i(?:n(?:g)?)?)?)?)?)?)?|i(?:n(?:t(?:e(?:r(?:l(?:e(?:a(?:v(?:i(?:n(?:g)?)?)?)?)?)?)?)?)?)?)?)?$""",
            RegexOption.IGNORE_CASE
        )
        val TUNNEL_THINK_CLOSE_REGEX = Regex("""</think(?:ing)?>""", RegexOption.IGNORE_CASE)
        val TUNNEL_TRAILING_NOISE_REGEX = Regex("""^(?:\s*</interleaving>|\s*\*\*\*)+""", RegexOption.IGNORE_CASE)
        val TUNNEL_THINK_PARTIAL_CLOSE_REGEX = Regex(
            """<(?:\s*/(?:t(?:h(?:i(?:n(?:k(?:i(?:n(?:g)?)?)?)?)?)?)?)?)?$""",
            RegexOption.IGNORE_CASE
        )
        const val RESUME_MAX_PROBE_CHARS = 1_200
        const val RESUME_OVERLAP_WINDOW_CHARS = 2_400
        const val STREAM_RESUME_INSTRUCTION = "[ADCHAT_STREAM_RESUME]\n\u4e0a\u4e00\u6b21\u6d41\u5f0f\u4f20\u8f93\u5728\u6b64\u5904\u4e2d\u65ad\u3002\u8bf7\u53ea\u4ece\u5df2\u8f93\u51fa\u5185\u5bb9\u7684\u6700\u540e\u4e00\u4e2a\u8bed\u4e49\u4f4d\u7f6e\u7ee7\u7eed\uff0c\u4e0d\u5f97\u91cd\u590d\u4efb\u4f55\u5df2\u8f93\u51fa\u6587\u672c\uff0c\u4e0d\u8981\u89e3\u91ca\u4e2d\u65ad\u539f\u56e0\u3002"
    }
}

internal fun buildImageEditMultipart(
    model: String,
    prompt: String,
    size: String,
    references: List<ReferenceImageInput>
): MultipartBody {
    require(references.isNotEmpty()) { "At least one reference image is required" }
    val imageField = if (references.size == 1) "image" else "image[]"
    return MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("model", model)
        .addFormDataPart("prompt", prompt)
        .addFormDataPart("size", size)
        .addFormDataPart("n", "1")
        .apply {
            references.forEach { reference ->
                val mediaType = runCatching { reference.mimeType.toMediaType() }
                    .getOrElse { "image/png".toMediaType() }
                addFormDataPart(
                    imageField,
                    reference.fileName,
                    reference.bytes.toRequestBody(mediaType)
                )
            }
        }
        .build()
}

private fun String.isGpt56Family(): Boolean {
    val value = lowercase()
    return value.contains("gpt-5.6") || value.contains("gpt-5_6")
}

private val sharedDefaultApiClient: OkHttpClient by lazy {
    SharedHttp.baseClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}

/** Retain safe connect-route fallback; each model POST supplies a one-shot request body. */
internal fun defaultApiClient(): OkHttpClient = sharedDefaultApiClient
