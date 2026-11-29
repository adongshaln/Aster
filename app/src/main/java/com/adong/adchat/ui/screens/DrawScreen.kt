package com.adong.adchat.ui.screens

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import kotlin.math.abs
import com.adong.adchat.BuildConfig
import com.adong.adchat.data.ArtworkCollection
import com.adong.adchat.data.GeneratedImage
import com.adong.adchat.data.ReferenceImageAttachment
import com.adong.adchat.data.groupArtworkCollections
import com.adong.adchat.ui.ImageGenerationPhase
import com.adong.adchat.ui.ImageWorkflow
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.components.AdConfirmDialog
import com.adong.adchat.ui.components.QuickModelSwitcher
import com.adong.adchat.ui.components.RouteKind
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private class DrawBoundsRef(var rect: Rect? = null)

private val StringSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() }
)

private sealed interface DrawGalleryEntry {
    val key: String
    val contentType: String

    data class SeriesHeader(
        val collection: ArtworkCollection,
        val expanded: Boolean
    ) : DrawGalleryEntry {
        override val key: String = collection.key
        override val contentType: String = "artwork-series"
    }

    data class SingleArtwork(
        val image: GeneratedImage,
        val fromSeries: Boolean = false
    ) : DrawGalleryEntry {
        override val key: String = "artwork:${image.id}"
        override val contentType: String = "artwork"
    }
}

@Composable
fun DrawScreen(vm: MainViewModel, onOpenDrawer: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showSwitcher by remember { mutableStateOf(false) }
    var showAnalysisSwitcher by remember { mutableStateOf(false) }
    var selectedArtwork by remember { mutableStateOf<Pair<GeneratedImage, Rect?>?>(null) }
    var previewReference by remember { mutableStateOf<Pair<ReferenceImageAttachment, Rect?>?>(null) }
    var replacingReferenceId by remember { mutableStateOf<String?>(null) }
    var deleteCandidate by remember { mutableStateOf<GeneratedImage?>(null) }
    var observedImageCount by remember { mutableIntStateOf(vm.images.size) }
    var promptFocused by remember { mutableStateOf(false) }
    var expandedSeriesIds by rememberSaveable(stateSaver = StringSetSaver) { mutableStateOf(emptySet<String>()) }
    var seriesSaveProgress by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val galleryCollections by remember { derivedStateOf { groupArtworkCollections(vm.images.toList()) } }
    val galleryEntries by remember {
        derivedStateOf {
            buildList {
                galleryCollections.forEach { collection ->
                    if (collection.isSeries) {
                        val expanded = collection.seriesId in expandedSeriesIds
                        add(DrawGalleryEntry.SeriesHeader(collection, expanded))
                        if (expanded) {
                            collection.images.forEach { image ->
                                add(DrawGalleryEntry.SingleArtwork(image, fromSeries = true))
                            }
                        }
                    } else {
                        collection.images.firstOrNull()?.let { image ->
                            add(DrawGalleryEntry.SingleArtwork(image, fromSeries = false))
                        }
                    }
                }
            }
        }
    }
    val referencePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(2)) { uris ->
        if (uris.isNotEmpty()) vm.attachReferenceImages(uris)
    }
    val mangaReferencePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isNotEmpty()) vm.attachReferenceImages(uris)
    }
    val mangaAppendPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isNotEmpty()) vm.appendReferenceImages(uris)
    }
    val singleReferencePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val replacementId = replacingReferenceId
        replacingReferenceId = null
        if (uri != null) {
            if (replacementId == null) vm.addReferenceImage(uri) else vm.replaceReferenceImage(replacementId, uri)
        }
    }

    LaunchedEffect(vm.images.size) {
        val newArtworkAdded = vm.images.size > observedImageCount
        observedImageCount = vm.images.size
        if (newArtworkAdded && !promptFocused && listState.firstVisibleItemIndex <= 3 && !listState.isScrollInProgress) {
            withFrameNanos { }
            listState.scrollToItem(3)
        }
    }

    fun saveSeries(collection: ArtworkCollection) {
        val seriesId = collection.seriesId
        if (seriesSaveProgress[seriesId]?.startsWith("保存中") == true) return
        val images = collection.images
        if (images.isEmpty()) return
        scope.launch {
            images.forEachIndexed { index, image ->
                seriesSaveProgress = seriesSaveProgress + (seriesId to "保存中 ${index + 1}/${images.size}")
                vm.saveImageToGallery(image)
                if (index < images.lastIndex) delay(30L)
            }
            seriesSaveProgress = seriesSaveProgress + (seriesId to "已保存 ${images.size} 张")
            delay(2400L)
            if (seriesSaveProgress[seriesId]?.startsWith("已保存") == true) {
                seriesSaveProgress = seriesSaveProgress - seriesId
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .imePadding()
    ) {
        AsterPageHeader("创作", onOpenDrawer, Modifier.padding(horizontal = 8.dp))
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "header") {
            DrawHeader(
                profileName = vm.imageProfile.name,
                model = vm.imageProfile.imageModel,
                onSwitch = { showSwitcher = true }
            )
        }
        item(key = "manga-translation") {
            MangaTranslationToggle(
                active = vm.imageWorkflow == ImageWorkflow.MangaTranslation,
                locked = vm.isReferenceLoading,
                analysisModel = vm.mangaAnalysisProfile.mangaAnalysisModel,
                onSelectAnalysisModel = { showAnalysisSwitcher = true },
                onToggle = { enabled ->
                    focus.clearFocus()
                    if (enabled) {
                        vm.activateMangaTranslation()
                        scope.launch { listState.animateScrollToItem(2) }
                    } else {
                        vm.exitMangaTranslation()
                    }
                }
            )
        }
        item(key = "studio") {
            PromptStudio(
                prompt = vm.drawPrompt,
                onPrompt = { vm.drawPrompt = it },
                onPromptFocusChanged = { promptFocused = it },
                size = vm.imageSize,
                onSize = { vm.imageSize = it },
                style = vm.imageStyle,
                onStyle = { vm.imageStyle = it },
                mangaTranslation = vm.imageWorkflow == ImageWorkflow.MangaTranslation,
                referenceImages = vm.referenceImages,
                referenceLoading = vm.isReferenceLoading,
                onPickReferences = {
                    if (vm.imageWorkflow == ImageWorkflow.MangaTranslation) {
                        mangaReferencePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } else {
                        referencePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                },
                onAddReference = {
                    if (vm.imageWorkflow == ImageWorkflow.MangaTranslation) {
                        mangaAppendPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } else {
                        replacingReferenceId = null
                        singleReferencePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                },
                onPreviewReference = { ref, rect -> previewReference = ref to rect },
                onReplaceReference = { id ->
                    replacingReferenceId = id
                    singleReferencePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onRemoveReference = vm::removeReferenceImage,
                loading = vm.isImageLoading,
                generationPhase = vm.imageGenerationPhase,
                generationStartedAt = vm.imageGenerationStartedAt,
                batchCompleted = vm.imageBatchCompleted,
                batchTotal = vm.imageBatchTotal,
                activeTaskCount = vm.activeImageTaskCount,
                activeImageCount = vm.activeImageCount,
                maxImageCount = vm.maxConcurrentImageCount,
                statusMangaTranslation = vm.activeImageTaskIsManga,
                statusReferenceCount = vm.activeImageTaskReferenceCount,
                error = vm.imageError,
                onDismissError = vm::dismissImageError,
                onStop = vm::stopImageGeneration
            )
        }
        if (vm.images.isEmpty()) {
            item(key = "empty-gallery") { EmptyGallery() }
        } else {
            item(key = "gallery-title") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("作品集", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text("${vm.images.size} 张", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                }
            }
            items(
                items = galleryEntries,
                key = { it.key },
                contentType = { it.contentType }
            ) { entry ->
                when (entry) {
                    is DrawGalleryEntry.SeriesHeader -> {
                        val collection = entry.collection
                        MangaArtworkSeriesCard(
                            collection = collection,
                            expanded = entry.expanded,
                            saveStatus = seriesSaveProgress[collection.seriesId],
                            modifier = Modifier.animateItem(),
                            onToggleExpand = {
                                expandedSeriesIds = if (entry.expanded) {
                                    expandedSeriesIds - collection.seriesId
                                } else {
                                    expandedSeriesIds + collection.seriesId
                                }
                            },
                            onSaveSeries = { saveSeries(collection) }
                        )
                    }
                    is DrawGalleryEntry.SingleArtwork -> {
                        val image = entry.image
                        ArtworkCard(
                            image = image,
                            modifier = Modifier.animateItem(),
                            onPreview = { rect -> selectedArtwork = image to rect },
                            onSave = { vm.saveImageToGallery(image) },
                            onShare = {
                                scope.launch {
                                    shareArtworkImage(context, image.source, image.prompt).onFailure {
                                        Toast.makeText(context, it.message ?: "分享失败", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onReuse = {
                                vm.reuseImagePrompt(image)
                                scope.launch { listState.animateScrollToItem(2) }
                            },
                            onDelete = { deleteCandidate = image }
                        )
                    }
                }
            }
        }
        item(key = "bottom-space") { Spacer(Modifier.height(8.dp)) }
    }
        DrawGenerateBar(vm, onGenerate = { focus.clearFocus(); vm.generateImage() })
    }
    if (showSwitcher) {
        QuickModelSwitcher(
            kind = RouteKind.Image,
            vm = vm,
            onDismiss = { showSwitcher = false },
            onManageApis = onOpenSettings
        )
    }
    selectedArtwork?.let { (image, originRect) ->
        ImageLightbox(
            source = image.source,
            title = "作品预览",
            subtitle = "${image.profileName} · ${image.model}",
            prompt = image.prompt,
            originRect = originRect,
            onDismiss = { selectedArtwork = null },
            onSave = { vm.saveImageToGallery(image) },
            onReuse = {
                vm.reuseImagePrompt(image)
                selectedArtwork = null
                scope.launch { listState.animateScrollToItem(2) }
            },
            onShare = {
                scope.launch {
                    shareArtworkImage(context, image.source, image.prompt).onFailure {
                        Toast.makeText(context, it.message ?: "分享失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }
    previewReference?.let { (reference, originRect) ->
        ImageLightbox(
            source = reference.uri,
            title = "参考图预览",
            subtitle = listOf(reference.name, formatFileSize(reference.size)).joinToString(" · "),
            prompt = null,
            originRect = originRect,
            onDismiss = { previewReference = null },
            onShare = {
                scope.launch {
                    shareArtworkImage(context, reference.uri, reference.name).onFailure {
                        Toast.makeText(context, it.message ?: "分享失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }
    if (showAnalysisSwitcher) {
        QuickModelSwitcher(
            kind = RouteKind.Analysis,
            vm = vm,
            onDismiss = { showAnalysisSwitcher = false },
            onManageApis = onOpenSettings
        )
    }
    deleteCandidate?.let { image ->
        AdConfirmDialog(
            title = "删除这张作品？",
            message = "作品记录和本地缓存会被永久删除，系统相册中的副本不受影响。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { vm.deleteImage(image.id); deleteCandidate = null },
            onDismiss = { deleteCandidate = null }
        )
    }
}

@Composable
private fun DrawGenerateBar(vm: MainViewModel, onGenerate: () -> Unit) {
    val manga = vm.imageWorkflow == ImageWorkflow.MangaTranslation
    val ready = vm.canStartImageTask && vm.drawPrompt.isNotBlank() && !vm.isReferenceLoading &&
        (!manga || vm.referenceImages.size in 1..20)
    Surface(color = Canvas) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                AsterPrimaryButton(
                    text = when {
                        !vm.canStartImageTask -> "并发任务已满"
                        vm.activeImageTaskCount > 0 -> "提交下一批 · ${vm.activeImageCount}/${vm.maxConcurrentImageCount} 张"
                        manga -> "开始翻译漫画"
                        else -> "开始生成"
                    },
                    icon = if (manga) Icons.Rounded.Translate else Icons.Rounded.AutoAwesome,
                    enabled = ready,
                    onClick = onGenerate,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun DrawHeader(profileName: String, model: String, onSwitch: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text("你的画布", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        Text("从一句描述，到一幅画面。", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(22.dp))
        AsterModelRow("绘图模型 · $profileName", model, onSwitch, icon = Icons.Rounded.Palette)
    }
}

@Composable
private fun MangaTranslationToggle(
    active: Boolean, locked: Boolean, analysisModel: String,
    onSelectAnalysisModel: () -> Unit, onToggle: (Boolean) -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AsterSegmentedControl(listOf("图像创作", "漫画翻译"), if (active) 1 else 0,
            onSelect = { if ((it == 1) != active) onToggle(it == 1) }, enabled = !locked)
        AnimatedVisibility(
            active,
            enter = if (motionEnabled) expandVertically(AsterSpring.spatial()) + fadeIn(AsterSpring.editorial()) else EnterTransition.None,
            exit = if (motionEnabled) shrinkVertically(AsterSpring.spatial()) + fadeOut(AsterSpring.editorial()) else ExitTransition.None
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("理解剧情与称谓，保留原画的表达。", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                AsterModelRow("剧情分析模型", analysisModel, onSelectAnalysisModel, icon = Icons.Rounded.Psychology)
            }
        }
    }
}

@Composable
private fun PromptStudio(
    prompt: String,
    onPrompt: (String) -> Unit,
    onPromptFocusChanged: (Boolean) -> Unit,
    size: String,
    onSize: (String) -> Unit,
    style: String,
    onStyle: (String) -> Unit,
    mangaTranslation: Boolean,
    referenceImages: List<ReferenceImageAttachment>,
    referenceLoading: Boolean,
    onPickReferences: () -> Unit,
    onAddReference: () -> Unit,
    onPreviewReference: (ReferenceImageAttachment, Rect?) -> Unit,
    onReplaceReference: (String) -> Unit,
    onRemoveReference: (String) -> Unit,
    loading: Boolean,
    generationPhase: ImageGenerationPhase,
    generationStartedAt: Long,
    batchCompleted: Int,
    batchTotal: Int,
    activeTaskCount: Int,
    activeImageCount: Int,
    maxImageCount: Int,
    statusMangaTranslation: Boolean,
    statusReferenceCount: Int,
    error: String?,
    onDismissError: () -> Unit,
    onStop: () -> Unit
) {
    var showCanvasOptions by rememberSaveable { mutableStateOf(false) }
    val motionEnabled = LocalAsterMotionEnabled.current
    val onPickClick = rememberAsterClick({
        if (!referenceLoading) onPickReferences()
    })
    val onAddClick = rememberAsterClick({
        if (!referenceLoading) onAddReference()
    })
    val onToggleOptionsClick = rememberAsterClick({
        showCanvasOptions = !showCanvasOptions
    })

    Surface(
        color = Surface,
        contentColor = Ink,
        shape = AsterShape.editor,
        shadowElevation = 0.dp
    ) {
        Column(Modifier.padding(18.dp)) {
            AnimatedVisibility(
                visible = !mangaTranslation,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(SurfaceInset),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = AccentInk, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(9.dp))
                        Text("描述画面", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        if (prompt.isNotBlank()) {
                            Text("${prompt.length} 字", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    AsterTextField(
                        value = prompt,
                        onValueChange = onPrompt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 144.dp, max = 230.dp)
                            .onFocusChanged { onPromptFocusChanged(it.isFocused) },
                        placeholder = "一座海边小屋，午后的风吹起白色窗帘…",
                        singleLine = false,
                        minLines = 4,
                        maxLines = 10,
                        containerColor = Canvas,
                        shape = AsterShape.control
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (mangaTranslation) "漫画原图" else "参考图 · 可选", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(
                    "${referenceImages.size}/${if (mangaTranslation) 20 else 2}",
                    color = if (referenceImages.isNotEmpty()) AccentInk else MutedInk,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (referenceImages.isEmpty()) {
                    val pickInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = onPickClick,
                        enabled = !referenceLoading,
                        interactionSource = pickInteraction,
                        color = Canvas,
                        contentColor = Ink,
                        shape = AsterShape.control,
                        modifier = Modifier.fillMaxWidth().appleSpringPressable(
                            pressedScale = 0.985f,
                            enableHaptics = false,
                            interactionSource = pickInteraction
                        )
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(AccentSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                if (referenceLoading) {
                                    AsterLoadingIndicator(size = 21.dp, tint = Accent)
                                } else {
                                    Icon(Icons.Rounded.Collections, null, tint = AccentInk)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    when {
                                        referenceLoading -> "正在读取图片"
                                        mangaTranslation -> "添加 1–20 张漫画原图"
                                        else -> "添加 1–2 张参考图"
                                    },
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    if (mangaTranslation) "可一次多选 · 每张最大 20 MB · 自动优化分析副本" else "可一次多选；每张最大 20 MB",
                                    color = MutedInk,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (!referenceLoading) Icon(Icons.Rounded.ChevronRight, null, tint = MutedInk)
                        }
                    }
                } else {
                    referenceImages.forEachIndexed { index, reference ->
                        key(reference.id) {
                            ReferenceImageRow(
                                reference = reference,
                                index = index,
                                locked = referenceLoading,
                                onPreview = { rect -> onPreviewReference(reference, rect) },
                                onReplace = { onReplaceReference(reference.id) },
                                onRemove = { onRemoveReference(reference.id) }
                            )
                        }
                    }
                    val maximum = if (mangaTranslation) 20 else 2
                    if (referenceImages.size < maximum) {
                        val addInteraction = remember { MutableInteractionSource() }
                        Surface(
                            onClick = onAddClick,
                            enabled = !referenceLoading,
                            interactionSource = addInteraction,
                            color = Color.Transparent,
                            contentColor = AccentInk,
                            shape = AsterShape.control,
                            border = BorderStroke(1.dp, Accent.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth().appleSpringPressable(
                                pressedScale = 0.985f,
                                enableHaptics = false,
                                interactionSource = addInteraction
                            )
                        ) {
                            Row(
                                Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    if (mangaTranslation) "继续添加漫画页" else "添加第二张参考图",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                    Text(
                        if (mangaTranslation) {
                            "单批最多 20 张；所有任务合计最多并发 20 张。"
                        } else {
                            "多图能力取决于当前绘图模型与 API；上传顺序会被保留。"
                        },
                        color = MutedInk,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 2.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = !mangaTranslation,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column {
                    Spacer(Modifier.height(18.dp))
                    val optionsRotation by animateFloatAsState(
                        targetValue = if (showCanvasOptions) 180f else 0f,
                        animationSpec = if (motionEnabled) AsterSpring.jelly() else snap(),
                        label = "canvas-options-arrow"
                    )
                    val optionsInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = onToggleOptionsClick,
                        interactionSource = optionsInteraction,
                        color = Canvas,
                        shape = AsterShape.control,
                        modifier = Modifier.fillMaxWidth().appleSpringPressable(
                            pressedScale = 0.985f,
                            enableHaptics = false,
                            interactionSource = optionsInteraction
                        )
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Tune, null, Modifier.size(19.dp), tint = MutedInk)
                            Text("画面设置", Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${when (size) { "1536x1024" -> "3:2"; "1024x1536" -> "2:3"; else -> "1:1" }} · $style",
                                color = MutedInk,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Icon(
                                Icons.Rounded.ExpandMore,
                                if (showCanvasOptions) "收起画面设置" else "展开画面设置",
                                Modifier.size(20.dp).graphicsLayer { rotationZ = optionsRotation },
                                tint = MutedInk
                            )
                        }
                    }
                    AnimatedVisibility(
                        showCanvasOptions,
                        enter = if (motionEnabled) expandVertically(AsterSpring.spatial()) + fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                        exit = if (motionEnabled) shrinkVertically(AsterSpring.spatial()) + fadeOut(AsterSpring.editorial()) else ExitTransition.None
                    ) {
                        Column(Modifier.padding(top = 16.dp)) {
                            StudioLabel("风格")
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                listOf(
                                    Triple("原始", "忠于提示", Icons.Rounded.Tune),
                                    Triple("摄影", "真实光影", Icons.Rounded.PhotoCamera),
                                    Triple("插画", "精致绘制", Icons.Rounded.Brush),
                                    Triple("电影", "戏剧氛围", Icons.Rounded.Movie),
                                    Triple("动漫", "细腻线稿", Icons.Rounded.Animation)
                                ).forEach { (name, detail, icon) ->
                                    StyleChoiceCard(
                                        name,
                                        detail,
                                        icon,
                                        selected = style == name,
                                        onClick = { onStyle(name) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(17.dp))
                            StudioLabel("画布比例")
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                listOf("1024x1024" to "1:1", "1536x1024" to "3:2", "1024x1536" to "2:3").forEach { (value, label) ->
                                    CanvasChoiceCard(
                                        value,
                                        label,
                                        selected = size == value,
                                        onClick = { onSize(value) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = error != null,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column {
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        color = DangerSoft,
                        contentColor = OnDangerSoft,
                        shape = AsterShape.control,
                        border = BorderStroke(1.dp, Danger.copy(alpha = 0.25f))
                    ) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(18.dp), tint = Danger)
                            Spacer(Modifier.width(8.dp))
                            Text(error.orEmpty(), Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = OnDangerSoft)
                            AsterIconButton(Icons.Rounded.Close, "关闭", onDismissError, tint = OnDangerSoft)
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = loading,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    GenerationStatus(
                        phase = generationPhase,
                        startedAt = generationStartedAt,
                        referenceCount = statusReferenceCount,
                        mangaTranslation = statusMangaTranslation,
                        batchCompleted = batchCompleted,
                        batchTotal = batchTotal,
                        activeTaskCount = activeTaskCount,
                        activeImageCount = activeImageCount,
                        maxImageCount = maxImageCount,
                        onStopLatest = onStop
                    )
                }
            }

        }
    }
}

@Composable
private fun ReferenceImageRow(
    reference: ReferenceImageAttachment,
    index: Int,
    locked: Boolean,
    onPreview: (Rect?) -> Unit,
    onReplace: () -> Unit,
    onRemove: () -> Unit
) {
    val model = rememberThumbImageRequest(reference.uri, maxPx = 256)
    val thumbBounds = remember(reference.id) { DrawBoundsRef() }
    Surface(color = Canvas, shape = AsterShape.control, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 9.dp, top = 9.dp, bottom = 9.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                AsyncImage(
                    model = model,
                    contentDescription = "参考图 ${index + 1}",
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(13.dp)).background(Hairline)
                        .onGloballyPositioned { thumbBounds.rect = it.boundsInWindow() }
                        .clickable { onPreview(thumbBounds.rect) },
                    contentScale = ContentScale.Crop
                )
                Surface(
                    color = Night.copy(alpha = 0.88f),
                    contentColor = Color.White,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-4).dp)
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = !locked, onClick = onReplace)
                    .padding(vertical = 4.dp)
            ) {
                Text(reference.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(formatFileSize(reference.size), color = MutedInk, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(3.dp))
                Text("点击名称替换 · 点击图片预览", color = AccentInk, style = MaterialTheme.typography.labelSmall)
            }
            AsterIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "移除参考图 ${index + 1}",
                onClick = onRemove,
                enabled = !locked,
                tint = if (locked) MutedInk else Danger
            )
        }
    }
}

@Composable
private fun GenerationStatus(
    phase: ImageGenerationPhase,
    startedAt: Long,
    referenceCount: Int,
    mangaTranslation: Boolean,
    batchCompleted: Int,
    batchTotal: Int,
    activeTaskCount: Int,
    activeImageCount: Int,
    maxImageCount: Int,
    onStopLatest: () -> Unit
) {
    var elapsedMs by remember(startedAt) {
        mutableLongStateOf(if (startedAt > 0L) (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L) else 0L)
    }
    LaunchedEffect(startedAt) {
        while (startedAt > 0L) {
            elapsedMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
            delay(1000)
        }
    }
    val title = if (mangaTranslation) {
        when (phase) {
            ImageGenerationPhase.AnalyzingManga -> "辅助模型正在理解 $batchTotal 页漫画"
            ImageGenerationPhase.UploadingReference -> "正在并发翻译 ${batchCompleted.coerceAtMost(batchTotal)}/$batchTotal"
            ImageGenerationPhase.Saving -> "正在按上传顺序整理结果"
            else -> "正在准备漫画翻译"
        }
    } else {
        when (phase) {
            ImageGenerationPhase.AnalyzingManga -> "正在分析漫画设定"
            ImageGenerationPhase.UploadingReference -> if (referenceCount > 1) "正在上传 $referenceCount 张参考图并渲染" else "正在上传参考图并渲染"
            ImageGenerationPhase.Rendering -> "模型正在渲染画面"
            ImageGenerationPhase.Saving -> "正在整理并保存作品"
            ImageGenerationPhase.Idle -> if (referenceCount > 0) "参考图已就绪" else "准备生成"
        }
    }
    val seconds = elapsedMs / 1000
    val elapsed = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    Surface(
        color = AccentSoft,
        contentColor = Ink,
        shape = AsterShape.control,
        border = BorderStroke(1.dp, Accent.copy(alpha = 0.28f))
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(Surface), contentAlignment = Alignment.Center) {
                    Icon(if (mangaTranslation) Icons.Rounded.Translate else Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = AccentInk)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        Text(
                            "$activeTaskCount 项 · $activeImageCount/$maxImageCount 张",
                            color = AccentInk,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        if (mangaTranslation) {
                            when {
                                phase == ImageGenerationPhase.AnalyzingManga -> "已用时 $elapsed · 流式保活，最长等待 45 分钟"
                                elapsedMs >= 3 * 60_000L -> "已用时 $elapsed · 生图最长等待 90 分钟，可继续提交"
                                else -> "已用时 $elapsed · 当前任务不会阻塞下一项"
                            }
                        } else {
                            "已用时 $elapsed · 最长等待 90 分钟，可继续提交下一项"
                        },
                        color = MutedInk,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Spacer(Modifier.width(4.dp))
                AsterIconButton(
                    icon = Icons.Rounded.Stop,
                    contentDescription = "停止最近提交的任务",
                    onClick = onStopLatest,
                    tint = Ink
                )
            }
            Spacer(Modifier.height(10.dp))
            AsterProgressBar(
                progress = if (mangaTranslation && batchTotal > 0) {
                    (batchCompleted.toFloat() / batchTotal.toFloat()).coerceIn(0f, 1f)
                } else null,
                height = 5.dp
            )
        }
    }
}

internal fun decodeImageModel(source: String): Any? = when {
    source.startsWith("file://") -> File(source.removePrefix("file://"))
    source.startsWith("content://") -> runCatching { Uri.parse(source) }.getOrNull()
    source.startsWith("data:") -> runCatching {
        Base64.decode(source.substringAfter("base64,", ""), Base64.DEFAULT)
            .takeIf { it.isNotEmpty() }
    }.getOrNull()
    else -> source
}

@Composable
private fun rememberImageModel(source: String): Any? {
    val isDataUri = source.startsWith("data:")
    val syncModel = remember(source) { if (isDataUri) null else decodeImageModel(source) }
    val asyncModel by produceState<Any?>(initialValue = null, key1 = source) {
        if (!isDataUri) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) { decodeImageModel(source) }
    }
    return if (isDataUri) asyncModel else syncModel
}

@Composable
private fun rememberThumbImageRequest(source: String, maxPx: Int): ImageRequest {
    val context = LocalContext.current
    val data = rememberImageModel(source)
    return remember(context, data, maxPx) {
        ImageRequest.Builder(context)
            .data(data)
            .size(Size(maxPx, maxPx))
            .crossfade(false)
            .build()
    }
}

private suspend fun shareArtworkImage(context: Context, source: String, title: String): Result<Unit> = runCatching {
    val appContext = context.applicationContext
    if (source.startsWith("http://", ignoreCase = true) || source.startsWith("https://", ignoreCase = true)) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, source)
            putExtra(Intent.EXTRA_SUBJECT, title.ifBlank { "Aster 作品" })
        }
        val chooser = Intent.createChooser(send, "分享作品").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        return@runCatching
    }
    val (shareUri, mimeType) = withContext(Dispatchers.IO) {
        when {
            source.startsWith("content://") -> Uri.parse(source) to (appContext.contentResolver.getType(Uri.parse(source)) ?: "image/*")
            source.startsWith("file://") -> {
                val srcFile = File(source.removePrefix("file://"))
                require(srcFile.isFile && srcFile.length() > 0L) { "本地图片不存在" }
                val ext = srcFile.extension.lowercase(Locale.ROOT).ifBlank { "png" }
                val mime = when (ext) {
                    "jpg", "jpeg" -> "image/jpeg"
                    "webp" -> "image/webp"
                    "gif" -> "image/gif"
                    else -> "image/png"
                }
                val shareDir = File(appContext.filesDir, "media_downloads/.share_tmp").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - 3_600_000L
                shareDir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { runCatching { it.delete() } }
                val target = File(shareDir, "artwork_${System.currentTimeMillis()}_${srcFile.name.hashCode().toUInt()}.$ext")
                srcFile.copyTo(target, overwrite = true)
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", target) to mime
            }
            source.startsWith("data:") -> {
                val bytes = runCatching {
                    Base64.decode(source.substringAfter("base64,", ""), Base64.DEFAULT)
                }.getOrNull()?.takeIf { it.isNotEmpty() } ?: error("图片数据已损坏")
                val (ext, mime) = when {
                    source.startsWith("data:image/jpeg", ignoreCase = true) -> "jpg" to "image/jpeg"
                    source.startsWith("data:image/webp", ignoreCase = true) -> "webp" to "image/webp"
                    else -> "png" to "image/png"
                }
                val shareDir = File(appContext.filesDir, "media_downloads/.share_tmp").apply { mkdirs() }
                val target = File(shareDir, "artwork_${System.currentTimeMillis()}.$ext")
                target.writeBytes(bytes)
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", target) to mime
            }
            else -> error("暂不支持分享该图片格式")
        }
    }
    val label = title.ifBlank { "Aster 作品" }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, shareUri)
        putExtra(Intent.EXTRA_TITLE, label)
        clipData = ClipData.newUri(appContext.contentResolver, label, shareUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, "分享作品").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = send.clipData
    }
    context.startActivity(chooser)
}

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1024f / 1024f)
    bytes >= 1024 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}

@Composable
private fun StudioLabel(text: String) {
    Text(text, color = MutedInk, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun StyleChoiceCard(text: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val interaction = remember { MutableInteractionSource() }
    val handleClick = rememberAsterClick(onClick)
    val container by animateColorAsState(
        targetValue = if (selected) AccentSoft else Canvas,
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "style-container"
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) OnAccentSoft else Ink,
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "style-foreground"
    )
    Surface(
        onClick = handleClick,
        interactionSource = interaction,
        color = container,
        contentColor = foreground,
        border = BorderStroke(1.dp, if (selected) Accent.copy(alpha = 0.5f) else Hairline),
        shape = AsterShape.control,
        modifier = Modifier.width(112.dp).appleSpringPressable(
            pressedScale = 0.97f,
            enableHaptics = false,
            interactionSource = interaction
        )
    ) {
        Column(Modifier.padding(12.dp)) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Surface), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(18.dp), tint = if (selected) AccentInk else MutedInk)
            }
            Spacer(Modifier.height(10.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(detail, color = MutedInk, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun CanvasChoiceCard(value: String, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val interaction = remember { MutableInteractionSource() }
    val handleClick = rememberAsterClick(onClick)
    val container by animateColorAsState(
        targetValue = if (selected) AccentSoft else Canvas,
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "canvas-container"
    )
    Surface(
        onClick = handleClick,
        interactionSource = interaction,
        color = container,
        contentColor = if (selected) OnAccentSoft else Ink,
        border = BorderStroke(1.dp, if (selected) Accent.copy(alpha = 0.5f) else Hairline),
        shape = AsterShape.control,
        modifier = modifier.appleSpringPressable(
            pressedScale = 0.97f,
            enableHaptics = false,
            interactionSource = interaction
        )
    ) {
        Column(Modifier.padding(vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(34.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val frame = when (label) {
                    "3:2" -> Modifier.width(38.dp).height(25.dp)
                    "2:3" -> Modifier.width(24.dp).height(34.dp)
                    else -> Modifier.size(30.dp)
                }
                Box(frame.clip(RoundedCornerShape(5.dp)).background(if (selected) Accent else SurfaceInset))
                if (selected) {
                    AsterCheckCircle(
                        selected = true,
                        size = 18.dp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 9.dp)
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(value, color = MutedInk, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun EmptyGallery() {
    AsterEmptyState(Icons.Rounded.Collections, "留一处空间，给你的作品", "生成的图片与翻译作品会保存在这里")
}

@Composable
private fun MangaArtworkSeriesCard(
    collection: ArtworkCollection,
    expanded: Boolean,
    saveStatus: String?,
    modifier: Modifier = Modifier,
    onToggleExpand: () -> Unit,
    onSaveSeries: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (motionEnabled) AsterSpring.jelly() else snap(),
        label = "series-arrow"
    )
    val first = collection.images.first()
    val cardInteraction = remember { MutableInteractionSource() }
    val toggleExpand = rememberAsterClick(onToggleExpand)
    val saving = saveStatus?.startsWith("保存中") == true
    val saved = saveStatus?.startsWith("已保存") == true
    Surface(
        color = Surface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Hairline),
        modifier = modifier
            .fillMaxWidth()
            .appleSpringPressable(pressedScale = 0.988f, enableHaptics = false, interactionSource = cardInteraction)
            .clickable(interactionSource = cardInteraction, indication = null, onClick = toggleExpand)
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(AccentSoft), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Translate, null, Modifier.size(21.dp), tint = AccentInk)
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(collection.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "同批次系列 · 已完成 ${collection.images.size}/${collection.expectedTotal} 页",
                        color = MutedInk,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Spacer(Modifier.width(8.dp))
                ArtworkActionPill(
                    label = saveStatus ?: "保存整组",
                    icon = if (saved) Icons.Rounded.Check else Icons.Rounded.Download,
                    color = if (saved) SageSoft else AccentSoft,
                    contentColor = if (saved) Sage else AccentInk,
                    enabled = !saving,
                    onClick = onSaveSeries
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(36.dp).clip(CircleShape).background(Canvas), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.ExpandMore,
                        if (expanded) "折叠系列" else "展开系列",
                        Modifier.size(20.dp).graphicsLayer { rotationZ = arrowRotation },
                        tint = MutedInk
                    )
                }
            }
            AnimatedVisibility(
                visible = !expanded,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                val previewImages = remember(collection.images) { collection.images.take(4) }
                val overflowCount = (collection.images.size - 4).coerceAtLeast(0)
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 13.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(148.dp).clip(RoundedCornerShape(18.dp)),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        previewImages.forEachIndexed { index, image ->
                            val thumbModel = rememberThumbImageRequest(image.source, maxPx = 480)
                            val showOverflow = index == 3 && overflowCount > 0
                            Box(
                                Modifier.weight(1f).fillMaxHeight().background(SurfaceInset),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = thumbModel,
                                    contentDescription = "系列第 ${image.seriesIndex + 1} 页",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                                if (showOverflow) {
                                    Box(
                                        Modifier.fillMaxSize().background(Night.copy(alpha = 0.56f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "+$overflowCount",
                                            color = Color.White,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else {
                                    Surface(
                                        color = Night.copy(alpha = 0.76f),
                                        contentColor = Color.White,
                                        shape = CircleShape,
                                        modifier = Modifier.align(Alignment.BottomStart).padding(7.dp)
                                    ) {
                                        Text(
                                            "${image.seriesIndex + 1}",
                                            Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MetadataPill(first.profileName)
                        Spacer(Modifier.width(7.dp))
                        MetadataPill(first.model)
                        Spacer(Modifier.weight(1f))
                        Text("点击展开", color = AccentInk, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtworkCard(
    image: GeneratedImage,
    modifier: Modifier = Modifier,
    onPreview: (Rect?) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onReuse: () -> Unit,
    onDelete: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val model = rememberThumbImageRequest(image.source, maxPx = 1080)
    val cardBounds = remember(image.id) { DrawBoundsRef() }
    val ratio = when (image.size) { "1536x1024" -> 1.5f; "1024x1536" -> 0.667f; else -> 1f }
    var imageLoaded by remember(image.source) { mutableStateOf(false) }
    var imageFailed by remember(image.source) { mutableStateOf(false) }
    val imageAlpha by animateFloatAsState(
        targetValue = if (imageLoaded) 1f else 0f,
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "artwork-image"
    )
    Surface(
        color = Surface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.85f)),
        modifier = modifier
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(SurfaceInset)
                    .onGloballyPositioned { cardBounds.rect = it.boundsInWindow() }
                    .clickable { onPreview(cardBounds.rect) },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = model,
                    contentDescription = image.prompt,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (motionEnabled) imageAlpha else if (imageLoaded) 1f else 0f },
                    contentScale = ContentScale.Crop,
                    onLoading = { imageLoaded = false; imageFailed = false },
                    onSuccess = { imageLoaded = true; imageFailed = false },
                    onError = { state ->
                        imageLoaded = false
                        imageFailed = true
                        if (BuildConfig.DEBUG) {
                            Log.e("AsterImage", "Artwork load failed", state.result.throwable)
                        }
                    }
                )
                if (!imageLoaded && !imageFailed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AsterLoadingIndicator(size = 24.dp, tint = Accent)
                        Spacer(Modifier.height(8.dp))
                        Text("正在读取作品", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (imageFailed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.BrokenImage, null, Modifier.size(30.dp), tint = MutedInk)
                        Spacer(Modifier.height(7.dp))
                        Text("图片读取失败", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Surface(
                    color = Night.copy(alpha = 0.78f),
                    contentColor = Color.White,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ZoomOutMap, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("查看", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Column(Modifier.padding(horizontal = 15.dp, vertical = 14.dp)) {
                Text(image.prompt, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(11.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    MetadataPill(image.profileName)
                    MetadataPill(image.style)
                    MetadataPill(when (image.size) { "1536x1024" -> "3:2"; "1024x1536" -> "2:3"; else -> "1:1" })
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ArtworkActionPill(
                        label = "复用",
                        icon = Icons.Rounded.Refresh,
                        color = Canvas,
                        contentColor = Ink,
                        onClick = onReuse
                    )
                    Spacer(Modifier.width(7.dp))
                    ArtworkActionPill(
                        label = "保存",
                        icon = Icons.Rounded.Download,
                        color = AccentSoft,
                        contentColor = AccentInk,
                        onClick = onSave
                    )
                    Spacer(Modifier.width(7.dp))
                    ArtworkActionPill(
                        label = "分享",
                        icon = Icons.Rounded.Share,
                        color = Canvas,
                        contentColor = Ink,
                        onClick = onShare
                    )
                    Spacer(Modifier.weight(1f))
                    AsterIconButton(
                        icon = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除作品",
                        onClick = onDelete,
                        tint = MutedInk
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtworkActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    contentColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val handleClick = rememberAsterClick(onClick, enabled)
    Surface(
        onClick = handleClick,
        enabled = enabled,
        interactionSource = interactionSource,
        color = color,
        contentColor = contentColor,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (color == AccentSoft) Accent.copy(alpha = 0.32f) else Hairline),
        modifier = Modifier.appleSpringPressable(
            pressedScale = 0.94f,
            enabled = enabled,
            enableHaptics = false,
            interactionSource = interactionSource
        )
    ) {
        Row(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
internal fun ImageLightbox(
    source: String,
    title: String,
    subtitle: String,
    prompt: String?,
    originRect: Rect? = null,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)? = null,
    onReuse: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val imageData = rememberImageModel(source)
    val model = remember(context, imageData) {
        ImageRequest.Builder(context)
            .data(imageData)
            .size(Size(2048, 2048))
            .crossfade(false)
            .build()
    }
    val scaleAnim = remember(source) { Animatable(1f) }
    val offsetAnim = remember(source) { Animatable(Offset.Zero, Offset.VectorConverter) }
    var dismissDragY by remember(source) { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var controlsVisible by remember { mutableStateOf(true) }
    var imageLoaded by remember(source) { mutableStateOf(false) }
    var imageFailed by remember(source) { mutableStateOf(false) }
    var savedInline by remember(source) { mutableStateOf(false) }
    var savedToken by remember(source) { mutableIntStateOf(0) }
    val motionEnabled = LocalAsterMotionEnabled.current
    var entered by remember { mutableStateOf(!motionEnabled) }
    var dismissing by remember { mutableStateOf(false) }

    LaunchedEffect(savedToken) {
        if (savedToken > 0) {
            delay(2400L)
            savedInline = false
        }
    }

    val animatedDragY by animateFloatAsState(
        targetValue = dismissDragY,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
        label = "lightbox-dismiss-drag-y"
    )

    fun clampOffset(raw: Offset, targetScale: Float): Offset {
        if (targetScale <= 1.01f) return Offset.Zero
        val maxX = if (viewportSize.width > 0) (viewportSize.width * (targetScale - 1f) * 0.5f) else 520f * (targetScale - 1f)
        val maxY = if (viewportSize.height > 0) (viewportSize.height * (targetScale - 1f) * 0.5f) else 520f * (targetScale - 1f)
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    fun requestDismiss() {
        if (dismissing) return
        if (!motionEnabled) {
            onDismiss()
            return
        }
        dismissing = true
        entered = false
        scope.launch {
            delay(160)
            onDismiss()
        }
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scaleAnim.value * zoomChange).coerceIn(1f, 4f)
        val nextOffset = clampOffset(offsetAnim.value + panChange, nextScale)
        scope.launch {
            scaleAnim.snapTo(nextScale)
            offsetAnim.snapTo(nextOffset)
        }
    }
    LaunchedEffect(Unit) { entered = true }
    val morphProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = if (!motionEnabled) snap()
            else if (entered) AsterSpring.spatial() else tween(155, easing = AsterEase),
        label = "lightbox-hero-morph"
    )
    val entryAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = if (!motionEnabled) snap()
            else if (entered) AsterSpring.editorial() else tween(145, easing = AsterEase),
        label = "lightbox-entry-alpha"
    )
    Dialog(
        onDismissRequest = ::requestDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
            if (dialogWindow != null) {
                val controller = WindowCompat.getInsetsController(dialogWindow, dialogView)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
            onDispose {}
        }
        // Lightbox always paints on dark `Night`; bind dark palette so primary/secondary pills stay legible in light theme.
        CompositionLocalProvider(
            LocalAsterPalette provides AsterPaletteDark,
            LocalThemeDark provides true
        ) {
            val backdropBase = Night
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewportSize = it }
                    .drawBehind {
                        val dragFade = 1f - (abs(animatedDragY) / 760f).coerceIn(0f, 0.55f)
                        val a = dragFade * (if (motionEnabled) entryAlpha.coerceIn(0f, 1f) else 1f)
                        drawRect(backdropBase.copy(alpha = a))
                    }
                    .pointerInput(source) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (scaleAnim.value <= 1.02f && abs(dismissDragY) > 160f) requestDismiss()
                                else dismissDragY = 0f
                            },
                            onDragCancel = { dismissDragY = 0f }
                        ) { _, dragAmount ->
                            if (scaleAnim.value <= 1.02f) dismissDragY += dragAmount
                        }
                    }
            ) {
                AsyncImage(
                    model = model,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer {
                            val p = if (motionEnabled) morphProgress else 1f
                            val startScale = if (originRect != null && viewportSize.width > 0) {
                                (originRect.width / viewportSize.width.toFloat()).coerceIn(0.20f, 0.92f)
                            } else 0.90f
                            val startTx = if (originRect != null && viewportSize.width > 0) {
                                originRect.center.x - viewportSize.width * 0.5f
                            } else 0f
                            val startTy = if (originRect != null && viewportSize.height > 0) {
                                originRect.center.y - viewportSize.height * 0.5f
                            } else 0f
                            val heroScale = startScale + (1f - startScale) * p
                            val effectiveZoom = 1f + (scaleAnim.value - 1f) * p
                            val dragScale = 1f - ((abs(animatedDragY) / 1800f).coerceIn(0f, 0.14f)) * p
                            scaleX = effectiveZoom * heroScale * dragScale
                            scaleY = effectiveZoom * heroScale * dragScale
                            translationX = offsetAnim.value.x * p + startTx * (1f - p)
                            translationY = offsetAnim.value.y * p + animatedDragY * p + startTy * (1f - p)
                            alpha = if (motionEnabled) (entryAlpha * 1.15f).coerceIn(0f, 1f) else 1f
                        }
                        .transformable(state = transformState, canPan = { scaleAnim.value > 1.02f })
                        .pointerInput(source) {
                            detectTapGestures(
                                onTap = { controlsVisible = !controlsVisible },
                                onDoubleTap = { tapOffset ->
                                    val zoomOut = scaleAnim.value > 1.05f
                                    scope.launch {
                                        val scaleSpec = AsterSpring.motion<Float>(motionEnabled) { AsterSpring.spatial() }
                                        val offsetSpec = AsterSpring.motion<Offset>(motionEnabled) { AsterSpring.spatial() }
                                        if (zoomOut) {
                                            launch { scaleAnim.animateTo(1f, scaleSpec) }
                                            launch { offsetAnim.animateTo(Offset.Zero, offsetSpec) }
                                        } else {
                                            val targetScale = 2.5f
                                            val targetOffset = if (viewportSize.width > 0 && viewportSize.height > 0) {
                                                val center = Offset(viewportSize.width * 0.5f, viewportSize.height * 0.5f)
                                                val delta = tapOffset - center
                                                clampOffset(Offset(-delta.x * (targetScale - 1f), -delta.y * (targetScale - 1f)), targetScale)
                                            } else Offset.Zero
                                            launch { scaleAnim.animateTo(targetScale, scaleSpec) }
                                            launch { offsetAnim.animateTo(targetOffset, offsetSpec) }
                                        }
                                    }
                                }
                            )
                        },
                    contentScale = ContentScale.Fit,
                    onLoading = { imageLoaded = false; imageFailed = false },
                    onSuccess = { imageLoaded = true; imageFailed = false },
                    onError = { state ->
                        imageLoaded = false
                        imageFailed = true
                        if (BuildConfig.DEBUG) {
                            Log.e("AsterImage", "Lightbox load failed", state.result.throwable)
                        }
                    }
                )
                if (!imageLoaded && !imageFailed) {
                    AsterLoadingIndicator(Modifier.align(Alignment.Center), size = 34.dp, tint = Accent)
                }
                if (imageFailed) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.BrokenImage, null, Modifier.size(42.dp), tint = MutedInk)
                        Spacer(Modifier.height(10.dp))
                        Text("无法读取图片", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                }
                AnimatedVisibility(
                    visible = controlsVisible && entered && abs(animatedDragY) < 48f,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None,
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.72f),
                                        Color.Black.copy(alpha = 0.36f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .statusBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(color = Color.Black.copy(alpha = 0.52f), shape = CircleShape) {
                            AsterIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = "关闭预览",
                                onClick = ::requestDismiss,
                                tint = Color.White
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Text(
                                subtitle,
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        AnimatedVisibility(
                            visible = savedInline,
                            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + scaleIn(AsterSpring.spatial(), initialScale = 0.9f) else EnterTransition.None,
                            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None
                        ) {
                            Row {
                                Surface(color = Sage.copy(alpha = 0.92f), contentColor = Color.White, shape = CircleShape) {
                                    Text(
                                        "已保存 ✓",
                                        Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                        }
                        Surface(color = Color.Black.copy(alpha = 0.52f), contentColor = Color.White, shape = CircleShape) {
                            Text("${String.format(Locale.ROOT, "%.1f", scaleAnim.value)}×", Modifier.padding(horizontal = 11.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                AnimatedVisibility(
                    visible = controlsVisible && entered && abs(animatedDragY) < 48f,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + scaleIn(AsterSpring.spatial(), initialScale = 0.96f) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + scaleOut(AsterSpring.snappy(), targetScale = 0.97f) else ExitTransition.None,
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.76f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.navigationBarsPadding().padding(horizontal = 18.dp, vertical = 16.dp)) {
                            if (!prompt.isNullOrBlank()) {
                                Text(prompt, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(7.dp))
                            }
                            Text("双击缩放 · 双指移动 · 下滑关闭 · 单击隐藏控件", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                            val actionCount = listOfNotNull(onReuse, onShare, onSave).size
                            if (actionCount > 0) {
                                Spacer(Modifier.height(14.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (onReuse != null) {
                                        AsterPillButton(
                                            text = if (actionCount >= 3) "复用" else "复用参数",
                                            icon = Icons.Rounded.Refresh,
                                            onClick = onReuse,
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        )
                                    }
                                    if (onShare != null) {
                                        AsterPillButton(
                                            text = "分享",
                                            icon = Icons.Rounded.Share,
                                            onClick = onShare,
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        )
                                    }
                                    if (onSave != null) {
                                        AsterPillButton(
                                            text = if (savedInline) "已保存 ✓" else if (actionCount >= 3) "保存" else "保存到相册",
                                            icon = if (savedInline) Icons.Rounded.Check else Icons.Rounded.Download,
                                            primary = true,
                                            onClick = {
                                                onSave()
                                                savedInline = true
                                                savedToken += 1
                                            },
                                            modifier = Modifier.weight(1f).height(48.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataPill(text: String) {
    Surface(color = Canvas, shape = RoundedCornerShape(8.dp)) {
        Text(text, Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = MutedInk, style = MaterialTheme.typography.labelMedium)
    }
}








