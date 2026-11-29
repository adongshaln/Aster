package com.adong.adchat.ui.clawd

import kotlin.math.abs

/**
 * 问候语迎宾大 Clawd 的纯 JVM 灵性大脑（零 Android 依赖，可完整单测）。
 *
 * 与底部工位 `ClawdBigRuntime` 分工不同：
 * - 底部大爪专精打字节奏、流式写稿、爬小爪头与物理抛投；
 * - 迎宾大爪专精「时段语境 × 问候语呼应 × 多阶交互性格 × 输入共振 × 静置陪伴」，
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
    )

    const val DEFAULT_WHISPER_MS = 3_400L
    const val POKE_CHAIN_WINDOW_MS = 3_400L
    const val AMBIENT_MIN_DELAY_MS = 14_000L
    const val AMBIENT_SPAN_DELAY_MS = 8_000L

    /**
     * 按宽时段（0清晨 / 1午后 / 2傍晚 / 3深夜，与 `greetingBand` 一致）与当前问候语槽位（0..2），
     * 给出严丝合缝的迎宾表演与温润副标题。
     * 注意：未配置模型时单独切换到期待连接的引导姿态。
     */
    fun sceneFor(band: Int, roll: Int, hasModel: Boolean): GreetingScene {
        if (!hasModel) {
            return GreetingScene(
                openingClipId = "point",
                openingDurationMs = 1_500L,
                followUpClipId = "lean",
                subtitle = "连上第一个模型，就能一起聊天啦。",
                openingWhisper = "先连个模型吧",
            )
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

    /** 各时段静置时的自主小日常（深夜保持柔和安静，不吵闹）。 */
    fun ambientPool(band: Int): List<String> = when (((band % 4) + 4) % 4) {
        0 -> listOf("polish", "plant", "stretch", "around", "lean", "heart")
        1 -> listOf("butterfly", "letter", "eat", "around", "spin", "tramp", "heart")
        2 -> listOf("letter", "polish", "heart", "lean", "stretch", "glowstick")
        else -> listOf("drowsy", "polish", "heart", "around", "stretch")
    }

    /** 统一为循环/单次剪辑确定合理播放时长，确保循环剪辑也能优雅收尾。 */
    fun clipDurationMs(rig: RigData?, clipId: String): Long {
        val clip = rig?.clips?.get(clipId)
        return when (clipId) {
            "tilt" -> 2_400L
            "wow" -> 1_900L
            "drowsy" -> 6_200L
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
) {
    data class Snapshot(
        val clipId: String? = null,
        val clipSeq: Int = 0,
        val clipStartMs: Long = 0L,
        val clipEndMs: Long = 0L,
        val followUpClipId: String? = null,
        val whisper: String? = null,
        val whisperSeq: Int = 0,
        val whisperEndMs: Long = 0L,
        val subtitle: String = "写作、思考，或开启一段对话。",
        val sulking: Boolean = false,
        val drowsy: Boolean = false,
        val stickRollSeq: Int = 0,
    )

    private var band: Int = initialBand
    private var roll: Int = initialRoll
    private var modelReady: Boolean = hasModel
    private var displayName: String = userName.trim()

    private var pokeStreak: Int = 0
    private var lastPokeAtMs: Long = -10_000L
    private var ambientCursor: Int = abs(initialRoll)
    private var nextAmbientAtMs: Long = 0L
    private var lastDraftTail: Char? = null

    var state: Snapshot = buildInitialState(0L)
        private set

    private fun buildInitialState(nowMs: Long): Snapshot {
        val scene = ClawdGreetingChoreography.sceneFor(band, roll, modelReady)
        nextAmbientAtMs = nowMs + ClawdGreetingChoreography.AMBIENT_MIN_DELAY_MS
        return Snapshot(
            clipId = scene.openingClipId,
            clipSeq = 1,
            clipStartMs = nowMs,
            clipEndMs = nowMs + scene.openingDurationMs,
            followUpClipId = scene.followUpClipId,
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
        val whisperDur = (cur.whisperEndMs - cur.clipStartMs).coerceAtLeast(0L)
        nextAmbientAtMs = nowMs + ClawdGreetingChoreography.AMBIENT_MIN_DELAY_MS
        state = cur.copy(
            clipStartMs = nowMs,
            clipEndMs = if (cur.clipId != null) nowMs + dur else 0L,
            whisperEndMs = if (cur.whisper != null && whisperDur > 0L) nowMs + whisperDur else 0L,
        )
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
        val sceneChanged = this.band != band || this.roll != roll || this.modelReady != hasModel
        this.band = band
        this.roll = roll
        this.modelReady = hasModel
        this.displayName = trimmedName
        if (!sceneChanged) return

        val scene = ClawdGreetingChoreography.sceneFor(band, roll, hasModel)
        if (animateSceneChange) {
            scheduleClip(
                clipId = scene.openingClipId,
                durationMs = scene.openingDurationMs,
                followUpClipId = scene.followUpClipId,
                nowMs = nowMs,
                subtitle = scene.subtitle,
                drowsy = scene.drowsyOpening,
                sulking = false,
            )
            if (scene.openingWhisper != null) {
                showWhisper(scene.openingWhisper, nowMs, 3_000L)
            }
        } else if (!state.sulking) {
            state = state.copy(subtitle = scene.subtitle)
        }
    }

    /**
     * 轻点迎宾大 Clawd：
     * - 深夜打盹时：先温柔叫醒；
     * - 未配置模型时：摇摇钳子提醒先连模型；
     * - 正常状态：按连点次数展现 5 阶性格反应，并在前两阶顺手切换下一句问候语。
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

        if (state.drowsy || state.clipId == "drowsy") {
            pokeStreak = 0
            lastPokeAtMs = nowMs
            val reaction = ClawdGreetingChoreography.Reaction(
                clipId = "wake",
                durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "wake"),
                whisper = "嗯？我在呢，你说～",
                cycleGreeting = false,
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
            2 -> ClawdGreetingChoreography.Reaction(
                clipId = "poke2",
                durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "poke2"),
                whisper = "别挠痒痒呀，又帮你换了一句",
                cycleGreeting = true,
            )
            3 -> {
                val cid = if (state.clipSeq % 2 == 0) "tramp" else "poke3"
                ClawdGreetingChoreography.Reaction(
                    clipId = cid,
                    durationMs = ClawdGreetingChoreography.clipDurationMs(rig, cid),
                    whisper = "再戳我就要蹦起来咯",
                    cycleGreeting = false,
                )
            }
            4 -> {
                val cid = if (band == 3) "poke4" else "glowstick"
                ClawdGreetingChoreography.Reaction(
                    clipId = cid,
                    durationMs = ClawdGreetingChoreography.clipDurationMs(rig, cid),
                    whisper = if (cid == "glowstick") "好吧好吧，为你打个拍子！" else "晃得有点晕啦～",
                    cycleGreeting = false,
                    rerollSticks = cid == "glowstick",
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
        val pool = buildList {
            add("呼噜呼噜，很安心。")
            add("被顺毛啦，灵感加满！")
            add("暖呼呼的，慢慢聊。")
            if (named != null) add("$named，今天也会很顺利。")
        }
        val whisper = pool[abs(state.whisperSeq + roll) % pool.size]
        val reaction = ClawdGreetingChoreography.Reaction(
            clipId = "pet",
            durationMs = ClawdGreetingChoreography.clipDurationMs(rig, "pet"),
            followUpClipId = "heart",
            whisper = whisper,
            whisperDurationMs = 3_800L,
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
            )
        } else {
            ClawdGreetingChoreography.Reaction(
                clipId = "tilt",
                durationMs = 2_200L,
                followUpClipId = "untilt",
                whisper = "好，一起理理思路",
            )
        }
        applyReaction(reaction, nowMs)
    }

    /** 输入框聚焦时，若正在打盹或闲逛则立刻抬头专注倾听。 */
    fun onComposerFocusChanged(focused: Boolean, nowMs: Long, rig: RigData? = null) {
        if (!focused) return
        if (state.drowsy || state.clipId == "drowsy") {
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
                ),
                nowMs,
            )
        }
    }

    /**
     * 时钟推进：负责剪辑结束切换 follow-up、气泡自然退场、消气恢复与静置自主小日常。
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

        // 2. 当前剪辑到期 -> 播放衔接剪辑或回归自然待机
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
                    drowsy = follow == "drowsy",
                    sulking = false,
                )
            } else {
                val restoredSubtitle = if (cur.sulking) {
                    ClawdGreetingChoreography.sceneFor(band, roll, modelReady).subtitle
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

        // 3. 空闲时触发贴合时段的自主小日常
        if (cur.clipId == null && allowAmbient && modelReady && nextAmbientAtMs in 1L..nowMs) {
            val pool = ClawdGreetingChoreography.ambientPool(band)
            val nextClip = pool[ambientCursor % pool.size]
            ambientCursor++
            val dur = ClawdGreetingChoreography.clipDurationMs(rig, nextClip)
            val reroll = nextClip == "glowstick" || nextClip == "glowstick2"
            cur = cur.copy(
                clipId = nextClip,
                clipSeq = cur.clipSeq + 1,
                clipStartMs = nowMs,
                clipEndMs = nowMs + dur,
                followUpClipId = null,
                drowsy = nextClip == "drowsy",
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
        if (cur.clipId != null && cur.clipEndMs > nowMs) {
            nextWait = minOf(nextWait, cur.clipEndMs - nowMs)
        } else if (cur.clipId == null && allowAmbient && modelReady && nextAmbientAtMs > nowMs) {
            nextWait = minOf(nextWait, nextAmbientAtMs - nowMs)
        }
        return if (nextWait == Long.MAX_VALUE) 60_000L else nextWait.coerceAtLeast(16L)
    }

    private fun applyReaction(reaction: ClawdGreetingChoreography.Reaction, nowMs: Long) {
        val subtitle = if (reaction.sulking) "再哄哄我就好了，或者直接开始聊吧。" else state.subtitle
        scheduleClip(
            clipId = reaction.clipId,
            durationMs = reaction.durationMs,
            followUpClipId = reaction.followUpClipId,
            nowMs = nowMs,
            subtitle = subtitle,
            sulking = reaction.sulking,
            drowsy = false,
            rerollSticks = reaction.rerollSticks,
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
    ) {
        val cur = state
        nextAmbientAtMs = nowMs + durationMs + nextAmbientDelayMs()
        state = cur.copy(
            clipId = clipId,
            clipSeq = cur.clipSeq + 1,
            clipStartMs = nowMs,
            clipEndMs = nowMs + durationMs,
            followUpClipId = followUpClipId,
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
        val LONG_AMBIENT_CLIPS = setOf("polish", "plant", "letter", "butterfly", "eat", "glowstick")
    }
}
