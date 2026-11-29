package com.adong.adchat.ui.components

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.adong.adchat.data.rp.helper.RpTavernHelper
import com.adong.adchat.ui.theme.MutedInk
import com.adong.adchat.ui.theme.Canvas
import com.adong.adchat.ui.theme.SurfaceInset
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.ui.theme.AsterEase
import com.adong.adchat.ui.theme.claudeStreamingPulse
import java.util.concurrent.atomic.AtomicLong

private val REMOTE_IMAGE_URL_REGEX = Regex("\\.(png|jpe?g|gif|webp|svg|avif|bmp)(\\?|$)", RegexOption.IGNORE_CASE)
private val REMOTE_MEDIA_URL_REGEX = Regex("\\.(mp3|ogg|wav|m4a|mp4|webm)(\\?|$)", RegexOption.IGNORE_CASE)

internal typealias HelperHost = com.adong.adchat.data.rp.helper.HelperHost

@Composable
internal fun OfflineArtifactPreview(
    document: String,
    modifier: Modifier,
    allowScripts: Boolean,
    baseUrl: String? = null,
    panelActions: ((String) -> Unit)? = null,
    onHeight: ((Int) -> Unit)? = null,
    helper: HelperHost? = null,
    remoteMedia: Boolean = false,
    enableZoom: Boolean = false,
    helperIdentity: Any? = null,
    onViewChanged: ((OfflineArtifactView?) -> Unit)? = null,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resolvedHelperIdentity = helperIdentity ?: helper?.let { (it as? RpTavernHelper)?.sessionId ?: it }
    var failedDocument by remember { mutableStateOf<String?>(null) }
    var retryNonce by remember(document, allowScripts, baseUrl, remoteMedia, resolvedHelperIdentity, panelActions != null, onHeight != null) {
        mutableIntStateOf(0)
    }
    var ready by remember(document, allowScripts, baseUrl, remoteMedia, resolvedHelperIdentity, panelActions != null, onHeight != null, retryNonce) {
        mutableStateOf(false)
    }
    if (failedDocument == document) {
        Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "预览渲染进程异常退出，可点击重试或保存后用其他应用打开",
                    color = MutedInk,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                AsterPillButton(
                    text = "重试",
                    icon = Icons.Rounded.Refresh,
                    compact = true,
                    onClick = {
                        failedDocument = null
                        ready = false
                        retryNonce++
                    }
                )
            }
        }
    } else {
        key(retryNonce) {
            Box(modifier) {
                AndroidView(
                    factory = { OfflineArtifactView(it) },
                    modifier = Modifier.matchParentSize(),
                    update = {
                        onViewChanged?.invoke(it)
                        it.render(
                            html = document,
                            allowScripts = allowScripts,
                            baseUrl = baseUrl,
                            panelActions = panelActions,
                            onHeight = onHeight,
                            helper = helper,
                            lifecycle = lifecycle,
                            remoteMedia = remoteMedia,
                            onReady = { ready = true },
                            enableZoom = enableZoom,
                            helperIdentity = resolvedHelperIdentity,
                            onFailure = {
                                onViewChanged?.invoke(null)
                                failedDocument = document
                            }
                        )
                    },
                    onRelease = {
                        onViewChanged?.invoke(null)
                        it.release()
                    },
                )
                // Keep Chromium drawing behind an opaque native cover until its first visual frame.
                // Only the cover fades; neither the WebView nor the list is resized by the animation.
                key(document, allowScripts, baseUrl, remoteMedia, resolvedHelperIdentity, panelActions != null, onHeight != null, retryNonce) {
                    HtmlPreviewCover(ready, Modifier.matchParentSize())
                }
            }
        }
    }
}

/** Keeps fullscreen Dialog status/navigation bar icons legible on both light and dark paper surfaces. */
@Composable
internal fun ConfigureFullscreenDialogSystemBars(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** Null-safe clipboard write helper shared by HTML & Mermaid artifact cards. */
internal fun copyTextToClipboard(context: Context, label: String, text: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    return runCatching {
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        true
    }.getOrDefault(false)
}

internal fun decodeJsStringResult(raw: String?): String? {
    if (raw.isNullOrBlank() || raw == "null") return null
    return runCatching {
        org.json.JSONArray("[$raw]").optString(0).takeIf { it.isNotBlank() }
    }.getOrNull()
}

@Composable
private fun HtmlPreviewCover(ready: Boolean, modifier: Modifier) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(ready, motionEnabled) {
        if (ready && motionEnabled) opacity.animateTo(0f, tween(180, easing = AsterEase))
        else opacity.snapTo(if (ready) 0f else 1f)
    }
    val visible by remember { derivedStateOf { opacity.value > 0f } }
    if (visible) HtmlPreviewPlaceholder(modifier.graphicsLayer { alpha = opacity.value }, showProgress = !ready)
}

/** Same native surface before document preparation, while queued, and until Chromium paints. */
@Composable
internal fun HtmlPreviewPlaceholder(modifier: Modifier, showProgress: Boolean = true) {
    Box(modifier.background(Canvas)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showProgress) AsterLoadingIndicator(size = 18.dp)
                Text("正在加载预览…", color = MutedInk, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.fillMaxWidth(0.84f).height(10.dp).claudeStreamingPulse().background(SurfaceInset, RoundedCornerShape(5.dp)))
            Spacer(Modifier.fillMaxWidth(0.66f).height(10.dp).claudeStreamingPulse().background(SurfaceInset, RoundedCornerShape(5.dp)))
            Spacer(Modifier.fillMaxWidth(0.74f).height(10.dp).claudeStreamingPulse().background(SurfaceInset, RoundedCornerShape(5.dp)))
        }
    }
}

/** Bridge methods run on Chromium's thread. Deliver only bounded actions on the main thread. */
internal class OfflinePanelActionBridge {
    private val handler = Handler(Looper.getMainLooper())
    private val revision = AtomicLong()
    // Main-thread only: collapse height bursts before they can repeatedly remeasure the lazy list.
    private var pendingHeight: Int? = null
    private var deliveredHeight: Int? = null
    private var heightDispatch: Runnable? = null
    var onAction: ((String) -> Unit)? = null
    var onHeight: ((Int) -> Unit)? = null
    var helper: HelperHost? = null
    /** Evaluates JS on the owning page (main thread); used to resolve async calls. */
    var evaluate: ((String) -> Unit)? = null

    fun invalidate() {
        revision.incrementAndGet()
        heightDispatch?.let(handler::removeCallbacks)
        heightDispatch = null
        pendingHeight = null
        deliveredHeight = null
        onAction = null
        onHeight = null
        helper = null
        evaluate = null
    }

    @JavascriptInterface
    fun rpc(json: String): String {
        if (json.length > 200_000) return "null"
        return runCatching { helper?.rpc(json) ?: "null" }.getOrDefault("null")
    }

    @JavascriptInterface
    fun rpcAsync(json: String, callId: String) {
        if (json.length > 200_000 || callId.length > 120) return
        val host = helper ?: return
        val submittedRevision = revision.get()
        host.rpcAsync(json) { reply ->
            val payload = runCatching {
                org.json.JSONObject(reply).put("t", "r").put("id", callId).toString()
            }.getOrElse { org.json.JSONObject().put("t", "r").put("id", callId).put("error", "失败").toString() }
            handler.post {
                if (revision.get() == submittedRevision) evaluate?.invoke(com.adong.adchat.data.rp.helper.helperDeliverJs(payload))
            }
        }
    }

    @JavascriptInterface
    fun broadcast(json: String) {
        if (json.length > 200_000) return
        helper?.broadcast(json)
    }

    @JavascriptInterface
    fun onPanelAction(text: String) {
        if (text.isBlank() || text.length > 200) return
        val submittedRevision = revision.get()
        handler.post { if (revision.get() == submittedRevision) onAction?.invoke(text) }
    }

    @JavascriptInterface
    fun onHeight(height: Int) {
        if (height <= 0 || height > 20000) return
        val submittedRevision = revision.get()
        handler.post {
            if (revision.get() != submittedRevision) return@post
            pendingHeight = height
            if (heightDispatch == null) {
                heightDispatch = Runnable {
                    heightDispatch = null
                    if (revision.get() != submittedRevision) return@Runnable
                    val latest = pendingHeight ?: return@Runnable
                    pendingHeight = null
                    if (latest != deliveredHeight) {
                        deliveredHeight = latest
                        onHeight?.invoke(latest)
                    }
                }.also { handler.post(it) }
            }
        }
    }
}

/** Measurement documents never receive the action/RPC surface of the full bridge. */
internal class OfflineHeightBridge(private val target: OfflinePanelActionBridge) {
    @JavascriptInterface
    fun onHeight(height: Int) = target.onHeight(height)
}

/** Owns a single WebView for its AndroidView lifetime, including updates and teardown. */
@SuppressLint("SetJavaScriptEnabled")
internal class OfflineArtifactView(context: Context) : FrameLayout(context) {
    internal var engine: WebView? = null
        private set
    private var released = false
    private var revision = 0L
    private var loaded: Document? = null
    private var lifecycle: Lifecycle? = null
    private var onFailure: (() -> Unit)? = null
    private var onReady: (() -> Unit)? = null
    private var visualReady = false
    private var visualRequestRevision = -1L
    private var loadingRevision = -1L
    private var bridge = OfflinePanelActionBridge()
    private var helper: HelperHost? = null
    private var emitterToken: Any? = null
    @Volatile private var remoteMedia = false
    /** Native → page JS waits until the page has loaded; otherwise it would hit the previous document. */
    private var pageReady = false
    private val pendingJs = ArrayList<String>()
    private val observer = LifecycleEventObserver { _, _ -> syncLifecycle() }

    internal data class Document(
        val html: String,
        val scripts: Boolean,
        val baseUrl: String?,
        val bridge: Boolean,
        val height: Boolean,
        val helper: Boolean,
        val remoteMedia: Boolean,
        val helperIdentity: Any? = null
    )

    init {
        engine = runCatching {
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.apply {
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    setAllowFileAccessFromFileURLs(false)
                    @Suppress("DEPRECATION")
                    setAllowUniversalAccessFromFileURLs(false)
                    // Card frontends carry remote https images; shouldInterceptRequest only lets images,
                    // media and vendored assets through, and CSP blocks fetch/XHR on top.
                    blockNetworkLoads = false
                    domStorageEnabled = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(true)
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    mediaPlaybackRequiresUserGesture = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true

                    // Card pages may only reach vendored assets (and https images); everything else is denied.
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val url = request?.url?.toString() ?: return null
                        if (url == MermaidPreviewDocument.ASSET_SCRIPT_URL) {
                            return runCatching {
                                WebResourceResponse(
                                    "application/javascript",
                                    "utf-8",
                                    context.assets.open("mermaid.min.js")
                                )
                            }.getOrElse { TavernHelperAssets.blocked() }
                        }
                        TavernHelperAssets.resolve(context, url)?.let { return it }
                        val accept = request.requestHeaders?.get("Accept").orEmpty()
                        if (!remoteMedia) return if (url.startsWith("data:") || url.startsWith("blob:")) null else TavernHelperAssets.blocked()
                        val image = url.startsWith("https://") && (accept.startsWith("image/") ||
                            REMOTE_IMAGE_URL_REGEX.containsMatchIn(url))
                        val media = url.startsWith("https://") && REMOTE_MEDIA_URL_REGEX.containsMatchIn(url)
                        return if (image || media || url.startsWith("data:") || url.startsWith("blob:")) null else TavernHelperAssets.blocked()
                    }

                    override fun onPageCommitVisible(view: WebView, url: String?) {
                        // Reveal the first painted content without waiting for every remote image.
                        revealWhenPainted(view)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        if (released || loadingRevision != revision) return
                        pageReady = true
                        val queued = pendingJs.toList()
                        pendingJs.clear()
                        queued.forEach { view.evaluateJavascript(it, null) }
                        revealWhenPainted(view)
                    }

                    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                        val failed = onFailure
                        release()
                        failed?.invoke()
                        return true
                    }
                }
            }
        }.getOrNull()?.also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    }

    fun render(
        html: String,
        allowScripts: Boolean,
        baseUrl: String?,
        panelActions: ((String) -> Unit)?,
        onHeight: ((Int) -> Unit)?,
        helper: HelperHost?,
        lifecycle: Lifecycle,
        remoteMedia: Boolean = false,
        onReady: (() -> Unit)? = null,
        enableZoom: Boolean = false,
        helperIdentity: Any? = null,
        onFailure: () -> Unit,
    ) {
        this.onFailure = onFailure
        this.onReady = onReady
        val view = engine
        if (released || view == null) {
            onFailure()
            return
        }
        view.settings.apply {
            setSupportZoom(enableZoom)
            builtInZoomControls = enableZoom
            displayZoomControls = false
        }
        if (this.lifecycle !== lifecycle) {
            this.lifecycle?.removeObserver(observer)
            this.lifecycle = lifecycle
            lifecycle.addObserver(observer)
            syncLifecycle()
        }
        val activeHelper = helper.takeIf { allowScripts }
        val fullBridge = allowScripts && (panelActions != null || onHeight != null || activeHelper != null)
        val bridgeEnabled = fullBridge || onHeight != null
        val resolvedIdentity = helperIdentity ?: activeHelper?.let { (it as? RpTavernHelper)?.sessionId ?: it }
        val document = Document(html, allowScripts, baseUrl, bridgeEnabled, onHeight != null, activeHelper != null, remoteMedia, resolvedIdentity)
        val evaluate: (String) -> Unit = { js ->
            if (!released) {
                if (pageReady) engine?.evaluateJavascript(js, null)
                else if (pendingJs.size < 256) pendingJs += js
            }
        }
        if (this.helper !== activeHelper) {
            emitterToken?.let { this.helper?.removeEmitter(it) }
            emitterToken = null
            this.helper = activeHelper
            if (activeHelper != null) emitterToken = activeHelper.addEmitter { js -> post { evaluate(js) } }
        }
        if (loaded == document) {
            bridge.onAction = panelActions.takeIf { fullBridge }
            bridge.onHeight = onHeight
            bridge.helper = activeHelper
            bridge.evaluate = evaluate
            if (visualReady && onReady != null) {
                val readyRevision = revision
                view.post { if (!released && visualReady && revision == readyRevision) this.onReady?.invoke() }
            }
            return
        }
        bridge.invalidate()
        bridge = OfflinePanelActionBridge().apply {
            onAction = panelActions.takeIf { fullBridge }
            this.onHeight = onHeight
            this.helper = activeHelper
            this.evaluate = evaluate
        }
        loaded = document
        this.remoteMedia = remoteMedia
        pageReady = false
        visualReady = false
        pendingJs.clear()
        val currentRevision = ++revision
        view.stopLoading()
        view.settings.javaScriptEnabled = allowScripts || onHeight != null
        if (bridgeEnabled) {
            if (allowScripts) view.addJavascriptInterface(bridge, "Aster")
            else view.addJavascriptInterface(OfflineHeightBridge(bridge), "Aster")
        } else view.removeJavascriptInterface("Aster")
        // Preserve the dialog's first Compose frame before starting Chromium drawing.
        view.postOnAnimation {
            view.post {
                if (!released && revision == currentRevision) {
                    loadingRevision = currentRevision
                    view.loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
                }
            }
        }
    }

    private fun revealWhenPainted(view: WebView) {
        if (released || loadingRevision != revision || visualRequestRevision == revision) return
        visualRequestRevision = revision
        view.postVisualStateCallback(revision, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                if (released || requestId != revision) return
                visualReady = true
                view.invalidate()
                view.rootView.postInvalidateOnAnimation()
                onReady?.invoke()
            }
        })
    }

    /** Serializes the rendered Mermaid `#g svg` element for offline SVG export. */
    fun extractMermaidSvg(onResult: (String?) -> Unit) {
        val view = engine
        if (released || view == null) {
            onResult(null)
            return
        }
        val js = """
            (function(){
              var svg = document.querySelector('#g svg');
              if (!svg) return null;
              var clone = svg.cloneNode(true);
              if (!clone.getAttribute('xmlns')) clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
              if (!clone.getAttribute('xmlns:xlink')) clone.setAttribute('xmlns:xlink', 'http://www.w3.org/1999/xlink');
              var rect = svg.getBoundingClientRect();
              if (!clone.getAttribute('viewBox') && rect.width > 0 && rect.height > 0) {
                clone.setAttribute('viewBox', '0 0 ' + Math.ceil(rect.width) + ' ' + Math.ceil(rect.height));
              }
              if (!clone.getAttribute('width') && rect.width > 0) clone.setAttribute('width', Math.ceil(rect.width));
              if (!clone.getAttribute('height') && rect.height > 0) clone.setAttribute('height', Math.ceil(rect.height));
              return new XMLSerializer().serializeToString(clone);
            })()
        """.trimIndent()
        view.evaluateJavascript(js) { raw ->
            val decoded = decodeJsStringResult(raw)
            onResult(decoded?.takeIf { it.contains("<svg", ignoreCase = true) })
        }
    }

    /** Captures the live WebView viewport into a software Bitmap (caller recycles). */
    fun captureBitmap(backgroundColor: Int): Bitmap? {
        val view = engine
        if (released || view == null || view.width <= 0 || view.height <= 0) return null
        val maxEdge = 4096
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(view.width, view.height))
        val bmpWidth = (view.width * scale).toInt().coerceAtLeast(1)
        val bmpHeight = (view.height * scale).toInt().coerceAtLeast(1)
        return runCatching {
            val bitmap = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
            try {
                val canvas = android.graphics.Canvas(bitmap)
                canvas.drawColor(backgroundColor)
                if (scale < 1f) canvas.scale(scale, scale)
                view.draw(canvas)
                bitmap
            } catch (t: Throwable) {
                bitmap.recycle()
                throw t
            }
        }.getOrNull()
    }

    private fun syncLifecycle() {
        if (lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) engine?.onResume()
        else engine?.onPause()
    }

    fun release() {
        if (released) return
        released = true
        revision++
        lifecycle?.removeObserver(observer)
        lifecycle = null
        emitterToken?.let { helper?.removeEmitter(it) }
        emitterToken = null
        helper = null
        bridge.invalidate()
        onFailure = null
        onReady = null
        pendingJs.clear()
        engine?.let { view ->
            view.stopLoading()
            view.onPause()
            view.removeJavascriptInterface("Aster")
            view.webViewClient = WebViewClient()
            view.webChromeClient = null
            removeView(view)
            view.removeAllViews()
            view.destroy()
        }
        engine = null
        loaded = null
    }
}
