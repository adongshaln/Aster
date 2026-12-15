package com.adong.adchat.island

import android.animation.LayoutTransition
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.roundToInt

/** Content only; IslandView owns its ink outline, keyboard window and spring motion. */
internal class ScreenQuestionPanel(
    context: Context,
    private val callbacks: IslandView.Callbacks,
    private val onCollapse: () -> Unit,
    private val onInputFocus: () -> Unit,
) : LinearLayout(context) {
    companion object {
        private val SPRING_INTERPOLATOR = android.animation.TimeInterpolator { IslandSpring.progress(it) }
        private val QUICK_PROMPTS = listOf(
            "提取文字" to "提取并整理选区内的全部文字，保留原有层级与排版",
            "解释内容" to "用简明易懂的中文解释选区里的关键内容与要点",
            "高情商回复" to "根据选区中的聊天或消息内容，提供 3 条不同风格（得体稳妥 / 简明高效 / 温和婉拒）的回复文案，方便直接复制发送",
            "翻译中文" to "将选区中的外文准确翻译为自然流畅的简体中文",
            "总结要点" to "提炼选区内容的核心结论与要点列表",
            "查证真伪" to "核查选区内容中的关键事实、出处与背景，指出存疑或需要注意之处"
        )
    }

    private val density = resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()
    private fun dpF(n: Float) = n * density
    private fun spPx(sp: Float) = android.util.TypedValue.applyDimension(
        android.util.TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics
    )
    private fun scaledRowHeight(baseDp: Int, textSp: Float, verticalPadDp: Int) =
        max(dp(baseDp), (spPx(textSp) * 1.35f + dp(verticalPadDp)).roundToInt())
    private var palette = IslandPalette.Light
    private var rendering = false
    private var working = false
    private var hasConversation = false
    private var isCompact = false
    private var animationsEnabled = android.animation.ValueAnimator.areAnimatorsEnabled() &&
        com.adong.adchat.ui.theme.MotionPreference(context).enabled
    private var renderedPreview: android.graphics.Bitmap? = null
    private var renderedHistory: List<com.adong.adchat.data.ChatMessage>? = null
    private var renderedQuestion = ""
    private var titleTypeface: Typeface = Typeface.SERIF

    private val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val title = label("选区问答", 18f).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
    private val modeBadge = label("回答中", 12f).apply {
        typeface = IslandTypefaces.uiMedium
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(3), dp(8), dp(3))
    }
    private val collapse = pillButton("收起", onCollapse)
    private val close = pillButton("结束") { callbacks.onScreenQuestionClosed() }
    private val preview = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        contentDescription = "将发送的选中区域"
    }
    private val description = label("已选中区域", 14f).apply {
        typeface = IslandTypefaces.uiMedium
        setLineSpacing(dpF(2f), 1f)
    }
    private val previewMeta = label("提问会向模型发送选区", 12f).apply {
        typeface = IslandTypefaces.uiRegular
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private val previewRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // A thumbnail and two lines of text share the page surface, without another card.
        setPadding(0, 0, 0, 0)
    }

    private val quickChips = mutableListOf<TextView>()
    private val quickChipsRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val quickChipsScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(quickChipsRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    private val historyContainer = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = GONE
    }
    private val activeTurnContainer = LinearLayout(context).apply {
        orientation = VERTICAL
    }
    private val activeUserRole = label("你", 12f).apply {
        typeface = IslandTypefaces.uiBold
    }
    private val activeUserQuestion = label("", 13.5f).apply {
        setLineSpacing(dpF(2.5f), 1f)
        setTextIsSelectable(true)
    }
    private val activeUserBubble = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
        addView(activeUserRole, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(activeUserQuestion, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(3)
        })
    }
    private val activeAssistantRole = label("星岛", 12f).apply {
        typeface = IslandTypefaces.uiBold
    }
    private val answerMarkdown = IslandMarkdownView(context, palette)
    private val activeAssistantCard = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        addView(activeAssistantRole, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(answerMarkdown, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
    }
    private val conversation = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(0, dp(4), 0, dp(4))
        addView(historyContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(activeTurnContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val scroll = ScrollView(context).apply {
        isFillViewport = false
        visibility = GONE
        addView(conversation, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val status = label("", 12f).apply {
        typeface = IslandTypefaces.uiRegular
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private val copy = pillButton("复制回答", compact = true) { callbacks.onScreenAnswerCopyRequested() }
    private val continueInChat = pillButton("转入对话", compact = true) { callbacks.onScreenContinueInChatRequested() }
    private val stop = pillButton("停止", compact = true) { callbacks.onScreenQuestionStopped() }
    private val configure = pillButton("设置", compact = true) { callbacks.onConfigureRequested() }
    private val tools = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        if (animationsEnabled) layoutTransition = smoothLayoutTransition()
    }
    private val toolsScroll = HorizontalScrollView(context).apply {
        isFillViewport = true
        isHorizontalScrollBarEnabled = false
        addView(tools, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        visibility = GONE
    }
    private val send = pillButton("发送", primary = true) { submit() }
    private val input = EditText(context).apply {
        hint = "想了解选区里的什么？"
        textSize = 15f
        typeface = IslandTypefaces.uiRegular
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        minLines = 1
        maxLines = 3
        filters = arrayOf(InputFilter.LengthFilter(2_000))
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setOnFocusChangeListener { _, focused -> if (focused) onInputFocus() }
        setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEND) {
                submit()
                true
            } else false
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                setSendEnabled(!working && !s.isNullOrBlank())
                if (!rendering) callbacks.onScreenDraftChanged(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    internal val hasConversationContent: Boolean get() = hasConversation

    init {
        orientation = VERTICAL
        setPadding(dp(18), dp(46), dp(18), dp(10))

        loadTitleTypeface()
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val titleWrap = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(modeBadge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            })
        }
        val headerBtnHeight = scaledRowHeight(48, 13f, 16)
        header.addView(titleWrap, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(collapse, LayoutParams(LayoutParams.WRAP_CONTENT, headerBtnHeight))
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, headerBtnHeight).apply { marginStart = dp(8) })
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val previewTexts = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(description, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(previewMeta, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3)
            })
        }
        previewRow.addView(preview, LayoutParams(dp(44), dp(44)))
        previewRow.addView(previewTexts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        addView(previewRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        val chipHeight = scaledRowHeight(48, 13f, 12)
        QUICK_PROMPTS.forEachIndexed { index, (chipLabel, promptText) ->
            val chip = pillButton(chipLabel, compact = true) {
                if (!working) {
                    input.setText(promptText)
                    input.setSelection(input.length())
                    callbacks.onScreenQuestionRequested(promptText)
                }
            }
            chip.contentDescription = "$chipLabel，发送选区并提问"
            quickChips += chip
            quickChipsRow.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, chipHeight).apply {
                if (index > 0) marginStart = dp(7)
            })
        }
        addView(quickChipsScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        activeTurnContainer.addView(activeUserBubble, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        activeTurnContainer.addView(activeAssistantCard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(10)
        })

        val toolBtnHeight = scaledRowHeight(48, 13f, 12)
        tools.addView(status, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        tools.addView(configure, LayoutParams(LayoutParams.WRAP_CONTENT, toolBtnHeight).apply { marginStart = dp(6) })
        tools.addView(copy, LayoutParams(LayoutParams.WRAP_CONTENT, toolBtnHeight).apply { marginStart = dp(6) })
        tools.addView(continueInChat, LayoutParams(LayoutParams.WRAP_CONTENT, toolBtnHeight).apply { marginStart = dp(6) })
        tools.addView(stop, LayoutParams(LayoutParams.WRAP_CONTENT, toolBtnHeight).apply { marginStart = dp(6) })
        addView(toolsScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        val composer = LinearLayout(context).apply { gravity = Gravity.BOTTOM }
        val sendMinWidth = max(dp(64), (spPx(13f) * 2.5f + dp(26)).roundToInt())
        send.minimumWidth = sendMinWidth
        composer.addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        composer.addView(send, LayoutParams(LayoutParams.WRAP_CONTENT, headerBtnHeight).apply { marginStart = dp(8) })
        addView(composer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        setSendEnabled(false)
        applyPalette(palette)
    }

    private fun loadTitleTypeface(liquid: Boolean = palette.glass) {
        titleTypeface = if (liquid) IslandTypefaces.uiBold else IslandTypefaces.bold
        title.typeface = titleTypeface
    }

    /** Liquid 家族标题改无衬线；纸墨家族保持衬线。 */
    fun setLiquid(liquid: Boolean) = loadTitleTypeface(liquid)

    private fun label(value: String, size: Float) = TextView(context).apply {
        text = value
        textSize = size
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        typeface = IslandTypefaces.uiRegular
    }

    private fun pillButton(
        value: String,
        onClick: () -> Unit = {},
        primary: Boolean = false,
        compact: Boolean = false,
    ) = label(value, 13f).apply {
        gravity = Gravity.CENTER
        typeface = IslandTypefaces.uiMedium
        maxLines = 1
        contentDescription = value
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        val padH = dp(if (compact) 11 else 13)
        setPadding(padH, 0, padH, 0)
        setOnTouchListener { view, event ->
            val target = when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> 0.97f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1f
                else -> return@setOnTouchListener false
            }
            view.animate().cancel()
            if (!animationsEnabled) {
                view.scaleX = 1f
                view.scaleY = 1f
                return@setOnTouchListener false
            }
            view.animate().scaleX(target).scaleY(target)
                .setDuration(IslandSpring.BUTTON_MS)
                .setInterpolator(SPRING_INTERPOLATOR)
                .start()
            false
        }
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onClick()
        }
        tag = primary
    }

    private fun pillButton(
        value: String,
        primary: Boolean = false,
        compact: Boolean = false,
        action: () -> Unit,
    ) = pillButton(value, onClick = action, primary = primary, compact = compact)

    fun setMotionEnabled(enabled: Boolean) {
        if (animationsEnabled == enabled) return
        animationsEnabled = enabled
        tools.layoutTransition = if (enabled) smoothLayoutTransition() else null
        if (!enabled) {
            TransitionManager.endTransitions(conversation)
            (quickChips + listOf(collapse, close, copy, continueInChat, stop, configure, send)).forEach {
                it.animate().cancel()
                it.scaleX = 1f
                it.scaleY = 1f
            }
            send.alpha = if (send.isEnabled) 1f else 0.45f
        }
    }

    private fun smoothLayoutTransition() = LayoutTransition().apply {
        setDuration(200L)
        setInterpolator(LayoutTransition.APPEARING, SPRING_INTERPOLATOR)
        setInterpolator(LayoutTransition.DISAPPEARING, SPRING_INTERPOLATOR)
        setInterpolator(LayoutTransition.CHANGING, SPRING_INTERPOLATOR)
        enableTransitionType(LayoutTransition.CHANGING)
    }

    private fun setSendEnabled(enabled: Boolean) {
        if (send.isEnabled == enabled) return
        send.isEnabled = enabled
        send.animate().cancel()
        send.animate().alpha(if (enabled) 1f else 0.45f)
            .setDuration(if (animationsEnabled) 180L else 0L)
            .setInterpolator(SPRING_INTERPOLATOR)
            .start()
    }

    private fun submit() {
        val question = input.text.toString().trim()
        if (!working && question.isNotEmpty()) callbacks.onScreenQuestionRequested(question)
    }

    fun applyPalette(next: IslandPalette) {
        palette = next
        loadTitleTypeface()
        listOf(title, description, activeUserQuestion).forEach { it.setTextColor(next.ink) }
        listOf(previewMeta, status).forEach { it.setTextColor(next.muted) }
        activeUserRole.setTextColor(next.muted)
        activeAssistantRole.setTextColor(next.accentInk)
        modeBadge.setTextColor(next.accentInk)
        modeBadge.background = pillDrawable(
            fillColor = next.accentSoft,
            strokeColor = IslandMarkdown.blendColor(next.edge, next.clay, 0.30f),
            radiusDp = 11,
        )
        listOf(collapse, close, copy, continueInChat, stop, configure).forEach { btn ->
            btn.setTextColor(next.ink)
            btn.background = pillDrawable(next.well, next.edge, radiusDp = 17)
        }
        quickChips.forEach { chip ->
            chip.setTextColor(next.ink)
            chip.background = pillDrawable(
                fillColor = IslandMarkdown.blendColor(next.well, next.clay, 0.08f),
                strokeColor = next.edge,
                radiusDp = 15,
            )
        }
        preview.background = pillDrawable(next.paper, next.edge, radiusDp = 11)
        activeUserBubble.background = pillDrawable(
            fillColor = IslandMarkdown.blendColor(next.paper, next.clay, 0.09f),
            strokeColor = IslandMarkdown.blendColor(next.edge, next.clay, 0.25f),
            radiusDp = 14,
        )
        activeAssistantCard.background = null
        activeAssistantCard.setPadding(dp(2), dp(8), dp(2), dp(8))
        answerMarkdown.applyPalette(next)
        input.setTextColor(next.ink)
        input.setHintTextColor(next.muted)
        input.background = pillDrawable(next.well, next.edge, radiusDp = 21)
        scroll.background = null
        send.setTextColor(next.onInk)
        send.background = pillDrawable(next.ink, strokeColor = 0, radiusDp = 24)
        renderedHistory?.let { rebuildHistoryViews(it) }
    }

    private fun pillDrawable(fillColor: Int, strokeColor: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(fillColor)
        if (strokeColor != 0) setStroke(max(1, dp(1)), strokeColor)
        cornerRadius = dpF(radiusDp.toFloat())
    }

    /** With little space above the keyboard only the composer stays pinned. Everything
     * else lives in one vertical scroller, including the first-turn shortcuts and controls. */
    fun setCompact(compact: Boolean) {
        if (isCompact == compact) return
        val followTail = hasConversation && !scroll.canScrollVertically(1)
        isCompact = compact
        val fixed = listOf(header, previewRow, quickChipsScroll)
        for (view in fixed + toolsScroll) (view.parent as? android.view.ViewGroup)?.removeView(view)
        val parent = if (compact) conversation else this
        fixed.forEachIndexed { i, view -> parent.addView(view, i) }
        if (compact) conversation.addView(toolsScroll)
        else addView(toolsScroll, indexOfChild(scroll) + 1)
        input.maxLines = if (compact) 1 else 3
        setPadding(dp(18), dp(if (compact) 44 else 46), dp(18), dp(10))
        updateSections()
        if (followTail) scroll.post { scroll.scrollTo(0, (conversation.height - scroll.height).coerceAtLeast(0)) }
    }

    private fun updateSections() {
        scroll.visibility = if (hasConversation || isCompact) VISIBLE else GONE
        previewRow.visibility = if (!hasConversation && !isCompact) VISIBLE else GONE
        quickChipsScroll.visibility = if (hasConversation) GONE else VISIBLE
        toolsScroll.visibility = if (hasConversation) VISIBLE else GONE
        tools.visibility = toolsScroll.visibility
        modeBadge.visibility = if (working && !isCompact && resources.configuration.fontScale < 1.3f) VISIBLE else GONE
    }

    private fun rebuildHistoryViews(messages: List<com.adong.adchat.data.ChatMessage>) {
        historyContainer.removeAllViews()
        messages.forEachIndexed { index, message ->
            val isUser = message.role == "user"
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = if (isUser) {
                    pillDrawable(
                        fillColor = IslandMarkdown.blendColor(palette.paper, palette.clay, 0.09f),
                        strokeColor = IslandMarkdown.blendColor(palette.edge, palette.clay, 0.25f),
                        radiusDp = 14,
                    )
                } else {
                    setPadding(dp(2), dp(8), dp(2), dp(8))
                    null
                }
            }
            val roleLabel = label(if (isUser) "你" else "星岛", 11f).apply {
                typeface = IslandTypefaces.uiBold
                setTextColor(if (isUser) palette.muted else palette.accentInk)
            }
            card.addView(roleLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            if (isUser) {
                val userText = label(message.content, 13.5f).apply {
                    setTextColor(palette.ink)
                    setLineSpacing(dpF(2.5f), 1f)
                    setTextIsSelectable(true)
                }
                card.addView(userText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(3)
                })
            } else {
                val md = IslandMarkdownView(context, palette).apply {
                    setMarkdown(message.content)
                }
                card.addView(md, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(5)
                })
            }
            historyContainer.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (index == 0) 0 else dp(8)
                bottomMargin = if (index == messages.lastIndex) dp(8) else 0
            })
        }
    }

    fun render(session: ScreenQuestionSession) {
        rendering = true
        try {
            if (renderedPreview !== session.preview) {
                renderedPreview = session.preview
                preview.setImageBitmap(session.preview)
            }
            val widthPx = session.attachment.width
            val heightPx = session.attachment.height
            description.text = if (widthPx > 0 && heightPx > 0) {
                "选区 ${widthPx} × ${heightPx}"
            } else {
                "已选中区域"
            }
            working = session.task?.phase == StarIslandPhase.Working
            input.hint = if (session.question.isBlank()) "提问并发送选区" else "继续追问…"
            if (input.text.toString() != session.draft) {
                input.setText(session.draft)
                input.setSelection(input.length())
            }
            val task = session.task
            hasConversation = session.history.isNotEmpty() || session.question.isNotBlank() || task != null
            updateSections()

            if (renderedHistory !== session.history) {
                renderedHistory = session.history
                rebuildHistoryViews(session.history)
                val visibility = if (session.history.isEmpty()) GONE else VISIBLE
                if (historyContainer.visibility != visibility) {
                    if (animationsEnabled) TransitionManager.beginDelayedTransition(conversation, AutoTransition().apply {
                        duration = 200L
                        interpolator = SPRING_INTERPOLATOR
                    })
                    historyContainer.visibility = visibility
                }
            }
            if (hasConversation) {
                activeUserBubble.visibility = if (session.question.isNotBlank()) VISIBLE else GONE
                if (activeUserQuestion.text.toString() != session.question) {
                    activeUserQuestion.text = session.question
                }
                val isPlaceholder = task?.output.isNullOrBlank()
                val rawAnswer = buildString {
                    if (task != null) {
                        append(task.output.ifBlank { task.detail })
                        if (task.output.isNotBlank() && task.detail.isNotBlank() &&
                            task.phase in setOf(StarIslandPhase.Error, StarIslandPhase.Stopped)
                        ) {
                            append("\n\n> ").append(task.detail)
                        }
                    }
                }.trim()
                activeAssistantCard.visibility = if (rawAnswer.isNotEmpty()) VISIBLE else GONE
                val newQuestion = renderedQuestion != session.question
                renderedQuestion = session.question
                val nearEnd = !scroll.canScrollVertically(1) || conversation.height - scroll.height - scroll.scrollY < dp(32)
                val streaming = !isPlaceholder && task?.phase == StarIslandPhase.Working
                if (answerMarkdown.needsUpdate(rawAnswer, isPlaceholder, streaming)) {
                    answerMarkdown.setMarkdown(rawAnswer, placeholder = isPlaceholder, streaming = streaming)
                    if (newQuestion || nearEnd) {
                        // Scroll directly without fullScroll(FOCUS_DOWN), which steals IME focus from input.
                        scroll.post {
                            val targetY = (conversation.bottom - scroll.height).coerceAtLeast(0)
                            scroll.scrollTo(0, targetY)
                        }
                    }
                }
            } else {
                renderedQuestion = ""
                answerMarkdown.setMarkdown("")
            }
            val statusLabel = when (task?.phase) {
                StarIslandPhase.Working -> "正在回答…"
                StarIslandPhase.Complete -> "已回答"
                StarIslandPhase.Stopped -> "已停止，可继续提问"
                StarIslandPhase.Error -> if (task.needsConfiguration) "请检查模型设置" else "未完成，可重新发送"
                null -> ""
            }
            if (status.text.toString() != statusLabel) status.text = statusLabel
            stop.visibility = if (working) VISIBLE else GONE
            configure.visibility = if (task?.needsConfiguration == true) VISIBLE else GONE
            val hasAnswer = !task?.output.isNullOrBlank()
            copy.visibility = if (hasAnswer) VISIBLE else GONE
            continueInChat.visibility = if (!working && (hasAnswer || session.history.isNotEmpty())) VISIBLE else GONE
            setSendEnabled(!working && input.text.isNotBlank())
        } finally {
            rendering = false
        }
    }
}
