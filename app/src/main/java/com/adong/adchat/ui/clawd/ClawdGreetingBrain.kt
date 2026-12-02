package com.adong.adchat.ui.clawd

import kotlin.math.abs

/**
 * 问候语迎宾大 Clawd 的纯 JVM 灵性大脑（零 Android 依赖，可完整单测）。
 *
 * 与底部工位 `ClawdBigRuntime` 分工不同：
 * - 底部大爪专精打字节奏、流式写稿、爬小爪头与物理抛投；
 * - 迎宾大爪专精「时段语境 × 专属形象（睡帽/墨镜/耳机/贝雷帽/巫师帽/嫩芽/经典星芒）× 配套招牌动作 × 问候语呼应」，
 *   让空态页的问候语真正“活”起来。
 */
internal object ClawdGreetingChoreography {

    data class GreetingScene(
        val openingClipId: String,
        val openingDurationMs: Long,
        val followUpClipId: String? = null,
        val subtitle: String,
        val openingWhisper: String? = null,
        val drowsyOpening: Boolean = false,
        val triggerSignature: Boolean = false,
    )

    data class Reaction(
        val clipId: String,
        val durationMs: Long,
        val followUpClipId: String? = null,
        val whisper: String,
        val whisperDurationMs: Long = DEFAULT_WHISPER_MS,
        val cycleGreeting: Boolean = false,
        val sulking: Boolean = false,
        val rerollSticks: Boolean = false,
        val triggerSignature: Boolean = false,
    )

    const val DEFAULT_WHISPER_MS = 3_400L
    const val POKE_CHAIN_WINDOW_MS = 3_400L
    const val AMBIENT_MIN_DELAY_MS = 14_000L
    const val AMBIENT_SPAN_DELAY_MS = 8_000L

    /**
     * 按宽时段（0清晨 / 1午后 / 2傍晚 / 3深夜）、问候语槽位（0..2）以及当前形象装扮，
     * 编排贴合形象性格的开场动作与温润副标题。
     */
    fun sceneFor(
        band: Int,
        roll: Int,
        hasModel: Boolean,
        look: ClawdGreetingLook = ClawdGreetingLook.CLASSIC,
    ): GreetingScene {
        if (!hasModel) {
            return GreetingScene(
                openingClipId = "point",
                openingDurationMs = 1_500L,
                followUpClipId = "lean",
                subtitle = "连上第一个模型，就能一起聊天啦。",
                openingWhisper = "先连个模型吧",
            )
        }
        // 非经典装扮优先演一套贴合形象的招牌开场，保留时段气息同时突出装扮性格
        when (look) {
            ClawdGreetingLook.NIGHTCAP -> return GreetingScene(
                openingClipId = "drowsy",
                openingDurationMs = 6_800L,
                subtitle = "戴着星夜睡帽陪你，慢慢聊也不急。",
                drowsyOpening = true,
                triggerSignature = true,
            )
            ClawdGreetingLook.SHADES -> return GreetingScene(
                openingClipId = "spin",
                openingDurationMs = 1_400L,
                followUpClipId = "lean",
                subtitle = "墨镜已戴好，什么难题都放马过来。",
                triggerSignature = true,
            )
            ClawdGreetingLook.HEADPHONES -> return GreetingScene(
                openingClipId = "around",
                openingDurationMs = 2_200L,
                subtitle = "戴着耳机踩节拍，聊点轻松的还是正经的？",
                triggerSignature = true,
            )
            ClawdGreetingLook.BERET -> return GreetingScene(
                openingClipId = "letter",
                openingDurationMs = 7_600L,
                subtitle = "贝雷帽配纸笔，随时接住你的新灵感。",
                triggerSignature = true,
            )
            ClawdGreetingLook.WIZARD -> return GreetingScene(
                openingClipId = "heart",
                openingDurationMs = 2_100L,
                subtitle = "星象帽就位，今天想施展什么点子？",
                triggerSignature = true,
            )
            ClawdGreetingLook.SPROUT -> return GreetingScene(
                openingClipId = "plant",
                openingDurationMs = 7_400L,
                subtitle = "头顶冒了新芽，把想法种进今天的纸页里。",
                triggerSignature = true,
            )
            ClawdGreetingLook.CLASSIC -> Unit
        }

        val normalizedBand = ((band % 4) + 4) % 4
        val slot = ((roll % 3) + 3) % 3
        return when (normalizedBand) {
            0 -> when (slot) {
                0 -> GreetingScene(
                    openingClipId = "stretch",
                    openingDurationMs = 3_200L,
                    subtitle = "刚伸完懒腰，写作、思考或随口聊聊都行。",
                )
                1 -> GreetingScene(
                    openingClipId = "tilt",
                    openingDurationMs = 2_400L,
                    followUpClipId = "untilt",
                    subtitle = "头顶冒出小问号，随时和你一起拆解。",
                )
                else -> GreetingScene(
                    openingClipId = "plant",
                    openingDurationMs = 8_400L,
                    subtitle = "把新念头种进纸页里，看看会长成什么。",
                )
            }
            1 -> when (slot) {
                0 -> GreetingScene(
                    openingClipId = "tilt",
                    openingDurationMs = 2_400L,
                    followUpClipId = "untilt",
                    subtitle = "摊开来一起看看，也许很快就有眉目。",
                )
                1 -> GreetingScene(
                    openingClipId = "letter",
                    openingDurationMs = 8_800L,
                    subtitle = "纸页和羽毛笔都备好了，随时动笔。",
                )
                else -> GreetingScene(
                    openingClipId = "butterfly",
                    openingDurationMs = 9_000L,
                    subtitle = "正四处张望呢，讲讲遇到的新鲜事。",
                )
            }
            2 -> when (slot) {
                0 -> GreetingScene(
                    openingClipId = "letter",
                    openingDurationMs = 8_800L,
                    subtitle = "把今天的片段轻轻收进纸页里吧。",
                )
                1 -> GreetingScene(
                    openingClipId = "lean",
                    openingDurationMs = 1_900L,
                    subtitle = "探着头，等你翻开下一幕。",
                )
                else -> GreetingScene(
                    openingClipId = "spin",
                    openingDurationMs = 1_200L,
                    followUpClipId = "heart",
                    subtitle = "转个身换个方向，说不定豁然开朗。",
                )
            }
            else -> when (slot) {
                0 -> GreetingScene(
                    openingClipId = "drowsy",
                    openingDurationMs = 7_600L,
                    subtitle = "夜色安静，慢悠悠聊会儿也很好。",
                    drowsyOpening = true,
                )
                1 -> GreetingScene(
                    openingClipId = "lean",
                    openingDurationMs = 1_900L,
                    subtitle = "零碎的念头，丢过来一起理清楚。",
                )
                else -> GreetingScene(
                    openingClipId = "heart",
                    openingDurationMs = 1_900L,
                    subtitle = "不用想太完整，先写下第一句。",
                )
            }
        }
    }

    /** 换装瞬间与点击触发的「形象专属招牌动作」：每套形象都有独一无二的演出与台词。 */
    fun signatureReactionFor(
        look: ClawdGreetingLook,
        rig: RigData?,
        fromWardrobeSwitch: Boolean,
    ): Reaction = when (look) {
        ClawdGreetingLook.CLASSIC -> Reaction(
            clipId = "heart",
            durationMs = clipDurationMs(rig, "heart"),
            whisper = if (fromWardrobeSwitch) "换回经典星芒，清爽回归！" else "换句开场问问你～",
            cycleGreeting = !fromWardrobeSwitch,
            triggerSignature = true,
        )
        ClawdGreetingLook.NIGHTCAP -> Reaction(
            clipId = if (fromWardrobeSwitch) "stretch" else "sleep",
            durationMs = if (fromWardrobeSwitch) clipDurationMs(rig, "stretch") else 4_200L,
            followUpClipId = if (fromWardrobeSwitch) "drowsy" else null,
            whisper = if (fromWardrobeSwitch) "戴上睡帽，呼呼待机中…" else "拉紧睡帽，软绵绵陪你聊",
            cycleGreeting = !fromWardrobeSwitch,
            triggerSignature = true,
        )
        ClawdGreetingLook.SHADES -> Reaction(
            clipId = "spin",
            durationMs = 1_800L,
            followUpClipId = "point",
            whisper = if (fromWardrobeSwitch) "推一下墨镜，今天也超稳" else "酷盖接单，换句开场！",
            cycleGreeting = !fromWardrobeSwitch,
            triggerSignature = true,
        )
        ClawdGreetingLook.HEADPHONES -> Reaction(
            clipId = "glowstick2",
            durationMs = clipDurationMs(rig, "glowstick2"),
            whisper = if (fromWardrobeSwitch) "耳机戴好，BGM 切到灵感频道♪" else "踩着鼓点，帮你换了一句♪",
            cycleGreeting = !fromWardrobeSwitch,
            rerollSticks = true,
            triggerSignature = true,
        )
        ClawdGreetingLook.BERET -> Reaction(
            clipId = "letter",
            durationMs = 4_200L,
            whisper = if (fromWardrobeSwitch) "画师贝雷帽上线，记下好点子" else "蘸点墨水，换句开场白",
            cycleGreeting = !fromWardrobeSwitch,
            triggerSignature = true,
        )
        ClawdGreetingLook.WIZARD -> Reaction(
            clipId = "tramp",
            durationMs = 2_100L,
            followUpClipId = "heart",
            whisper = if (fromWardrobeSwitch) "星象帽就绪，施个顺心魔法✦" else "魔杖一点，换来一句新开场✦",
            cycleGreeting = !fromWardrobeSwitch,
            triggerSignature = true,
        )
        ClawdGreetingLook.SPROUT -> Reaction(
            clipId = "plant",
            durationMs = 4_600L,
            whisper = if (fromWardrobeSwitch) "冒出小嫩芽啦，元气满满！" else "晒晒太阳，冒出个新话题",
            cycleGreeting = !fromWardrobeSwitch,
            triggerSignature = true,
        )
    }

    /** 结合当前形象与时段，选出最贴切的静置自主小日常。 */
    fun ambientPool(band: Int, look: ClawdGreetingLook = ClawdGreetingLook.CLASSIC): List<String> = when (look) {
        ClawdGreetingLook.NIGHTCAP -> listOf("drowsy", "sleep", "stretch", "polish", "heart")
        ClawdGreetingLook.SHADES -> listOf("spin", "point", "around", "polish", "glowstick", "lean")
        ClawdGreetingLook.HEADPHONES -> listOf("glowstick", "glowstick2", "spin", "tramp", "around", "heart")
        ClawdGreetingLook.BERET -> listOf("letter", "polish", "plant", "tilt", "around", "heart")
        ClawdGreetingLook.WIZARD -> listOf("butterfly", "spin", "tramp", "heart", "letter", "glowstick")
        ClawdGreetingLook.SPROUT -> listOf("plant", "butterfly", "stretch", "tramp", "heart", "around")
        ClawdGreetingLook.CLASSIC -> when (((band % 4) + 4) % 4) {
            0 -> listOf("polish", "plant", "stretch", "around", "lean", "heart")
            1 -> listOf("butterfly", "letter", "eat", "around", "spin", "tramp", "heart")
            2 -> listOf("letter", "polish", "heart", "lean", "stretch", "glowstick")
            else -> listOf("drowsy", "polish", "heart", "around", "stretch")
        }
    }

    /** 统一为循环/单次剪辑确定合理播放时长，确保循环剪辑也能优雅收尾。 */
    fun clipDurationMs(rig: RigData?, clipId: String): Long {
        val clip = rig?.clips?.get(clipId)
        return when (clipId) {
            "tilt" -> 2_400L
            "wow" -> 1_900L
            "drowsy" -> 6_200L
            "sleep" -> 4_700L
            else -> (clip?.dur ?: 1_800).toLong().coerceAtLeast(400L)
        }
    }
}

/**
 * 问候语大 Clawd 的状态机实例（单线程主线程驱动 / 单元测试同步推进）。
 */
internal class ClawdGreetingBrain(
    private val initialBand: Int,
    private val initialRoll: Int,
    private val hasModel: Boolean,
    private val userName: String = "",
    initialPinnedLook: ClawdGreetingLook? = null,
) {
    data class Snapshot(
        val look: ClawdGreetingLook = ClawdGreetingLook.CLASSIC,
        val pinnedLook: ClawdGreetingLook? = null,
        val clipId: String? = null,
        val clipSeq: Int = 0,
        val clipStartMs: Long = 0L,
        val clipEndMs: Long = 0L,
        val followUpClipId: String? = null,
        val signatureStartMs: Long = 0L,
        val signatureEndMs: Long = 0L,
        val whisper: String? = null,
        val whisperSeq: Int = 0,
        val whisperEndMs: Long = 0L,
        val subtitle: String = "写作、思考，或开启一段对话。",
        val sulking: Boolean = false,
        val drowsy: Boolean = false,
        val stickRollSeq: Int = 0,
    ) {
        fun signatureProgressAt(nowMs: Long): Float {
            val dur = signatureEndMs - signatureStartMs
            if (dur <= 0L || nowMs < signatureStartMs || nowMs >= signatureEndMs) return -1f
            return ((nowMs - signatureStartMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }
    }

    private var band: Int = initialBand
    private var roll: Int = initialRoll
    private var modelReady: Boolean = hasModel
    private var displayName: String = userName.trim()
    private var pinnedLook: ClawdGreetingLook? = initialPinnedLook

    private var pokeStreak: Int = 0
    private var lastPokeAtMs: Long = -10_000L
    private var ambientCursor: Int = abs(initialRoll)
    private var nextAmbientAtMs: Long = 0L
    private var lastDraftTail: Char? = null

    var state: Snapshot = buildInitialState(0L)
        private set

    private fun resolveActiveLook(): ClawdGreetingLook =
        pinnedLook ?: ClawdGreetingLook.autoFor(band, roll)

    private fun buildInitialState(nowMs: Long): Snapshot {
        val activeLook = resolveActiveLook()
        val scene = ClawdGreetingChoreography.sceneFor(band, roll, modelReady, activeLook)
        nextAmbientAtMs = nowMs + ClawdGreetingChoreography.AMBIENT_MIN_DELAY_MS
        val sigDur = if (scene.triggerSignature) scene.openingDurationMs.coerceAtMost(3_200L) else 0L
        return Snapshot(
            look = activeLook,
            pinnedLook = pinnedLook,
            clipId = scene.openingClipId,
            clipSeq = 1,
            clipStartMs = nowMs,
            clipEndMs = nowMs + scene.openingDurationMs,
            followUpClipId = scene.followUpClipId,
            signatureStartMs = if (sigDur > 0L) nowMs else 0L,
            signatureEndMs = if (sigDur > 0L) nowMs + sigDur else 0L,
            whisper = scene.openingWhisper,
            whisperSeq = if (scene.openingWhisper != null) 1 else 0,
            whisperEndMs = if (scene.openingWhisper != null) nowMs + 3_200L else 0L,
            subtitle = scene.subtitle,
            sulking = false,
            drowsy = scene.drowsyOpening,
            stickRollSeq = 0,
        )
    }

    /** 挂载时以真实单调时钟对齐初始动画起点，避免启动瞬间跳帧。 */
    fun syncStartClock(nowMs: Long) {
        val cur = state
        val dur = (cur.clipEndMs - cur.clipStartMs).coerceAtLeast(0L)
        val sigDur = (cur.signatureEndMs - cur.signatureStartMs).coerceAtLeast(0L)
        val whisperDur = (cur.whisperEndMs - cur.clipStartMs).coerceAtLeast(0L)
        nextAmbientAtMs = nowMs + ClawdGreetingChoreography.AMBIENT_MIN_DELAY_MS
        state = cur.copy(
            clipStartMs = nowMs,
            clipEndMs = if (cur.clipId != null) nowMs + dur else 0L,
            signatureStartMs = if (sigDur > 0L) nowMs else 0L,
            signatureEndMs = if (sigDur > 0L) nowMs + sigDur else 0L,
            whisperEndMs = if (cur.whisper != null && whisperDur > 0L) nowMs + whisperDur else 0L,
        )
    }

    /** 手动选择形象（传 null 恢复“随时间自动换装”），并立刻演绎该形象的招牌入场动作。 */
    fun selectLook(
        target: ClawdGreetingLook?,
        nowMs: Long,
        rig: RigData? = null,
    ): ClawdGreetingLook {
        pinnedLook = target
        pokeStreak = 0
        val effectiveLook = resolveActiveLook()
        val scene = ClawdGreetingChoreography.sceneFor(band, roll, modelReady, effectiveLook)
        val reaction = if (target == null) {
            ClawdGreetingChoreography.signatureReactionFor(effectiveLook, rig, fromWardrobeSwitch = true)
                .copy(whisper = "随时间自动换装 · ${effectiveLook.label}")
        } else {
            ClawdGreetingChoreography.signatureReactionFor(effectiveLook, rig, fromWardrobeSwitch = true)
        }
        state = state.copy(look = effectiveLook, pinnedLook = pinnedLook, subtitle = scene.subtitle)
        applyReaction(reaction, nowMs, overrideSubtitle = scene.subtitle)
        return effectiveLook
    }

    /** 快捷切到下一套形象（供双击大爪 / 左右轻滑大爪快捷换装使用）。 */
    fun cycleLook(nowMs: Long, rig: RigData? = null, step: Int = 1): ClawdGreetingLook {
        val list = ClawdGreetingLook.ALL
        val currentIdx = list.indexOf(state.look).coerceAtLeast(0)
        val nextIdx = ((currentIdx + step) % list.size + list.size) % list.size
        return selectLook(list[nextIdx], nowMs, rig)
    }

    /** 时段、问候语槽位、模型状态或昵称变化时温和更新氛围。 */
    fun updateContext(
        band: Int,
        roll: Int,
        hasModel: Boolean,
        userName: String,
        nowMs: Long,
        animateSceneChange: Boolean = false,
    ) {
        val trimmedName = userName.trim()
        val prevBand = this.band
        val prevModel = this.modelReady
        val sceneChanged = prevBand != band || this.roll != roll || prevModel != hasModel
        this.band = band
        this.roll = roll
        this.modelReady = hasModel
        this.displayName = trimmedName
        if (!sceneChanged) return

        // 仅跨时段或模型可用状态切换时自动换装；同一次空态里点换问候语不突兀换掉刚穿好的形象
        val nextLook = if (pinnedLook != null) {
            pinnedLook!!
        } else if (prevBand != band) {
            ClawdGreetingLook.autoFor(band, roll)
        } else {
            state.look
        }
        val scene = ClawdGreetingChoreography.sceneFor(band, roll, hasModel, nextLook)
        if (animateSceneChange) {
            val sigDur = if (scene.triggerSignature) scene.openingDurationMs.coerceAtMost(3_200L) else 0L
            scheduleClip(
                clipId = scene.openingClipId,
                durationMs = scene.openingDurationMs,
                followUpClipId = scene.followUpClipId,
                nowMs = nowMs,
                subtitle = scene.subtitle,
                drowsy = scene.drowsyOpening,
                sulking = false,
                signatureDurationMs = sigDur,
                look = nextLook,
            )
            if (scene.openingWhisper != null) {
                showWhisper(scene.openingWhisper, nowMs, 3_000L)
            }
        } else if (!state.sulking) {
            state = state.copy(look = nextLook, subtitle = scene.subtitle)
        }
    }

    /**
     * 轻点迎宾大 Clawd：
     * - 深夜/睡帽打盹时：先温柔叫醒；
     * - 未配置模型时：摇摇钳子提醒先连模型；
     * - 第 1 阶：演绎当前形象专属招牌动作并顺手换一句问候语；
     * - 第 2–5 阶：依次递进互动反应，体现鲜明小脾气。
     */
    fun onTap(nowMs: Long, rig: RigData? = null): ClawdGreetingChoreography.Reaction {
        if (!modelReady) {
            val reaction = ClawdGreetingChoreography.Reaction(
                clipId = "point",
                durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "point"),
                followUpClipId = "lean",
                whisper = "点下面连好模型，我就开工！",
            )
            applyReaction(reaction, nowMs)
            return reaction
        }

        if (state.drowsy || state.clipId == "drowsy" || state.clipId == "sleep") {
            pokeStreak = 0
            lastPokeAtMs = nowMs
            val wakeLine = if (state.look == ClawdGreetingLook.NIGHTCAP) {
                "扶正睡帽…嗯？我在呢，你说～"
            } else {
                "嗯？我在呢，你说～"
            }
            val reaction = ClawdGreetingChoreography.Reaction(
                clipId = "wake",
                durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "wake"),
                whisper = wakeLine,
                cycleGreeting = false,
                triggerSignature = true,
            )
            applyReaction(reaction, nowMs)
            return reaction
        }

        pokeStreak = if (nowMs - lastPokeAtMs <= ClawdGreetingChoreography.POKE_CHAIN_WINDOW_MS) {
            (pokeStreak + 1).coerceAtMost(5)
        } else {
            1
        }
        lastPokeAtMs = nowMs

        val reaction = when (pokeStreak) {
            1 -> {
                if (state.look != ClawdGreetingLook.CLASSIC) {
                    ClawdGreetingChoreography.signatureReactionFor(state.look, rig, fromWardrobeSwitch = false)
                } else {
                    val clips = listOf("poke1", "poke1Shy", "heart", "spin")
                    val whispers = listOf("换句开场问问你～", "诶嘿，想到一句新的", "今天也随时待命", "在听呢，想聊什么？")
                    val idx = abs(roll + state.clipSeq) % clips.size
                    val cid = clips[idx]
                    ClawdGreetingChoreography.Reaction(
                        clipId = cid,
                        durationMs = ClawdGreetingChoreography.clipDurationMs(rig, cid),
                        whisper = whispers[idx],
                        cycleGreeting = true,
                    )
                }
            }
            2 -> ClawdGreetingChoreography.Reaction(
                clipId = "poke2",
                durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "poke2"),
                whisper = when (state.look) {
                    ClawdGreetingLook.SHADES -> "墨镜差点歪了，又帮你换了一句"
                    ClawdGreetingLook.WIZARD -> "帽子差点歪咯，再变一句新开场"
                    ClawdGreetingLook.NIGHTCAP -> "绒球被你戳晃啦，换句问问你"
                    else -> "别挠痒痒呀，又帮你换了一句"
                },
                cycleGreeting = true,
                triggerSignature = true,
            )
            3 -> {
                val cid = if (state.clipSeq % 2 == 0) "tramp" else "poke3"
                ClawdGreetingChoreography.Reaction(
                    clipId = cid,
                    durationMs = ClawdGreetingChoreography.clipDurationMs(rig, cid),
                    whisper = "再戳我就要蹦起来咯",
                    cycleGreeting = false,
                    triggerSignature = true,
                )
            }
            4 -> {
                val cid = if (band == 3 && state.look != ClawdGreetingLook.HEADPHONES) "poke4" else "glowstick"
                ClawdGreetingChoreography.Reaction(
                    clipId = cid,
                    durationMs = ClawdGreetingChoreography.clipDurationMs(rig, cid),
                    whisper = if (cid == "glowstick") "好吧好吧，为你打个拍子！" else "晃得有点晕啦～",
                    cycleGreeting = false,
                    rerollSticks = cid == "glowstick",
                    triggerSignature = true,
                )
            }
            else -> {
                val cid = if (state.clipSeq % 2 == 0) "sulk" else "facepalm"
                ClawdGreetingChoreography.Reaction(
                    clipId = cid,
                    durationMs = ClawdGreetingChoreography.clipDurationMs(rig, cid),
                    whisper = "哼，别光戳我，快聊点正事啦",
                    whisperDurationMs = 3_600L,
                    cycleGreeting = false,
                    sulking = true,
                )
            }
        }
        applyReaction(reaction, nowMs)
        return reaction
    }

    /** 长按或轻轻抚摸大 Clawd：立刻开心顺毛并比心。 */
    fun onPet(nowMs: Long, rig: RigData? = null): ClawdGreetingChoreography.Reaction {
        pokeStreak = 0
        val named = displayName.takeIf { it.isNotEmpty() && it.length <= 12 }
        val lookWarmth = when (state.look) {
            ClawdGreetingLook.NIGHTCAP -> "睡帽暖烘烘的，很安心。"
            ClawdGreetingLook.SHADES -> "咳…戴墨镜也很喜欢被顺毛。"
            ClawdGreetingLook.HEADPHONES -> "这首歌和顺毛太配了♪"
            ClawdGreetingLook.BERET -> "摸摸画师帽，灵感咕嘟咕嘟冒出来！"
            ClawdGreetingLook.WIZARD -> "星辰祝福已送达，今天会很顺利✦"
            ClawdGreetingLook.SPROUT -> "小嫩芽摇摇晃晃，开心到发芽！"
            ClawdGreetingLook.CLASSIC -> "呼噜呼噜，很安心。"
        }
        val pool = buildList {
            add(lookWarmth)
            add("被顺毛啦，灵感加满！")
            if (named != null) add("$named，今天也会很顺利。")
        }
        val whisper = pool[abs(state.whisperSeq + roll) % pool.size]
        val reaction = ClawdGreetingChoreography.Reaction(
            clipId = "pet",
            durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "pet"),
            followUpClipId = "heart",
            whisper = whisper,
            whisperDurationMs = 3_800L,
            triggerSignature = true,
        )
        applyReaction(reaction, nowMs)
        return reaction
    }

    /** 用户直接点击问候语本身切换开场白时，大 Clawd 转头微笑呼应。 */
    fun onGreetingTapped(nowMs: Long, rig: RigData? = null) {
        pokeStreak = 0
        val cid = if (state.clipSeq % 2 == 0) "lean" else "around"
        scheduleClip(
            clipId = cid,
            durationMs = ClawdGreetingChoreography.clipDurationMs(rig, cid),
            followUpClipId = null,
            nowMs = nowMs,
            sulking = false,
            drowsy = false,
        )
    }

    /** 用户点击「一起想想」或「写点什么」入口胶囊时，大 Clawd 立刻进入角色。 */
    fun onStarterSelected(starterTitle: String, nowMs: Long, rig: RigData? = null) {
        pokeStreak = 0
        val reaction = if (starterTitle.contains("写")) {
            ClawdGreetingChoreography.Reaction(
                clipId = "letter",
                durationMs = 2_400L,
                whisper = "纸页铺好了，随时开始",
                triggerSignature = state.look == ClawdGreetingLook.BERET,
            )
        } else {
            ClawdGreetingChoreography.Reaction(
                clipId = "tilt",
                durationMs = 2_200L,
                followUpClipId = "untilt",
                whisper = "好，一起理理思路",
                triggerSignature = state.look == ClawdGreetingLook.WIZARD || state.look == ClawdGreetingLook.SHADES,
            )
        }
        applyReaction(reaction, nowMs)
    }

    /** 输入框聚焦时，若正在打盹或闲逛则立刻抬头专注倾听。 */
    fun onComposerFocusChanged(focused: Boolean, nowMs: Long, rig: RigData? = null) {
        if (!focused) return
        if (state.drowsy || state.clipId == "drowsy" || state.clipId == "sleep") {
            val reaction = ClawdGreetingChoreography.Reaction(
                clipId = "wake",
                durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "wake"),
                whisper = "来啦，我在听",
                whisperDurationMs = 2_400L,
            )
            applyReaction(reaction, nowMs)
        } else if (state.clipId == null || state.clipId in LONG_AMBIENT_CLIPS) {
            scheduleClip(
                clipId = "lean",
                durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "lean"),
                followUpClipId = null,
                nowMs = nowMs,
                sulking = false,
                drowsy = false,
            )
        }
    }

    /** 输入草稿末尾打出 `?` / `？` 或 `!` / `！` 时触发实时情绪共振。 */
    fun onDraftChanged(draft: String, nowMs: Long, rig: RigData? = null) {
        val tail = draft.trimEnd().lastOrNull()
        if (tail == lastDraftTail) return
        lastDraftTail = tail
        when (tail) {
            '?', '？' -> applyReaction(
                ClawdGreetingChoreography.Reaction(
                    clipId = "tilt",
                    durationMs = 2_400L,
                    followUpClipId = "untilt",
                    whisper = "嗯？我也好奇",
                    whisperDurationMs = 2_600L,
                ),
                nowMs,
            )
            '!', '！' -> applyReaction(
                ClawdGreetingChoreography.Reaction(
                    clipId = "wow",
                    durationMs = 1_900L,
                    whisper = "听起来很有意思！",
                    whisperDurationMs = 2_600L,
                    triggerSignature = true,
                ),
                nowMs,
            )
        }
    }

    /**
     * 时钟推进：负责剪辑结束切换 follow-up、专属特效到期清理、气泡自然退场、消气恢复与静置自主小日常。
     * 返回下一次状态边界事件还需要等待的毫秒数（供 LTPO 精准休眠，绝不空转）。
     */
    fun tick(nowMs: Long, rig: RigData? = null, allowAmbient: Boolean = true): Long {
        var cur = state
        var changed = false

        // 1. 气泡到期自动隐退
        if (cur.whisper != null && cur.whisperEndMs in 1L..nowMs) {
            cur = cur.copy(whisper = null, whisperEndMs = 0L)
            changed = true
        }

        // 2. 专属配饰动画到期归零
        if (cur.signatureEndMs in 1L..nowMs) {
            cur = cur.copy(signatureStartMs = 0L, signatureEndMs = 0L)
            changed = true
        }

        // 3. 当前剪辑到期 -> 播放衔接剪辑或回归自然待机
        if (cur.clipId != null && cur.clipEndMs in 1L..nowMs) {
            val follow = cur.followUpClipId
            if (follow != null) {
                val dur = ClawdGreetingChoreography.clipDurationMs(rig, follow)
                cur = cur.copy(
                    clipId = follow,
                    clipSeq = cur.clipSeq + 1,
                    clipStartMs = nowMs,
                    clipEndMs = nowMs + dur,
                    followUpClipId = null,
                    drowsy = follow == "drowsy" || follow == "sleep",
                    sulking = false,
                )
            } else {
                val restoredSubtitle = if (cur.sulking) {
                    ClawdGreetingChoreography.sceneFor(band, roll, modelReady, cur.look).subtitle
                } else {
                    cur.subtitle
                }
                cur = cur.copy(
                    clipId = null,
                    clipStartMs = 0L,
                    clipEndMs = 0L,
                    followUpClipId = null,
                    sulking = false,
                    drowsy = false,
                    subtitle = restoredSubtitle,
                )
                nextAmbientAtMs = nowMs + nextAmbientDelayMs()
            }
            changed = true
        }

        // 4. 空闲时触发贴合当前形象与时段的自主小日常（同时联动该形象配饰动画）
        if (cur.clipId == null && allowAmbient && modelReady && nextAmbientAtMs in 1L..nowMs) {
            val pool = ClawdGreetingChoreography.ambientPool(band, cur.look)
            val nextClip = pool[ambientCursor % pool.size]
            ambientCursor++
            val dur = ClawdGreetingChoreography.clipDurationMs(rig, nextClip)
            val reroll = nextClip == "glowstick" || nextClip == "glowstick2"
            val sigDur = if (cur.look != ClawdGreetingLook.CLASSIC) dur.coerceAtMost(3_200L) else 0L
            cur = cur.copy(
                clipId = nextClip,
                clipSeq = cur.clipSeq + 1,
                clipStartMs = nowMs,
                clipEndMs = nowMs + dur,
                followUpClipId = null,
                signatureStartMs = if (sigDur > 0L) nowMs else cur.signatureStartMs,
                signatureEndMs = if (sigDur > 0L) nowMs + sigDur else cur.signatureEndMs,
                drowsy = nextClip == "drowsy" || nextClip == "sleep",
                sulking = false,
                stickRollSeq = if (reroll) cur.stickRollSeq + 1 else cur.stickRollSeq,
            )
            nextAmbientAtMs = nowMs + dur + nextAmbientDelayMs()
            changed = true
        }

        if (changed) state = cur

        // 计算下一次需要唤醒的精确边界等待时间
        var nextWait = Long.MAX_VALUE
        if (cur.whisper != null && cur.whisperEndMs > nowMs) {
            nextWait = minOf(nextWait, cur.whisperEndMs - nowMs)
        }
        if (cur.signatureEndMs > nowMs) {
            nextWait = minOf(nextWait, cur.signatureEndMs - nowMs)
        }
        if (cur.clipId != null && cur.clipEndMs > nowMs) {
            nextWait = minOf(nextWait, cur.clipEndMs - nowMs)
        } else if (cur.clipId == null && allowAmbient && modelReady && nextAmbientAtMs > nowMs) {
            nextWait = minOf(nextWait, nextAmbientAtMs - nowMs)
        }
        return if (nextWait == Long.MAX_VALUE) 60_000L else nextWait.coerceAtLeast(16L)
    }

    private fun applyReaction(
        reaction: ClawdGreetingChoreography.Reaction,
        nowMs: Long,
        overrideSubtitle: String? = null,
    ) {
        val subtitle = overrideSubtitle ?: if (reaction.sulking) "再哄哄我就好了，或者直接开始聊吧。" else state.subtitle
        val sigDur = if (reaction.triggerSignature) reaction.durationMs.coerceIn(1_600L, 3_200L) else 0L
        scheduleClip(
            clipId = reaction.clipId,
            durationMs = reaction.durationMs,
            followUpClipId = reaction.followUpClipId,
            nowMs = nowMs,
            subtitle = subtitle,
            sulking = reaction.sulking,
            drowsy = reaction.clipId == "drowsy" || reaction.clipId == "sleep",
            rerollSticks = reaction.rerollSticks,
            signatureDurationMs = sigDur,
        )
        showWhisper(reaction.whisper, nowMs, reaction.whisperDurationMs)
    }

    private fun scheduleClip(
        clipId: String,
        durationMs: Long,
        followUpClipId: String?,
        nowMs: Long,
        subtitle: String = state.subtitle,
        sulking: Boolean = false,
        drowsy: Boolean = false,
        rerollSticks: Boolean = false,
        signatureDurationMs: Long = 0L,
        look: ClawdGreetingLook = state.look,
    ) {
        val cur = state
        nextAmbientAtMs = nowMs + durationMs + nextAmbientDelayMs()
        state = cur.copy(
            look = look,
            clipId = clipId,
            clipSeq = cur.clipSeq + 1,
            clipStartMs = nowMs,
            clipEndMs = nowMs + durationMs,
            followUpClipId = followUpClipId,
            signatureStartMs = if (signatureDurationMs > 0L) nowMs else cur.signatureStartMs,
            signatureEndMs = if (signatureDurationMs > 0L) nowMs + signatureDurationMs else cur.signatureEndMs,
            subtitle = subtitle,
            sulking = sulking,
            drowsy = drowsy,
            stickRollSeq = if (rerollSticks) cur.stickRollSeq + 1 else cur.stickRollSeq,
        )
    }

    private fun showWhisper(text: String, nowMs: Long, durationMs: Long) {
        val cur = state
        state = cur.copy(
            whisper = text,
            whisperSeq = cur.whisperSeq + 1,
            whisperEndMs = nowMs + durationMs,
        )
    }

    private fun nextAmbientDelayMs(): Long {
        val jitter = (abs(ambientCursor * 2_713 + roll * 997) % ClawdGreetingChoreography.AMBIENT_SPAN_DELAY_MS)
        return ClawdGreetingChoreography.AMBIENT_MIN_DELAY_MS + jitter
    }

    private companion object {
        val LONG_AMBIENT_CLIPS = setOf("polish", "plant", "letter", "butterfly", "eat", "glowstick", "glowstick2")
    }
}
