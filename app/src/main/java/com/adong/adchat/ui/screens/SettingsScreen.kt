package com.adong.adchat.ui.screens

import com.adong.adchat.BuildConfig
import com.adong.adchat.update.LocalUpdater
import com.adong.adchat.island.IslandPermissions
import com.adong.adchat.island.IslandStatus
import com.adong.adchat.island.islandStatus
import com.adong.adchat.island.IslandService
import com.adong.adchat.island.IslandTouchService

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.API_FORMAT_ANTHROPIC
import com.adong.adchat.data.API_FORMAT_OPENAI
import com.adong.adchat.data.ApiModel
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.trustOrigin
import com.adong.adchat.data.BILLING_CURRENCY_CNY
import com.adong.adchat.data.BILLING_CURRENCY_OFF
import com.adong.adchat.data.BILLING_CURRENCY_USD
import com.adong.adchat.data.CUSTOM_BILLING_ROWS_MAX
import com.adong.adchat.data.CustomBillingRow
import com.adong.adchat.data.CustomBillingTable
import com.adong.adchat.data.ModelCatalogCopy
import com.adong.adchat.data.DocumentImport
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.data.THEME_FAMILY_PAPER
import com.adong.adchat.data.THEME_MODE_ASTER
import com.adong.adchat.data.THEME_MODE_DARK
import com.adong.adchat.data.THEME_MODE_SYSTEM
import com.adong.adchat.data.IMAGE_API_MODE_AUTO
import com.adong.adchat.data.IMAGE_API_MODE_GEMINI
import com.adong.adchat.data.IMAGE_API_MODE_OPENAI
import com.adong.adchat.data.hasValidBaseUrl
import com.adong.adchat.data.invalidExtraHeaderLines
import com.adong.adchat.data.usesAnthropicMessages
import com.adong.adchat.data.usesResponses
import com.adong.adchat.data.resolveConversationRoute
import com.adong.adchat.data.normalized
import com.adong.adchat.data.isDedicatedChatSearchModel
import com.adong.adchat.data.isDeepSeekModel
import com.adong.adchat.data.isGeminiModel
import com.adong.adchat.data.isStepModel
import com.adong.adchat.data.OfficialModelPrices
import com.adong.adchat.data.ModelUsageTotal
import com.adong.adchat.data.UsagePeriod
import com.adong.adchat.data.UsageReport
import com.adong.adchat.data.usageReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.adong.adchat.ui.ConnectionPhase
import com.adong.adchat.ui.ConnectionUiState
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.clawd.ClawdMode
import com.adong.adchat.ui.clawd.ClawdModeStore
import com.adong.adchat.ui.clawd.ClawdGreetingLook
import com.adong.adchat.ui.clawd.ClawdGreetingLookStore
import com.adong.adchat.ui.clawd.rememberClawdMode
import com.adong.adchat.ui.components.AdActionOption
import com.adong.adchat.ui.components.AdActionSheet
import com.adong.adchat.ui.components.AdConfirmDialog
import com.adong.adchat.ui.components.UserNamePromptDialog
import com.adong.adchat.ui.components.UserNamePromptMode
import com.adong.adchat.ui.components.AdModalDialog
import com.adong.adchat.ui.components.AdToggleCard
import com.adong.adchat.ui.components.AdChoiceOption
import com.adong.adchat.ui.components.AdSelectionSheet
import com.adong.adchat.ui.components.RouteKind
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.components.pageFold
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import java.util.UUID
import kotlin.math.roundToInt

private val SETTINGS_QUERY_SPLIT_REGEX = Regex("\\s+")

/** Compares only user-editable fields so testing/syncing cachedModels or lastLatencyMs never triggers dirty state. */
internal fun hasEditableProfileChanges(draft: ApiProfile, initial: ApiProfile): Boolean =
    draft.copy(cachedModels = emptyList(), lastLatencyMs = null) !=
        initial.copy(cachedModels = emptyList(), lastLatencyMs = null)

internal fun isValidBillingRateInput(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return true
    val parsed = trimmed.toDoubleOrNull() ?: return false
    return parsed.isFinite() && parsed >= 0.0 && (parsed * Long.MAX_VALUE * 100).isFinite()
}

internal fun ApiProfile.needsChatSetup(): Boolean =
    chatModel.isBlank() || !hasValidBaseUrl() || missingCredential

/**
 * Android persists saved state outside the app. Keep API keys, request headers and endpoints
 * only in the activity's retained ViewModel. Reopening after process death uses the saved profile.
 */
internal class ProfileDrafts : androidx.lifecycle.ViewModel() {
    private val snapshots = linkedMapOf<String, ApiProfile>()

    fun store(profile: ApiProfile): String {
        val token = UUID.randomUUID().toString()
        snapshots[token] = profile
        while (snapshots.size > 16) snapshots.remove(snapshots.keys.first())
        return token
    }

    fun restore(token: String): ApiProfile? = snapshots[token]

    fun discard(id: String) {
        snapshots.entries.removeAll { it.value.id == id }
    }

    val profileSaver = Saver<ApiProfile, String>(
        save = { store(it) }, restore = { restore(it) }
    )
    val nullableSaver = Saver<ApiProfile?, String>(
        save = { it?.let(::store) }, restore = { restore(it) }
    )
}

@Composable
fun SettingsScreen(
    vm: MainViewModel,
    onOpenDrawer: () -> Unit,
    openIslandSettings: Boolean = false,
    onIslandSettingsConsumed: () -> Unit = {},
    openConnectionSetup: Boolean = false,
    onConnectionSetupConsumed: () -> Unit = {},
    onStoryConnectionSaved: ((ApiProfile) -> Unit)? = null,
    onConnectionReady: () -> Unit = {}
) {
    val drafts: ProfileDrafts = androidx.lifecycle.viewmodel.compose.viewModel()
    var editingProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingInitialSnapshot by rememberSaveable(stateSaver = drafts.nullableSaver) {
        mutableStateOf<ApiProfile?>(null)
    }
    var editingIsNew by rememberSaveable { mutableStateOf(false) }
    var editingIllustrationService by rememberSaveable { mutableStateOf(false) }
    val editing: ApiProfile? = remember(editingProfileId, editingInitialSnapshot, vm.profiles) {
        val id = editingProfileId ?: return@remember null
        editingInitialSnapshot?.takeIf { it.id == id } ?: vm.profiles.firstOrNull { it.id == id }
    }
    val homeState = rememberSaveableStateHolder()
    var onboarding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openConnectionSetup) {
        if (openConnectionSetup) {
            if (!openIslandSettings && vm.pendingIllustrationServiceEdit == null) {
                val profile = if (onStoryConnectionSaved != null) vm.defaultChatProfile
                    else vm.profiles.firstOrNull { it.id == vm.turnProfile.id } ?: vm.defaultChatProfile
                editingIsNew = false
                editingIllustrationService = false
                editingProfileId = profile.id
                editingInitialSnapshot = if (profile.id == "default" && profile.missingCredential &&
                    profile.chatModel == "gpt-4.1-mini" && profile.cachedModels.isEmpty()) {
                    profile.copy(chatModel = "")
                } else profile
                onboarding = true
            }
            onConnectionSetupConsumed()
        }
    }
    LaunchedEffect(vm.pendingIllustrationServiceEdit) {
        vm.pendingIllustrationServiceEdit?.let { profile ->
            onboarding = false
            editingIsNew = vm.profiles.none { it.id == profile.id }
            editingIllustrationService = true
            editingProfileId = profile.id
            editingInitialSnapshot = profile
            vm.consumeIllustrationServiceEditor()
        }
    }
    LaunchedEffect(openIslandSettings) {
        if (openIslandSettings) {
            onboarding = false
            editingProfileId = null
            editingInitialSnapshot = null
        }
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    AnimatedContent(
        targetState = editing,
        contentKey = { it?.id },
        modifier = Modifier.fillMaxSize().background(asterPageBackgroundColor()),
        transitionSpec = {
            if (motionEnabled) {
                val forward = targetState != null
                (fadeIn(AsterSpring.editorial()) + slideInHorizontally(AsterSpring.spatial()) { if (forward) it / 10 else -it / 14 }) togetherWith
                    (fadeOut(AsterSpring.editorial()) + slideOutHorizontally(AsterSpring.snappy()) { if (forward) -it / 14 else it / 10 })
            } else {
                fadeIn(snap()) togetherWith fadeOut(snap())
            }
        },
        label = "settings-editor"
    ) { profile ->
        if (profile != null) {
            ProfileEditor(
                drafts = drafts,
                initial = profile,
                isNew = editingIsNew,
                isActive = editing?.id == profile.id,
                models = vm.modelsFor(profile.id),
                state = vm.connectionFor(profile.id),
                searchBackendConfigured = vm.searchProfile.searchModel.isNotBlank(),
                keyNeedsReentry = profile.id in vm.profilesWithUndecryptableKeys,
                illustrationOnly = editingIllustrationService,
                onboarding = onboarding,
                storySetup = onboarding && onStoryConnectionSaved != null,
                onNewService = {
                    drafts.discard(profile.id)
                    vm.discardProfileDraft(profile.id)
                    val next = vm.createBlankProfile()
                    editingIsNew = true
                    editingProfileId = next.id
                    editingInitialSnapshot = next
                },
                onBack = {
                    if (onboarding) onConnectionReady()
                    onboarding = false
                    drafts.discard(profile.id)
                    vm.discardProfileDraft(profile.id)
                    editingProfileId = null
                    editingInitialSnapshot = null
                    editingIllustrationService = false
                },
                onTest = { draft, onUpdated -> vm.testProfile(draft, onUpdated) },
                onSave = save@{
                    if (!vm.saveProfile(it)) return@save
                    drafts.discard(profile.id)
                    if (editingIllustrationService) vm.selectChatIllustrationProfile(it.id)
                    if (onboarding) {
                        when {
                            onStoryConnectionSaved != null -> onStoryConnectionSaved(it)
                            vm.turn.profileId != null -> vm.selectTurnModel(it.id, it.chatModel)
                            else -> vm.selectChatModel(it.id, it.chatModel)
                        }
                        onboarding = false
                        onConnectionReady()
                    }
                    editingProfileId = null
                    editingInitialSnapshot = null
                    editingIllustrationService = false
                }
            )
        } else {
            homeState.SaveableStateProvider("settings-home") {
                SettingsHome(vm = vm, isActive = editing == null, onOpenDrawer = onOpenDrawer,
                    openIslandSettings = openIslandSettings, onIslandSettingsConsumed = onIslandSettingsConsumed,
                    onEdit = {
                        onboarding = false
                        editingIsNew = false
                        editingIllustrationService = false
                        editingProfileId = it.id
                        editingInitialSnapshot = it
                    },
                    onCreate = {
                        onboarding = false
                        editingIsNew = true
                        editingIllustrationService = false
                        editingProfileId = it.id
                        editingInitialSnapshot = it
                    })
            }
        }
    }
}

@Composable
private fun SettingsHome(
    vm: MainViewModel, isActive: Boolean, onOpenDrawer: () -> Unit,
    openIslandSettings: Boolean, onIslandSettingsConsumed: () -> Unit,
    onEdit: (ApiProfile) -> Unit, onCreate: (ApiProfile) -> Unit
) {
    val backup: BackupModel = androidx.lifecycle.viewmodel.compose.viewModel()
    if (isActive && backup.step != null) BackupCenter(backup, vm)
    var addMenu by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<ApiProfile?>(null) }
    var transferMode by remember { mutableStateOf<String?>(null) }
    var includeApiKeys by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var destination by rememberSaveable { mutableStateOf(SettingsDestination.Home) }
    val updater = LocalUpdater.current
    val updateSummary by remember(updater) {
        derivedStateOf { updater?.state?.let(::updateSettingsSummary).orEmpty() }
    }
    val destinations = remember(updater != null) {
        SettingsDestination.entries.filter { it != SettingsDestination.Updates || updater != null }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var showSkills by remember { mutableStateOf(false) }
    var period by rememberSaveable { mutableStateOf(UsagePeriod.All) }
    var modeIndex by rememberSaveable { mutableIntStateOf(0) }
    var byService by rememberSaveable { mutableStateOf(false) }
    val exportUsage = rememberUsageExport(vm::showNotice)
    var report by remember { mutableStateOf(UsageReport()) }
    var certificateProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    val usageRows = report.totals
    val pageStates = rememberSaveableStateHolder()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(openIslandSettings, isActive) {
        if (openIslandSettings && isActive) {
            destination = SettingsDestination.Island
            onIslandSettingsConsumed()
        }
    }
    val records = if (destination == SettingsDestination.Usage) vm.usageRecords else emptyList()
    LaunchedEffect(destination, period, modeIndex, records) {
        if (destination == SettingsDestination.Usage) {
            val mode = listOf(null, "chat", "rp")[modeIndex]
            val selectedPeriod = period
            report = withContext(Dispatchers.Default) { usageReport(records, selectedPeriod, mode) }
        }
    }
    val totalUsageTokens = remember(usageRows) {
        usageRows.sumOf { (it.inputTokens + it.outputTokens).coerceAtLeast(0L) }
    }
    val customBillingRowsParsed = remember(vm.appConfig.customBillingRows, vm.appConfig.customBillingCurrency) {
        CustomBillingTable.parseTable(vm.appConfig.customBillingRows, vm.appConfig.customBillingCurrency)
    }
    val unpricedModels = remember(usageRows, customBillingRowsParsed, vm.appConfig.billingCurrency) {
        usageRows.filter { it.reportedRequests > 0 }.map { it.model }.filter { model ->
            OfficialModelPrices.estimate(
                ModelUsageTotal(model = model, inputTokens = 1000, outputTokens = 1000),
                customRows = customBillingRowsParsed,
                customCurrency = vm.appConfig.billingCurrency
            ) == null
        }
    }
    val matchedDestinations = remember(query, destinations) {
        if (query.isBlank()) emptyList()
        else destinations.filter { it != SettingsDestination.Home && it.matches(query) }
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    fun navigate(target: SettingsDestination) {
        focusManager.clearFocus()
        keyboard?.hide()
        when (target) {
            SettingsDestination.Skills -> showSkills = true
            SettingsDestination.Updates -> updater?.open()
            else -> destination = target
        }
    }
    val backAnim = remember { Animatable(0f) }
    var backEdgeSign by remember { mutableFloatStateOf(1f) }
    PredictiveBackHandler(isActive && destination != SettingsDestination.Home) { events ->
        try {
            events.collect { event ->
                backEdgeSign = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                backAnim.snapTo(event.progress.coerceIn(0f, 1f))
            }
            destination = destination.parent
            backAnim.snapTo(0f)
        } catch (_: CancellationException) {
            scope.launch {
                if (motionEnabled) backAnim.animateTo(0f, AsterSpring.spatial())
                else backAnim.snapTo(0f)
            }
        }
    }
    if (showSkills) SkillLibrarySheet(null, onDismiss = { showSkills = false })
    val predictiveTravelPx = with(androidx.compose.ui.platform.LocalDensity.current) { 26.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 780.dp
        val railWidth = (maxWidth * 0.34f).coerceIn(300.dp, 390.dp)
        val current = if (split && destination == SettingsDestination.Home) SettingsDestination.Models else destination
        Row(Modifier.fillMaxSize()) {
            if (split) {
                Column(Modifier.width(railWidth).fillMaxHeight().statusBarsPadding().testTag("settings-navigation")) {
                    AsterPageHeader("设置", onOpenDrawer, Modifier.padding(horizontal = 8.dp))
                    AsterTextField(
                        query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("settings-search"),
                        placeholder = "搜索设置", showClearButton = true, clearContentDescription = "清除搜索",
                        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(20.dp)) }
                    )
                    val railList = rememberLazyListState()
                    LaunchedEffect(query) { railList.scrollToItem(0) }
                    val rows = if (query.isBlank()) destinations.filter { it.depth == 1 } else matchedDestinations
                    LazyColumn(Modifier.fillMaxSize().imePadding().testTag("settings-list"), state = railList,
                        contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (rows.isEmpty()) item { Text("没有匹配的设置", color = MutedInk) }
                        items(rows, key = { it.name }) { item ->
                            val activeRow = current == item || current.parent == item && current !in rows
                            Row(Modifier.fillMaxWidth().clip(AsterShape.control)
                                .settingsEntryTag(item)
                                .background(if (activeRow) AccentSoft else Color.Transparent)
                                .clickable { navigate(item) }.semantics { selected = activeRow }
                                .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(settingsIcon(item), null, Modifier.size(21.dp), tint = if (activeRow) AccentInk else MutedInk)
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.bodyLarge,
                                        color = if (activeRow) AccentInk else Ink)
                                    if (item == SettingsDestination.Updates) {
                                        Text(updateSummary, color = MutedInk, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                VerticalDivider(color = Hairline)
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().statusBarsPadding().graphicsLayer {
                    val p = if (motionEnabled) backAnim.value.coerceIn(0f, 1f) else 0f
                    if (p > 0.001f) {
                        val s = 1f - 0.045f * p
                        scaleX = s
                        scaleY = s
                        translationX = backEdgeSign * predictiveTravelPx * p
                        alpha = 1f - 0.12f * p
                        shape = RoundedCornerShape((22f * p).dp)
                        clip = true
                    }
                }
            ) {
                if (split) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (current.depth > 1) AsterIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回设置", { destination = current.parent })
                        Text(current.title, style = MaterialTheme.typography.headlineSmall, color = Ink)
                    }
                } else if (destination == SettingsDestination.Home) {
                    AsterPageHeader("设置", onOpenDrawer, Modifier.padding(horizontal = 8.dp))
                } else {
                    Row(Modifier.fillMaxWidth().liquidHeader().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsterIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回设置", { destination = destination.parent })
                        Text(destination.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Ink)
                    }
                }
                AnimatedContent(
                    targetState = current,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        if (motionEnabled) {
                            val forward = targetState.depth > initialState.depth
                            (fadeIn(AsterSpring.editorial()) + slideInHorizontally(AsterSpring.spatial()) { if (forward) it / 10 else -it / 14 }) togetherWith
                                (fadeOut(AsterSpring.editorial()) + slideOutHorizontally(AsterSpring.snappy()) { if (forward) -it / 14 else it / 10 })
                        } else {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        }
                    },
                    label = "settings-destination"
                ) { target ->
                    pageStates.SaveableStateProvider(target.name) {
                        val listState = rememberLazyListState()
                        var appliedQuery by rememberSaveable { mutableStateOf(query) }
                        LaunchedEffect(query) {
                            if (target == SettingsDestination.Home && appliedQuery != query) {
                                listState.scrollToItem(0)
                                appliedQuery = query
                            }
                        }
                        Column(Modifier.fillMaxSize().pageFold(this, 7.5f)) {
                            if (target == SettingsDestination.Home) {
                                AsterTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                                        .testTag("settings-search"),
                                    placeholder = "搜索模型、外观或其他设置",
                                    leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(20.dp)) },
                                    showClearButton = true,
                                    clearContentDescription = "清除搜索",
                                    containerColor = Surface,
                                    shape = RoundedCornerShape(18.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus(); keyboard?.hide() }),
                                    singleLine = true
                                )
                            }
                            LazyColumn(
                                Modifier.weight(1f).fillMaxWidth().imePadding().testTag(if (split) "settings-detail" else "settings-list"),
                                state = listState,
                                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                when (target) {
                                    SettingsDestination.Home -> {
                                        if (query.isNotBlank()) {
                                            if (matchedDestinations.isEmpty()) item { Text("没有匹配的设置，试试“模型”或“主题”。", color = MutedInk, modifier = Modifier.padding(12.dp)) }
                                            items(matchedDestinations, key = { it.name }) { item ->
                                                SettingsNavigationRow(item, settingsSummary(item, vm, updateSummary),
                                                    modifier = Modifier.animateItem().settingsEntryTag(item)) { navigate(item) }
                                            }
                                        } else {
                                            item { SettingsGroupLabel("模型与连接") }
                                            item {
                                                SettingsNavigationGroup(listOf(
                                                    SettingsDestination.Connections to settingsSummary(SettingsDestination.Connections, vm),
                                                    SettingsDestination.Models to settingsSummary(SettingsDestination.Models, vm)
                                                ), ::navigate)
                                            }
                                            item { SettingsGroupLabel("使用体验") }
                                            item {
                                                SettingsNavigationGroup(listOf(
                                                    SettingsDestination.Appearance to settingsSummary(SettingsDestination.Appearance, vm),
                                                    SettingsDestination.Assistant to settingsSummary(SettingsDestination.Assistant, vm),
                                                    SettingsDestination.Island to "文字处理、网页阅读与媒体下载",
                                                    SettingsDestination.Skills to "安装与管理助手技能"
                                                ), ::navigate)
                                            }
                                            item { SettingsGroupLabel("整理与用量") }
                                            item { SettingsNavigationRow(SettingsDestination.Usage, settingsSummary(SettingsDestination.Usage, vm)) { navigate(SettingsDestination.Usage) } }
                                            item { SettingsGroupLabel("应用管理") }
                                            item {
                                                SettingsNavigationGroup(listOfNotNull(
                                                    SettingsDestination.Privacy to "屏幕保护、数据去向与本机存储",
                                                    SettingsDestination.Transfer to "加密备份、恢复资料与服务配置",
                                                    SettingsDestination.Security to settingsSummary(SettingsDestination.Security, vm),
                                                    updater?.let { SettingsDestination.Updates to updateSummary }
                                                ), ::navigate)
                                            }
                                            if (updater == null) item { Text("Aster ${BuildConfig.VERSION_NAME}", Modifier.fillMaxWidth().padding(top = 12.dp),
                                                color = MutedInk, style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                                        }
                                    }
                                    SettingsDestination.Connections -> {
                                        item { SettingsNavigationRow(SettingsDestination.Search, settingsSummary(SettingsDestination.Search, vm)) { navigate(SettingsDestination.Search) } }
                                        item { SettingsNavigationRow(SettingsDestination.Suggestions, settingsSummary(SettingsDestination.Suggestions, vm)) { navigate(SettingsDestination.Suggestions) } }
                                        item { ChatIllustrationServiceCard(
                                            profile = vm.chatIllustrationProfile, profiles = vm.profiles,
                                            onSelect = vm::selectChatIllustrationProfile,
                                            onEdit = { vm.requestIllustrationServiceEditor() },
                                            onCreate = { vm.requestIllustrationServiceEditor(createNew = true) }
                                        ) }
                                        item {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("我的服务", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Ink)
                                                AsterPillButton(
                                                    text = "添加",
                                                    icon = Icons.Rounded.Add,
                                                    compact = true,
                                                    onClick = { addMenu = true }
                                                )
                                            }
                                        }
                                        items(vm.profiles, key = { it.id }) { profile ->
                                            ProfileCard(
                                                profile = profile,
                                                state = vm.connectionFor(profile.id),
                                                modelCount = vm.modelsFor(profile.id).size,
                                                usedForChat = profile.id == vm.defaultChatProfile.id,
                                                usedForImage = profile.id == vm.imageProfile.id,
                                                canDelete = vm.profiles.size > 1,
                                                onTest = { vm.testProfile(profile) },
                                                onEdit = { onEdit(profile) },
                                                onDuplicate = { vm.duplicateProfile(profile.id) },
                                                onDelete = { deleteCandidate = profile },
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                    }
                                    SettingsDestination.Models -> {
                                        item { Text("默认对话模型用于新对话和星岛。已有对话的模型在对话页单独切换。", color = MutedInk, style = MaterialTheme.typography.bodyMedium) }
                                        item { RouteAssignmentCard(RouteKind.Chat, vm.defaultChatProfile, vm.profiles,
                                            vm.modelsFor(vm.defaultChatProfile.id), vm::selectDefaultChatProfile,
                                            { vm.selectDefaultChatModel(vm.defaultChatProfile.id, it) }) }
                                        item { RouteAssignmentCard(RouteKind.Image, vm.imageProfile, vm.profiles,
                                            vm.modelsFor(vm.imageProfile.id), vm::selectImageProfile,
                                            { vm.selectImageModel(vm.imageProfile.id, it) }) }
                                    }
                                    SettingsDestination.Search -> item {
                                        SearchBackendCard(vm.searchProfile, vm.profiles, vm.modelsFor(vm.searchProfile.id), vm.allowXSearch,
                                            vm::selectSearchProfile, { vm.selectSearchModel(vm.searchProfile.id, it) }, vm::setAllowXSearch)
                                    }
                                    SettingsDestination.Suggestions -> item {
                                        InputSuggestionCard(vm.suggestionProfile, vm.profiles, vm.modelsFor(vm.suggestionProfile.id),
                                            vm::selectSuggestionProfile, { vm.selectSuggestionModel(vm.suggestionProfile.id, it) })
                                    }
                                    SettingsDestination.Assistant -> item {
                                        SettingsContentCard { AssistantSettings(vm) }
                                    }
                                    SettingsDestination.Appearance -> item {
                                        SettingsContentCard { AppearanceSettings(vm) }
                                    }
                                    SettingsDestination.Island -> item {
                                        SettingsContentCard { StarIslandSettingsCard() }
                                    }
                                    SettingsDestination.Usage -> {
                                        item {
                                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                AsterSegmentedControl(
                                                    labels = UsagePeriod.entries.map { it.label },
                                                    selectedIndex = period.ordinal,
                                                    onSelect = { period = UsagePeriod.entries[it] }
                                                )
                                                AsterSegmentedControl(
                                                    labels = listOf("全部场景", "对话", "剧情"),
                                                    selectedIndex = modeIndex,
                                                    onSelect = { modeIndex = it }
                                                )
                                            }
                                        }
                                        item(key = "usage-trend") {
                                            val timeline = report.timeline?.takeIf { usageRows.isNotEmpty() }
                                            AsterScene(timeline, "usage-intervals", Modifier.fillMaxWidth(),
                                                identity = { it?.let { t -> t.period to t.mode } }) { series ->
                                                if (series != null) UsageTrend(series) { snapshot ->
                                                    if (snapshot.period == period && snapshot.mode == listOf(null, "chat", "rp")[modeIndex])
                                                        exportUsage(snapshot)
                                                }
                                            }
                                        }
                                        item {
                                            UsageOverview(
                                                rows = usageRows,
                                                approximateDates = report.hasApproximateDates,
                                                billingCurrency = vm.appConfig.billingCurrency,
                                                customRows = customBillingRowsParsed,
                                                unpricedModels = unpricedModels,
                                                rawCustomEntries = vm.appConfig.customBillingRows,
                                                onBillingCurrencyChange = vm::setBillingCurrency,
                                                onSaveCustomBillingRows = vm::setCustomBillingRows
                                            )
                                        }
                                        item {
                                            AsterSegmentedControl(
                                                labels = listOf("按模型", "按服务"),
                                                selectedIndex = if (byService) 1 else 0,
                                                onSelect = { byService = it == 1 }
                                            )
                                        }
                                        if (usageRows.isEmpty()) item {
                                            Text("所选范围内还没有用量记录", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        if (byService) {
                                            report.services.forEach { (name, models) ->
                                                item(key = "service:$name") {
                                                    UsageServiceRow(name, models, vm.appConfig.billingCurrency, customBillingRowsParsed)
                                                }
                                            }
                                        } else items(usageRows, key = { "model:${it.model}" }) { row ->
                                            val share = if (totalUsageTokens > 0L) {
                                                ((row.inputTokens + row.outputTokens).toFloat() / totalUsageTokens.toFloat()).coerceIn(0f, 1f)
                                            } else 0f
                                            UsageModelRow(
                                                row = row,
                                                tokenShare = share,
                                                billingCurrency = vm.appConfig.billingCurrency,
                                                customRows = customBillingRowsParsed,
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                    }
                                    SettingsDestination.Security -> {
                                        item {
                                            Text("HTTPS 默认使用系统证书。自建服务可以单独选择公开证书，域名和有效期仍须匹配。旧版的跳过校验选项已停用。",
                                                color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        items(vm.profiles, key = { it.id }) { profile ->
                                            val origin = profile.trustOrigin()
                                            val summary = when {
                                                origin == null -> "请先设置无用户名和密码的 HTTPS 地址"
                                                profile.reviewLegacyCertificate -> "$origin · 已恢复校验，请确认"
                                                profile.serverTrust != null -> "$origin · 自定义证书"
                                                else -> "$origin · 系统证书"
                                            }
                                            SettingsActionRow(profile.name, summary, Icons.Rounded.VerifiedUser) {
                                                certificateProfileId = profile.id
                                            }
                                        }
                                    }
                                    SettingsDestination.Privacy -> {
                                        item {
                                            SettingsContentCard {
                                                SettingSwitch("屏幕保护", "请求系统限制 Aster 主窗口的截屏和投屏。可能影响星岛框选本应用。",
                                                    vm.screenProtected, onCheckedChange = vm::changeScreenProtection)
                                                Text("此开关不影响已经导出的文件、剪贴板和其他应用。", color = MutedInk,
                                                    style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        item { PrivacyNotes(vm) }
                                        item { SettingsNavigationRow(SettingsDestination.Transfer, "创建加密副本或恢复资料") {
                                            navigate(SettingsDestination.Transfer)
                                        } }
                                        item { SettingsNavigationRow(SettingsDestination.Security, settingsSummary(SettingsDestination.Security, vm)) {
                                            navigate(SettingsDestination.Security)
                                        } }
                                    }
                                    SettingsDestination.Transfer -> {
                                        item { SettingsGroupLabel("个人资料") }
                                        item { SettingsActionRow("创建加密备份", "选择对话、项目、作品、剧情和提示词", Icons.Rounded.Lock,
                                            modifier = Modifier.testTag("backup-create")) { backup.reset(TransferStep.Create) } }
                                        item { SettingsActionRow("恢复备份", "核对内容后添加副本，保留现有记录", Icons.Rounded.Restore,
                                            modifier = Modifier.testTag("backup-restore")) { backup.reset(TransferStep.Select) } }
                                        item { SettingsGroupLabel("服务配置 · JSON") }
                                        item { Text("单独迁移服务地址、模型与接口参数。默认排除密钥和额外请求头。", color = MutedInk, style = MaterialTheme.typography.bodyMedium) }
                                        item { SettingsActionRow("导入配置", "把 JSON 中的服务追加到当前配置", Icons.Rounded.FileUpload) { transferMode = "import"; importError = null } }
                                        item { SettingsActionRow("导出配置", "备份当前服务，可选择是否包含密钥", Icons.Rounded.FileDownload) { transferMode = "export"; importError = null } }
                                    }
                                    SettingsDestination.Skills, SettingsDestination.Updates -> Unit // Sheets over the current destination.
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    certificateProfileId?.let { id ->
        val profile = vm.profiles.firstOrNull { it.id == id }
        if (profile != null) key(profile.id, profile.baseUrl) {
            CertificateSheet(profile, onDismiss = { certificateProfileId = null }) { trust ->
                certificateProfileId = null
                vm.setServerTrust(profile.id, profile.baseUrl, trust)
            }
        }
    }
    if (addMenu) {
        AdActionSheet(
            title = "添加 API 配置",
            subtitle = "选择一个起点，之后仍可修改所有字段",
            actions = listOf(
                AdActionOption("blank", "空白配置", "从 URL、Key 和模型开始填写", Icons.Rounded.AddCircleOutline),
                AdActionOption("openai", "OpenAI / GPT", "GPT 模型统一使用 Responses", Icons.Rounded.Cloud),
                AdActionOption("local", "本地兼容服务", "适合局域网、模拟器和自建网关", Icons.Rounded.Dns)
            ),
            onAction = { action ->
                addMenu = false
                when (action.id) {
                    "blank" -> onCreate(vm.createBlankProfile())
                    "openai" -> onCreate(vm.createOpenAiProfile())
                    "local" -> onCreate(vm.createLocalProfile())
                }
            },
            onDismiss = { addMenu = false },
            headerIcon = Icons.Rounded.AddLink
        )
    }
    deleteCandidate?.let { profile ->
        // 删除会把历史对话改路由到另一个配置，这是用户该在点下去之前知道的事。
        val affected = vm.conversations.count { conversation ->
            resolveConversationRoute(conversation, vm.profiles, vm.appConfig.activeChatProfileId).profileId == profile.id
        }
        val fallback = vm.appConfig.profiles.firstOrNull { it.id != profile.id }
        AdConfirmDialog(
            title = "删除 ${profile.name}？",
            message = buildString {
                append("此操作会删除该 API 的 URL、Key、模型缓存，且无法撤销。")
                if (affected > 0 && fallback != null) {
                    append("其中 $affected 个历史对话正在使用这个 API，删除后会改用「${fallback.name}」· ${fallback.chatModel.ifBlank { "未选择模型" }} 继续。")
                }
            },
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { vm.deleteProfile(profile.id); deleteCandidate = null },
            onDismiss = { deleteCandidate = null }
        )
    }
    transferMode?.let { mode ->
        val exportJson = remember(mode, includeApiKeys) {
            if (mode == "export") vm.exportProfiles(includeApiKeys) else ""
        }
        ProfileTransferDialog(
            mode = mode,
            exportJson = exportJson,
            includeApiKeys = includeApiKeys,
            importText = importText,
            importError = importError,
            onIncludeApiKeys = { includeApiKeys = it },
            onImportText = { importText = it; importError = null },
            onImport = {
                vm.importProfiles(importText).onSuccess { transferMode = null; importText = "" }.onFailure { importError = it.message }
            },
            onDismiss = { transferMode = null; importError = null; includeApiKeys = false; importText = "" }
        )
    }
}

private enum class SettingsDestination(val title: String, val keywords: String = "", val depth: Int = 1) {
    Home("设置", depth = 0),
    Connections("服务与连接", "API 地址 URL Key 密钥 添加 编辑 连接 服务 剧情 插图"),
    Models("默认模型", "默认 对话 绘图 图像 选择 模型"),
    Search("联网搜索", "联网 搜索 网页 X Search 后端", 2),
    Suggestions("输入建议", "输入 建议 补全 预测", 2),
    Appearance("外观与阅读", "主题 深色 浅色 系统 阅读 动效 动画 减弱动态效果 Clawd 伙伴 玻璃 像素伙伴 吉祥物 安静 隐藏 装扮"),
    Assistant("助手偏好", "称呼 姓名 角色 提示词 system prompt 风格 回车 发送 换行 键盘"),
    Island("星岛", "星岛 悬浮窗 通知 翻译 润色 解释 网页 下载"),
    Skills("技能", "技能 Skill 安装 ZIP"),
    Usage("用量与成本", "用量 token 成本 价格 统计 模型 官方"),
    Privacy("隐私与数据", "数据 本机 存储 隐私 截屏 防截屏 投屏 安全 权限 屏幕保护"),
    Transfer("备份与迁移", "导入 导出 备份 迁移 JSON 加密 还原 恢复 资料 对话 剧情 角色卡 文稿 提示词"),
    Security("网络与安全", "安全 证书 SSL TLS 校验 自签名"),
    Updates("软件更新", "检查更新 版本 升级 自动更新 自动检查 自动下载 Wi-Fi WiFi 无线网络 安装 更新日志 发布日志 新特性 关于 Aster GitHub Releases APK");

    val parent get() = if (this == Search || this == Suggestions) Connections else Home
    fun matches(query: String): Boolean = query.trim()
        .split(SETTINGS_QUERY_SPLIT_REGEX)
        .filter(String::isNotBlank)
        .all { (title + " " + keywords).contains(it, ignoreCase = true) }
}

private fun Modifier.settingsEntryTag(destination: SettingsDestination): Modifier =
    if (destination == SettingsDestination.Updates) testTag("settings-update") else this

private fun settingsIcon(destination: SettingsDestination): ImageVector = when (destination) {
    SettingsDestination.Connections -> Icons.Rounded.Dns
    SettingsDestination.Models -> Icons.Rounded.Tune
    SettingsDestination.Search -> Icons.Rounded.TravelExplore
    SettingsDestination.Suggestions -> Icons.Rounded.AutoAwesome
    SettingsDestination.Appearance -> Icons.Rounded.Palette
    SettingsDestination.Assistant -> Icons.Rounded.EditNote
    SettingsDestination.Island -> Icons.Rounded.WorkspacePremium
    SettingsDestination.Skills -> Icons.Rounded.Extension
    SettingsDestination.Usage -> Icons.Rounded.DataUsage
    SettingsDestination.Privacy -> Icons.Rounded.Shield
    SettingsDestination.Transfer -> Icons.Rounded.ImportExport
    SettingsDestination.Security -> Icons.Rounded.Lock
    SettingsDestination.Updates -> Icons.Rounded.SystemUpdate
    SettingsDestination.Home -> Icons.Rounded.Settings
}

private fun settingsSummary(destination: SettingsDestination, vm: MainViewModel, updateSummary: String = ""): String = when (destination) {
    SettingsDestination.Connections -> "${vm.profiles.size} 个服务 · 联网搜索与输入建议"
    SettingsDestination.Models -> vm.defaultChatProfile.chatModel.ifBlank { "尚未选择默认对话模型" }
    SettingsDestination.Search -> vm.searchProfile.searchModel.ifBlank { "模型自主极速搜索（默认）" }
    SettingsDestination.Suggestions -> vm.suggestionProfile.suggestionModel.ifBlank { "未配置输入建议模型" }
    SettingsDestination.Appearance -> {
        val familyName = if (vm.appConfig.themeFamily == THEME_FAMILY_LIQUID) "Liquid 玻璃" else "纸墨"
        val modeName = when (vm.appConfig.themeMode) { THEME_MODE_DARK -> "深色"; THEME_MODE_SYSTEM -> "跟随系统"; else -> "浅色" }
        "$familyName · $modeName"
    }
    SettingsDestination.Security -> when {
        vm.profiles.any { it.reviewLegacyCertificate } -> "旧版例外已停用，请检查自建服务"
        vm.profiles.any { it.serverTrust != null } -> "已为 ${vm.profiles.count { it.serverTrust != null }} 个服务设置证书"
        else -> "按服务管理 HTTPS 证书"
    }
    SettingsDestination.Assistant -> if (vm.appConfig.enterToSend) "称呼、回答风格 · 已启用回车发送" else "称呼、回车发送与回答风格"
    SettingsDestination.Island -> "文字处理、网页阅读与媒体下载"
    SettingsDestination.Skills -> "安装与管理助手技能"
    SettingsDestination.Usage -> {
        "趋势、计费表与本地报表"
    }
    SettingsDestination.Privacy -> if (vm.screenProtected) "屏幕保护已开启" else "屏幕保护、数据去向与本机存储"
    SettingsDestination.Transfer -> "加密备份、恢复资料与服务配置"
    SettingsDestination.Updates -> updateSummary
    SettingsDestination.Home -> ""
}

@Composable
private fun UsageOverview(
    rows: List<ModelUsageTotal>,
    approximateDates: Boolean,
    billingCurrency: String,
    customRows: List<CustomBillingRow>,
    unpricedModels: List<String>,
    rawCustomEntries: List<String>,
    onBillingCurrencyChange: (String) -> Unit,
    onSaveCustomBillingRows: (List<String>, String) -> Unit
) {
    var showBillingEditor by rememberSaveable { mutableStateOf(false) }
    val activeCurrency = if (billingCurrency == BILLING_CURRENCY_USD) BILLING_CURRENCY_USD else BILLING_CURRENCY_CNY
    val billingOff = billingCurrency == BILLING_CURRENCY_OFF
    val estimates = rows.filter { it.reportedRequests > 0 }.mapNotNull {
        OfficialModelPrices.estimate(it, customRows = customRows, customCurrency = activeCurrency)
    }
    val low = estimates.sumOf { it.lowIn(activeCurrency) }
    val high = estimates.sumOf { it.highIn(activeCurrency) }
    val knownRequests = rows.sumOf { it.reportedRequests }
    val unknownRequests = rows.sumOf { it.unknownRequests }
    val peakState = if (!billingOff && rows.any { it.model.contains("deepseek", ignoreCase = true) })
        ModelCatalogCopy.peakRateBadgeFor("deepseek-flash") else null

    val tableCurrency = customRows.firstOrNull()?.currency ?: activeCurrency
    if (showBillingEditor) {
        CustomBillingEditorDialog(
            entries = rawCustomEntries,
            unpricedModels = unpricedModels,
            currency = tableCurrency,
            onSave = { values, unit ->
                onSaveCustomBillingRows(values, unit)
                showBillingEditor = false
            },
            onDismiss = { showBillingEditor = false }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            color = Surface,
            contentColor = Ink,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, Hairline.copy(alpha = 0.65f))
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.DataUsage, null, tint = AccentInk, modifier = Modifier.size(20.dp))
                    Text("用量与预估费用", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            billingOff -> "费用已关闭"
                            activeCurrency == BILLING_CURRENCY_CNY -> "人民币 · ¥"
                            else -> "美元 · $"
                        },
                        color = MutedInk,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                AsterReveal(!billingOff, label = "cost-amount") {
                    Text(
                        when {
                            rows.isNotEmpty() && knownRequests == 0L -> "服务未上报用量"
                            estimates.isEmpty() -> "暂无可计价用量"
                            else -> OfficialModelPrices.formatCost(low, high, activeCurrency)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentInk
                    )
                }
                Text(
                    "${formatUsageTokens(rows.sumOf { it.inputTokens + it.outputTokens })} token · 已上报 $knownRequests 次${if (unknownRequests > 0) " · $unknownRequests 次用量未知" else ""}",
                    color = MutedInk,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(2.dp))
                Text("费用显示币种", style = MaterialTheme.typography.labelLarge, color = Ink)
                val currencyOptions = listOf(
                    BILLING_CURRENCY_CNY to "人民币 ¥",
                    BILLING_CURRENCY_USD to "美元 $",
                    BILLING_CURRENCY_OFF to "关闭"
                )
                AsterSegmentedControl(
                    labels = currencyOptions.map { it.second },
                    selectedIndex = currencyOptions.indexOfFirst { it.first == billingCurrency }.coerceAtLeast(0),
                    onSelect = { index -> onBillingCurrencyChange(currencyOptions[index].first) }
                )
                HorizontalDivider(color = Hairline.copy(alpha = 0.7f), modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("自定义计费表", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (unpricedModels.isNotEmpty()) {
                                "${customRows.size} 条 · $tableCurrency · ${unpricedModels.size} 个模型尚未计价"
                            } else {
                                "已配置 ${customRows.size} 条 · $tableCurrency / 百万 token"
                            },
                            color = MutedInk,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    AsterPillButton(
                        text = "编辑",
                        compact = true,
                        onClick = { showBillingEditor = true }
                    )
                }
                if (peakState != null) {
                    Surface(
                        color = Canvas,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsterModelBrandIcon(
                                modelId = "deepseek-flash",
                                containerSize = 30.dp,
                                iconSize = 16.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("DeepSeek 峰谷电表", style = MaterialTheme.typography.labelLarge, color = Ink)
                                Text(peakState.fullSummary, style = MaterialTheme.typography.labelSmall, color = MutedInk)
                            }
                            AsterPeakRateBadge(state = peakState, showCountdown = false)
                        }
                    }
                }
                Text(
                    "仅估算已上报且有单价的用量。内置价格表更新于 ${OfficialModelPrices.CHECKED_ON}，需要换算时按 1 USD ≈ ${OfficialModelPrices.USD_TO_CNY} CNY 计算。实际费用以服务商账单为准。",
                    color = MutedInk,
                    style = MaterialTheme.typography.bodySmall
                )
                if (approximateDates) Text("部分历史记录按对话时间估算日期。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun UsageServiceRow(name: String, models: List<ModelUsageTotal>, currency: String, prices: List<CustomBillingRow>) {
    var expanded by rememberSaveable(name) { mutableStateOf(false) }
    val costs = models.filter { it.reportedRequests > 0 }.mapNotNull {
        OfficialModelPrices.estimate(it, customRows = prices, customCurrency = currency)
    }
    SettingsContentCard {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = Ink, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${models.size} 个模型 · ${models.sumOf { it.requests }} 次 · ${formatUsageTokens(models.sumOf { it.inputTokens + it.outputTokens })} token",
                    style = MaterialTheme.typography.bodySmall, color = MutedInk)
            }
            if (currency != BILLING_CURRENCY_OFF) Text(
                if (costs.isEmpty()) "暂无估价" else OfficialModelPrices.formatCost(
                    costs.sumOf { it.lowIn(currency) }, costs.sumOf { it.highIn(currency) }, currency
                ),
                style = MaterialTheme.typography.labelLarge, color = AccentInk
            )
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "收起明细" else "查看明细", tint = MutedInk)
        }
        if (expanded) models.forEach { model ->
            UsageModelRow(model, 0f, currency, prices)
        }
    }
}

@Composable
private fun UsageModelRow(
    row: ModelUsageTotal,
    tokenShare: Float,
    billingCurrency: String,
    customRows: List<CustomBillingRow>,
    modifier: Modifier = Modifier
) {
    val activeCurrency = if (billingCurrency == BILLING_CURRENCY_USD) BILLING_CURRENCY_USD else BILLING_CURRENCY_CNY
    val billingOff = billingCurrency == BILLING_CURRENCY_OFF
    val estimate = OfficialModelPrices.estimate(row, customRows = customRows, customCurrency = activeCurrency)
    val price = estimate?.price
    val description = remember(row.model) { ModelCatalogCopy.descriptionFor(row.model) }
    val peakState = remember(row.model) { ModelCatalogCopy.peakRateBadgeFor(row.model) }
    val uriHandler = LocalUriHandler.current
    val usageSummary = if (row.reportedRequests == 0L) {
        "${row.requests} 次请求 · 服务未上报 token 用量"
    } else buildString {
        append("${row.requests} 条记录 · 输入 ${formatUsageTokens(row.inputTokens)}")
        if (row.cachedTokens > 0 || row.cacheWriteTokens > 0) {
            append("（缓存 ${formatUsageTokens(row.cachedTokens)} · 写入 ${formatUsageTokens(row.cacheWriteTokens)}）")
        }
        append(" · 输出 ${formatUsageTokens(row.outputTokens)} token")
        if (row.unknownRequests > 0) append(" · ${row.unknownRequests} 次用量未知")
    }
    Surface(
        color = Surface,
        contentColor = Ink,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.65f)),
        modifier = modifier
    ) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsterModelBrandIcon(
                    modelId = row.model,
                    modelName = price?.name.orEmpty(),
                    containerSize = 36.dp,
                    iconSize = 20.dp
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsterModelCombineLabel(
                            modelId = row.model,
                            displayText = price?.name ?: row.model,
                            fontWeight = FontWeight.SemiBold,
                            lockupHeight = 16.dp,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (peakState != null) {
                            Spacer(Modifier.width(6.dp))
                            AsterPeakRateBadge(state = peakState, showCountdown = false)
                        }
                    }
                    if (!description.isNullOrBlank()) {
                        Text(
                            description,
                            color = MutedInk,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!billingOff) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (row.reportedRequests == 0L) "用量未知" else estimate?.let {
                            OfficialModelPrices.formatCost(
                                it.lowIn(activeCurrency),
                                it.highIn(activeCurrency),
                                activeCurrency
                            )
                        } ?: "未计价",
                        color = if (estimate == null) MutedInk else AccentInk,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (tokenShare > 0.005f) {
                AsterProgressBar(
                    progress = tokenShare,
                    height = 4.dp,
                    color = Accent.copy(alpha = 0.85f)
                )
            }
            Text(usageSummary, color = MutedInk, style = MaterialTheme.typography.bodySmall)
            if (price != null && !billingOff) {
                val inputRate = price.inputFor(activeCurrency)
                val cacheRate = price.cachedInputFor(activeCurrency)
                val outputRate = price.outputFor(activeCurrency)
                val unitSymbol = if (activeCurrency == BILLING_CURRENCY_CNY) "¥" else "$"
                Text(
                    "${if (estimate.customOverride) "自定义单价" else "官方标准价"}：缓存读 ${formatRate(cacheRate, unitSymbol)} · 输入 ${formatRate(inputRate, unitSymbol)} · 输出 ${formatRate(outputRate, unitSymbol)} $activeCurrency / 1M token",
                    color = MutedInk,
                    style = MaterialTheme.typography.labelSmall
                )
                estimate.notice?.let { Text(it, color = MutedInk, style = MaterialTheme.typography.labelSmall) }
                if (price.sourceUrl.isNotBlank()) {
                    AsterPillButton(
                        text = "查看官方价格来源",
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        compact = true,
                        onClick = { runCatching { uriHandler.openUri(price.sourceUrl) } },
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            } else if (price == null && !billingOff && row.reportedRequests > 0L) {
                Text("用量已记录。可以在上方的「自定义计费表」里补充单价。", color = MutedInk, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private data class EditableBillingRow(
    val id: String = UUID.randomUUID().toString(),
    val model: String = "",
    val cacheRead: String = "",
    val input: String = "",
    val output: String = ""
) {
    val hasRate: Boolean get() = input.isNotBlank() || output.isNotBlank() || cacheRead.isNotBlank()
    val inputValid: Boolean get() = isValidBillingRateInput(input)
    val outputValid: Boolean get() = isValidBillingRateInput(output)
    val cacheReadValid: Boolean get() = isValidBillingRateInput(cacheRead)
    val isValid: Boolean get() = inputValid && outputValid && cacheReadValid && '|' !in model &&
        (model.isNotBlank() || (input.isBlank() && output.isBlank() && cacheRead.isBlank()))
}

/**
 * Custom price table editor ported from `dsh-claude-style` (`features/context-stats/billing-editor.ts`):
 * pre-populates unpriced models seen in usage history, edits `model | cacheRead | input | output` per 1M tokens.
 */
@Composable
private fun CustomBillingEditorDialog(
    entries: List<String>,
    unpricedModels: List<String>,
    currency: String,
    onSave: (List<String>, String) -> Unit,
    onDismiss: () -> Unit
) {
    var unit by rememberSaveable { mutableStateOf(currency) }
    val initialRows = remember(entries, unpricedModels) {
        val parsed = CustomBillingTable.parseTable(entries).map { row ->
            EditableBillingRow(
                model = row.model,
                cacheRead = row.cacheRead?.let { java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }.orEmpty(),
                input = row.input?.let { java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }.orEmpty(),
                output = row.output?.let { java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }.orEmpty()
            )
        }.toMutableList()
        val knownKeys = parsed.mapNotNull { CustomBillingTable.modelKey(it.model) }.toMutableSet()
        unpricedModels.forEach { model ->
            val key = CustomBillingTable.modelKey(model)
            if (key != null && knownKeys.add(key) && parsed.size < CUSTOM_BILLING_ROWS_MAX) {
                parsed.add(EditableBillingRow(model = model))
            }
        }
        if (parsed.isEmpty()) parsed.add(EditableBillingRow())
        parsed
    }
    val rowSaver = remember {
        androidx.compose.runtime.saveable.listSaver<List<EditableBillingRow>, String>(
            save = { list -> list.flatMap { listOf(it.id, it.model, it.cacheRead, it.input, it.output) } },
            restore = { list -> list.chunked(5).map { (id, model, cache, input, output) ->
                EditableBillingRow(id, model, cache, input, output)
            } }
        )
    }
    var rows by rememberSaveable(stateSaver = rowSaver) { mutableStateOf(initialRows.toList()) }
    val allRatesValid = remember(rows) { rows.all { it.isValid } }
    val duplicate = remember(rows) {
        val keys = rows.mapNotNull { CustomBillingTable.modelKey(it.model) }
        keys.size != keys.distinct().size
    }

    AdModalDialog(
        title = "自定义计费表",
        subtitle = "按每百万 token 填单价。这里的币种独立于费用显示设置。",
        icon = Icons.Rounded.DataUsage,
        onDismiss = onDismiss,
        content = {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AsterSegmentedControl(listOf("人民币 ¥", "美元 $"), if (unit == BILLING_CURRENCY_USD) 1 else 0,
                    { unit = if (it == 1) BILLING_CURRENCY_USD else BILLING_CURRENCY_CNY })
                AsterReveal(unit != currency && entries.isNotEmpty()) {
                    Text("保存后将按 $unit 解读整张表，原数字保持不变。请核对各行单价。", color = Danger,
                        style = MaterialTheme.typography.bodySmall)
                }
                AsterReveal(duplicate) {
                    Text("有重复的模型 ID，请合并后保存。", color = Danger, style = MaterialTheme.typography.bodySmall)
                }
                rows.forEach { row ->
                    key(row.id) {
                        val rowId = row.id
                        fun updateRow(transform: (EditableBillingRow) -> EditableBillingRow) {
                            rows = rows.map { if (it.id == rowId) transform(it) else it }
                        }
                        Surface(
                            color = Surface,
                            shape = AsterShape.control,
                            border = BorderStroke(1.dp, if (row.isValid) Hairline else Danger.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AsterTextField(
                                        value = row.model,
                                        onValueChange = { next -> updateRow { it.copy(model = next) } },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        label = "模型 ID",
                                        isError = '|' in row.model || (row.model.isBlank() && !row.isValid),
                                        placeholder = "例如 deepseek-v4-flash",
                                        containerColor = Canvas
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    AsterIconButton(
                                        icon = Icons.Rounded.Close,
                                        contentDescription = "移除这一行",
                                        onClick = {
                                            val remaining = rows.filterNot { it.id == rowId }
                                            rows = remaining.ifEmpty { listOf(EditableBillingRow()) }
                                        },
                                        tint = MutedInk
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AsterTextField(
                                        value = row.input,
                                        onValueChange = { next -> updateRow { it.copy(input = next) } },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        label = "输入",
                                        isError = !row.inputValid,
                                        containerColor = Canvas,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                    )
                                    AsterTextField(
                                        value = row.output,
                                        onValueChange = { next -> updateRow { it.copy(output = next) } },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        label = "输出",
                                        isError = !row.outputValid,
                                        containerColor = Canvas,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                    )
                                }
                                AsterTextField(
                                    value = row.cacheRead,
                                    onValueChange = { next -> updateRow { it.copy(cacheRead = next) } },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = "缓存读（可选）",
                                    isError = !row.cacheReadValid,
                                    containerColor = Canvas,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                                if (!row.isValid) {
                                    Text("单价必须是大于等于 0 的有效数字", color = Danger, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsterPillButton(
                        text = "＋ 添加一行",
                        compact = true,
                        enabled = rows.size < CUSTOM_BILLING_ROWS_MAX,
                        onClick = { rows = rows + EditableBillingRow() }
                    )
                    Text("最多 $CUSTOM_BILLING_ROWS_MAX 条", color = MutedInk, style = MaterialTheme.typography.labelSmall)
                }
                Text(
                    "匹配时忽略大小写和 provider/ 前缀。留空的单价沿用内置表，自定义模型需要填写单价。",
                    color = MutedInk,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        actions = {
            val animatedDismiss = rememberAdDialogDismissAction(onDismiss)
            val animatedSave = rememberAdDialogDismissAction {
                val saved = rows
                    .filter { it.model.isNotBlank() && it.isValid && it.hasRate }
                    .map { CustomBillingTable.formatEntry(it.model, it.input, it.cacheRead, it.output) }
                onSave(saved, unit)
            }
            AsterPillButton(
                text = "取消",
                onClick = animatedDismiss,
                modifier = Modifier.weight(1f).height(48.dp)
            )
            AsterPillButton(
                text = "保存",
                primary = true,
                enabled = allRatesValid && !duplicate,
                onClick = animatedSave,
                modifier = Modifier.weight(1f).height(48.dp)
            )
        }
    )
}

internal fun formatUsageTokens(tokens: Long): String = when {
    tokens >= 1_000_000 -> "%.2fM".format(java.util.Locale.US, tokens / 1_000_000.0)
    tokens >= 1_000 -> "%.1fK".format(java.util.Locale.US, tokens / 1_000.0)
    else -> tokens.toString()
}

private fun formatRate(rate: com.adong.adchat.data.PriceRange, symbol: String = "$"): String {
    fun value(amount: Double) = "$symbol${java.math.BigDecimal.valueOf(amount).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}"
    return if (kotlin.math.abs(rate.high - rate.low) < 0.00001) value(rate.low) else "${value(rate.low)}–${value(rate.high)}"
}

@Composable
private fun SettingsGroupLabel(text: String) {
    com.adong.adchat.ui.components.AsterSectionLabel(text, Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun SettingsNavigationRow(
    destination: SettingsDestination,
    summary: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) = SettingsActionRow(destination.title, summary, settingsIcon(destination), modifier = modifier, onClick = onClick)

@Composable
private fun SettingsNavigationGroup(rows: List<Pair<SettingsDestination, String>>, onNavigate: (SettingsDestination) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().asterGlass(AsterShape.card),
        color = asterGlassSurfaceColor(Surface),
        shape = AsterShape.card
    ) {
        Column {
            rows.forEachIndexed { index, (destination, summary) ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 48.dp, end = 16.dp), color = Hairline.copy(alpha = 0.7f))
                SettingsActionRow(destination.title, summary, settingsIcon(destination), grouped = true,
                    modifier = Modifier.settingsEntryTag(destination)) { onNavigate(destination) }
            }
        }
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    summary: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    grouped: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val handleClick = rememberAsterClick(onClick)
    Surface(
        onClick = handleClick,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().appleSpringPressable(
            pressedScale = 0.985f,
            enableHaptics = false,
            interactionSource = interaction
        ),
        color = if (grouped) Color.Transparent else Surface,
        contentColor = Ink,
        shape = RoundedCornerShape(if (grouped) 0.dp else 22.dp),
        border = null
    ) {
        Row(Modifier.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).background(AccentSoft, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = AccentInk)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(summary, color = MutedInk, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = MutedInk)
        }
    }
}

@Composable
private fun SettingsContentCard(content: @Composable ColumnScope.() -> Unit) {
    val liquid = LocalAsterGlass.current != null
    Surface(
        modifier = if (liquid) Modifier.asterGlass(AsterShape.editor, interactive = false) else Modifier,
        color = asterGlassSurfaceColor(),
        contentColor = Ink,
        shape = AsterShape.editor,
        border = if (liquid) null else BorderStroke(1.dp, Hairline.copy(alpha = 0.65f))
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable
private fun ColumnScope.AssistantSettings(vm: MainViewModel) {
    var editingName by remember { mutableStateOf(false) }
    if (editingName) {
        UserNamePromptDialog(
            mode = UserNamePromptMode.Edit,
            currentName = vm.appConfig.userName,
            onConfirm = { vm.setUserName(it); editingName = false },
            onSkip = { editingName = false }
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("我的称呼", style = MaterialTheme.typography.titleSmall)
            Text(
                if (vm.appConfig.userName.isBlank()) "未设置；欢迎语会自然呈现" else "欢迎语可以使用「${vm.appConfig.userName}」",
                color = MutedInk, style = MaterialTheme.typography.bodySmall
            )
        }
        AsterPillButton(
            text = if (vm.appConfig.userName.isBlank()) "设置" else "修改",
            compact = true,
            onClick = { editingName = true }
        )
    }
    HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
    SettingSwitch(
        title = "回车发送",
        subtitle = if (vm.appConfig.enterToSend) "按回车键直接发送消息；外接键盘按 Shift + 回车换行" else "按回车键换行，点按发送按钮发送消息",
        checked = vm.appConfig.enterToSend,
        onCheckedChange = vm::setEnterToSend
    )
    HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
    Text("回答风格", style = MaterialTheme.typography.titleSmall, color = Ink)
    AsterTextField(
        value = vm.appConfig.systemPrompt,
        onValueChange = vm::updateSystemPrompt,
        modifier = Modifier.fillMaxWidth(),
        singleLine = false,
        minLines = 4,
        maxLines = 8,
        placeholder = "定义助手的角色与回答风格",
        containerColor = Canvas
    )
    Text("修改自动保存，仅用于对话。", color = MutedInk, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun ColumnScope.AppearanceSettings(vm: MainViewModel) {
    val mirror = LocalThemeMirror.current
    DisposableEffect(mirror) { onDispose { mirror?.clear() } }
    val family = themeFamilyOf(vm.appConfig.themeFamily)
    val liquid = family == ThemeFamily.Liquid
    Text("主题家族", style = MaterialTheme.typography.labelLarge, color = Ink)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ThemeModeCard("纸墨", THEME_FAMILY_PAPER, asterPaletteFor(ThemeFamily.Paper, dark = false),
            vm.appConfig.themeFamily, vm::setThemeFamily, Modifier.weight(1f), ThemeFamily.Paper)
        ThemeModeCard("Liquid 玻璃", THEME_FAMILY_LIQUID, asterPaletteFor(ThemeFamily.Liquid, dark = false),
            vm.appConfig.themeFamily, vm::setThemeFamily, Modifier.weight(1f), ThemeFamily.Liquid)
    }
    HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
    Text("外观", style = MaterialTheme.typography.labelLarge, color = Ink)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ThemeModeCard("浅色", THEME_MODE_ASTER, asterPaletteFor(family, dark = false),
            vm.appConfig.themeMode, vm::setThemeMode, Modifier.weight(1f), family)
        ThemeModeCard("深色", THEME_MODE_DARK, asterPaletteFor(family, dark = true),
            vm.appConfig.themeMode, vm::setThemeMode, Modifier.weight(1f), family)
        ThemeModeCard("跟随系统", THEME_MODE_SYSTEM, null,
            vm.appConfig.themeMode, vm::setThemeMode, Modifier.weight(1f), family)
    }
    HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
    com.adong.adchat.ui.theme.MotionPreferenceRow()
    AsterReveal(liquid, label = "glass-settings") {
        GlassSettings()
    }
    HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
    ClawdSettings()
    HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
    Text("排版与阅读预览", style = MaterialTheme.typography.labelLarge, color = Ink)
    Surface(
        color = Canvas,
        contentColor = Ink,
        shape = AsterShape.card,
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (liquid) "玻璃与网格" else "纸页与墨水",
                    style = MaterialTheme.typography.titleMedium,
                    color = Ink,
                    modifier = Modifier.weight(1f)
                )
                Surface(color = AccentSoft, contentColor = AccentInk, shape = CircleShape) {
                    Text(
                        when {
                            liquid -> if (LocalThemeDark.current) "深色玻璃" else "浅色玻璃"
                            LocalThemeDark.current -> "深色纸面"
                            else -> "暖白纸面"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                if (liquid) {
                    "标题与正文使用无衬线字体，透过玻璃面板可以看到背景色彩。"
                } else {
                    "标题使用衬线，正文使用清晰的无衬线字体。"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = Ink
            )
        }
    }
}

@Composable
private fun ClawdSettings() {
    val context = LocalContext.current.applicationContext
    val mode = rememberClawdMode()
    val modes = remember(context) { ClawdModeStore(context) }
    val looks = remember(context) { ClawdGreetingLookStore(context) }
    var pinnedLook by remember(looks) { mutableStateOf(looks.loadPinnedLook()) }
    var showLooks by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("像素伙伴 Clawd", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Ink)
        AsterPillButton(
            text = pinnedLook?.label ?: "自动换装", compact = true,
            icon = Icons.Rounded.Checkroom, onClick = { showLooks = true }
        )
    }
    AsterSegmentedControl(
        labels = ClawdMode.entries.map { it.label }, selectedIndex = mode.ordinal,
        onSelect = { modes.save(ClawdMode.entries[it]) }
    )
    Text(
        when (mode) {
            ClawdMode.Normal -> "在新对话页和输入框上方互动。左右滑动迎宾伙伴可以换装。"
            ClawdMode.Quiet -> "只在新对话页显示静态伙伴，关闭气泡和输入互动。"
            ClawdMode.Hidden -> "隐藏迎宾伙伴和输入框动画，保留已选装扮。"
        },
        style = MaterialTheme.typography.bodySmall, color = MutedInk
    )
    if (showLooks) {
        AdSelectionSheet(
            title = "迎宾装扮",
            subtitle = "选择一套固定装扮，也可以让伙伴按时段自动换装。",
            options = listOf(AdChoiceOption("auto", "自动换装")) +
                ClawdGreetingLook.entries.map { AdChoiceOption(it.id, it.label) },
            selectedId = pinnedLook?.id ?: "auto",
            onSelect = {
                pinnedLook = ClawdGreetingLook.fromId(it.id)
                looks.savePinnedLook(pinnedLook)
                showLooks = false
            },
            onDismiss = { showLooks = false },
            searchEnabled = false
        )
    }
}

@Composable
private fun ProfileTransferDialog(
    mode: String,
    exportJson: String,
    includeApiKeys: Boolean,
    importText: String,
    importError: String?,
    onIncludeApiKeys: (Boolean) -> Unit,
    onImportText: (String) -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporting = mode == "export"
    var feedbackMessage by remember(mode) { mutableStateOf<String?>(null) }
    var feedbackIsError by remember(mode) { mutableStateOf(false) }
    var copiedToClipboard by remember(mode, includeApiKeys) { mutableStateOf(false) }

    val exportFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(exportJson.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入所选文件")
                }
            }
            if (result.isSuccess) {
                feedbackMessage = "已导出为 JSON 文件"
                feedbackIsError = false
            } else {
                feedbackMessage = result.exceptionOrNull()?.message ?: "导出文件失败"
                feedbackIsError = true
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        DocumentImport.boundedBytes(stream, 2 * 1024 * 1024, "配置文件过大（超过 2 MB）")
                            .toString(Charsets.UTF_8)
                    } ?: error("无法读取所选文件")
                }
            }
            result.onSuccess { text ->
                if (text.isBlank()) {
                    feedbackMessage = "所选文件内容为空"
                    feedbackIsError = true
                } else {
                    onImportText(text)
                    feedbackMessage = "已读取文件，点击「导入」完成追加"
                    feedbackIsError = false
                }
            }.onFailure { error ->
                feedbackMessage = error.message ?: "读取文件失败"
                feedbackIsError = true
            }
        }
    }

    AdModalDialog(
        title = if (exporting) "导出 API 配置" else "导入 API 配置",
        // 导入实际是追加，不是恢复：文案必须说清，否则用户以为迁移完路由却没生效。
        subtitle = if (exporting) "生成可跨设备迁移的 JSON" else "把 JSON 里的配置追加进来，不会覆盖现有配置",
        icon = if (exporting) Icons.Rounded.FileDownload else Icons.Rounded.FileUpload,
        onDismiss = onDismiss,
        content = {
            if (exporting) {
                AdToggleCard(
                    title = "包含密钥和请求头",
                    subtitle = "开启后，凭据会以明文写入文件或剪贴板。仅在自己的设备间迁移时开启",
                    checked = includeApiKeys,
                    onCheckedChange = {
                        onIncludeApiKeys(it)
                        feedbackMessage = null
                    },
                    warning = true
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("导出内容", modifier = Modifier.weight(1f), color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                    AsterPillButton(
                        text = "导出 .json",
                        icon = Icons.Rounded.SaveAlt,
                        compact = true,
                        onClick = {
                            runCatching { exportFileLauncher.launch("aster-profiles.json") }
                                .onFailure {
                                    feedbackMessage = "无法打开系统文件选择器"
                                    feedbackIsError = true
                                }
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                com.adong.adchat.ui.components.AsterScene(includeApiKeys, "export-privacy", Modifier.fillMaxWidth()) { sensitive ->
                    if (sensitive) {
                        Text("已隐藏明文预览。导出或复制的内容仍包含凭据，请勿分享。", color = Danger,
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("已排除密钥、额外请求头和网址查询参数。请再检查自定义名称与路径。",
                                color = MutedInk, style = MaterialTheme.typography.bodySmall)
                            AsterTextField(
                                value = if (includeApiKeys) "" else exportJson,
                                onValueChange = {}, readOnly = true, singleLine = false,
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                                textStyle = MaterialTheme.typography.labelMedium.copy(color = Ink), containerColor = Canvas
                            )
                        }
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("粘贴或选择 JSON", modifier = Modifier.weight(1f), color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                    AsterPillButton(
                        text = "选文件",
                        icon = Icons.Rounded.FolderOpen,
                        compact = true,
                        onClick = {
                            runCatching {
                                importFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }.onFailure {
                                feedbackMessage = "无法打开系统文件选择器"
                                feedbackIsError = true
                            }
                        }
                    )
                    AsterPillButton(
                        text = "粘贴",
                        icon = Icons.Rounded.ContentPaste,
                        compact = true,
                        onClick = {
                            val text = safePasteText(context)
                            if (text != null) {
                                onImportText(text)
                                feedbackMessage = null
                            } else {
                                feedbackMessage = "剪贴板为空"
                                feedbackIsError = true
                            }
                        }
                    )
                }
                Spacer(Modifier.height(9.dp))
                AsterTextField(
                    value = importText,
                    onValueChange = {
                        onImportText(it)
                        feedbackMessage = null
                    },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    placeholder = "{ \"format\": \"adchat-profiles-v1\", ... }",
                    textStyle = MaterialTheme.typography.labelMedium.copy(color = Ink),
                    containerColor = Canvas,
                    isError = importError != null
                )
                importError?.let {
                    Surface(color = DangerSoft, shape = AsterShape.control, modifier = Modifier.fillMaxWidth().padding(top = 9.dp)) {
                        Text(it, Modifier.padding(horizontal = 11.dp, vertical = 8.dp), color = OnDangerSoft, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            feedbackMessage?.let { msg ->
                Surface(
                    color = if (feedbackIsError) DangerSoft else SageSoft,
                    shape = AsterShape.control,
                    modifier = Modifier.fillMaxWidth().padding(top = 9.dp)
                ) {
                    Text(
                        msg,
                        Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        color = if (feedbackIsError) OnDangerSoft else Sage,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        },
        actions = {
            val animatedDismiss = rememberAdDialogDismissAction(onDismiss)
            AsterPillButton(
                text = if (exporting && copiedToClipboard) "完成" else "取消",
                onClick = animatedDismiss,
                modifier = Modifier.weight(1f).height(48.dp)
            )
            AsterPillButton(
                text = if (exporting) (if (copiedToClipboard) "已复制 ✓" else "复制 JSON") else "导入",
                icon = if (exporting) (if (copiedToClipboard) Icons.Rounded.Check else Icons.Rounded.ContentCopy) else Icons.Rounded.FileUpload,
                primary = true,
                enabled = exporting || importText.isNotBlank(),
                onClick = {
                    if (exporting) {
                        val copied = safeCopyText(context, "Aster API Profiles", exportJson, sensitive = true)
                        copiedToClipboard = copied
                        feedbackMessage = if (copied) "已复制到剪贴板" else "无法访问剪贴板，请使用「导出 .json」"
                        feedbackIsError = !copied
                    } else onImport()
                },
                modifier = Modifier.weight(1f).height(48.dp)
            )
        }
    )
}

@Composable
private fun RouteAssignmentCard(
    kind: RouteKind,
    profile: ApiProfile,
    profiles: List<ApiProfile>,
    models: List<ApiModel>,
    onProfile: (String) -> Unit,
    onModel: (String) -> Unit
) {
    var showProfileSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    val configured = when (kind) {
        RouteKind.Chat -> profile.chatModel
        RouteKind.Image -> profile.imageModel
        RouteKind.Analysis -> profile.mangaAnalysisModel.ifBlank { profile.chatModel }
    }
    val candidates = when (kind) {
        RouteKind.Chat -> models.filterNot { isImageLikeModel(it.id) }.ifEmpty { models }
        RouteKind.Image -> models.filter { isImageLikeModel(it.id) }.ifEmpty { models }
        RouteKind.Analysis -> models
    }
    val displayModels = buildList {
        if (configured.isNotBlank() && candidates.none { it.id == configured }) add(ApiModel(configured))
        addAll(candidates)
    }.distinctBy { it.id }
    val accent = if (kind == RouteKind.Chat) OnAccentSoft else OnSageSoft
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(if (kind == RouteKind.Chat) Icons.Rounded.Forum else Icons.Rounded.Palette, null,
                tint = accent, modifier = Modifier.size(20.dp))
            Text(if (kind == RouteKind.Chat) "对话模型" else "图像模型", style = MaterialTheme.typography.titleMedium, color = Ink)
        }
        Surface(color = Surface, shape = AsterShape.card) {
            Column {
                RouteValueButton("API", profile.name, Icons.Rounded.Dns, accent) { showProfileSheet = true }
                HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Hairline)
                RouteValueButton("模型", configured.ifBlank { "未选择" }, Icons.Rounded.ViewInAr, accent) { showModelSheet = true }
            }
        }
        Text(profile.baseUrl, modifier = Modifier.padding(horizontal = 4.dp), color = MutedInk,
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (showProfileSheet) {
        AdSelectionSheet(
            title = if (kind == RouteKind.Chat) "选择对话 API" else "选择绘图 API",
            subtitle = "每个 API 都保留自己的 URL、Key 和模型",
            options = profiles.map { item -> AdChoiceOption(item.id, item.name, item.baseUrl, Icons.Rounded.Dns, if (item.id == profile.id) "当前" else null) },
            selectedId = profile.id,
            onSelect = { onProfile(it.id); showProfileSheet = false },
            onDismiss = { showProfileSheet = false },
            searchPlaceholder = "搜索 API 配置",
            headerIcon = Icons.AutoMirrored.Rounded.CallSplit
        )
    }
    if (showModelSheet) {
        AdSelectionSheet(
            title = if (kind == RouteKind.Chat) "选择对话模型" else "选择绘图模型",
            subtitle = if (displayModels.isEmpty()) "请先测试 API 并同步模型" else "${profile.name} · ${displayModels.size} 个可选",
            options = displayModels.map { model -> AdChoiceOption(model.id, model.id, model.ownedBy.ifBlank { profile.name }, Icons.Rounded.ViewInAr, if (model.id == configured) "当前" else null) },
            selectedId = configured,
            onSelect = { onModel(it.id); showModelSheet = false },
            onDismiss = { showModelSheet = false },
            searchPlaceholder = "搜索模型 ID",
            headerIcon = Icons.Rounded.ModelTraining
        )
    }
}

@Composable
private fun SearchBackendCard(
    profile: ApiProfile,
    profiles: List<ApiProfile>,
    models: List<ApiModel>,
    allowXSearch: Boolean,
    onProfile: (String) -> Unit,
    onModel: (String) -> Unit,
    onAllowX: (Boolean) -> Unit
) {
    var showProfileSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    val candidates = models.filterNot { isImageLikeModel(it.id) }.sortedWith(
        compareByDescending<ApiModel> { it.id.contains("grok", ignoreCase = true) }
            .thenBy { it.id.lowercase() }
    )
    val displayModels = buildList {
        if (profile.searchModel.isNotBlank() && candidates.none { it.id == profile.searchModel }) add(ApiModel(profile.searchModel))
        addAll(candidates)
    }.distinctBy { it.id }

    Surface(
        color = Surface,
        contentColor = Ink,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(AccentSoft), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Public, null, tint = AccentInk, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("联网搜索引擎", style = MaterialTheme.typography.titleSmall)
                    Text("默认由对话模型自己并发生成搜索词并极速抓取，无需中转模型", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
            }
            RouteValueButton("搜索模式", profile.searchModel.ifBlank { "模型自主极速搜索（推荐）" }, Icons.Rounded.TravelExplore, AccentInk) { showModelSheet = true }
            RouteValueButton("辅助 API", profile.name, Icons.Rounded.Dns, AccentInk) { showProfileSheet = true }
            SettingSwitch(
                title = "允许 X Search",
                subtitle = if (profile.apiFormat == API_FORMAT_ANTHROPIC) "Anthropic 搜索后端只支持网页搜索" else "配置 Grok 等支持 X Search 的辅助模型时，允许检索公开 X 帖子",
                checked = allowXSearch && profile.apiFormat != API_FORMAT_ANTHROPIC,
                enabled = profile.apiFormat != API_FORMAT_ANTHROPIC,
                onCheckedChange = onAllowX
            )
            Text(
                when {
                    profile.searchModel.isBlank() ->
                        "当前处于「模型自主极速搜索」模式：Gemini、DeepSeek 等对话模型会自主判断何时联网，支持单次并发搜索多组关键词，并优先调用原生搜索接口与内置多源并发引擎，延迟降低 80% 以上。"
                    profile.searchModel.isGeminiModel() || profile.searchModel.isDeepSeekModel() ->
                        "已选择 ${profile.searchModel}：Gemini 与 DeepSeek 自动走极速直连并发检索，避免双层大模型串行等待。"
                    profile.searchModel.isStepModel() ->
                        "已配置 ${profile.searchModel}。Step 模型直接调用 /v1/search 高速返回检索证据，省去二次模型总结等待。"
                    profile.apiFormat == API_FORMAT_ANTHROPIC ->
                        "已配置 ${profile.searchModel}。搜索走 Anthropic Messages 的 web_search，只发送独立查询。"
                    else -> "已配置辅助搜索模型 ${profile.searchModel}。Gemini 与 DeepSeek 对话仍默认先自行极速检索网页；需要 X Search 时再调用该辅助模型。"
                },
                color = MutedInk,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (showProfileSheet) {
        AdSelectionSheet(
            title = "选择辅助搜索 API",
            subtitle = if (profile.apiFormat == API_FORMAT_ANTHROPIC) "搜索模型通过该配置的 Anthropic Messages 路径调用" else "搜索模型通过该配置的 Responses 路径调用",
            options = profiles.map { item ->
                AdChoiceOption(item.id, item.name, item.baseUrl, Icons.Rounded.Dns, if (item.id == profile.id) "当前" else null)
            },
            selectedId = profile.id,
            onSelect = { onProfile(it.id); showProfileSheet = false },
            onDismiss = { showProfileSheet = false },
            searchPlaceholder = "搜索 API 配置",
            headerIcon = Icons.Rounded.TravelExplore
        )
    }
    if (showModelSheet) {
        val options = buildList {
            add(
                AdChoiceOption(
                    id = "",
                    title = "模型自主极速搜索（推荐）",
                    subtitle = "由当前对话模型（Gemini / DeepSeek 等）直接并发检索，无二次模型等待",
                    icon = Icons.Rounded.TravelExplore,
                    badge = if (profile.searchModel.isBlank()) "当前" else "极速"
                )
            )
            displayModels.forEach { model ->
                add(
                    AdChoiceOption(
                        id = model.id,
                        title = model.id,
                        subtitle = model.ownedBy.ifBlank { profile.name },
                        icon = Icons.Rounded.TravelExplore,
                        badge = if (model.id == profile.searchModel) "当前" else null
                    )
                )
            }
        }
        AdSelectionSheet(
            title = "选择联网搜索模式",
            subtitle = "推荐使用「模型自主极速搜索」；仅在需要 X Search 等特定服务端工具时指定辅助模型",
            options = options,
            selectedId = profile.searchModel,
            onSelect = { onModel(it.id); showModelSheet = false },
            onDismiss = { showModelSheet = false },
            searchPlaceholder = "搜索模型 ID",
            headerIcon = Icons.Rounded.TravelExplore
        )
    }
}

@Composable
private fun InputSuggestionCard(
    profile: ApiProfile,
    profiles: List<ApiProfile>,
    models: List<ApiModel>,
    onProfile: (String) -> Unit,
    onModel: (String) -> Unit
) {
    var showProfileSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    val candidates = models.filterNot { isImageLikeModel(it.id) }.sortedWith(
        compareByDescending<ApiModel> { it.id.contains("grok", ignoreCase = true) }
            .thenBy { it.id.lowercase() }
    )
    val displayModels = buildList {
        if (profile.suggestionModel.isNotBlank() && candidates.none { it.id == profile.suggestionModel }) add(ApiModel(profile.suggestionModel))
        addAll(candidates)
    }.distinctBy { it.id }

    Surface(
        color = Surface,
        contentColor = Ink,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(AccentSoft), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = AccentInk, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("输入建议", style = MaterialTheme.typography.titleSmall)
                    Text("有明确下一步时，在输入框内提供淡色建议", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
            }
            RouteValueButton("API", profile.name, Icons.Rounded.Dns, AccentInk) { showProfileSheet = true }
            RouteValueButton("建议模型", profile.suggestionModel.ifBlank { "已关闭" }, Icons.Rounded.AutoAwesome, AccentInk) { showModelSheet = true }
            Text(
                if (profile.suggestionModel.isBlank()) {
                    "选择一个响应快、成本低的模型。建议以淡色显示在空输入框中，点发送即可采纳，直接输入则忽略。也可以保持关闭。"
                } else {
                    "已配置 ${profile.suggestionModel}。思考强度自动使用该模型支持的最低档位；每次预测只携带最近两轮对话。"
                },
                color = MutedInk,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (showProfileSheet) {
        AdSelectionSheet(
            title = "选择输入建议 API",
            subtitle = "建议模型通过该配置的 API 路径调用",
            options = profiles.map { item ->
                AdChoiceOption(item.id, item.name, item.baseUrl, Icons.Rounded.Dns, if (item.id == profile.id) "当前" else null)
            },
            selectedId = profile.id,
            onSelect = { onProfile(it.id); showProfileSheet = false },
            onDismiss = { showProfileSheet = false },
            searchPlaceholder = "搜索 API 配置",
            headerIcon = Icons.Rounded.AutoAwesome
        )
    }
    if (showModelSheet) {
        AdSelectionSheet(
            title = "选择建议模型",
            subtitle = if (displayModels.isEmpty()) "请先测试 API 并同步模型" else "Grok 模型优先显示，也可以选择其他兼容模型",
            options = listOf(AdChoiceOption("", "关闭输入建议", "不再为输入建议发送模型请求", Icons.Rounded.DoNotDisturbOn)) + displayModels.map { model ->
                AdChoiceOption(model.id, model.id, model.ownedBy.ifBlank { profile.name }, Icons.Rounded.AutoAwesome,
                    if (model.id == profile.suggestionModel) "当前" else null)
            },
            selectedId = profile.suggestionModel,
            onSelect = { onModel(it.id); showModelSheet = false },
            onDismiss = { showModelSheet = false },
            searchPlaceholder = "搜索模型 ID",
            headerIcon = Icons.Rounded.AutoAwesome
        )
    }
}

@Composable
private fun RouteValueButton(label: String, value: String, icon: ImageVector, accent: Color, onClick: () -> Unit) {
    val brand = remember(value) { ModelCatalogCopy.brandFor(value) }
    val peak = remember(value) { ModelCatalogCopy.peakRateBadgeFor(value) }
    Row(Modifier.fillMaxWidth().clip(AsterShape.control).clickable(onClick = rememberAsterClick(onClick))
        .heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (brand != null) AsterModelBrandIcon(modelId = value, fallbackIcon = icon, containerSize = 30.dp, iconSize = 20.dp)
        else Icon(icon, null, modifier = Modifier.size(24.dp), tint = accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = MutedInk, style = MaterialTheme.typography.labelMedium)
            Text(value, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink,
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        }
        if (peak != null) AsterPeakRateBadge(state = peak, showCountdown = false)
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = MutedInk)
    }
}

@Composable
private fun ProfileCard(
    profile: ApiProfile,
    state: ConnectionUiState,
    modelCount: Int,
    usedForChat: Boolean,
    usedForImage: Boolean,
    canDelete: Boolean,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var showActions by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val handleEdit = rememberAsterClick(onEdit)
    val statusColor by animateColorAsState(
        targetValue = when (state.phase) {
            ConnectionPhase.Success -> Sage
            ConnectionPhase.Error -> Danger
            ConnectionPhase.Testing -> AccentInk
            ConnectionPhase.Idle -> MutedInk
        },
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "profile-status"
    )
    Surface(
        onClick = handleEdit,
        interactionSource = interaction,
        color = Surface,
        contentColor = Ink,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.65f)),
        modifier = modifier.fillMaxWidth().appleSpringPressable(
            pressedScale = 0.985f,
            enableHaptics = false,
            interactionSource = interaction
        )
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(Canvas), contentAlignment = Alignment.Center) {
                if (state.phase == ConnectionPhase.Testing) AsterLoadingIndicator(size = 19.dp, tint = statusColor)
                else Icon(Icons.Rounded.Dns, null, tint = statusColor, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(profile.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(profile.baseUrl, color = MutedInk, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state.title + if (modelCount > 0) " · $modelCount 个模型" else "",
                    color = statusColor, style = MaterialTheme.typography.labelMedium)
                if (usedForChat || usedForImage) {
                    Text(listOfNotNull(if (usedForChat) "默认对话" else null, if (usedForImage) "默认绘图" else null).joinToString(" · "),
                        color = MutedInk, style = MaterialTheme.typography.labelSmall)
                }
                if (state.phase == ConnectionPhase.Error) {
                    Text(state.detail, color = Danger, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            AsterIconButton(Icons.Rounded.MoreHoriz, "更多", { showActions = true })
        }
    }
    if (showActions) {
        AdActionSheet(
            title = profile.name,
            subtitle = "管理这个 API 配置",
            actions = listOf(
                AdActionOption("edit", "编辑服务", "地址、密钥与模型参数", Icons.Rounded.Edit),
                AdActionOption("test", "测试并同步", "验证连接并刷新模型列表", Icons.Rounded.NetworkCheck, enabled = state.phase != ConnectionPhase.Testing),
                AdActionOption("duplicate", "复制配置", "保留当前参数创建副本", Icons.Rounded.ContentCopy),
                AdActionOption("delete", "删除配置", if (canDelete) "删除 URL、Key 和模型缓存" else "至少需要保留一个 API", Icons.Rounded.DeleteOutline, destructive = true, enabled = canDelete)
            ),
            onAction = { action ->
                showActions = false
                when (action.id) {
                    "edit" -> onEdit()
                    "test" -> onTest()
                    "duplicate" -> onDuplicate()
                    "delete" -> onDelete()
                }
            },
            onDismiss = { showActions = false },
            headerIcon = Icons.Rounded.Dns
        )
    }
}

@Composable
private fun ProfileEditor(
    drafts: ProfileDrafts,
    initial: ApiProfile,
    isNew: Boolean,
    isActive: Boolean,
    models: List<ApiModel>,
    state: ConnectionUiState,
    searchBackendConfigured: Boolean,
    keyNeedsReentry: Boolean,
    onBack: () -> Unit,
    onTest: (ApiProfile, (ApiProfile) -> Unit) -> Unit,
    onSave: (ApiProfile) -> Unit,
    illustrationOnly: Boolean = false,
    onboarding: Boolean = false,
    storySetup: Boolean = false,
    onNewService: () -> Unit = {}
) {
    var draft by rememberSaveable(initial.id, stateSaver = drafts.profileSaver) { mutableStateOf(initial) }
    var keyVisible by remember { mutableStateOf(false) }
    var showFullAddress by rememberSaveable(initial.id) { mutableStateOf(false) }
    val quickConnection = onboarding && ConnectionPreset.forUrl(draft.baseUrl) != ConnectionPreset.Custom
    val addressVisible = showFullAddress || !quickConnection
    val destinations = remember(initial, draft) { draft.newCredentialDestinations(initial) }
    var approval by remember { mutableStateOf<(() -> Unit)?>(null) }
    var approvedDestinations by remember { mutableStateOf(emptySet<String>()) }
    fun reviewDestination(action: () -> Unit) {
        if (destinations.isEmpty() || approvedDestinations.containsAll(destinations)) action()
        else approval = action
    }
    approval?.let { action ->
        AdConfirmDialog("确认服务地址", "以下地址会收到当前凭据，请核对后再继续。\n" +
            destinations.joinToString("\n"), "确认地址", "取消", Icons.Rounded.Link, {
                approval = null
                approvedDestinations = destinations
                action()
            }, { approval = null })
    }
    var confirmDiscard by remember { mutableStateOf(false) }
    var contextEditor by remember { mutableStateOf(false) }
    val normalizedDraft = draft.normalized()
    var testedConnection by rememberSaveable(initial.id, stateSaver = drafts.profileSaver) { mutableStateOf(initial.normalized()) }
    val isDirty = remember(draft, initial) { hasEditableProfileChanges(draft, initial) }
    val connectionChanged = !normalizedDraft.hasSameConnection(testedConnection)
    val availableModels = if (connectionChanged) emptyList() else models
    val invalidHeaders = draft.invalidExtraHeaderLines()
    val validBaseUrl = draft.hasValidBaseUrl()
    val visibleState = if (connectionChanged) {
        ConnectionUiState(ConnectionPhase.Idle, "参数已修改", "请重新测试当前参数")
    } else state
    val valid = draft.name.isNotBlank() && validBaseUrl && invalidHeaders.isEmpty()
    val testDisabledReason = when {
        !validBaseUrl -> "请先填写完整的 Base URL"
        draft.missingCredential -> "请先填写 API Key"
        invalidHeaders.isNotEmpty() -> "请先修正额外请求头格式"
        else -> null
    }

    if (contextEditor) ModelContextDialog(draft.chatModel.trim(), draft.modelContexts[draft.chatModel.trim()],
        onDismiss = { contextEditor = false }, onApply = { limits ->
            val model = draft.chatModel.trim()
            draft = draft.copy(modelContexts = if (limits == null) draft.modelContexts - model else draft.modelContexts + (model to limits))
            contextEditor = false
        })
    val editorMotionEnabled = LocalAsterMotionEnabled.current
    val editorScope = rememberCoroutineScope()
    val editorBackAnim = remember { Animatable(0f) }
    var editorBackEdgeSign by remember { mutableFloatStateOf(1f) }
    PredictiveBackHandler(isActive) { events ->
        try {
            events.collect { event ->
                editorBackEdgeSign = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                editorBackAnim.snapTo(event.progress.coerceIn(0f, 1f))
            }
            if (isDirty) {
                editorScope.launch {
                    if (editorMotionEnabled) editorBackAnim.animateTo(0f, AsterSpring.spatial())
                    else editorBackAnim.snapTo(0f)
                }
                confirmDiscard = true
            } else {
                onBack()
                editorBackAnim.snapTo(0f)
            }
        } catch (_: CancellationException) {
            editorScope.launch {
                if (editorMotionEnabled) editorBackAnim.animateTo(0f, AsterSpring.spatial())
                else editorBackAnim.snapTo(0f)
            }
        }
    }
    val editorPredictiveTravelPx = with(androidx.compose.ui.platform.LocalDensity.current) { 26.dp.toPx() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 760.dp).fillMaxSize().statusBarsPadding().graphicsLayer {
                val p = if (editorMotionEnabled) editorBackAnim.value.coerceIn(0f, 1f) else 0f
                if (p > 0.001f) {
                    val s = 1f - 0.045f * p
                    scaleX = s
                    scaleY = s
                    translationX = editorBackEdgeSign * editorPredictiveTravelPx * p
                    alpha = 1f - 0.12f * p
                    shape = RoundedCornerShape((22f * p).dp)
                    clip = true
                }
            }
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", { if (isDirty) confirmDiscard = true else onBack() })
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(if (storySetup) "连接剧情服务" else if (onboarding) "连接对话服务" else if (illustrationOnly) "剧情插图服务" else if (isNew) "添加 API" else "编辑 API", style = MaterialTheme.typography.titleLarge)
                    Text(if (storySetup) "保存后返回剧情，草稿不会自动发送" else if (illustrationOnly) "配置绘图地址与密钥" else "设置默认模型", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                }
                AsterReveal(isDirty && !onboarding, label = "profile-changed") {
                    StatusBadge("未保存", AccentSoft, OnAccentSoft)
                }
                Spacer(Modifier.width(8.dp))
                AsterPillButton(
                    text = "保存",
                    primary = true,
                    compact = true,
                    enabled = valid && (!onboarding || !draft.needsChatSetup()),
                    onClick = { reviewDestination { onSave(normalizedDraft) } }
                )
                Spacer(Modifier.width(4.dp))
            }
            LazyColumn(
                Modifier.weight(1f).imePadding().testTag("profile-editor-list"),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                if (onboarding || isNew && !illustrationOnly) item {
                    ConnectionGuide(draft, onboarding && !isNew && !isDirty, onNewService) { preset ->
                        keyVisible = false
                        showFullAddress = false
                        draft = preset
                    }
                }
                item {
                    EditorSection("连接信息", if (draft.baseUrl.trim().startsWith("http://", true))
                        "当前服务使用明文 HTTP，请仅在可信的本地网络使用。"
                        else if (quickConnection) draft.publicOrigin().orEmpty()
                        else "填写服务商提供的地址和密钥") {
                        AsterReveal(addressVisible, label = "profile-address") {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                EditorField(
                                    label = "配置名称",
                                    value = draft.name,
                                    onValue = { draft = draft.copy(name = it) },
                                    placeholder = if (illustrationOnly) "例如：剧情插图服务" else "例如：主对话 API",
                                    icon = Icons.Outlined.Badge
                                )
                                EditorField(
                                    label = "Base URL",
                                    value = draft.baseUrl,
                                    onValue = { draft = draft.copy(baseUrl = it, serverTrust = null, reviewLegacyCertificate = false, cachedModels = emptyList(), lastLatencyMs = null) },
                                    placeholder = "https://api.example.com",
                                    icon = Icons.Outlined.Language,
                                    supporting = if (validBaseUrl) "保存时会自动移除末尾 /" else "必须是包含完整主机的 http:// 或 https:// 地址",
                                    isError = draft.baseUrl.isNotBlank() && !validBaseUrl,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                                )
                            }
                        }
                        Column {
                            Text("API Key", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(7.dp))
                            val motionEnabled = LocalAsterMotionEnabled.current
                            AsterTextField(
                                value = draft.apiKey,
                                onValueChange = { draft = draft.copy(apiKey = it, cachedModels = emptyList(), lastLatencyMs = null) },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = when {
                                    keyNeedsReentry -> "请核对原凭据"
                                    illustrationOnly -> "填写绘图服务的密钥"
                                    quickConnection -> "填写服务商提供的密钥"
                                    else -> "可留空用于本地服务"
                                },
                                leadingIcon = { Icon(Icons.Outlined.Key, null, Modifier.size(19.dp)) },
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        AnimatedVisibility(
                                            visible = draft.apiKey.isNotEmpty(),
                                            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                                            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None
                                        ) {
                                            AsterIconButton(
                                                icon = Icons.Outlined.Close,
                                                contentDescription = "全部删除",
                                                onClick = { draft = draft.copy(apiKey = "", cachedModels = emptyList(), lastLatencyMs = null) },
                                                tint = MutedInk
                                            )
                                        }
                                        AsterIconButton(
                                            icon = if (keyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (keyVisible) "隐藏密钥" else "显示密钥",
                                            onClick = { keyVisible = !keyVisible },
                                            tint = MutedInk
                                        )
                                    }
                                },
                                visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                isError = keyNeedsReentry && draft.apiKey.isBlank(),
                                singleLine = true,
                                containerColor = Canvas
                            )
                            if (keyNeedsReentry) {
                                Text(
                                    "此配置的密钥或额外请求头暂时无法解密。请解锁设备后重试，或重新填写对应凭据。",
                                    color = Danger, style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                        if (quickConnection) {
                            TextButton(onClick = { showFullAddress = !showFullAddress }) {
                                Text(if (showFullAddress) "收起连接详情" else "编辑地址与协议", color = AccentInk)
                            }
                        }
                        if (!illustrationOnly) AsterReveal(addressVisible, label = "profile-format") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("接口格式", style = MaterialTheme.typography.labelLarge)
                                AsterSegmentedControl(
                                    labels = listOf("OpenAI", "Anthropic"),
                                    selectedIndex = if (draft.apiFormat == API_FORMAT_ANTHROPIC) 1 else 0,
                                    onSelect = { idx ->
                                        val next = if (idx == 1) API_FORMAT_ANTHROPIC else API_FORMAT_OPENAI
                                        if (next != draft.apiFormat) {
                                            draft = draft.copy(apiFormat = next, cachedModels = emptyList(), lastLatencyMs = null)
                                        }
                                    }
                                )
                                Text(
                                    if (draft.apiFormat == API_FORMAT_ANTHROPIC) {
                                        "非 GPT/Grok 模型使用 Messages；GPT/Grok 仍使用 Responses。"
                                    } else {
                                        "GPT/Grok 使用 Responses，其他模型使用 Chat Completions。"
                                    },
                                    color = MutedInk, style = MaterialTheme.typography.bodySmall
                                )
                            }
                        } else Text("使用支持 NAI 模型的 OpenAI Images 兼容服务。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                    }
                }
                item {
                    ConnectionEditorCard(
                        state = visibleState, canTest = testDisabledReason == null,
                        disabledReason = testDisabledReason,
                        onTest = {
                            reviewDestination {
                                val tested = draft.normalized()
                                testedConnection = tested
                                onTest(tested) { updated ->
                                    // A slow connection test must not overwrite edits made while it ran.
                                    if (draft.normalized().hasSameConnection(tested)) {
                                        draft = draft.copy(
                                            cachedModels = updated.cachedModels,
                                            lastLatencyMs = updated.lastLatencyMs,
                                            chatModel = if (draft.chatModel == tested.chatModel) updated.chatModel else draft.chatModel,
                                            imageModel = if (draft.imageModel == tested.imageModel) updated.imageModel else draft.imageModel,
                                            mangaAnalysisModel = if (draft.mangaAnalysisModel == tested.mangaAnalysisModel) updated.mangaAnalysisModel else draft.mangaAnalysisModel
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
                item {
                    if (illustrationOnly) {
                        EditorSection("绘图模型", "画面提炼始终使用该轮原对话模型。") {
                            Text(com.adong.adchat.data.CHAT_ILLUSTRATION_MODEL, color = Ink, style = MaterialTheme.typography.bodyMedium)
                            if (!isNew) Text("编辑共享服务也会影响使用它的其他功能；需要独立地址与密钥时，可新建专用服务。",
                                color = MutedInk, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        EditorSection("默认模型", "切换到此 API 时，会恢复这里保存的模型。") {
                            Text(
                                when {
                                    draft.usesResponses() -> "GPT / Grok · Responses"
                                    draft.usesAnthropicMessages() -> "Claude 等 · Anthropic Messages"
                                    else -> "其他模型 · Chat Completions"
                                },
                                color = MutedInk, style = MaterialTheme.typography.labelMedium)
                            EditorModelField("对话模型", draft.chatModel, availableModels.filterNot { isImageLikeModel(it.id) }.ifEmpty { availableModels }, { draft = draft.copy(chatModel = it) }, Icons.Outlined.Forum)
                            if (!onboarding) {
                                val limits = draft.modelContexts[draft.chatModel.trim()]
                                AsterPillButton(
                                    text = limits?.let { "上下文 ${it.windowTokens} · 输出 ${it.outputTokens} Token" } ?: "设置此模型的上下文长度",
                                    icon = Icons.Outlined.Tune,
                                    enabled = draft.chatModel.isNotBlank(),
                                    onClick = { contextEditor = true },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("按模型独立保存，普通对话与剧情共用。切换上方模型可编辑其他模型。", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                                EditorModelField("绘图模型（可选）", draft.imageModel, availableModels.filter { isImageLikeModel(it.id) }.ifEmpty { availableModels }, { draft = draft.copy(imageModel = it) }, Icons.Outlined.Palette)
                            }
                        }
                    }
                }
                if (!illustrationOnly && !onboarding) {
                    item {
                        SettingsDisclosure("连接与恢复", "断线续传与缓存兼容", Icons.Rounded.NetworkCheck) {
                            SettingSwitch(
                                title = "流式安全续传",
                                subtitle = "中途断线时最多自动续传一次；基于已生成内容继续，不会从头重跑",
                                checked = draft.autoResumeStream,
                                onCheckedChange = { draft = draft.copy(autoResumeStream = it) }
                            )
                            SettingSwitch("缓存兼容参数", "发送缓存标识；不兼容的网关可关闭，命中由服务端决定",
                                draft.promptCacheEnabled) { draft = draft.copy(promptCacheEnabled = it) }
                            Text(
                                "仅对连接重置、提前断流和瞬时网络错误生效。认证失败、额度不足及用户主动停止不会自动重试。",
                                color = MutedInk,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    item {
                        SettingsDisclosure("工具默认值", "联网搜索、创建文件；聊天中也可随时调整", Icons.Rounded.Build) {
                            val dedicatedOnly = !draft.usesResponses() && draft.chatModel.isDedicatedChatSearchModel() && !searchBackendConfigured
                            SettingSwitch(
                                title = "联网搜索",
                                subtitle = if (draft.usesResponses()) {
                                    "使用 Responses API 的 web_search 工具"
                                } else {
                                    "模型自主调用并发搜索工具（支持与 Skill / 创建文件同时开启）"
                                },
                                checked = draft.webSearchEnabled,
                                onCheckedChange = { enabled ->
                                    draft = draft.copy(
                                        webSearchEnabled = enabled,
                                        fileCreationEnabled = if (enabled && dedicatedOnly) false else draft.fileCreationEnabled
                                    )
                                }
                            )
                            SettingSwitch(
                                title = "创建文件",
                                subtitle = "允许模型创建 PDF、Word、Excel、PowerPoint、HTML 和文本文件",
                                checked = draft.fileCreationEnabled,
                                onCheckedChange = { enabled ->
                                    draft = draft.copy(
                                        fileCreationEnabled = enabled,
                                        webSearchEnabled = if (enabled && dedicatedOnly) false else draft.webSearchEnabled
                                    )
                                }
                            )
                            if (!draft.usesResponses()) {
                                Text(
                                    "Gemini、DeepSeek 等模型开启联网搜索后，将由模型自主生成多组搜索词并并发检索实时网页，可与 Skill 及创建文件同时使用。",
                                    color = MutedInk,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
                item {
                    SettingsDisclosure("高级设置", if (illustrationOnly) "绘图接口路径与请求头" else "绘图协议、接口路径与请求头", Icons.Rounded.Code) {
                        if (!illustrationOnly) {
                            Text("GPT 与 Grok 模型固定使用 Responses API，其他模型使用 Chat Completions；对话框右上角可查看当前请求使用的协议。",
                                color = MutedInk, style = MaterialTheme.typography.bodySmall)
                            Column {
                                Text("绘图协议", style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.height(7.dp))
                                val imageModes = listOf(
                                    IMAGE_API_MODE_AUTO to "自动识别",
                                    IMAGE_API_MODE_OPENAI to "OpenAI Images",
                                    IMAGE_API_MODE_GEMINI to "Gemini"
                                )
                                imageModes.forEach { (mode, name) ->
                                    val active = draft.imageApiMode == mode
                                    Row(Modifier.fillMaxWidth().clip(AsterShape.control)
                                        .background(if (active) AccentSoft else Color.Transparent)
                                        .clickable { draft = draft.copy(imageApiMode = mode) }
                                        .semantics { selected = active }
                                        .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        AsterCheckCircle(active, size = 20.dp)
                                        Text(name, color = Ink, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                Text(
                                    when (draft.imageApiMode) {
                                        IMAGE_API_MODE_GEMINI -> "通过 Chat Completions 的多模态输出绘图，支持参考图。"
                                        IMAGE_API_MODE_OPENAI -> "使用 OpenAI Images 兼容的生成和编辑接口。"
                                        else -> "自动识别 Gemini 图片模型，其他模型使用 OpenAI Images 兼容协议。"
                                    },
                                    color = MutedInk,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            EditorField("模型列表路径", draft.modelsPath, { draft = draft.copy(modelsPath = it, cachedModels = emptyList(), lastLatencyMs = null) }, "/v1/models", Icons.AutoMirrored.Outlined.List)
                            EditorField("Chat / Gemini 路径", draft.chatPath, { draft = draft.copy(chatPath = it) }, "/v1/chat/completions", Icons.AutoMirrored.Outlined.Chat)
                            EditorField("Responses 路径", draft.responsesPath, { draft = draft.copy(responsesPath = it) }, "/v1/responses", Icons.Outlined.Bolt)
                            if (draft.apiFormat == API_FORMAT_ANTHROPIC) {
                                EditorField("Messages 路径", draft.messagesPath, { draft = draft.copy(messagesPath = it) }, "/v1/messages", Icons.Outlined.Forum)
                            }
                        } else EditorField("模型列表路径", draft.modelsPath,
                            { draft = draft.copy(modelsPath = it, cachedModels = emptyList(), lastLatencyMs = null) }, "/v1/models", Icons.AutoMirrored.Outlined.List)
                        EditorField("绘图接口路径", draft.imagePath, { draft = draft.copy(imagePath = it) }, "/v1/images/generations", Icons.Outlined.Image)
                        if (!illustrationOnly) EditorField("参考图编辑路径", draft.imageEditPath, { draft = draft.copy(imageEditPath = it) }, "/v1/images/edits", Icons.Outlined.AutoFixHigh, supporting = "多图参考编辑接口路径（multipart）")
                        EditorField(
                            "额外请求头",
                            draft.extraHeaders,
                            { draft = draft.copy(extraHeaders = it, cachedModels = emptyList(), lastLatencyMs = null) },
                            "X-Header: value",
                            Icons.Outlined.DataObject,
                            supporting = invalidHeaders.firstOrNull()?.let { "请求头格式错误，请检查名称和值" }
                                ?: "每行一个 Header: value，空行会自动移除",
                            isError = invalidHeaders.isNotEmpty(),
                            minLines = 3
                        )
                    }
                }
                item { Spacer(Modifier.height(10.dp)) }
            }
        }
        if (confirmDiscard) {
            AdConfirmDialog(
                title = "放弃未保存的修改？",
                message = "返回后，本次对 API 配置的修改不会保留。",
                confirmLabel = "放弃",
                dismissLabel = "继续编辑",
                icon = Icons.AutoMirrored.Rounded.Undo,
                destructive = true,
                onConfirm = { confirmDiscard = false; onBack() },
                onDismiss = { confirmDiscard = false }
            )
        }
    }
}

@Composable
private fun ConnectionEditorCard(
    state: ConnectionUiState,
    canTest: Boolean,
    disabledReason: String?,
    onTest: () -> Unit
) {
    val tone = if (state.phase == ConnectionPhase.Error) Danger else MutedInk
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsterScene(state.title to (disabledReason ?: state.detail), "connection-state", Modifier.weight(1f)) { copy ->
                Column(Modifier.fillMaxWidth()) {
                    Text(copy.first, color = tone, style = MaterialTheme.typography.labelLarge)
                    Text(copy.second, color = tone, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.width(8.dp))
            AsterPillButton(
                text = if (state.phase == ConnectionPhase.Testing) "正在测试…" else "测试并同步",
                primary = true,
                compact = true,
                enabled = canTest && state.phase != ConnectionPhase.Testing,
                onClick = onTest
            )
        }
    }
}

@Composable
private fun SettingsDisclosure(
    title: String, summary: String, icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val toggleExpand = rememberAsterClick({ expanded = !expanded })
    val arrow by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (motionEnabled) AsterSpring.jelly() else snap(),
        label = "settings-disclosure-arrow"
    )
    Surface(
        color = Surface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth()
                    .appleSpringPressable(pressedScale = 0.985f, enableHaptics = false, interactionSource = interaction)
                    .clickable(interactionSource = interaction, indication = null, onClick = toggleExpand)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, Modifier.size(22.dp), tint = AccentInk)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = Ink)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MutedInk)
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    if (expanded) "收起" else "展开",
                    Modifier.graphicsLayer { rotationZ = if (motionEnabled) arrow else if (expanded) 180f else 0f },
                    tint = MutedInk
                )
            }
            AnimatedVisibility(
                expanded,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.editorial()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun StarIslandSettingsCard() {
    val context = LocalContext.current
    val night = LocalThemeDark.current
    val themeMode = LocalThemeMode.current
    // Re-read readiness whenever we come back from a permission settings page.
    var permissionTick by remember { mutableIntStateOf(0) }
    var enabled by remember { mutableStateOf(IslandPermissions.isEnabled(context)) }
    val runtime by IslandService.runState.collectAsState()
    val family = if (LocalThemeFamily.current == ThemeFamily.Liquid) THEME_FAMILY_LIQUID else THEME_FAMILY_PAPER
    var explainTouch by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val cancel = IslandPermissions.observeEnabled(context) { enabled = it }
        onDispose(cancel)
    }
    val touchHost by IslandTouchService.connectedHost.collectAsState()
    val touchCompatibilityEnabled = remember(permissionTick, touchHost) {
        IslandPermissions.isTouchCompatibilityEnabled(context)
    }
    val overlayReady = remember(permissionTick) { Settings.canDrawOverlays(context) }
    val notificationsReady = remember(permissionTick) { IslandPermissions.hasNotifications(context) }
    val ready = overlayReady && notificationsReady
    var notificationRequested by rememberSaveable { mutableStateOf(false) }
    var settingsLaunchError by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                permissionTick++
                settingsLaunchError = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationRequest = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { _ -> permissionTick++ }
    fun safeOpenSystemSettings(intent: Intent) {
        val opened = runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
        }
        settingsLaunchError = if (opened) null else "无法自动打开系统设置，请手动在系统设置中授予权限。"
    }
    fun requestMissingPermission() {
        when {
            !overlayReady -> safeOpenSystemSettings(IslandPermissions.overlaySettingsIntent(context))
            !notificationsReady && Build.VERSION.SDK_INT >= 33 -> {
                if (notificationRequested) {
                    safeOpenSystemSettings(IslandPermissions.notificationSettingsIntent(context))
                } else {
                    notificationRequested = true
                    runCatching { notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS) }
                        .onFailure { safeOpenSystemSettings(IslandPermissions.notificationSettingsIntent(context)) }
                }
            }
        }
    }
    val status = islandStatus(enabled, overlayReady, notificationsReady, runtime)
    fun start() {
        IslandService.start(context, night, followSystem = themeMode == THEME_MODE_SYSTEM, family = family)
    }
    LaunchedEffect(enabled, ready, permissionTick, night, themeMode, family) {
        if (enabled && ready) start() else IslandService.stop(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StarIslandUsageDemo()
        SettingSwitch(
            title = "启用星岛",
            subtitle = "点按入口处理复制的内容。长按屏幕提问需要单独授权。",
            checked = enabled,
            onCheckedChange = { want ->
                enabled = want
                IslandPermissions.setEnabled(context, want)
                if (!want) IslandService.stop(context)
            }
        )
        AsterScene(status, "island-status", Modifier.fillMaxWidth()) { state ->
            val failed = state == IslandStatus.Blocked || state == IslandStatus.MissingWindow
            val healthy = state == IslandStatus.Visible || state == IslandStatus.Hidden
            val color = when {
                failed -> Danger
                healthy -> Sage
                state == IslandStatus.Off -> MutedInk
                else -> AccentInk
            }
            Column(Modifier.fillMaxWidth().background(SurfaceInset, AsterShape.content)
                .padding(15.dp).testTag("island-status").semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(if (healthy) Icons.Rounded.CheckCircle else if (failed) Icons.Rounded.ErrorOutline
                        else Icons.Rounded.Info, null, Modifier.size(20.dp), tint = color)
                    Text(state.title, color = color, style = MaterialTheme.typography.titleSmall)
                }
                Text(state.hint, color = MutedInk, style = MaterialTheme.typography.bodyMedium)
            }
        }
        AsterReveal(enabled && !ready, label = "island-permissions") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("悬浮窗 ${if (overlayReady) "已允许" else "待授权"}   ·   通知 ${if (notificationsReady) "已允许" else "待授权"}",
                    style = MaterialTheme.typography.labelMedium, color = MutedInk)
                AsterPillButton(
                    text = if (!overlayReady) "授权悬浮窗" else "授权通知，完成开启",
                    primary = true, onClick = ::requestMissingPermission, modifier = Modifier.fillMaxWidth()
                )
            }
        }
        AsterReveal(status == IslandStatus.Blocked || status == IslandStatus.MissingWindow, label = "island-retry") {
            AsterPillButton("重新启动星岛", ::start, Modifier.fillMaxWidth(), primary = true, icon = Icons.Rounded.Refresh)
        }
        HorizontalDivider(color = Hairline)
        SettingSwitch(
            title = "触摸兼容与屏幕提问",
            subtitle = "可选。用于改善点按和长按框选。仅在发送时把选区提供给模型服务。",
            checked = touchCompatibilityEnabled,
            onCheckedChange = { want ->
                if (want) explainTouch = true
                else if (touchHost != null) touchHost?.disableSelf()
                else safeOpenSystemSettings(IslandPermissions.touchCompatibilitySettingsIntent())
            }
        )
        AsterReveal(touchCompatibilityEnabled && touchHost == null, label = "island-waiting-host") {
            AsterPillButton("等待系统连接，检查无障碍服务", {
                safeOpenSystemSettings(IslandPermissions.touchCompatibilitySettingsIntent())
            }, Modifier.fillMaxWidth())
        }
        AsterReveal(!touchCompatibilityEnabled, label = "island-optional") {
            Text("普通星岛无需开启无障碍服务。屏幕提问需要 Android 11 或更高版本。",
                color = MutedInk, style = MaterialTheme.typography.bodySmall)
        }
        AsterReveal(settingsLaunchError != null, label = "island-error") {
            Text(settingsLaunchError.orEmpty(), color = Danger, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (explainTouch) AdConfirmDialog(
        title = "开启触摸兼容？",
        message = "系统会打开无障碍设置。Aster 使用窗口和状态栏信息判断何时隐藏入口，并在你主动长按时截取当前画面供框选。只在确认发送后上传选区。请避开密码、验证码等敏感内容。",
        confirmLabel = "前往设置", dismissLabel = "暂不开启", icon = Icons.Rounded.TouchApp,
        onConfirm = { explainTouch = false; safeOpenSystemSettings(IslandPermissions.touchCompatibilitySettingsIntent()) },
        onDismiss = { explainTouch = false }
    )
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val handleToggle = rememberAsterClick({ onCheckedChange(!checked) })
    Row(
        Modifier
            .fillMaxWidth()
            .appleSpringPressable(
                pressedScale = 0.985f,
                enabled = enabled,
                enableHaptics = false,
                interactionSource = interaction
            )
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = handleToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) Ink else MutedInk
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MutedInk)
        }
        AsterSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun EditorSection(title: String, description: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(description, color = MutedInk, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        Surface(
            color = Surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, Hairline.copy(alpha = 0.75f))
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(15.dp), content = content)
        }
    }
}

@Composable
private fun EditorField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    supporting: String? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    minLines: Int = 1
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(7.dp))
        AsterTextField(
            value = value,
            onValueChange = onValue,
            modifier = Modifier.fillMaxWidth(),
            placeholder = placeholder,
            leadingIcon = { Icon(icon, null, Modifier.size(19.dp)) },
            singleLine = minLines == 1,
            minLines = minLines,
            maxLines = if (minLines == 1) 1 else minLines + 3,
            isError = isError,
            keyboardOptions = keyboardOptions,
            containerColor = Canvas
        )
        supporting?.let {
            Text(
                it,
                Modifier.padding(start = 4.dp, top = 5.dp),
                color = if (isError || it.startsWith("必须") || it.startsWith("格式错误")) Danger else MutedInk,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun EditorModelField(label: String, value: String, models: List<ApiModel>, onValue: (String) -> Unit, icon: ImageVector) {
    var showSheet by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(
                if (models.isNotEmpty()) "${models.size} 个已同步" else "可手动填写",
                color = MutedInk,
                style = MaterialTheme.typography.labelMedium
            )
        }
        Spacer(Modifier.height(7.dp))
        AsterTextField(
            value = value,
            onValueChange = onValue,
            modifier = Modifier.fillMaxWidth(),
            placeholder = "填写模型 ID",
            leadingIcon = { Icon(icon, null, Modifier.size(20.dp), tint = MutedInk) },
            trailingIcon = if (models.isNotEmpty()) {
                {
                    AsterIconButton(
                        icon = Icons.Rounded.UnfoldMore,
                        contentDescription = "选择已同步模型",
                        onClick = { showSheet = true },
                        tint = AccentInk
                    )
                }
            } else null,
            singleLine = true,
            containerColor = Canvas
        )
    }
    if (showSheet) {
        AdSelectionSheet(
            title = label,
            subtitle = "从已同步的模型中选择，也可继续手动填写",
            options = models.map { model -> AdChoiceOption(model.id, model.id, model.ownedBy, Icons.Rounded.ViewInAr, if (model.id == value) "当前" else null) },
            selectedId = value,
            onSelect = { onValue(it.id); showSheet = false },
            onDismiss = { showSheet = false },
            searchPlaceholder = "搜索模型 ID",
            headerIcon = Icons.Rounded.ModelTraining
        )
    }
}

@Composable
private fun StatusBadge(text: String, background: Color, content: Color) {
    Surface(color = background, contentColor = content, shape = CircleShape) { Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium) }
}

/** 外观/家族卡片：卡内是各主题输入条的缩微模型，「跟随系统」并排画明暗两半。 */
@Composable
private fun ThemeModeCard(
    label: String,
    mode: String,
    palette: com.adong.adchat.ui.theme.AsterPalette?,
    currentMode: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    family: ThemeFamily = ThemeFamily.Paper
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val isSelected = currentMode == mode
    val interaction = remember { MutableInteractionSource() }
    val mirror = LocalThemeMirror.current
    val screen = LocalView.current
    val origin = remember { floatArrayOf(0f) }
    val paper = Canvas.toArgb()
    val handleSelect = rememberAsterClick({
        if (!isSelected) {
            mirror?.prepare(screen, origin[0], paper)
            onSelect(mode)
        }
    })
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) Accent else Hairline.copy(alpha = 0.55f),
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "theme-card-border"
    )
    Column(modifier.onGloballyPositioned { origin[0] = it.boundsInRoot().center.x }
        .selectable(selected = isSelected, interactionSource = interaction, indication = null,
            role = androidx.compose.ui.semantics.Role.RadioButton, onClick = handleSelect)
        .semantics { stateDescription = if (isSelected) "已选择" else "未选择" }) {
        Surface(
            color = Canvas,
            shape = AsterShape.control,
            border = BorderStroke(2.dp, borderColor),
            modifier = Modifier.fillMaxWidth()
                .appleSpringPressable(pressedScale = 0.975f, enableHaptics = false, interactionSource = interaction)
        ) {
            if (palette == null) {
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniComposer(asterPaletteFor(family, dark = false), Modifier.weight(1f), family)
                    MiniComposer(asterPaletteFor(family, dark = true), Modifier.weight(1f), family)
                }
            } else {
                MiniComposer(palette, Modifier.fillMaxWidth().padding(8.dp), family)
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isSelected) AccentInk else MutedInk,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 7.dp)
        )
    }
}

@Composable
private fun MiniComposer(
    palette: com.adong.adchat.ui.theme.AsterPalette,
    modifier: Modifier = Modifier,
    family: ThemeFamily = ThemeFamily.Paper
) {
    val glass = asterGlassStyleFor(family, dark = palette == asterPaletteFor(family, dark = true))
    Column(
        modifier.height(72.dp).clip(RoundedCornerShape(10.dp))
            .then(
                if (glass != null) Modifier.drawBehind { drawAsterBackdrop(palette, glass) }
                else Modifier.background(palette.canvas)
            )
            .padding(5.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(Modifier.fillMaxWidth(.65f).height(5.dp).clip(CircleShape).background(palette.mutedInk.copy(alpha = .4f)))
        Box(Modifier.fillMaxWidth(.85f).height(5.dp).clip(CircleShape).background(palette.hairline))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp))
                .then(
                    if (glass != null) Modifier.asterGlass(RoundedCornerShape(7.dp), style = glass, backdrop = true)
                    else Modifier.background(palette.surface)
                )
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(palette.mutedInk.copy(alpha = .45f)))
            Box(Modifier.size(9.dp).clip(CircleShape).background(palette.accent))
        }
    }
}

private fun ApiProfile.hasSameConnection(other: ApiProfile): Boolean =
    baseUrl == other.baseUrl && apiKey == other.apiKey && modelsPath == other.modelsPath &&
        extraHeaders == other.extraHeaders && apiFormat == other.apiFormat && serverTrust == other.serverTrust
