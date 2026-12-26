package com.adong.adchat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import com.adong.adchat.ui.theme.ThemeMirror
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowChoreographer

/** Exercise the real destination switcher and draw phases without a device or any screen dumps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w390dp-h844dp-normal-long-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AsterRenderTest {
    private fun semantics(root: View): List<SemanticsNode> = when (root) {
        is RootForTest -> root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
        is ViewGroup -> (0 until root.childCount).flatMap { semantics(root.getChildAt(it)) }
        else -> emptyList()
    }

    private fun label(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        ?: n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
        ?: n.config.getOrNull(SemanticsProperties.TestTag)

    private inner class Screen(val root: View) {
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)

        fun visible(text: String) = semantics(root).lastOrNull {
            label(it) == text && it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f
        } ?: error("Missing $text in " + semantics(root).mapNotNull(::label))

        fun tap(text: String) {
            val button = generateSequence(visible(text)) { it.parent }
                .mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                .firstOrNull() ?: error("No click handler for $text")
            assertTrue(text, button())
        }

        fun frame(ms: Long) {
            // Each Robolectric test has a fresh looper but Compose's snapshot manager is global.
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
            root.draw(canvas)
        }

        fun settle() {
            repeat(8) { frame(120) }
        }

        fun visit(text: String) {
            tap(text)
            settle()
        }

        // Sample a blank row of the app bar, clear of the title, icons and anti-aliased edges.
        fun darkAt(percent: Int) = Color.red(image.getPixel(image.width * percent / 100, 8)) < 128
    }

    private fun withScreen(test: Screen.() -> Unit) {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val host = Robolectric.buildActivity(MainActivity::class.java).create()
        val root = host.get().window.decorView
        // A touch launch should not assign the hardware keyboard's initial focus to the composer.
        host.get().findViewById<ViewGroup>(android.R.id.content).apply {
            isFocusableInTouchMode = true
            requestFocus()
        }
        host.start().resume().visible().windowFocusChanged(true)
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val screen = Screen(root)
        try {
            screen.settle()
            screen.test()
        } finally {
            screen.image.recycle()
            host.pause().stop().destroy()
            ShadowChoreographer.setPaused(false)
        }
    }

    @Test fun firstRunNavigationWithChangingMotionPreferences() = withScreen {
        visible("欢迎来到 Aster")
        visible("写一份文稿")
        visible("打开角色库")
        checkAppearance()
        checkDestinations()
        visit("打开侧栏")
        visit("对话")
        visit("连接第一个模型")
        visible("connection-guide")
        checkSecureWindow()
    }

    private fun Screen.checkAppearance() {
        visit("打开侧栏")
        visit("设置")
        visit("外观与阅读")
        assertFalse(darkAt(50))
        tap("深色")
        var sawBothEdges = false
        repeat(9) {
            frame(40)
            if (darkAt(50) && !darkAt(3) && !darkAt(97)) sawBothEdges = true
        }
        assertTrue("Old paper should remain on both sides during the reveal", sawBothEdges)
        settle()
        assertTrue(darkAt(3) && darkAt(50) && darkAt(97))

        tap("浅色")
        frame(120)
        visit("深色")
        assertTrue(darkAt(3) && darkAt(50) && darkAt(97))
        visit("Liquid 玻璃")
        visit("减弱动态效果")
        visible("减少页面、按钮和星岛的动效。")
        tap("浅色")
        frame(48)
        frame(48)
        assertFalse(darkAt(3) || darkAt(50) || darkAt(97))
        visit("减弱动态效果")
        visit("纸墨")
        visit("返回设置")
    }

    private fun Screen.checkSecureWindow() {
        val params = root.layoutParams as WindowManager.LayoutParams
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_SECURE
        val mirror = ThemeMirror()
        mirror.prepare(root, root.width / 2f, Color.WHITE)
        assertNull(mirror.frame)
    }

    private fun Screen.checkDestinations() {
        for ((destination, content) in listOf(
            "创作" to "描述画面",
            "下载" to "分享链接",
            "项目" to "为长期任务建个项目",
            "作品库" to "把好回答留下来",
            "剧情" to "开始一段剧情"
        )) {
            if (destination != "作品库") visit("打开侧栏")
            visit(destination)
            visible(content)
        }
    }
}
