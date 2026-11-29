package com.adong.adchat.ui.components

import android.app.Activity
import android.os.Looper
import android.webkit.WebView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWebView
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OfflineArtifactViewTest.VisualStateWebViewShadow::class])
@LooperMode(LooperMode.Mode.PAUSED)
class OfflineArtifactViewTest {
    /** Robolectric has no Chromium compositor: let the test explicitly deliver painted frames. */
    @Implements(WebView::class)
    class VisualStateWebViewShadow : ShadowWebView() {
        private val paints = ArrayDeque<Pair<Long, WebView.VisualStateCallback>>()

        @Implementation
        protected fun postVisualStateCallback(id: Long, callback: WebView.VisualStateCallback) {
            paints.addLast(id to callback)
        }

        fun paintNextFrame() {
            val (id, callback) = paints.removeFirst()
            callback.onComplete(id)
        }
    }

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private lateinit var view: OfflineArtifactView
    private lateinit var owner: Owner

    @Before fun create() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        owner = Owner().also { it.lifecycle.currentState = Lifecycle.State.RESUMED }
        view = OfflineArtifactView(activity)
        activity.setContentView(view)
        shadowOf(checkNotNull(view.engine)).performNoPageLoadClientCallbacks()
    }

    @After fun destroy() {
        view.release()
    }

    private fun render(html: String, action: ((String) -> Unit)? = null, scripts: Boolean = true, height: ((Int) -> Unit)? = null, ready: (() -> Unit)? = null) {
        view.render(html, scripts, null, action, height, null, owner.lifecycle, onReady = ready) { fail("WebView failed to initialize") }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64))
    }

    @Test
    fun sourceUpdateLoadsNewDocumentWithoutCreatingAnotherWebView() {
        val engine = checkNotNull(view.engine)
        render("<p>first</p>")
        assertEquals("<p>first</p>", shadowOf(engine).lastLoadDataWithBaseURL.data)
        render("<p>second</p>")
        assertSame(engine, view.engine)
        assertEquals("<p>second</p>", shadowOf(engine).lastLoadDataWithBaseURL.data)
    }

    @Test
    fun callbackReplacementDoesNotReloadDocumentAndUsesCurrentCallback() {
        val engine = checkNotNull(view.engine)
        var firstCalls = 0
        var secondCalls = 0
        render("<p>panel</p>", { firstCalls++ })
        val loaded = shadowOf(engine).lastLoadDataWithBaseURL
        render("<p>panel</p>", { secondCalls++ })
        assertSame(loaded, shadowOf(engine).lastLoadDataWithBaseURL)
        val bridge = shadowOf(engine).getJavascriptInterface("Aster") as OfflinePanelActionBridge
        bridge.onPanelAction("选择剧情")
        assertEquals(0, secondCalls)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, firstCalls)
        assertEquals(1, secondCalls)
    }

    @Test
    fun replacingDocumentInvalidatesQueuedAndLateActionsFromOldPage() {
        val engine = checkNotNull(view.engine)
        var oldCalls = 0
        var newCalls = 0
        render("<p>old panel</p>", { oldCalls++ })
        val oldBridge = shadowOf(engine).getJavascriptInterface("Aster") as OfflinePanelActionBridge
        oldBridge.onPanelAction("旧选项")
        view.render("<p>new panel</p>", true, null, { newCalls++ }, null, null, owner.lifecycle) { fail() }
        // The old page can still hold its bridge until the deferred document load completes.
        oldBridge.onPanelAction("另一个旧选项")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64))
        assertEquals(0, oldCalls)
        assertEquals(0, newCalls)
        val newBridge = shadowOf(engine).getJavascriptInterface("Aster") as OfflinePanelActionBridge
        newBridge.onPanelAction("新选项")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, newCalls)
    }

    @Test
    fun releaseDestroysEngineAndDropsQueuedNativeActions() {
        val engine = checkNotNull(view.engine)
        var calls = 0
        render("<p>panel</p>", { calls++ })
        val bridge = shadowOf(engine).getJavascriptInterface("Aster") as OfflinePanelActionBridge
        bridge.onPanelAction("queued")
        view.release()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, calls)
        assertTrue(shadowOf(engine).wasDestroyCalled())
        assertNull(view.engine)
        assertEquals(0, view.childCount)
    }

    @Test
    fun sandboxAndLifecycleRemainEnforcedAcrossUpdates() {
        val engine = checkNotNull(view.engine)
        render("<p>panel</p>", {})
        assertFalse(engine.settings.blockNetworkLoads)
        assertFalse(engine.settings.allowFileAccess)
        assertFalse(engine.settings.allowContentAccess)
        assertFalse(engine.settings.domStorageEnabled)
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        assertTrue(shadowOf(engine).wasOnPauseCalled())
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        assertTrue(shadowOf(engine).wasOnResumeCalled())
        render("<p>static</p>", {}, scripts = false)
        assertFalse(engine.settings.javaScriptEnabled)
        assertNull(shadowOf(engine).getJavascriptInterface("Aster"))
    }

    @Test
    fun heightBridgeBoundsAndDispatchesToMainThread() {
        val bridge = OfflinePanelActionBridge()
        val received = mutableListOf<Int>()
        bridge.onHeight = {
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            received += it
        }
        Thread {
            bridge.onHeight(0)
            bridge.onHeight(20001)
            bridge.onHeight(640)
        }.apply { start(); join() }
        assertTrue(received.isEmpty())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(640), received)
    }

    @Test
    fun unauthorizedCardsOnlyExposeHeightAndDropOldMeasurementsOnModeChange() {
        val engine = checkNotNull(view.engine)
        val heights = mutableListOf<Int>()
        var actions = 0
        render("<details>safe</details>", action = { actions++ }, scripts = false, height = { heights += it })
        assertTrue(engine.settings.javaScriptEnabled)
        val heightBridge = shadowOf(engine).getJavascriptInterface("Aster") as OfflineHeightBridge
        val exposed = heightBridge.javaClass.methods.filter { it.isAnnotationPresent(android.webkit.JavascriptInterface::class.java) }
        assertEquals(listOf("onHeight"), exposed.map { it.name })
        heightBridge.onHeight(120)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(120), heights)
        heightBridge.onHeight(800)
        view.render("<p>static</p>", false, null, null, null, null, owner.lifecycle) { fail() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64))
        heightBridge.onHeight(900)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(120), heights)
        assertEquals(0, actions)
        assertFalse(engine.settings.javaScriptEnabled)
        assertNull(shadowOf(engine).getJavascriptInterface("Aster"))
    }

    @Test
    fun heightBurstsDeliverOnlyLatestDistinctSizeAndDropInvalidatedWork() {
        val bridge = OfflinePanelActionBridge()
        val received = mutableListOf<Int>()
        bridge.onHeight = received::add
        listOf(640, 800, 800, 720).forEach(bridge::onHeight)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(720), received)
        bridge.onHeight(720)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(720), received)
        bridge.onHeight(900)
        bridge.invalidate()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(720), received)
    }

    @Test
    fun revealWaitsForPaintAndIgnoresReplacedAndReleasedDocuments() {
        val engine = checkNotNull(view.engine)
        val compositor = Shadow.extract<VisualStateWebViewShadow>(engine)
        var first = 0
        var second = 0
        var replacement = 0
        render("<p>first</p>", ready = { first++ })
        shadowOf(engine).webViewClient.onPageCommitVisible(engine, null)
        shadowOf(engine).webViewClient.onPageFinished(engine, null)
        assertEquals(0, first)
        render("<p>second</p>", ready = { second++ })
        compositor.paintNextFrame()
        assertEquals(0, first)
        assertEquals(0, second)
        shadowOf(engine).webViewClient.onPageCommitVisible(engine, null)
        assertEquals(0, second)
        compositor.paintNextFrame()
        assertEquals(1, second)
        shadowOf(engine).webViewClient.onPageFinished(engine, null)
        val loaded = shadowOf(engine).lastLoadDataWithBaseURL
        render("<p>second</p>", ready = { replacement++ })
        assertSame(loaded, shadowOf(engine).lastLoadDataWithBaseURL)
        assertEquals(1, replacement)
        render("<p>third</p>", ready = { replacement++ })
        shadowOf(engine).webViewClient.onPageFinished(engine, null)
        view.release()
        compositor.paintNextFrame()
        assertEquals(1, replacement)
    }

    @Test
    fun heightOnlyCallbackEnablesBridgeAndInjectsReporter() {
        val engine = checkNotNull(view.engine)
        var heights = mutableListOf<Int>()
        render("<p>tall</p>", height = { heights += it })
        assertNotNull(shadowOf(engine).getJavascriptInterface("Aster"))
        val bridge = shadowOf(engine).getJavascriptInterface("Aster") as OfflinePanelActionBridge
        bridge.onHeight(800)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(800), heights)
        val plain = HtmlPreviewDocument.wrap("<p>x</p>", true, false, false)
        assertFalse(plain.contains("data-aster-height"))
        val adaptive = HtmlPreviewDocument.wrap("<p>x</p>", true, false, true)
        assertTrue(adaptive.contains("data-aster-height"))
        assertTrue(adaptive.contains("asterHeight"))
    }

    @Test
    fun bridgeBoundsInputAndDispatchesFromWorkerToMainThread() {
        val bridge = OfflinePanelActionBridge()
        val received = mutableListOf<String>()
        bridge.onAction = {
            assertSame(Looper.getMainLooper(), Looper.myLooper())
            received += it
        }
        Thread {
            bridge.onPanelAction(" ")
            bridge.onPanelAction("x".repeat(201))
            bridge.onPanelAction("有效动作")
        }.apply { start(); join() }
        assertTrue(received.isEmpty())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("有效动作"), received)
    }

    @Test
    fun documentEqualityIncludesHelperIdentity() {
        val docA = OfflineArtifactView.Document(
            html = "<p>card</p>",
            scripts = true,
            baseUrl = "https://aster.local/",
            bridge = true,
            height = false,
            helper = true,
            remoteMedia = true,
            helperIdentity = "session-A"
        )
        val docASame = docA.copy(helperIdentity = "session-A")
        val docB = docA.copy(helperIdentity = "session-B")
        val docNone = docA.copy(helperIdentity = null)
        assertEquals(docA, docASame)
        assertNotEquals(docA, docB)
        assertNotEquals(docA, docNone)
    }

    @Test
    fun switchingHelperIdentityReloadsIsolatedWebViewAndDetachesOldEmitter() {
        val engine = checkNotNull(view.engine)
        var removedA = false
        var addedB = false
        val helperA = object : HelperHost {
            override fun rpc(json: String) = "{}"
            override fun addEmitter(emit: (String) -> Unit): Any = "tokA"
            override fun removeEmitter(token: Any) { if (token == "tokA") removedA = true }
        }
        val helperB = object : HelperHost {
            override fun rpc(json: String) = "{}"
            override fun addEmitter(emit: (String) -> Unit): Any { addedB = true; return "tokB" }
            override fun removeEmitter(token: Any) {}
        }
        view.render(
            html = "<p>same card</p>",
            allowScripts = true,
            baseUrl = "https://aster.local/",
            panelActions = null,
            onHeight = null,
            helper = helperA,
            lifecycle = owner.lifecycle,
            helperIdentity = "session-A"
        ) { fail() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64))
        val firstLoad = shadowOf(engine).lastLoadDataWithBaseURL

        view.render(
            html = "<p>same card</p>",
            allowScripts = true,
            baseUrl = "https://aster.local/",
            panelActions = null,
            onHeight = null,
            helper = helperB,
            lifecycle = owner.lifecycle,
            helperIdentity = "session-B"
        ) { fail() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64))
        val secondLoad = shadowOf(engine).lastLoadDataWithBaseURL

        assertTrue(removedA)
        assertTrue(addedB)
        assertNotSame(firstLoad, secondLoad)
    }

    @Test
    fun enableZoomConfiguresPinchZoomWithoutOnScreenButtons() {
        val engine = checkNotNull(view.engine)
        render("<p>inline</p>")
        assertFalse(engine.settings.supportZoom())
        assertFalse(engine.settings.builtInZoomControls)
        assertFalse(engine.settings.displayZoomControls)

        view.render(
            html = "<p>fullscreen</p>",
            allowScripts = true,
            baseUrl = null,
            panelActions = null,
            onHeight = null,
            helper = null,
            lifecycle = owner.lifecycle,
            enableZoom = true
        ) { fail() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64))
        assertTrue(engine.settings.supportZoom())
        assertTrue(engine.settings.builtInZoomControls)
        assertFalse(engine.settings.displayZoomControls)
    }

    @Test
    fun decodeJsStringResultUnescapesSerializedSvg() {
        assertNull(decodeJsStringResult(null))
        assertNull(decodeJsStringResult("null"))
        assertNull(decodeJsStringResult("\"\""))
        assertEquals(
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>A\nB</text></svg>",
            decodeJsStringResult("\"<svg xmlns=\\\"http://www.w3.org/2000/svg\\\"><text>A\\nB</text></svg>\"")
        )
    }
}
