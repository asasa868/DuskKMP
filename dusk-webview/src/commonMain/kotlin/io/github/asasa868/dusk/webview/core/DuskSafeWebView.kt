/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 跨平台安全网页容器的组合入口，平台实现负责内核挂载与嵌入降级提示。
 */
package io.github.asasa868.dusk.webview.core

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge

/** 安全网页容器；策略拦截地址时绝不加载。 */
@Composable
public expect fun DuskSafeWebView(
    url: String,
    policy: WebPolicy,
    hooks: WebHooks,
    modifier: Modifier = Modifier,
    bridge: DuskJsBridge? = null,
    callbacks: WebViewCallbacks = WebViewCallbacks(),
)
