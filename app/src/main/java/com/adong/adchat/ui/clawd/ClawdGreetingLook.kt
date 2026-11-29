package com.adong.adchat.ui.clawd

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 迎宾大 Clawd 的 6 套专属形象装扮（含像素装饰 + 动态特效 + 专属招牌动作 + 性格台词）。
 *
 * 与原版 `clawd_data.json` 共用同一套 16×16 美术格坐标系，所有配饰严格对齐身体顶部（y=6）与眼部（y=8..9），
 * 并自动随 `body` 剪辑帧（站立、伸展、压扁、歪身）实时跟随，不飘浮、不穿模。
 */
@Immutable
enum class ClawdGreetingLook(
    val id: String,
    val label: String,
    val badge: String,
    val signatureActionLabel: String,
) {
    CLASSIC(
        id = "classic",
        label = "经典星芒",
        badge = "星芒",
        signatureActionLabel = "比心打招呼",
    ),
    NIGHTCAP(
        id = "nightcap",
        label = "星夜睡帽",
        badge = "睡帽",
        signatureActionLabel = "打盹呼呼",
    ),
    SHADES(
        id = "shades",
        label = "酷盖墨镜",
        badge = "墨镜",
        signatureActionLabel = "推镜耍帅",
    ),
    HEADPHONES(
        id = "headphones",
        label = "律动耳机",
        badge = "耳机",
        signatureActionLabel = "摇头听歌",
    ),
    BERET(
        id = "beret",
        label = "灵感贝雷帽",
        badge = "画师",
        signatureActionLabel = "蘸墨记灵感",
    ),
    WIZARD(
        id = "wizard",
        label = "星象巫师帽",
        badge = "星象",
        signatureActionLabel = "挥杖施法",
    ),
    SPROUT(
        id = "sprout",
        label = "清晨嫩芽",
        badge = "嫩芽",
        signatureActionLabel = "晒太阳发芽",
    );

    companion object {
        val ALL: List<ClawdGreetingLook> = entries

        fun fromId(id: String?): ClawdGreetingLook? = entries.firstOrNull { it.id == id }

        /** 无手动固定时，按时段 + 问候语槽位自动选出最贴合当下氛围的装扮。 */
        fun autoFor(band: Int, roll: Int): ClawdGreetingLook {
            val normalizedBand = ((band % 4) + 4) % 4
            val slot = ((roll % 3) + 3) % 3
            return when (normalizedBand) {
                0 -> when (slot) {
                    0 -> SPROUT
                    1 -> CLASSIC
                    else -> SPROUT
                }
                1 -> when (slot) {
                    0 -> SHADES
                    1 -> BERET
                    else -> HEADPHONES
                }
                2 -> when (slot) {
                    0 -> BERET
                    1 -> HEADPHONES
                    else -> WIZARD
                }
                else -> when (slot) {
                    0 -> NIGHTCAP
                    1 -> WIZARD
                    else -> NIGHTCAP
                }
            }
        }
    }
}

/** 迎宾大 Clawd 的形象持久化选择：null 表示“随时间自动换装”，非 null 表示用户手动锁定某套形象。 */
internal class ClawdGreetingLookStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    fun loadPinnedLook(): ClawdGreetingLook? = ClawdGreetingLook.fromId(prefs.getString(KEY_PINNED_LOOK, null))

    fun savePinnedLook(look: ClawdGreetingLook?) {
        val editor = prefs.edit()
        if (look == null) editor.remove(KEY_PINNED_LOOK) else editor.putString(KEY_PINNED_LOOK, look.id)
        editor.apply()
    }

    private companion object {
        const val PREFS_NAME = "clawd_greeting_mascot"
        const val KEY_PINNED_LOOK = "pinned_look_id"
    }
}

/** 形象专属叠加动作状态（在原有骨骼动画之上叠加配饰联动、律动、推镜、施法粒子等）。 */
@Immutable
internal data class ClawdSignatureMotion(
    val look: ClawdGreetingLook,
    val progress: Float,      // 0f..1f；< 0 表示常规待机/普通剪辑态
    val phaseSec: Float,      // 连续相位（秒），供耳机律动/睡帽绒球摆动/星芒闪烁使用
) {
    val active: Boolean get() = progress in 0f..1f
}

/** 根据当前 `body` 帧和位移，算出配饰应该紧贴的锚点偏移（美术格坐标）。 */
internal data class CostumeAnchor(
    val headX: Float,
    val headY: Float,
    val eyeX: Float,
    val eyeY: Float,
    val bodyWide: Boolean,
)

/** 一格像素点（相对锚点或绝对美术格坐标） */
internal data class CostumePixel(
    val x: Float,
    val y: Float,
    val argb: Int,
    val size: Float = 1f,
)

/** 纯 JVM 可测的形象配饰像素与配套动作物理求解器。 */
internal object ClawdCostumeArt {

    /** 推算某一帧的头顶与眼部锚点（精确对齐 `clawd_data.json` 的 9 种 `body` 形态）。 */
    fun anchorFor(
        bodyFrame: String?,
        bodyDx: Double,
        bodyDy: Double,
        eyesDx: Double,
        eyesDy: Double,
        rootDx: Double,
        rootDy: Double,
    ): CostumeAnchor {
        val (topOffsetY, topOffsetX, wide) = when (bodyFrame) {
            "tall" -> Triple(-1f, 0f, false)
            "squash" -> Triple(2f, 0f, true)
            "squash2" -> Triple(4f, 0f, true)
            "flat" -> Triple(7f, 0f, false)
            "leanR" -> Triple(0f, 0.5f, false)
            "leanL" -> Triple(0f, -0.5f, false)
            else -> Triple(0f, 0f, false)
        }
        val headX = (bodyDx + rootDx).toFloat() + topOffsetX
        val headY = 6f + topOffsetY + (bodyDy + rootDy).toFloat()
        val eyeX = (eyesDx + rootDx).toFloat() + topOffsetX * 0.5f
        val eyeY = 8f + topOffsetY.coerceAtLeast(0f) * 0.7f + (eyesDy + rootDy).toFloat()
        return CostumeAnchor(
            headX = headX,
            headY = headY,
            eyeX = eyeX,
            eyeY = eyeY,
            bodyWide = wide,
        )
    }

    /** 形象专属叠加弹性：比如耳机听歌时自然点头节拍、墨镜耍帅时微微昂头、睡帽打盹时柔和起伏。 */
    data class ExtraPose(
        val sx: Float = 1f,
        val sy: Float = 1f,
        val rotDeg: Float = 0f,
        val txCells: Float = 0f,
        val tyCells: Float = 0f,
    )

    fun extraPoseFor(motion: ClawdSignatureMotion): ExtraPose {
        val p = motion.progress
        return when (motion.look) {
            ClawdGreetingLook.HEADPHONES -> {
                if (motion.active) {
                    // 4 拍强律动点头 + 轻摇摆
                    val beat = sin(p * Math.PI * 8.0).toFloat()
                    val sway = sin(p * Math.PI * 4.0).toFloat()
                    ExtraPose(
                        sx = 1f + 0.045f * abs(beat),
                        sy = 1f - 0.055f * abs(beat),
                        rotDeg = sway * 5.2f,
                        tyCells = abs(beat) * 0.35f,
                    )
                } else {
                    // 待机也有极轻的音乐节拍点踏
                    val beat = sin(motion.phaseSec * Math.PI * 2.2).toFloat()
                    val dip = if (beat > 0.3f) (beat - 0.3f) / 0.7f else 0f
                    ExtraPose(
                        sx = 1f + 0.018f * dip,
                        sy = 1f - 0.022f * dip,
                        rotDeg = sin(motion.phaseSec * Math.PI * 1.1).toFloat() * 1.6f,
                    )
                }
            }
            ClawdGreetingLook.SHADES -> {
                if (motion.active) {
                    // 推墨镜耍帅：先微压蓄力 -> 微微昂头停顿 -> 帅气回落
                    val nod = when {
                        p < 0.25f -> -sin((p / 0.25f) * Math.PI).toFloat() * 3.5f
                        p < 0.72f -> sin(((p - 0.25f) / 0.47f) * Math.PI).toFloat() * 4.5f
                        else -> 0f
                    }
                    ExtraPose(
                        sx = 1f + if (p in 0.25f..0.72f) 0.025f else 0f,
                        sy = 1f + if (p in 0.25f..0.72f) 0.03f else 0f,
                        rotDeg = nod,
                    )
                } else ExtraPose()
            }
            ClawdGreetingLook.NIGHTCAP -> {
                // 睡帽慢速深呼吸起伏
                val breath = sin(motion.phaseSec * Math.PI * 0.9).toFloat()
                val amp = if (motion.active) 0.045f else 0.022f
                ExtraPose(
                    sx = 1f - breath * amp * 0.7f,
                    sy = 1f + breath * amp,
                    rotDeg = if (motion.active) sin(p * Math.PI * 2.0).toFloat() * 3.8f else breath * 1.2f,
                )
            }
            ClawdGreetingLook.WIZARD -> {
                if (motion.active) {
                    // 挥杖施法：轻飘起一点点悬空感
                    val hover = sin(p * Math.PI).toFloat()
                    ExtraPose(
                        sx = 1f - 0.02f * hover,
                        sy = 1f + 0.04f * hover,
                        rotDeg = sin(p * Math.PI * 3.0).toFloat() * 3.2f,
                        tyCells = -hover * 1.25f,
                    )
                } else ExtraPose()
            }
            ClawdGreetingLook.SPROUT -> {
                if (motion.active) {
                    // 晒太阳舒展蹦一下
                    val hop = sin(p * Math.PI * 2.0).toFloat()
                    ExtraPose(
                        sx = 1f - 0.04f * hop,
                        sy = 1f + 0.06f * hop,
                        rotDeg = sin(p * Math.PI * 4.0).toFloat() * 2.8f,
                    )
                } else ExtraPose()
            }
            ClawdGreetingLook.BERET -> {
                if (motion.active) {
                    // 画师灵感乍现：轻点头 + 微倾作画
                    val tilt = sin(p * Math.PI * 2.0).toFloat()
                    ExtraPose(
                        rotDeg = tilt * 4.0f,
                        sx = 1f + 0.02f * abs(tilt),
                        sy = 1f - 0.02f * abs(tilt),
                    )
                } else ExtraPose()
            }
            ClawdGreetingLook.CLASSIC -> ExtraPose()
        }
    }

    /**
     * 产出某套形象在当前锚点与动作下的全部前景像素（帽饰/墨镜/耳机/魔法杖/光效）。
     * 所有坐标均为 16×16 框内美术格坐标，直接供 Canvas 像素锐利绘制。
     */
    fun overlayPixels(
        look: ClawdGreetingLook,
        anchor: CostumeAnchor,
        motion: ClawdSignatureMotion,
        night: Boolean,
    ): List<CostumePixel> {
        val out = ArrayList<CostumePixel>(96)
        val hx = anchor.headX
        val hy = anchor.headY
        val ex = anchor.eyeX
        val ey = anchor.eyeY
        val t = motion.phaseSec

        when (look) {
            ClawdGreetingLook.CLASSIC -> Unit

            ClawdGreetingLook.NIGHTCAP -> {
                // 藏青星夜睡帽 + 柔白毛边 + 会轻轻摆动的绒球
                val capPalette = mapOf(
                    'N' to 0xFF334978.toInt(),
                    'L' to 0xFF5372AD.toInt(),
                    'W' to if (night) 0xFFECE6DA.toInt() else 0xFFFBF8F1.toInt(),
                    'S' to 0xFFF7D574.toInt(),
                )
                appendGrid(
                    out,
                    rows = listOf(
                        ".....NNNNNN.....",
                        "...NNLLSLNNNN...",
                        "..NNNNNNNNNNNN..",
                        "..NNLLLLLLLLNN..",
                        "..WWWWWWWWWWWW..",
                    ),
                    ox = hx,
                    oy = hy - 5f,
                    palette = capPalette,
                )
                // 右侧垂下的帽尾与摆动绒球
                val sway = sin(t * 2.4f + if (motion.active) motion.progress * 6.28f else 0f) * 0.45f
                appendGrid(
                    out,
                    rows = listOf("NN.", ".NN"),
                    ox = hx + 14f + sway * 0.3f,
                    oy = hy - 2f,
                    palette = capPalette,
                )
                val pomColor = if (night) 0xFFF5EFE3.toInt() else 0xFFFFFDF8.toInt()
                val pomShadow = 0xFFD9CFC0.toInt()
                appendGrid(
                    out,
                    rows = listOf("PP", "PS"),
                    ox = hx + 15f + sway,
                    oy = hy + 0.1f + abs(sway) * 0.25f,
                    palette = mapOf('P' to pomColor, 'S' to pomShadow),
                )
                // 睡帽配套漂浮 Zzz（专属动作期间或深夜打盹期间缓慢上升）
                if (motion.active) {
                    val cycle = (motion.progress * 2.2f) % 1f
                    val zAlpha = ((1f - abs(cycle * 2f - 1f)) * 220f).toInt().coerceIn(30, 220)
                    val zColor = (zAlpha shl 24) or (if (night) 0xE6D7B6 else 0x5B6F99)
                    appendGrid(
                        out,
                        rows = listOf("ZZZ", "..Z", ".Z.", "ZZZ"),
                        ox = hx + 13.5f + cycle * 2.2f,
                        oy = hy - 4.5f - cycle * 3.4f,
                        palette = mapOf('Z' to zColor),
                        pixelSize = 0.68f,
                    )
                }
            }

            ClawdGreetingLook.SHADES -> {
                // 酷盖墨镜：动作期间会先滑下一点露眼眨一下再帅气推回，并划过一道镜片高光扫光！
                val dropOffset = if (motion.active && motion.progress in 0.12f..0.46f) {
                    sin(((motion.progress - 0.12f) / 0.34f) * Math.PI).toFloat() * 1.15f
                } else 0f
                val shadesPal = mapOf(
                    'K' to 0xFF1A1918.toInt(),
                    'G' to 0xFF3A3936.toInt(),
                    'W' to 0xFFFDFBF6.toInt(),
                    'A' to 0xFF7AD4FF.toInt(),
                )
                appendGrid(
                    out,
                    rows = listOf(
                        ".KKKKKKKKKK.",
                        "KWGGK..KWGGK",
                        ".KKK....KKK.",
                    ),
                    ox = ex + 2f,
                    oy = ey + dropOffset,
                    palette = shadesPal,
                )
                // 镜片扫光（仅落在左右镜片内部，不越过中间鼻梁）
                val sweep = if (motion.active && motion.progress in 0.45f..0.85f) {
                    (motion.progress - 0.45f) / 0.40f
                } else {
                    val period = t % 4.6f
                    if (period in 3.9f..4.4f) (period - 3.9f) / 0.5f else -1f
                }
                if (sweep in 0f..1f) {
                    val lensOffset = (sweep * 3.0f).coerceIn(0f, 2.8f)
                    val leftX = ex + 3f + lensOffset
                    val rightX = ex + 10f + lensOffset
                    if (leftX <= ex + 5.6f) {
                        out.add(CostumePixel(leftX, ey + 0.9f + dropOffset, 0xEEFFFFFF.toInt(), 0.88f))
                    }
                    if (rightX <= ex + 12.6f) {
                        out.add(CostumePixel(rightX, ey + 0.9f + dropOffset, 0xEEFFFFFF.toInt(), 0.88f))
                    }
                }
            }

            ClawdGreetingLook.HEADPHONES -> {
                // 头戴式复古监听耳机（暖橘高光耳罩 + 金属头梁）
                val hpPal = mapOf(
                    'K' to 0xFF282523.toInt(),
                    'H' to 0xFF56504B.toInt(),
                    'A' to 0xFFE5825E.toInt(),
                    'W' to 0xFFFDF6EA.toInt(),
                )
                appendGrid(
                    out,
                    rows = listOf(
                        "...KKKKKKKKKK...",
                        "..KHHHHHHHHHHK..",
                        ".KK..........KK.",
                        "KAK..........KAK",
                        "KWK..........KWK",
                        "KAK..........KAK",
                        ".KK..........KK.",
                    ),
                    ox = hx,
                    oy = hy - 2f,
                    palette = hpPal,
                )
                // 浮动双音符（专属听歌动作时欢快跳出，待机时柔和慢飘）
                val noteCycle = if (motion.active) (motion.progress * 2.5f) % 1f else (t * 0.42f) % 1f
                val alphaRatio = if (motion.active) 0.95f else 0.52f
                val fade = (1f - abs(noteCycle * 2f - 1f)).coerceIn(0f, 1f)
                val noteAlpha = (fade * alphaRatio * 255f).toInt().coerceIn(0, 255)
                if (noteAlpha > 20) {
                    val noteColor = (noteAlpha shl 24) or 0xD97757
                    val note2Color = (noteAlpha shl 24) or 0x5B8FB9
                    appendGrid(
                        out,
                        rows = listOf(".NN", ".N.", "NN."),
                        ox = hx + 15.2f + sin(noteCycle * 6.28f) * 0.6f,
                        oy = hy - 1.5f - noteCycle * 3.5f,
                        palette = mapOf('N' to noteColor),
                        pixelSize = 0.72f,
                    )
                    if (motion.active) {
                        val c2 = (noteCycle + 0.5f) % 1f
                        appendGrid(
                            out,
                            rows = listOf(".N", ".N", "NN"),
                            ox = hx - 2.4f - cos(c2 * 6.28f) * 0.5f,
                            oy = hy - 0.8f - c2 * 3.2f,
                            palette = mapOf('N' to note2Color),
                            pixelSize = 0.70f,
                        )
                    }
                }
            }

            ClawdGreetingLook.BERET -> {
                // 复古酒红画师贝雷帽 + 侧挂铅笔/小调色火花
                val beretPal = mapOf(
                    'r' to 0xFFB8453E.toInt(),
                    'R' to 0xFF8C2D27.toInt(),
                    'B' to 0xFFD96459.toInt(),
                    'G' to 0xFFE8B64A.toInt(),
                )
                appendGrid(
                    out,
                    rows = listOf(
                        "......RR......",
                        "..rrBBBBBBrr..",
                        ".rBBBBBBBBrrr.",
                        ".RRRRRRRRRRRR.",
                    ),
                    ox = hx + 1f,
                    oy = hy - 4f,
                    palette = beretPal,
                )
                // 专属灵感动作时，头顶闪出一串暖金 + 湖蓝颜料星点
                if (motion.active) {
                    val pop = sin(motion.progress * Math.PI).toFloat()
                    val sparks = listOf(
                        Triple(hx + 14.8f, hy - 3.6f - pop * 1.4f, 0xFFE8B64A.toInt()),
                        Triple(hx + 16.4f, hy - 1.5f - pop * 1.0f, 0xFF5B8FB9.toInt()),
                        Triple(hx - 1.2f, hy - 2.6f - pop * 1.2f, 0xFFD97757.toInt()),
                    )
                    for ((sx, sy, col) in sparks) {
                        out.add(CostumePixel(sx, sy, col, 0.85f))
                    }
                }
            }

            ClawdGreetingLook.WIZARD -> {
                // 星空巫师尖帽 + 金色星纹帽带 + 右侧悬浮星辰法杖
                val wizPal = mapOf(
                    'B' to 0xFF3E5F9E.toInt(),
                    'D' to 0xFF2B4373.toInt(),
                    'G' to 0xFFE8B64A.toInt(),
                    'Y' to 0xFFFFF4C2.toInt(),
                )
                appendGrid(
                    out,
                    rows = listOf(
                        "..........D...",
                        "........DBBB..",
                        "......BBYBBBB.",
                        ".....BBBBBBYB.",
                        "....GGGGGGGG..",
                        "DDBBBBBBBBBBDD",
                    ),
                    ox = hx + 1f,
                    oy = hy - 6f,
                    palette = wizPal,
                )
                // 右侧小星辰魔杖（暖金外沿 + 柔白星芯，浅纸/深夜模式皆清晰可见）
                val wandLift = if (motion.active) sin(motion.progress * Math.PI * 3.0).toFloat() * 1.4f else sin(t * 2f) * 0.25f
                val wandX = hx + 15.2f
                val wandY = hy + 1.2f - wandLift
                val wandCore = if (motion.active) 'Y' else 'G'
                appendGrid(
                    out,
                    rows = listOf(
                        "..G.",
                        ".G${wandCore}G",
                        "..G.",
                        ".N..",
                        "N...",
                    ),
                    ox = wandX,
                    oy = wandY,
                    palette = mapOf(
                        'G' to 0xFFD99A2B.toInt(),
                        'Y' to 0xFFFFF8D6.toInt(),
                        'N' to 0xFF8B5E3C.toInt(),
                    ),
                    pixelSize = 0.82f,
                )
                if (motion.active) {
                    for (i in 0 until 4) {
                        val a = (motion.progress * 6.28f) + i * 1.57f
                        val radius = 1.4f + motion.progress * 2.6f
                        val px = wandX + 1.5f + cos(a) * radius
                        val py = wandY + 0.5f + sin(a) * radius * 0.7f
                        val col = if (i % 2 == 0) 0xFFE8A838.toInt() else 0xFF5B8FB9.toInt()
                        out.add(CostumePixel(px, py, col, 0.75f))
                    }
                }
            }

            ClawdGreetingLook.SPROUT -> {
                // 头顶会随风轻摇的清晨嫩芽（晒太阳专属动作时嫩叶张开冒金光）
                val sway = sin(t * 2.8f + if (motion.active) motion.progress * 9.4f else 0f) * 0.55f
                val sproutPal = mapOf(
                    'G' to 0xFF4F9D69.toInt(),
                    'L' to 0xFF83C987.toInt(),
                    'S' to 0xFF3E7C52.toInt(),
                )
                appendGrid(
                    out,
                    rows = listOf(
                        ".GG..GG.",
                        "GLLGGLLG",
                        ".GGSSGG.",
                        "...SS...",
                    ),
                    ox = hx + 4f + sway * 0.6f,
                    oy = hy - 4f,
                    palette = sproutPal,
                )
                if (motion.active) {
                    val glow = sin(motion.progress * Math.PI).toFloat()
                    val sunA = (glow * 230f).toInt().coerceIn(20, 230)
                    val sunGold = (sunA shl 24) or 0xF5C84C
                    out.add(CostumePixel(hx + 7.5f, hy - 5.6f - glow * 0.6f, sunGold, 0.9f))
                    out.add(CostumePixel(hx + 5.1f - glow * 0.5f, hy - 4.8f, sunGold, 0.75f))
                    out.add(CostumePixel(hx + 10.1f + glow * 0.5f, hy - 4.8f, sunGold, 0.75f))
                }
            }
        }
        return out
    }

    private fun appendGrid(
        out: MutableList<CostumePixel>,
        rows: List<String>,
        ox: Float,
        oy: Float,
        palette: Map<Char, Int>,
        pixelSize: Float = 1f,
    ) {
        for (ry in rows.indices) {
            val row = rows[ry]
            for (rx in row.indices) {
                val ch = row[rx]
                if (ch == '.' || ch == ' ') continue
                val argb = palette[ch] ?: continue
                out.add(
                    CostumePixel(
                        x = ox + rx * pixelSize,
                        y = oy + ry * pixelSize,
                        argb = argb,
                        size = pixelSize,
                    )
                )
            }
        }
    }
}
