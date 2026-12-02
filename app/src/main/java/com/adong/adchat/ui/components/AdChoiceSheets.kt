package com.adong.adchat.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.launch

data class AdChoiceOption(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val icon: ImageVector? = null,
    val badge: String? = null
)

data class AdActionOption(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val icon: ImageVector,
    val destructive: Boolean = false,
    val enabled: Boolean = true
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdSelectionSheet(
    title: String,
    subtitle: String,
    options: List<AdChoiceOption>,
    selectedId: String?,
    onSelect: (AdChoiceOption) -> Unit,
    onDismiss: () -> Unit,
    searchPlaceholder: String = "搜索",
    searchEnabled: Boolean = options.size >= 8,
    headerIcon: ImageVector? = null
) {
    var query by remember(title) { mutableStateOf("") }
    val visible = remember(options, query) {
        if (query.isBlank()) options
        else options.filter { option ->
            option.title.contains(query.trim(), ignoreCase = true) ||
                option.subtitle?.contains(query.trim(), ignoreCase = true) == true
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var dismissing by remember { mutableStateOf(false) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnSelect by rememberUpdatedState(onSelect)
    fun dismissAnimated(after: () -> Unit = { latestOnDismiss() }) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            runCatching { sheetState.hide() }
            after()
        }
    }
    val listState = rememberLazyListState()
    // Reopening starts at the current choice; searching always starts at the first result.
    LaunchedEffect(query, selectedId, options.map { it.id }) {
        val index = if (query.isBlank()) visible.indexOfFirst { it.id == selectedId }.coerceAtLeast(0) else 0
        if (visible.isNotEmpty()) listState.scrollToItem(index)
    }
    val maximumHeight = LocalConfiguration.current.screenHeightDp.dp * .85f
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
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maximumHeight)
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                AsterSheetHeader(title, subtitle, headerIcon, { dismissAnimated() })
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .asterSheetBodyGestures()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp)
            ) {
                if (searchEnabled) {
                    Spacer(Modifier.height(14.dp))
                    AsterTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = searchPlaceholder,
                        showClearButton = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = MutedInk) },
                        shape = AsterShape.content
                    )
                }
                Spacer(Modifier.height(14.dp))
                if (visible.isEmpty()) {
                    AsterEmptyState(
                        icon = Icons.Rounded.Search,
                        title = "没有匹配项",
                        description = "试试其他关键词",
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(visible, key = { it.id }) { option ->
                            val selected = option.id == selectedId
                            ChoiceRow(
                                option = option,
                                selected = selected,
                                modifier = Modifier.animateItem(),
                                onClick = { dismissAnimated { latestOnSelect(option) } }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdActionSheet(
    title: String,
    subtitle: String,
    actions: List<AdActionOption>,
    onAction: (AdActionOption) -> Unit,
    onDismiss: () -> Unit,
    headerIcon: ImageVector? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var dismissing by remember { mutableStateOf(false) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnAction by rememberUpdatedState(onAction)
    fun dismissAnimated(after: () -> Unit = { latestOnDismiss() }) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            runCatching { sheetState.hide() }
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
            AsterSheetHeader(title, subtitle, headerIcon, { dismissAnimated() })
        }
        Column(
            Modifier
                .fillMaxWidth()
                .asterSheetBodyGestures()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            actions.forEach { action ->
                val actionInteraction = remember(action.id) { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val actionColor = when {
                    !action.enabled -> Ink.copy(alpha = .38f)
                    action.destructive -> OnDangerSoft
                    else -> Ink
                }
                val subtitleColor = when {
                    !action.enabled -> Ink.copy(alpha = .38f)
                    action.destructive -> OnDangerSoft
                    else -> MutedInk
                }
                Surface(
                    onClick = rememberAsterClick({ dismissAnimated { latestOnAction(action) } }, action.enabled),
                    enabled = action.enabled,
                    interactionSource = actionInteraction,
                    color = if (action.destructive) DangerSoft else Surface,
                    contentColor = actionColor,
                    border = BorderStroke(1.dp, if (action.destructive) Danger.copy(alpha = 0.28f) else Hairline.copy(alpha = 0.7f)),
                    shape = AsterShape.card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .appleSpringPressable(
                            pressedScale = 0.975f,
                            enabled = action.enabled,
                            enableHaptics = false,
                            interactionSource = actionInteraction
                        )
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(AsterShape.control)
                                .background(if (action.destructive) Danger.copy(alpha = .08f).compositeOver(DangerSoft) else Canvas),
                            contentAlignment = Alignment.Center
                        ) { Icon(action.icon, null, Modifier.size(20.dp), tint = actionColor) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(action.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            action.subtitle?.let { Text(it, color = subtitleColor, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AsterSheetHeader(title: String, subtitle: String, icon: ImageVector?, onDismiss: () -> Unit) {
    val closeInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(SurfaceInset),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, Modifier.size(19.dp), tint = AccentInk) }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = MutedInk, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 3.dp))
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            onClick = rememberAsterClick(onDismiss),
            interactionSource = closeInteraction,
            color = Surface,
            contentColor = MutedInk,
            shape = CircleShape,
            modifier = Modifier
                .size(48.dp)
                .appleSpringPressable(pressedScale = 0.94f, enableHaptics = false, interactionSource = closeInteraction)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "关闭", Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    option: AdChoiceOption,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val colorSpec = AsterSpring.motion<androidx.compose.ui.graphics.Color>(motionEnabled) { AsterSpring.editorial() }
    val container by animateColorAsState(if (selected) AccentSoft else Surface, colorSpec, label = "choiceContainer")
    val iconContainer by animateColorAsState(if (selected) Surface else Canvas, colorSpec, label = "choiceIconContainer")
    val iconTint by animateColorAsState(if (selected) OnAccentSoft else MutedInk, colorSpec, label = "choiceIconTint")
    val indicator by animateColorAsState(if (selected) Accent else Hairline, colorSpec, label = "choiceIndicator")
    val brand = remember(option.id, option.title) { com.adong.adchat.data.ModelCatalogCopy.brandFor(option.id, option.title) }
    val modelDesc = remember(option.id, option.title) { com.adong.adchat.data.ModelCatalogCopy.descriptionFor(option.id, option.title) }
    val peakRate = remember(option.id) { com.adong.adchat.data.ModelCatalogCopy.peakRateBadgeFor(option.id) }
    val choiceInteraction = remember(option.id) { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(
        selected = selected,
        onClick = rememberAsterClick(onClick),
        interactionSource = choiceInteraction,
        color = container,
        contentColor = Ink,
        border = BorderStroke(1.dp, if (selected) Accent.copy(alpha = .35f) else Hairline.copy(alpha = .6f)),
        shape = AsterShape.card,
        modifier = modifier
            .fillMaxWidth()
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = choiceInteraction)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (brand != null) {
                AsterModelBrandIcon(
                    modelId = option.id,
                    modelName = option.title,
                    containerSize = 40.dp,
                    iconSize = 22.dp,
                    selected = selected
                )
                Spacer(Modifier.width(12.dp))
            } else if (option.icon != null) {
                Box(
                    Modifier.size(40.dp).clip(AsterShape.control).background(iconContainer),
                    contentAlignment = Alignment.Center
                ) { Icon(option.icon, null, Modifier.size(20.dp), tint = iconTint) }
                Spacer(Modifier.width(12.dp))
            } else {
                Box(Modifier.size(8.dp).clip(CircleShape).background(indicator))
                Spacer(Modifier.width(13.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (brand != null) {
                        AsterModelCombineLabel(
                            modelId = option.id,
                            displayText = option.title,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            lockupHeight = 16.5.dp,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    } else {
                        Text(
                            option.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    if (peakRate != null) {
                        Spacer(Modifier.width(6.dp))
                        AsterPeakRateBadge(state = peakRate)
                    }
                    option.badge?.let {
                        Spacer(Modifier.width(6.dp))
                        Surface(color = if (selected) Surface else Canvas, shape = CircleShape) {
                            Text(it, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), color = if (selected) OnAccentSoft else MutedInk, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                val displaySub = modelDesc ?: option.subtitle
                displaySub?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(it, color = MutedInk, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(10.dp))
            AsterCheckCircle(selected = selected, size = 26.dp)
        }
    }
}
