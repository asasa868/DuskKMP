/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 桌面可选 JCEF；运行库缺失或未启用嵌入时展示提示并引导外部浏览器打开。
 */
package io.github.asasa868.dusk.webview.core

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import io.github.asasa868.dusk.webview.tabs.DuskCustomTabs

private fun jcefPresent(): Boolean = runCatching { Class.forName("org.cef.CefApp") }.isSuccess

internal actual fun platformEmbedding(): EmbeddingAvailability =
    if (jcefPresent()) EmbeddingAvailability(EmbeddingState.DISABLED, "jcef_host_not_configured")
    else EmbeddingAvailability(EmbeddingState.UNSUPPORTED, "jcef_unavailable")

internal actual fun platformApplyDataDirectorySuffix(suffix: String): Boolean = false

internal actual fun platformCreateWebView(
    host: Any?,
    policy: WebPolicy,
    hooks: WebHooks,
    bridge: DuskJsBridge?,
    callbacks: WebViewCallbacks,
): WebViewHandle {
    val availability = platformEmbedding()
    callbacks.onEmbeddingUnavailable(availability)
    return DesktopWebViewHandle(policy, callbacks)
}

private class DesktopWebViewHandle(
    private val policy: WebPolicy,
    private val callbacks: WebViewCallbacks,
) : WebViewHandle {
    private var destroyed = false
    private var url: String? = null

    override val native: Any? get() = null
    override val currentUrl: String? get() = url
    override val isDestroyed: Boolean get() = destroyed

    override fun loadUrl(url: String) {
        if (destroyed) return
        if (!policy.isUrlAllowed(url)) {
            callbacks.onBlocked(url)
            return
        }
        this.url = url
        callbacks.onError("当前桌面环境未启用网页嵌入内核")
    }

    override fun reload() {
        if (!destroyed) callbacks.onError("当前桌面环境未启用网页嵌入内核")
    }

    override fun stop() {}

    override fun release() {
        if (destroyed) return
        destroyed = true
        callbacks.onEmbeddingUnavailable(platformEmbedding())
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
    val availability = platformEmbedding()
    val allowed = policy.isUrlAllowed(url)
    LaunchedEffect(url, policy) {
        if (!allowed) callbacks.onBlocked(url) else callbacks.onEmbeddingUnavailable(availability)
    }
    Column(modifier.padding(16.dp)) {
        if (!allowed) {
            Text("页面地址被安全策略拦截")
        } else {
            Text("当前桌面环境未启用网页嵌入内核（" + (availability.reason ?: "unavailable") + "）")
            Button(onClick = { DuskCustomTabs(policy = policy).open(url) }) { Text("在外部浏览器打开") }
        }
    }
}
