package com.adong.adchat.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.StudioDraft
import com.adong.adchat.data.StudioShelf
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*

private data class Idea(val name: String, val draft: StudioDraft)
private val ideas = listOf(
    Idea("海岸胶片", StudioDraft("夏末的海岸，远处一座白色灯塔，午后逆光穿过薄雾，近景有一小片浅色芦苇。视野开阔，低饱和蓝绿色，保留细微的胶片颗粒。", "1536x1024", "摄影")),
    Idea("山野海报", StudioDraft("竖版旅行海报，几层深青色山峦沿着河谷向远处铺开。暖橙色落日映在弯曲的河面上，简洁的套色版画，顶部留出标题空间，不加文字。", "1024x1536", "插画")),
    Idea("夜行列车", StudioDraft("从夜行列车的车窗望出去，靛蓝色群山和月亮映在湖中，远岸有星星点点的灯。玻璃上叠着车厢内温暖的倒影，安静的电影画面。", "1536x1024", "电影"))
)

@Composable
private fun Landscape(index: Int, modifier: Modifier) {
    val sky = listOf(0xFF86B6B9, 0xFFF0AD76, 0xFF192C4A)[index]
    val haze = listOf(0xFFF8E5C7, 0xFFF9DEAC, 0xFF8B7F9F)[index]
    val far = listOf(0xFF5B8E88, 0xFFA77959, 0xFF435070)[index]
    val near = listOf(0xFF255458, 0xFF30524D, 0xFF172E44)[index]
    Canvas(modifier.clip(AsterShape.control)) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(sky), Color(haze))))
        drawCircle(if (index == 1) Color(0xFFDC6745) else Color(0xFFFFF2CD),
            radius = h * if (index == 1) .2f else .125f, center = Offset(w * if (index == 2) .32f else .66f, h * .34f))
        if (index == 2) for (i in 1..18) {
            drawCircle(Color.White.copy(alpha = .67f), h * .006f, Offset((i * 47 % 99) / 100f * w, (i * 17 % 43) / 100f * h))
        }
        fun ridge(color: Color, vararg points: Pair<Float, Float>) {
            drawPath(Path().apply {
                moveTo(0f, h)
                points.forEach { (x, y) -> lineTo(x * w, y * h) }
                lineTo(w, h)
                close()
            }, color)
        }
        when (index) {
            0 -> ridge(Color(far), 0f to .49f, .15f to .43f, .32f to .56f, .55f to .47f,
                .74f to .61f, .91f to .42f, 1f to .49f)
            1 -> ridge(Color(far), 0f to .55f, .29f to .21f, .4f to .39f, .44f to .32f,
                .66f to .55f, .9f to .36f, 1f to .45f)
            else -> ridge(Color(far), 0f to .54f, .25f to .43f, .57f to .54f, .78f to .28f,
                .94f to .42f, 1f to .33f)
        }
        drawRect(Color(if (index == 2) 0xFF5B6C90 else 0xFFCFD6BC), Offset(0f, h * .63f), Size(w, .37f * h))
        // Reflected light on the water, clipped behind the near shore.
        if (index != 1) repeat(8) { i ->
            val dx = ((i * 7 % 5) - 2) * .023f
            val x = ((if (index == 2) .32f else .66f) + dx) * w
            val y = h * (.65f + i * .032f)
            val half = w * (.024f + (i * 3 % 7) * .008f)
            drawLine(Color(0xFFFFF2CD).copy(alpha = .56f - i * .05f),
                Offset(x - half, y), Offset(x + half, y), h * .009f)
        }
        if (index == 0) {
            drawRect(Color(0xFFFFF4DF), Offset(w * .24f, h * .31f), Size(w * .054f, h * .39f))
            drawRect(Color(0xFFA04C35), Offset(w * .23f, h * .27f), Size(w * .074f, h * .07f))
            drawRect(Color(near), Offset(w * .256f, h * .42f), Size(w * .022f, h * .06f))
        }
        ridge(Color(near), 0f to .54f, .15f to .64f, .27f to .62f, .5f to .83f, .72f to .96f,
            .84f to .82f, 1f to .74f)
        if (index == 1) {
            ridge(Color(near), 0f to .38f, .34f to .61f, .59f to .56f, .69f to .61f, 1f to .45f)
            drawPath(Path().apply {
                moveTo(.59f * w, .6f * h)
                cubicTo(.8f * w, .74f * h, .24f * w, .7f * h, .53f * w, h)
                lineTo(.32f * w, h)
                cubicTo(.12f * w, .75f * h, .79f * w, .74f * h, .59f * w, .6f * h)
                close()
            }, Color(haze))
        }
        if (index == 2) {
            for (i in 0..7) drawRect(Color(0xFFFFC170), Offset(w * (.6f + i * .043f), h * .61f), Size(.018f * w, h * .037f))
            drawRect(Color(0xFF112131), Offset(w * .1f, 0f), Size(w * .05f, h))
            drawRect(Color(0xFF112131), Offset(0f, h * .93f), Size(w, h * .07f))
        }
    }
}

@Composable
internal fun StudioIdeas(onUse: (StudioDraft) -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("studio-ideas"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ideas.forEachIndexed { index, idea ->
            val press = remember { MutableInteractionSource() }
            Column(Modifier.weight(1f).clip(AsterShape.control)
                .clickable(interactionSource = press, indication = ripple(), role = Role.Button,
                    onClickLabel = "使用示例", onClick = rememberAsterClick({ onUse(idea.draft) }))
                .appleSpringPressable(pressedScale = .955f, interactionSource = press)
                .background(Surface, AsterShape.control).border(1.dp, Hairline, AsterShape.control)
                .padding(4.dp).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Landscape(index, Modifier.fillMaxWidth().height(62.dp))
                Text(idea.name, color = Ink, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
internal fun StudioRecipes(
    shelf: StudioShelf, use: (StudioDraft) -> Unit, dismiss: () -> Unit
) {
    var deleting by remember { mutableStateOf<StudioDraft?>(null) }
    AsterOptionsSheet("创作配方", "保存描述、风格与比例。不会保存参考图或自动生成。", dismiss, Icons.Rounded.Palette) {
        val current = shelf.draft
        val already = current in shelf.saved
        val title = when {
            already -> "已保存当前配方"
            shelf.saved.size >= 24 -> "已保存 24 份，请先整理"
            current.prompt.isBlank() -> "写下描述后即可保存配方"
            current.prompt.length > 16_000 -> "描述过长，最多 16000 字符"
            else -> "保存当前配方"
        }
        AsterPillButton(title, { shelf.save() }, Modifier.fillMaxWidth(), primary = true,
            enabled = !already && current.prompt.isNotBlank() && current.prompt.length <= 16_000 && shelf.saved.size < 24,
            icon = if (already) Icons.Rounded.Check else Icons.Rounded.BookmarkAdd)
        AsterSectionLabel("灵感示例")
        var incoming by remember { mutableStateOf<StudioDraft?>(null) }
        val closeWithIdea = rememberSheetAction { incoming?.let { dismiss(); use(it) } }
        StudioIdeas { incoming = it; closeWithIdea() }
        val motion = LocalAsterMotionEnabled.current
        AsterReveal(shelf.saved.isNotEmpty(), label = "studio-presets") {
            Column(Modifier.fillMaxWidth()
                .then(if (motion) Modifier.animateContentSize(AsterSpring.spatial()) else Modifier)) {
                AsterSectionLabel("我的配方")
                shelf.saved.forEach { item ->
                    key(item) {
                        HorizontalDivider(color = Hairline)
                        val press = remember { MutableInteractionSource() }
                        Row(Modifier.fillMaxWidth().clip(AsterShape.control)
                            .clickable(interactionSource = press, indication = ripple(), role = Role.Button,
                                onClick = rememberSheetAction { dismiss(); use(item) })
                            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val format = when (item.ratio) {
                                "3:2" -> Modifier.size(32.dp, 21.dp)
                                "2:3" -> Modifier.size(21.dp, 32.dp)
                                else -> Modifier.size(26.dp)
                            }
                            val tint = if (item == current) AccentInk else MutedInk
                            Box(Modifier.size(42.dp).appleSpringPressable(.92f, interactionSource = press),
                                contentAlignment = Alignment.Center) {
                                Box(format.background(if (item == current) AccentSoft else SurfaceInset, AsterShape.icon)
                                    .border(1.dp, tint.copy(alpha = .55f), AsterShape.icon), contentAlignment = Alignment.Center) {
                                    if (item == current) Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = tint)
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(item.prompt, color = Ink, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text("${item.style} · ${item.ratio}", style = MaterialTheme.typography.labelMedium, color = AccentInk)
                            }
                            AsterIconButton(Icons.Rounded.DeleteOutline, "删除配方", { deleting = item }, tint = MutedInk)
                        }
                    }
                }
            }
        }
    }
    deleting?.let { item ->
        AdConfirmDialog("删除这份配方？", "当前画布和已生成的作品会保留。", "删除", "取消",
            Icons.Rounded.DeleteOutline, { shelf.remove(item); deleting = null }, { deleting = null }, destructive = true)
    }
}
