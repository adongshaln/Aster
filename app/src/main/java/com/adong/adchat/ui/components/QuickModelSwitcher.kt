package com.adong.adchat.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ApiModel
import com.adong.adchat.data.ModelCatalogCopy
import com.adong.adchat.ui.ConnectionPhase
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.theme.*
import java.util.Locale
import kotlinx.coroutines.launch

enum class RouteKind { Chat, Image, Analysis }

private val IMAGE_LIKE_MODEL_KEYWORDS = listOf(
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
)

/** Shared Chat/Draw model classification predicate used by QuickModelSwitcher and SettingsScreen. */
fun isImageLikeModel(id: String): Boolean {
    val normalized = id.trim().lowercase(Locale.ROOT)
    if (normalized.isEmpty()) return false
    return IMAGE_LIKE_MODEL_KEYWORDS.any(normalized::contains)
}

internal fun sheetBodyNestedScrollBlocker(): NestedScrollConnection = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(0f, available.y)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(0f, available.y)
}

internal fun modelListMaxHeight(screenHeight: Dp): Dp = (screenHeight * 0.56f).coerceIn(280.dp, 520.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickModelSwitcher(
    kind: RouteKind,
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onManageApis: () -> Unit,
    routeProfileId: String? = null,
    routeModel: String? = null,
    onSelectChatModel: ((String, String) -> Unit)? = null,
    modelSelectionEnabled: Boolean = true
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var selectedProfileId by remember {
        mutableStateOf(routeProfileId ?: when (kind) {
            RouteKind.Chat -> vm.chatProfile.id
            RouteKind.Image -> vm.imageProfile.id
            RouteKind.Analysis -> vm.mangaAnalysisProfile.id
        })
    }
    var query by remember { mutableStateOf("") }
    val selectedProfile = vm.profiles.firstOrNull { it.id == selectedProfileId } ?: vm.profiles.first()
    val profileListState = rememberLazyListState()
    LaunchedEffect(Unit) {
        vm.profiles.indexOfFirst { it.id == selectedProfileId }.takeIf { it > 0 }?.let { profileListState.scrollToItem(it) }
    }
    val cached = vm.modelsFor(selectedProfile.id)
    val activeProfileId = routeProfileId ?: when (kind) {
        RouteKind.Chat -> vm.chatProfile.id
        RouteKind.Image -> vm.imageProfile.id
        RouteKind.Analysis -> vm.mangaAnalysisProfile.id
    }
    val activeModel = routeModel ?: when (kind) {
        RouteKind.Chat -> vm.chatProfile.chatModel
        RouteKind.Image -> vm.imageProfile.imageModel
        RouteKind.Analysis -> vm.mangaAnalysisProfile.mangaAnalysisModel
    }
    val configuredModel = when {
        selectedProfile.id == activeProfileId -> activeModel
        kind == RouteKind.Chat -> selectedProfile.chatModel
        kind == RouteKind.Image -> selectedProfile.imageModel
        else -> selectedProfile.mangaAnalysisModel.ifBlank { selectedProfile.chatModel }
    }
    val allModels = remember(cached, kind, configuredModel) {
        val filteredByKind = when (kind) {
            RouteKind.Chat -> cached.filterNot { isImageLikeModel(it.id) }.ifEmpty { cached }
            RouteKind.Image -> cached.filter { isImageLikeModel(it.id) }.ifEmpty { cached }
            RouteKind.Analysis -> cached
        }
        buildList {
            if (configuredModel.isNotBlank() && filteredByKind.none { it.id == configuredModel }) {
                add(ApiModel(configuredModel, "当前配置"))
            }
            addAll(filteredByKind)
        }.distinctBy { it.id }
    }
    val models = remember(allModels, query) {
        val q = query.trim()
        if (q.isBlank()) allModels
        else allModels.filter { it.id.contains(q, ignoreCase = true) || it.ownedBy.contains(q, ignoreCase = true) }
    }
    val modelListState = rememberLazyListState()
    val maximumModelListHeight = modelListMaxHeight(LocalConfiguration.current.screenHeightDp.dp)
    LaunchedEffect(selectedProfileId) {
        if (query.isBlank()) {
            val selectedIdx = models.indexOfFirst { it.id == configuredModel }
            modelListState.requestScrollToItem((selectedIdx - 1).coerceAtLeast(0))
        }
    }
    fun updateQuery(value: String) {
        if (query == value) return
        query = value
        modelListState.requestScrollToItem(0)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var dismissing by remember { mutableStateOf(false) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    fun dismissAnimated(after: () -> Unit = {}) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            runCatching { sheetState.hide() }
            latestOnDismiss()
            after()
        }
    }
    ModalBottomSheet(
        onDismissRequest = {
            if (!dismissing) {
                dismissing = true
                latestOnDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = Canvas,
        shape = AsterShape.sheet,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 32.dp, height = 4.dp, color = Hairline) }
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            val subtitle = when (kind) {
                RouteKind.Chat -> "切换后作用于之后的对话"
                RouteKind.Image -> "先确认 API 路由，再选择模型"
                RouteKind.Analysis -> "用于理解多页设定并整理逐页译文"
            }
            AsterSheetHeader(
                title = when (kind) {
                    RouteKind.Chat -> "选择对话模型"
                    RouteKind.Image -> "选择绘图模型"
                    RouteKind.Analysis -> "选择漫画辅助模型"
                },
                subtitle = subtitle,
                icon = when (kind) {
                    RouteKind.Chat -> Icons.Rounded.Hub
                    RouteKind.Image -> Icons.Rounded.Palette
                    RouteKind.Analysis -> Icons.Rounded.Psychology
                },
                onDismiss = { dismissAnimated() }
            )
        }
        // The lists consume their own gestures first. The body absorbs vertical leftovers and drags
        // that start outside a scrollable, while the header and handle can still drag the sheet.
        Column(
            Modifier
                .fillMaxWidth()
                .nestedScroll(remember { sheetBodyNestedScrollBlocker() })
                .draggable(state = rememberDraggableState {}, orientation = Orientation.Vertical)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("服务", style = MaterialTheme.typography.labelMedium, color = MutedInk, modifier = Modifier.weight(1f))
                Text("${vm.profiles.size} 个配置", color = MutedInk, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(9.dp))
            LazyRow(state = profileListState, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                items(vm.profiles, key = { it.id }) { profile ->
                    val selected = profile.id == selectedProfileId
                    val connection = vm.connectionFor(profile.id)
                    val verified = connection.phase == ConnectionPhase.Success
                    val profileInteraction = remember(profile.id) { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    val cardFill by animateColorAsState(
                        if (selected) Surface else SurfaceInset.copy(alpha = 0.55f),
                        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
                        label = "profile-card-fill"
                    )
                    val borderColor by animateColorAsState(
                        if (selected) Ink.copy(alpha = 0.28f) else Hairline.copy(alpha = 0.45f),
                        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
                        label = "profile-card-border"
                    )
                    Surface(
                        onClick = rememberAsterClick({
                            if (profile.id == selectedProfileId) {
                                updateQuery("")
                            } else {
                                selectedProfileId = profile.id
                                query = ""
                            }
                        }),
                        interactionSource = profileInteraction,
                        color = cardFill,
                        contentColor = Ink,
                        border = BorderStroke(if (selected) 1.dp else 0.7.dp, borderColor),
                        shape = AsterShape.card,
                        modifier = Modifier
                            .width(188.dp)
                            .appleSpringPressable(pressedScale = 0.97f, enableHaptics = false, interactionSource = profileInteraction)
                    ) {
                        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Dns, null, Modifier.size(18.dp), tint = if (selected) AccentInk else MutedInk)
                            Column(Modifier.weight(1f)) {
                                Text(profile.name, style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when (connection.phase) {
                                                    ConnectionPhase.Success -> Sage
                                                    ConnectionPhase.Error -> Danger
                                                    else -> MutedInk.copy(alpha = 0.45f)
                                                }
                                            )
                                    )
                                    Text(
                                        if (verified) "连接可用" else connection.title,
                                        color = if (verified) Sage else MutedInk,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (selected) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Accent)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("可用模型", style = MaterialTheme.typography.labelLarge)
                    Text(selectedProfile.name, color = MutedInk, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Surface(color = Surface, shape = CircleShape) {
                    Text("${allModels.size}", Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = MutedInk, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (allModels.size >= 6) {
                Spacer(Modifier.height(10.dp))
                AsterTextField(
                    value = query,
                    onValueChange = ::updateQuery,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "搜索模型 ID",
                    showClearButton = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = MutedInk) },
                    shape = AsterShape.content
                )
            }
            Spacer(Modifier.height(10.dp))
            if (models.isEmpty()) {
                AsterEmptyState(
                    icon = if (allModels.isEmpty()) Icons.Rounded.CloudSync else Icons.Rounded.SearchOff,
                    title = if (allModels.isEmpty()) "还没有可选模型" else "没有匹配的模型",
                    description = if (allModels.isEmpty()) "请在 API 管理中测试连接并同步模型" else "尝试更短的关键词",
                    modifier = Modifier.weight(1f, fill = false).padding(vertical = 4.dp)
                )
            } else {
                val nowMs = remember { System.currentTimeMillis() }
                LazyColumn(
                    state = modelListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = maximumModelListHeight),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(models, key = { it.id }) { model ->
                        val selected = selectedProfile.id == activeProfileId && model.id == activeModel
                        val description = remember(model.id, selectedProfile.name) {
                            ModelCatalogCopy.descriptionFor(model.id, model.ownedBy, selectedProfile.name)
                        }
                        val peakRate = remember(model.id, nowMs / 60_000L) {
                            ModelCatalogCopy.peakRateBadgeFor(model.id, nowMs)
                        }
                        val modelInteraction = remember(model.id) { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        val rowFill by animateColorAsState(
                            if (selected) Surface else Color.Transparent,
                            AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
                            label = "model-row-fill"
                        )
                        Column(Modifier.animateItem()) {
                            Surface(
                                enabled = modelSelectionEnabled && !dismissing,
                                interactionSource = modelInteraction,
                                onClick = rememberAsterClick({
                                    if (dismissing) return@rememberAsterClick
                                    when (kind) {
                                        RouteKind.Chat -> (onSelectChatModel ?: vm::selectChatModel)(selectedProfile.id, model.id)
                                        RouteKind.Image -> vm.selectImageModel(selectedProfile.id, model.id)
                                        RouteKind.Analysis -> vm.selectMangaAnalysisModel(selectedProfile.id, model.id)
                                    }
                                    dismissAnimated()
                                }, modelSelectionEnabled && !dismissing),
                                color = rowFill,
                                contentColor = Ink,
                                border = if (selected) BorderStroke(0.8.dp, Hairline) else null,
                                shape = AsterShape.card,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .appleSpringPressable(
                                        pressedScale = 0.98f,
                                        enabled = modelSelectionEnabled,
                                        enableHaptics = false,
                                        interactionSource = modelInteraction
                                    )
                            ) {
                                Row(
                                    Modifier
                                        .padding(horizontal = 13.dp, vertical = 12.dp)
                                        .alpha(if (modelSelectionEnabled) 1f else .38f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsterModelBrandIcon(
                                        modelId = model.id,
                                        modelName = model.ownedBy,
                                        fallbackIcon = if (kind == RouteKind.Image) Icons.Rounded.Image else Icons.Rounded.ModelTraining,
                                        containerSize = 40.dp,
                                        iconSize = 22.dp,
                                        selected = selected
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            AsterModelCombineLabel(
                                                modelId = model.id,
                                                displayText = model.id,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                lockupHeight = 16.5.dp,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (peakRate != null) {
                                                Spacer(Modifier.width(6.dp))
                                                AsterPeakRateBadge(state = peakRate)
                                            }
                                        }
                                        if (!description.isNullOrBlank()) {
                                            Spacer(Modifier.height(3.dp))
                                            Text(
                                                description,
                                                color = MutedInk,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        } else {
                                            Text(
                                                model.ownedBy.ifBlank { selectedProfile.name },
                                                color = MutedInk,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (selected) {
                                        Surface(
                                            color = AccentSoft,
                                            contentColor = AccentInk,
                                            border = BorderStroke(0.8.dp, Accent.copy(alpha = 0.35f)),
                                            shape = CircleShape
                                        ) {
                                            Row(Modifier.padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.Check, null, Modifier.size(14.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Text("当前", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    } else {
                                        Icon(Icons.Rounded.ChevronRight, null, tint = MutedInk)
                                    }
                                }
                            }
                            if (kind == RouteKind.Chat && selected) {
                                ModelContextPresets(
                                    selectedProfile.id,
                                    model.id,
                                    selectedProfile.modelContexts[model.id],
                                    { vm.setModelContextWindow(selectedProfile.id, model.id, it) }
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            AsterPillButton(
                text = "管理 API 与模型",
                icon = Icons.Rounded.Settings,
                onClick = { dismissAnimated(onManageApis) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}
