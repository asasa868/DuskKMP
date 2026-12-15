/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页外部打开要求用户手势，新窗口隔离 opener，弹窗被拦截时返回错误。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.webview.tabs

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome

private fun openIsolated(url: String): Int = js("""
(() => {
  try {
    const activation = navigator.userActivation;
    if (activation && !activation.isActive) return -2;
    const opened = window.open(url, '_blank', 'noopener,noreferrer');
    if (!opened) return -1;
    try { opened.opener = null; } catch (e) {}
    return 1;
  } catch (e) { return -3; }
})()
""")

internal actual fun platformWebOpener(host: Any?): WebOpener = object : WebOpener {
    override fun open(url: String): Outcome<Unit> {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return Outcome.Failure(DuskFailure("地址不允许在外部浏览器打开", "url_blocked"))
        }
        return when (openIsolated(url)) {
            1 -> Outcome.Value(Unit)
            -2 -> Outcome.Failure(DuskFailure("外部打开需要用户手势", "external_requires_gesture"))
            -1 -> Outcome.Failure(DuskFailure("新窗口被浏览器阻止", "popup_blocked"))
            else -> Outcome.Failure(DuskFailure("外部浏览器打开失败", "external_open_failed"))
        }
    }
}
