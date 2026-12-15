/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 安卓以 AndroidView 承载 WebView，首次内核前设置多进程目录并统一应用安全设置。
 */
package io.github.asasa868.dusk.webview.core

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.DownloadListener
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.file.FileRef
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import java.io.File

internal actual fun platformEmbedding(): EmbeddingAvailability = EmbeddingAvailability(EmbeddingState.AVAILABLE)

internal actual fun platformApplyDataDirectorySuffix(suffix: String): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    return try {
        WebView.setDataDirectorySuffix(suffix)
        true
    } catch (_: Throwable) {
        false
    }
}

internal actual fun platformCreateWebView(
    host: Any?,
    policy: WebPolicy,
    hooks: WebHooks,
    bridge: DuskJsBridge?,
    callbacks: WebViewCallbacks,
): WebViewHandle {
    val context = host as? Context ?: error("安卓网页容器需要 Context")
    return AndroidWebViewHandle(context, policy, hooks, bridge, callbacks)
}

private class UrlGate(initial: String) {
    private var requested = initial
    fun markLoaded(target: String) { requested = target }
    fun shouldLoad(target: String): Boolean {
        if (requested == target) return false
        requested = target
        return true
    }
}

@Composable
public actual fun DuskSafeWebView(
    url: String,
    policy: WebPolicy,
    hooks: WebHooks,
    modifier: Modifier,
    bridge: DuskJsBridge?,
    callbacks: WebViewCallbacks,
) {
    if (!policy.isUrlAllowed(url)) {
        LaunchedEffect(url, policy) { callbacks.onBlocked(url) }
        Box(modifier) { Text("页面地址被安全策略拦截") }
        return
    }
    var generation by remember { mutableIntStateOf(0) }
    key(generation) {
        var handle by remember { mutableStateOf<WebViewHandle?>(null) }
        val gate = remember { UrlGate(url) }
        val crashCallbacks = remember(callbacks) {
            callbacks.copy(onCrash = {
                generation++
                callbacks.onCrash()
            })
        }
        AndroidView<WebView>(
            modifier = modifier,
            factory = { context ->
                val created = DuskWebViews.create(context, policy, hooks, bridge, crashCallbacks)
                handle = created
                gate.markLoaded(url)
                created.loadUrl(url)
                created.native as WebView
            },
            update = { current ->
                if (gate.shouldLoad(url)) current.loadUrl(url)
            },
        )
        DisposableEffect(Unit) {
            onDispose {
                handle?.release()
                handle = null
            }
        }
    }
}

private class AndroidWebViewHandle(
    private val context: Context,
    private val policy: WebPolicy,
    private val hooks: WebHooks,
    private val bridge: DuskJsBridge?,
    private val callbacks: WebViewCallbacks,
) : WebViewHandle {
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private var webView: WebView? = null
    private var timeoutTask: Runnable? = null
    private var pageUrl: String? = null
    private var bridgeInstallation: AndroidBridgeInstallation? = null
    private val controller = DuskWebViewController(
        host = object : WebViewHost {
            override fun loadUrl(url: String) { webView?.loadUrl(url) }
            override fun reload() { webView?.reload() }
            override fun recreate() { callbacks.onCrash() }
            override fun detachClient() { webView?.webViewClient = WebViewClient() }
            override fun removeFromParent() { (webView?.parent as? ViewGroup)?.removeView(webView) }
            override fun destroy() { destroyView() }
            override fun isDestroyed(): Boolean = destroyed
        },
        policy = policy,
    )

    init {
        DuskWebViewRuntime.ensureDataDirectorySuffix()
        DuskWebViewRuntime.recordKernelInitialization()
        val view = WebView(context)
        webView = view
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        hooks.onDarkMode(policy.shouldAlgorithmicDarken(systemDark))
        applySettings(view, policy, systemDark)
        bridgeInstallation = bridge?.let { installAndroidJsBridge(view, { pageUrl }, it) }
        view.webViewClient = createClient()
        view.webChromeClient = createChromeClient()
        view.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            hooks.onDownload(DownloadRequest(url, userAgent, contentDisposition, mimeType, contentLength))
        })
    }

    override val native: Any? get() = webView
    override val currentUrl: String? get() = webView?.url ?: pageUrl
    override val isDestroyed: Boolean get() = destroyed

    override fun loadUrl(url: String) {
        if (destroyed) return
        if (!policy.isUrlAllowed(url)) {
            callbacks.onBlocked(url)
            controller.onPageStarted(url)
            return
        }
        controller.onPageStarted(url)
        scheduleTimeout()
        webView?.loadUrl(url)
    }

    override fun reload() {
        if (destroyed) return
        webView?.reload()
    }

    override fun stop() {
        runCatching { webView?.stopLoading() }
    }

    override fun release() {
        if (destroyed) return
        destroyed = true
        cancelTimeout()
        controller.release()
        val view = webView
        webView = null
        if (view != null) destroyViewInstance(view)
    }

    private fun destroyView() {
        val view = webView ?: return
        destroyViewInstance(view)
        webView = null
    }

    private fun destroyViewInstance(view: WebView) {
        view.webViewClient = WebViewClient()
        view.webChromeClient = null
        runCatching { view.stopLoading() }
        runCatching { (view.parent as? ViewGroup)?.removeView(view) }
        runCatching { view.destroy() }
    }

    private fun applySettings(view: WebView, policy: WebPolicy, systemDark: Boolean) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                runCatching { WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, policy.shouldAlgorithmicDarken(systemDark)) }
            }
        }
    }

    private fun scheduleTimeout() {
        val task = Runnable {
            val result = controller.onTimeout()
            if (result == Recovery.RELOAD) callbacks.onTimeout()
        }
        timeoutTask = task
        handler.postDelayed(task, policy.timeoutSeconds * 1_000L + 50L)
    }

    private fun cancelTimeout() {
        timeoutTask?.let(handler::removeCallbacks)
        timeoutTask = null
    }

    private fun createClient(): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (!policy.isUrlAllowed(url)) {
                callbacks.onBlocked(url)
                return true
            }
            return false
        }

        @Suppress("DEPRECATION", "OverridingDeprecatedMember")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
            if (!policy.isUrlAllowed(url)) {
                callbacks.onBlocked(url)
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (url == null) return
            if (!policy.isUrlAllowed(url)) {
                callbacks.onBlocked(url)
                view.loadUrl(DuskWebViewController.BLANK_PAGE)
                return
            }
            pageUrl = url
            bridgeInstallation?.onMainFrameStarted()
            controller.onPageStarted(url)
            scheduleTimeout()
            callbacks.onPageStarted(url)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            super.onPageFinished(view, url)
            if (url != null) pageUrl = url
            bridgeInstallation?.onMainFrameFinished()
            controller.onPageFinished()
            cancelTimeout()
            callbacks.onPageFinished(url.orEmpty())
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            super.onReceivedError(view, request, error)
            if (request.isForMainFrame) {
                cancelTimeout()
                callbacks.onError("页面加载失败，请重试")
            }
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            super.onReceivedHttpError(view, request, response)
            if (request.isForMainFrame) {
                cancelTimeout()
                callbacks.onError("页面服务器返回 " + response.statusCode + "，请重试")
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            cancelTimeout()
            callbacks.onError("证书校验失败，已取消加载")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            cancelTimeout()
            // 先让控制器在视图尚未标记销毁时决定是否受限重建，再清理旧视图。
            val recovery = controller.onRenderProcessGone()
            destroyViewInstance(view)
            webView = null
            destroyed = true
            if (recovery != Recovery.RECREATE) callbacks.onError("渲染进程异常退出")
            return true
        }
    }

    private fun createChromeClient(): WebChromeClient = object : WebChromeClient() {
        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            val request = FileRequest(
                acceptTypes = fileChooserParams.acceptTypes?.toList().orEmpty(),
                allowMultiple = fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE,
            )
            val result = try {
                hooks.chooseFile(request)
            } catch (_: Exception) {
                Outcome.Failure(DuskFailure("文件选择失败", "file_choose_failed"))
            }
            callbacks.onFileResult(request, result)
            val uri = when (result) {
                is Outcome.Value -> uriOf(result.value)
                else -> null
            }
            filePathCallback.onReceiveValue(if (uri == null) null else arrayOf(uri))
            return true
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: android.os.Message,
        ): Boolean = false
    }

    private fun uriOf(file: FileRef): Uri? {
        val handle = try { file.requireHandle() } catch (_: Exception) { return null }
        return when (handle) {
            is Uri -> handle
            is File -> Uri.fromFile(handle)
            else -> null
        }
    }
}
