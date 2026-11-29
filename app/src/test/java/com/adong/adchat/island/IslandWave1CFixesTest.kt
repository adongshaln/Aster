package com.adong.adchat.island

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.TextView
import com.adong.adchat.data.ChatImageAttachment
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class IslandWave1CFixesTest {

    @Before
    fun pauseChoreographer() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @After
    fun restoreChoreographer() {
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(1))
        ShadowChoreographer.setPaused(false)
    }

    private fun advance(ms: Long) {
        var remaining = ms
        while (remaining > 0L) {
            val step = minOf(16L, remaining)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            remaining -= step
        }
    }

    private fun findTextViews(root: View, out: MutableList<TextView> = mutableListOf()): List<TextView> {
        if (root is TextView) out += root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) findTextViews(root.getChildAt(i), out)
        }
        return out
    }

    private fun findTextView(root: View, exactText: String): TextView? =
        findTextViews(root).firstOrNull { it.text?.toString() == exactText }

    @Test
    fun mediaHistoryIntentContractConstantsMatchAcrossModelsAndService() {
        assertEquals("com.adong.adchat.ACTION_OPEN_MEDIA_HISTORY", ACTION_OPEN_MEDIA_HISTORY)
        assertEquals("com.adong.adchat.EXTRA_MEDIA_HISTORY_ID", EXTRA_MEDIA_HISTORY_ID)
        assertEquals("com.adong.adchat.EXTRA_MEDIA_LOCAL_PATH", EXTRA_MEDIA_LOCAL_PATH)
        assertEquals(ACTION_OPEN_MEDIA_HISTORY, IslandService.ACTION_OPEN_MEDIA_HISTORY)
        assertEquals(EXTRA_MEDIA_HISTORY_ID, IslandService.EXTRA_MEDIA_HISTORY_ID)
        assertEquals(EXTRA_MEDIA_LOCAL_PATH, IslandService.EXTRA_MEDIA_LOCAL_PATH)
    }

    @Test
    fun managedBitmapDelaysRecycleUntilBothViewAndCropCoroutineRelease() {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val lease = ManagedBitmap(bmp)
        assertEquals(1, lease.refCount)
        assertFalse(bmp.isRecycled)

        // Retain second lease for background prepareScreenQuestion coroutine.
        assertTrue(lease.retain())
        assertEquals(2, lease.refCount)

        // ScreenSelectionView destroys first (e.g. lock screen): bitmap stays alive for in-flight crop.
        assertFalse(lease.release())
        assertFalse("bitmap must stay unrecycled while background crop still holds a lease", bmp.isRecycled)
        assertEquals(1, lease.refCount)

        // Background crop finishes and releases final lease: bitmap recycles cleanly once.
        assertTrue(lease.release())
        assertTrue(bmp.isRecycled)
        assertEquals(0, lease.refCount)
        assertFalse("subsequent release must be idempotent", lease.release())
        assertFalse("retain after release must fail closed", lease.retain())
    }

    @Test
    fun screenSelectionViewGuardsRecycledBitmapDrawAndFiresOnDestroyedAfterDetach() {
        val context = RuntimeEnvironment.getApplication()
        val bitmap = Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888)
        var destroyedCount = 0
        val view = ScreenSelectionView(
            context = context,
            screenshot = bitmap,
            palette = IslandPalette.Light,
            onConfirm = {},
            onCancel = {},
            onDestroyed = { destroyedCount++ },
        )
        assertTrue(view.attach())
        view.measure(
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 200, 400)

        // Defensive guard: even if a bitmap is externally recycled before a draw pass, onDraw must not crash.
        bitmap.recycle()
        val drawCanvas = Canvas(Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888))
        view.draw(drawCanvas)

        var dismissAfterCalled = false
        view.dismiss {
            dismissAfterCalled = true
            // onDestroyed must NOT fire before destroy() detaches the overlay.
            assertEquals(0, destroyedCount)
        }
        advance(1_200)
        assertTrue(dismissAfterCalled)
        assertEquals("onDestroyed must fire exactly once after destroy()", 1, destroyedCount)

        // Extra destroy() calls must stay idempotent.
        view.destroy()
        assertEquals(1, destroyedCount)
    }

    @Test
    fun smallSelectionHitTestSelectsClosestEdgeAndBottomBarFloatsAboveLowSelection() {
        // 20x20 selection (< 52px = 2 * 26px hit radius): all four corners must resolve distinctly.
        val small = RectF(100f, 100f, 120f, 120f)
        val hit = 26f
        assertEquals(1 or 2, ScreenSelectionView.hitTestSelectionEdges(100f, 100f, small, hit))
        assertEquals(4 or 2, ScreenSelectionView.hitTestSelectionEdges(120f, 100f, small, hit))
        assertEquals(1 or 8, ScreenSelectionView.hitTestSelectionEdges(100f, 120f, small, hit))
        assertEquals(4 or 8, ScreenSelectionView.hitTestSelectionEdges(120f, 120f, small, hit))

        // Large selection center still triggers move (16).
        val large = RectF(50f, 50f, 300f, 300f)
        assertEquals(16, ScreenSelectionView.hitTestSelectionEdges(175f, 175f, large, hit))

        // Bottom bar stays at rest (0f) when selection clears it.
        assertEquals(
            0f,
            ScreenSelectionView.computeActionBarTranslationY(
                selection = RectF(40f, 150f, 360f, 400f),
                actionsTop = 700f,
                actionsHeight = 64f,
                topSafeLimit = 100f,
                handleClearance = 26f,
            ),
            0.01f,
        )

        // Selection hugging bottom of screen floats action bar above the selection's top edge.
        val ty = ScreenSelectionView.computeActionBarTranslationY(
            selection = RectF(40f, 650f, 360f, 770f),
            actionsTop = 700f,
            actionsHeight = 64f,
            topSafeLimit = 100f,
            handleClearance = 26f,
        )
        assertTrue("action bar must translate upward above low selection; ty=$ty", ty < -100f)
        assertEquals(650f - 26f - 64f, 700f + ty, 0.01f)
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp-mdpi")
    fun smallSelectionLiveTouchResizesRightAndBottomEdgesAndFloatsActionsForLowBox() {
        val context = RuntimeEnvironment.getApplication()
        val bitmap = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        val view = ScreenSelectionView(context, bitmap, IslandPalette.Light, onConfirm = {}, onCancel = {})
        try {
            assertTrue(view.attach())
            view.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, 400, 800)
            advance(1_200)

            val downTime = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float, y: Float) {
                val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
                view.dispatchTouchEvent(ev)
                ev.recycle()
            }

            // Draw a small 24x24dp box (< 52dp)
            send(MotionEvent.ACTION_DOWN, 100f, 200f)
            send(MotionEvent.ACTION_MOVE, 124f, 224f)
            send(MotionEvent.ACTION_UP, 124f, 224f)
            advance(300)
            assertEquals(RectF(100f, 200f, 124f, 224f), view.visualSelectionBounds)

            // Drag the bottom-right corner outward to (180, 290): must grow right & bottom, not left/top!
            send(MotionEvent.ACTION_DOWN, 124f, 224f)
            send(MotionEvent.ACTION_MOVE, 180f, 290f)
            send(MotionEvent.ACTION_UP, 180f, 290f)
            advance(300)
            assertEquals(RectF(100f, 200f, 180f, 290f), view.visualSelectionBounds)

            // Now draw a selection near the bottom edge so the bottom bar would obstruct its handles.
            send(MotionEvent.ACTION_DOWN, 40f, 650f)
            send(MotionEvent.ACTION_MOVE, 360f, 770f)
            send(MotionEvent.ACTION_UP, 360f, 770f)
            advance(400)
            assertTrue(
                "action bar should float upward above low selection; ty=${view.actionBarTranslationY}",
                view.actionBarTranslationY < -40f,
            )
        } finally {
            view.destroy()
        }
    }

    @Test
    fun markdownAttachesClickableLinkSpansSelectableBodyAndCodeBlockCopyButton() {
        val context = RuntimeEnvironment.getApplication()
        val clickedUrls = mutableListOf<String>()

        val spanned = IslandMarkdown.formatInline(
            "访问 [Aster 官网](https://aster.example.com/docs) 或 https://example.org/help 查看详情",
            IslandPalette.Light,
            onLinkClick = { clickedUrls += it },
        )
        val linkSpans = spanned.getSpans(0, spanned.length, IslandLinkSpan::class.java)
        assertEquals(2, linkSpans.size)
        assertEquals("https://aster.example.com/docs", linkSpans[0].url)
        assertEquals("https://example.org/help", linkSpans[1].url)
        assertTrue(linkSpans[0] is ClickableSpan)

        linkSpans[0].onClick(View(context))
        assertEquals(listOf("https://aster.example.com/docs"), clickedUrls)

        // Unsafe URL schemes must fail closed.
        assertFalse(IslandMarkdown.isSafeHttpUrl("javascript:alert(1)"))
        assertFalse(IslandMarkdown.isSafeHttpUrl("file:///etc/passwd"))
        assertTrue(IslandMarkdown.isSafeHttpUrl("https://example.com/path?a=1"))

        val mdView = IslandMarkdownView(context, IslandPalette.Light)
        mdView.setMarkdown(
            """
            请阅读 [官方文档](https://example.com/guide)

            ```kotlin
            val greeting = "hello island"
            println(greeting)
            ```
            """.trimIndent()
        )

        val allTextViews = findTextViews(mdView)
        val paragraph = allTextViews.first { it.text.toString().contains("官方文档") }
        assertTrue("body text must be selectable", paragraph.isTextSelectable)
        assertTrue("body text must use LinkMovementMethod", paragraph.movementMethod is LinkMovementMethod)

        val copyBtn = findTextView(mdView, "复制")
        assertNotNull("code block must render a top-right 复制 button", copyBtn)
        copyBtn!!.performClick()

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(
            "val greeting = \"hello island\"\nprintln(greeting)",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )
        assertEquals("已复制", copyBtn.text.toString())
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-mdpi")
    fun downloadCompleteCardOpensMediaHistoryWithLongerTimeoutAndVerificationErrorButton() {
        var parseCalls = 0
        var openHistoryCalls = 0
        val callbacks = object : IslandView.Callbacks {
            override fun onParseRequested(link: IslandLink) { parseCalls++ }
            override fun onLinkShown(link: IslandLink) = Unit
            override fun onDismissed() = Unit
            override fun onOpenMediaHistoryRequested() { openHistoryCalls++ }
        }
        val view = IslandView(RuntimeEnvironment.getApplication(), callbacks)
        try {
            view.attach()
            val link = checkNotNull(IslandLinkParser.parse("https://v.douyin.com/abc/"))
            view.show(link)
            fun layoutWindow() {
                val params = view.layoutParams as WindowManager.LayoutParams
                view.forceLayout()
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, params.width, params.height)
            }
            layoutWindow()
            advance(1_200)

            view.updateTask(
                StarIslandTaskState(
                    action = StarIslandAction.Download,
                    phase = StarIslandPhase.Complete,
                    output = "测试视频",
                    detail = "高清 · 已存入系统相册",
                    badge = "已存相册",
                    progress = 1f,
                )
            )
            layoutWindow()

            // Still visible at 3.0s (extended from 2.4s to 4.5s).
            advance(3_000)
            assertNotNull("download complete card must remain open past 2.4s", view.displayedContent)

            val viewDownloadBtn = findTextView(view, "查看下载")
            assertNotNull(viewDownloadBtn)
            viewDownloadBtn!!.performClick()
            assertEquals("查看下载 must route through onOpenMediaHistoryRequested", 1, openHistoryCalls)
            assertEquals("查看下载 must NOT re-trigger onParseRequested", 0, parseCalls)

            // Verify BAL verification-needed error state renders "点击前往验证".
            view.updateTask(
                StarIslandTaskState(
                    action = StarIslandAction.Download,
                    phase = StarIslandPhase.Error,
                    detail = "抖音需要人机验证，请点击前往验证",
                    badge = "需验证",
                    needsConfiguration = true,
                )
            )
            layoutWindow()
            val verifyBtn = findTextView(view, "点击前往验证")
            assertNotNull("BAL verification error state must show 点击前往验证", verifyBtn)
            verifyBtn!!.performClick()
            assertEquals(1, parseCalls)
        } finally {
            view.destroy()
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-mdpi")
    fun screenPanelBackHidesKeyboardFirstKeepsQuickChipsAndOffersContinueInChat() {
        var continueInChatCalls = 0
        val callbacks = object : IslandView.Callbacks {
            override fun onParseRequested(link: IslandLink) = Unit
            override fun onLinkShown(link: IslandLink) = Unit
            override fun onDismissed() = Unit
            override fun onScreenContinueInChatRequested() { continueInChatCalls++ }
        }
        val view = IslandView(RuntimeEnvironment.getApplication(), callbacks, accessibilityOverlay = true)
        try {
            view.attach()
            fun layoutWindow() {
                val params = view.layoutParams as WindowManager.LayoutParams
                view.forceLayout()
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, params.width, params.height)
            }
            layoutWindow()

            val preview = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
            val session = ScreenQuestionSession(
                preview = preview,
                attachment = ChatImageAttachment(uri = "", name = "crop.jpg", bytes = byteArrayOf(1)),
            )
            view.showScreenQuestion(session)
            layoutWindow()
            advance(1_200)

            // Simulate large IME opening before the first turn (triggers compact mode).
            view.dispatchApplyWindowInsets(
                WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, 520))
                    .setVisible(WindowInsets.Type.ime(), true)
                    .build()
            )
            layoutWindow()

            // Quick prompt chips must remain VISIBLE when keyboard is open prior to first question.
            val chip = findTextView(view, "提取文字")
            assertNotNull(chip)
            assertTrue("quick chips must stay visible before first turn even with IME open", chip!!.isShown)

            // 1st Back press while keyboard inset > 0 hides keyboard without collapsing panel.
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
            assertTrue("first Back must hide keyboard instead of collapsing panel", view.screenQuestionVisible)

            // Simulate IME closing, then answer completing -> "转入对话" button appears & works.
            view.dispatchApplyWindowInsets(
                WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, 0))
                    .setVisible(WindowInsets.Type.ime(), false)
                    .build()
            )
            view.updateScreenQuestion(
                session.copy(
                    question = "总结内容",
                    task = StarIslandTaskState(
                        action = StarIslandAction.AskScreen,
                        phase = StarIslandPhase.Complete,
                        output = "这是总结回答",
                    ),
                )
            )
            layoutWindow()
            val continueBtn = findTextView(view, "转入对话")
            assertNotNull("completed screen answer must show 转入对话 button", continueBtn)
            assertEquals(View.VISIBLE, continueBtn!!.visibility)
            continueBtn.performClick()
            assertEquals(1, continueInChatCalls)

            // 2nd Back press with keyboard closed collapses the screen panel.
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
            assertFalse("second Back must collapse panel after keyboard is hidden", view.screenQuestionVisible)
        } finally {
            view.destroy()
        }
    }
}
