/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 苹果端以 WKWebView 承载网页，导航策略在系统回调中逐条拦截并隔离数据存储。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.webview.core

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject

private class IosNavigationDelegate(
    private val policy: WebPolicy,
    private val callbacks: WebViewCallbacks,
) : NSObject(), WKNavigationDelegateProtocol {
    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        decisionHandler: (WKNavigationActionPolicy) -> Unit,
    ) {
        val url = decidePolicyForNavigationAction.request.URL?.absoluteString
        val allowed = url != null && policy.isUrlAllowed(url)
        if (!allowed && url != null) callbacks.onBlocked(url)
        decisionHandler(
            if (allowed) WKNavigationActionPolicy.WKNavigationActionPolicyAllow
            else WKNavigationActionPolicy.WKNavigationActionPolicyCancel,
        )
    }

    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
        callbacks.onPageFinished(webView.URL?.absoluteString ?: "")
    }

    override fun webView(webView: WKWebView, didFailNavigation: WKNavigation?, withError: Any?) {
        callbacks.onError("页面加载失败，请重试")
    }
}

private class IosWebViewHandle(
    private val webView: WKWebView,
    private val delegate: IosNavigationDelegate,
    private val policy: WebPolicy,
    private val callbacks: WebViewCallbacks,
) : WebViewHandle {
    private var destroyed = false
    override val native: Any? get() = webView
    override val currentUrl: String? get() = webView.URL?.absoluteString
    override val isDestroyed: Boolean get() = destroyed

    override fun loadUrl(url: String) {
        if (destroyed) return
        if (!policy.isUrlAllowed(url)) {
            callbacks.onBlocked(url)
            return
        }
        val normalized = NSURL.URLWithString(url) ?: return
        callbacks.onPageStarted(url)
        webView.loadRequest(NSURLRequest.requestWithURL(normalized))
    }

    override fun reload() { if (!destroyed) webView.reload() }
    override fun stop() { if (!destroyed) webView.stopLoading() }

    override fun release() {
        if (destroyed) return
        destroyed = true
        webView.stopLoading()
        webView.navigationDelegate = null
    }
}

internal actual fun platformEmbedding(): EmbeddingAvailability = EmbeddingAvailability(EmbeddingState.AVAILABLE)

internal actual fun platformApplyDataDirectorySuffix(suffix: String): Boolean = false

internal actual fun platformCreateWebView(
    host: Any?,
    policy: WebPolicy,
    hooks: WebHooks,
    bridge: DuskJsBridge?,
    callbacks: WebViewCallbacks,
): WebViewHandle {
    val configuration = WKWebViewConfiguration()
    configuration.websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
    val webView = WKWebView(CGRectMake(0.0, 0.0, 0.0, 0.0), configuration)
    val delegate = IosNavigationDelegate(policy, callbacks)
    webView.navigationDelegate = delegate
    return IosWebViewHandle(webView, delegate, policy, callbacks)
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
    val allowed = policy.isUrlAllowed(url)
    LaunchedEffect(url, policy) { if (!allowed) callbacks.onBlocked(url) }
    if (!allowed) {
        Box(modifier) { Text("页面地址被安全策略拦截") }
        return
    }
    key(url, policy) {
        val handle = remember { platformCreateWebView(null, policy, hooks, bridge, callbacks) }
        LaunchedEffect(handle) { handle.loadUrl(url) }
        UIKitView(factory = { handle.native as WKWebView }, modifier = modifier, onRelease = { handle.release() })
    }
}
