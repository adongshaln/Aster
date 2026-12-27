package com.adong.adchat

import android.content.SharedPreferences
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.theme.Surface

/** Allow the editor and its results to remain side by side after adding a rail. */
internal fun workspaceRailWidth(width: Dp, height: Dp, fontScale: Float): Dp {
    val rail = if (fontScale > 1.25f) 104.dp else 86.dp
    return if (width >= 780.dp + rail && height >= 440.dp) rail else 0.dp
}

internal fun workspaceOrder(raw: String): List<AppPage> {
    val defaults = listOf(AppPage.Projects, AppPage.Library, AppPage.Rp, AppPage.Draw, AppPage.Media)
    return (raw.split(",").mapNotNull { name -> defaults.find { it.name == name } } + defaults).distinct()
}

@Composable
internal fun rememberWorkspaceOrder(): List<AppPage> {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { context.getSharedPreferences("aster_navigation", 0) }
    fun read() = workspaceOrder(prefs.getString("order", "").orEmpty())
    var order by remember(prefs) { mutableStateOf(read()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "order" || key == null) order = read()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return order
}

internal fun android.view.KeyEvent.isFindShortcut(): Boolean =
    keyCode == android.view.KeyEvent.KEYCODE_K && (isCtrlPressed || isMetaPressed) &&
        !isAltPressed && !isShiftPressed

/** Preserve one composition for the active destination while a resizable window crosses the breakpoint. */
@Composable
internal fun AdaptiveShell(
    current: AppPage,
    onNavigate: (AppPage) -> Unit,
    onFind: () -> Unit,
    content: @Composable BoxScope.(wide: Boolean) -> Unit
) {
    val motion = LocalAsterMotionEnabled.current
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent { key ->
        // Consume the modified key before any focused editor interprets it.
        val event = key.nativeKeyEvent
        if (!event.isFindShortcut()) return@onPreviewKeyEvent false
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) onFind()
        true
    }) {
        // A density change can leave pixel constraints unchanged (display zoom and multi-window).
        val railWidth = with(LocalDensity.current) {
            workspaceRailWidth(constraints.maxWidth.toDp(), constraints.maxHeight.toDp(), fontScale)
        }
        val wide = railWidth > 0.dp
        AsterBackdrop()
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
            AnimatedVisibility(wide,
                enter = if (motion) fadeIn(AsterSpring.editorial()) +
                    expandHorizontally(AsterSpring.spatial(), expandFrom = Alignment.Start) else EnterTransition.None,
                exit = if (motion) fadeOut(AsterSpring.fadeOutSpec()) +
                    shrinkHorizontally(AsterSpring.snappy(), shrinkTowards = Alignment.Start) else ExitTransition.None
            ) {
                val width = if (LocalDensity.current.fontScale > 1.25f) 104.dp else 86.dp
                val pages = rememberWorkspaceOrder()
                Box {
                    Column(Modifier.width(width).fillMaxHeight()
                        .then(if (LocalAsterGlass.current == null) Modifier.background(Surface)
                            else Modifier.asterGlass(AsterShape.editor, interactive = false))
                        .statusBarsPadding().navigationBarsPadding().testTag("workspace-rail").padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AsterMark(Modifier.padding(top = 17.dp, bottom = 4.dp).size(29.dp))
                        AsterIconButton(Icons.Rounded.Search, "全局查找", onFind)
                        HorizontalDivider(Modifier.width(40.dp), color = Hairline)
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf(AppPage.Chat) + pages).forEach { page ->
                                key(page) { RailItem(page, current == page) { onNavigate(page) } }
                            }
                        }
                        RailItem(AppPage.Settings, current == AppPage.Settings) { onNavigate(AppPage.Settings) }
                        Spacer(Modifier.height(4.dp))
                    }
                    VerticalDivider(Modifier.align(Alignment.CenterEnd), color = Hairline)
                }
            }
            // Material positions the closed history sheet beyond the content's start edge.
            // Clip all off-stage drawer and page transitions before they reach the rail.
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) { content(wide) }
        }
    }
}

@Composable
private fun RailItem(page: AppPage, active: Boolean, select: () -> Unit) {
    val motion = LocalAsterMotionEnabled.current
    val interaction = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (active) AccentSoft else Surface,
        AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "rail-fill")
    val foreground by animateColorAsState(if (active) AccentInk else MutedInk,
        AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "rail-ink")
    Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("rail-${page.name}")
        .appleSpringPressable(pressedScale = .95f, enableHaptics = false, interactionSource = interaction)
        .clip(AsterShape.control).background(fill).semantics { selected = active }
        .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = rememberAsterClick(select))
        .padding(horizontal = 4.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Icon(page.icon, null, Modifier.size(22.dp), tint = foreground)
        Text(page.label, color = foreground, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
}
