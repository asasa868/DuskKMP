/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:12"
 * @version 0.1.0-alpha01
 * @description 浏览器使用可朗读的状态区域，不解析消息中的标记。
 */
package io.github.asasa868.dusk.compose.overlay

import androidx.compose.runtime.*
import kotlinx.browser.*

@Composable internal actual fun platformToast(): ToastTarget {
    val node = remember { document.createElement("div").apply {
        setAttribute("role", "status")
        setAttribute("aria-live", "polite")
        setAttribute("style", "position:fixed;bottom:8%;left:50%;transform:translateX(-50%);background:#222;color:white;z-index:9999;pointer-events:none")
    } }
    var timer by remember { mutableIntStateOf(0) }
    DisposableEffect(node) {
        document.body?.appendChild(node)
        onDispose { window.clearTimeout(timer); node.parentNode?.removeChild(node) }
    }
    return remember { ToastTarget { text, long ->
        if (node.parentNode == null || pageHidden()) false else {
            window.clearTimeout(timer)
            node.textContent = text
            timer = window.setTimeout({ node.textContent = ""; null }, if (long) 3500 else 2000)
            true
        }
    } }
}
private fun pageHidden(): Boolean = js("document.hidden")
