/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 定义跨端网页实例、回调与嵌入可用性，平台差异由内部工厂适配。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.file.FileRef
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge

/** 嵌入内核可用状态。 */
public enum class EmbeddingState { AVAILABLE, DISABLED, UNSUPPORTED }

/** 嵌入可用性；不可用时提供稳定原因。 */
public data class EmbeddingAvailability(
    public val state: EmbeddingState,
    public val reason: String? = null,
) {
    public val available: Boolean get() = state == EmbeddingState.AVAILABLE
}

/** 网页容器事件回调，默认全部忽略。 */
public data class WebViewCallbacks(
    public val onPageStarted: (String) -> Unit = {},
    public val onPageFinished: (String) -> Unit = {},
    public val onError: (String) -> Unit = {},
    public val onCrash: () -> Unit = {},
    public val onTimeout: () -> Unit = {},
    public val onBlocked: (String) -> Unit = {},
    public val onEmbeddingUnavailable: (EmbeddingAvailability) -> Unit = {},
    public val onFileResult: (FileRequest, Outcome<FileRef>) -> Unit = { _, _ -> },
)

/** 跨平台网页实例句柄。 */
public interface WebViewHandle {
    public val native: Any?
    public val currentUrl: String?
    public val isDestroyed: Boolean
    public fun loadUrl(url: String)
    public fun reload()
    public fun stop()
    public fun release()
}

/** 网页实例工厂与嵌入探测入口。 */
public object DuskWebViews {
    /** 创建网页实例；Android 首次调用前会先设置多进程目录。 */
    public fun create(
        host: Any? = null,
        policy: WebPolicy = DuskWebViewRuntime.policy(),
        hooks: WebHooks = DuskWebViewHooks(),
        bridge: DuskJsBridge? = null,
        callbacks: WebViewCallbacks = WebViewCallbacks(),
    ): WebViewHandle = platformCreateWebView(host, policy, hooks, bridge, callbacks)

    /** 释放实例，重复释放无副作用。 */
    public fun release(handle: WebViewHandle?) { handle?.release() }

    /** 当前平台嵌入能力。 */
    public fun embedding(): EmbeddingAvailability = platformEmbedding()
}

internal expect fun platformCreateWebView(
    host: Any?,
    policy: WebPolicy,
    hooks: WebHooks,
    bridge: DuskJsBridge?,
    callbacks: WebViewCallbacks,
): WebViewHandle

internal expect fun platformEmbedding(): EmbeddingAvailability
internal expect fun platformApplyDataDirectorySuffix(suffix: String): Boolean
