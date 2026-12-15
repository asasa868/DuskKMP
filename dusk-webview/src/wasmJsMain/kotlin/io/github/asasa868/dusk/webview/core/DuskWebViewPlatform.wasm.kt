/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页端以 sandbox iframe 承载页面，校验精确来源与窗口后分发消息，嵌入受限时引导外开。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.webview.core

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import io.github.asasa868.dusk.webview.bridge.Origin
import io.github.asasa868.dusk.webview.bridge.WebMessage
import io.github.asasa868.dusk.webview.tabs.DuskCustomTabs
import kotlinx.coroutines.delay
import kotlin.js.JsAny
import kotlinx.serialization.json.Json

private fun browserOrigin(): String = js("window.location.origin")
private fun mountFrame(
    url: String,
    sandbox: String,
    csp: String,
    onMessage: (String, String, Boolean) -> Unit,
    onLoad: () -> Unit,
): JsAny = js("""
(() => {
  const frame = document.createElement('iframe');
  frame.setAttribute('sandbox', sandbox);
  frame.setAttribute('csp', csp);
  frame.style.cssText = 'position:fixed;inset:0;width:100%;height:100%;border:0;z-index:5;background:#fff;';
  const listener = (event) => {
    const sameWindow = event.source === frame.contentWindow;
    const origin = typeof event.origin === 'string' ? event.origin : 'null';
    const data = typeof event.data === 'string' ? event.data : '';
    onMessage(data, origin, sameWindow && origin !== 'null' && origin !== '');
  };
  const loaded = () => onLoad();
  window.addEventListener('message', listener);
  frame.addEventListener('load', loaded);
  frame.src = url;
  document.body.appendChild(frame);
  return { frame, listener, cleanup: () => { window.removeEventListener('message', listener); frame.remove(); } };
})()
""")

private fun postToFrame(frame: JsAny, targetOrigin: String, messageJson: String): Boolean = js("""
(() => {
  try {
    const target = frame.frame.contentWindow;
    if (!target) return false;
    target.postMessage(messageJson, targetOrigin);
    return true;
  } catch (e) { return false; }
})()
""")

private fun releaseFrame(frame: JsAny): Unit = js("frame.cleanup()")

private const val SANDBOX = "allow-scripts allow-same-origin allow-forms"
private const val CSP = "default-src 'self' https: http:; script-src 'self' 'unsafe-inline' https: http:; object-src 'none'; base-uri 'none'"

internal actual fun platformEmbedding(): EmbeddingAvailability = EmbeddingAvailability(EmbeddingState.AVAILABLE)
internal actual fun platformApplyDataDirectorySuffix(suffix: String): Boolean = false

internal actual fun platformCreateWebView(
    host: Any?,
    policy: WebPolicy,
    hooks: WebHooks,
    bridge: DuskJsBridge?,
    callbacks: WebViewCallbacks,
): WebViewHandle = WasmWebViewHandle(policy, hooks, bridge, callbacks)

private class WasmWebViewHandle(
    private val policy: WebPolicy,
    private val hooks: WebHooks,
    private val bridge: DuskJsBridge?,
    private val callbacks: WebViewCallbacks,
) : WebViewHandle {
    private var frame: JsAny? = null
    private var destroyed = false
    private var url: String? = null

    override val native: Any? get() = frame
    override val currentUrl: String? get() = url
    override val isDestroyed: Boolean get() = destroyed

    override fun loadUrl(url: String) {
        if (destroyed) return
        if (!policy.isUrlAllowed(url)) {
            callbacks.onBlocked(url)
            return
        }
        val expected = Origin.parse(url)?.value
        if (expected == null) {
            bridge?.close()
            callbacks.onError("无法验证页面来源，桥已关闭")
            return
        }
        frame?.let(::releaseFrame)
        this.url = url
        hooks.onDarkMode(false)
        val created = mountFrame(
            url = url,
            sandbox = SANDBOX,
            csp = CSP,
            onMessage = { data, origin, sourceOk ->
                val parsed = Origin.parse(origin)
                if (parsed == null || origin == "null") {
                    bridge?.close()
                } else if (sourceOk && parsed.value == expected) {
                    bridge?.onMessage(parsed, data)
                }
            },
            onLoad = { callbacks.onPageFinished(url) },
        )
        frame = created
        callbacks.onPageStarted(url)
        bridge?.attachTransport(WasmBridgeTransport(created, expected))
    }

    override fun reload() {
        val current = url ?: return
        if (!destroyed) loadUrl(current)
    }

    override fun stop() {
        frame?.let(::releaseFrame)
        frame = null
    }

    override fun release() {
        if (destroyed) return
        destroyed = true
        frame?.let(::releaseFrame)
        frame = null
    }
}

private class WasmBridgeTransport(private val frame: JsAny, private val targetOrigin: String) : DuskJsBridgeTransport {
    override fun send(message: WebMessage): Outcome<Unit> {
        val json = try {
            Json.encodeToString(WebMessage.serializer(), message)
        } catch (_: Throwable) {
            return Outcome.Failure(DuskFailure("消息编码失败", "bridge_invalid"))
        }
        return if (postToFrame(frame, targetOrigin, json)) Outcome.Value(Unit)
        else Outcome.Failure(DuskFailure("页面窗口不可用", "bridge_offline"))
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
    val parent = browserOrigin()
    val embedding = if (policy.allowsEmbedded(parent, url)) EmbeddingAvailability(EmbeddingState.AVAILABLE)
    else EmbeddingAvailability(EmbeddingState.DISABLED, "embedding_policy_blocked")
    if (!policy.isUrlAllowed(url) || !embedding.available) {
        LaunchedEffect(url, policy) {
            if (!policy.isUrlAllowed(url)) callbacks.onBlocked(url)
            callbacks.onEmbeddingUnavailable(embedding)
        }
        Column(modifier.padding(16.dp)) {
            Text(if (!policy.isUrlAllowed(url)) "页面地址被安全策略拦截" else "当前页面不允许嵌入该地址")
            Button(onClick = { DuskCustomTabs(policy = policy).open(url) }) { Text("在外部浏览器打开") }
        }
        return
    }
    var generation by remember { mutableIntStateOf(0) }
    var timedOut by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    if (timedOut) {
        Column(modifier.padding(16.dp)) {
            Text("页面加载超时，请刷新重试")
            Button(onClick = { timedOut = false; generation++ }) { Text("刷新") }
        }
        return
    }
    key(generation) {
        val expectedOrigin = Origin.parse(url)?.value
        DisposableEffect(url, policy, bridge, generation) {
            loaded = false
            if (expectedOrigin == null) {
                bridge?.close()
                onDispose { }
            } else {
                val frame = mountFrame(
                    url = url,
                    sandbox = SANDBOX,
                    csp = CSP,
                    onMessage = { data, origin, sourceOk ->
                        val parsed = Origin.parse(origin)
                        if (parsed == null || origin == "null") {
                            bridge?.close()
                        } else if (sourceOk && parsed.value == expectedOrigin) {
                            bridge?.onMessage(parsed, data)
                        }
                    },
                    onLoad = {
                        loaded = true
                        callbacks.onPageFinished(url)
                    },
                )
                callbacks.onPageStarted(url)
                bridge?.attachTransport(WasmBridgeTransport(frame, expectedOrigin))
                onDispose { releaseFrame(frame) }
            }
        }
        LaunchedEffect(url, policy, generation) {
            delay(policy.timeoutSeconds * 1_000L)
            if (!loaded) {
                timedOut = true
                callbacks.onTimeout()
            }
        }
    }
}

