/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:13"
 * @version 0.1.0-alpha01
 * @description 处理浏览器历史返回和退出键，避免留存卸载后的监听器。
 */
package io.github.asasa868.dusk.navigation.host

import androidx.compose.runtime.*
import io.github.asasa868.dusk.navigation.controller.NavEntry
import kotlinx.browser.window
import org.w3c.dom.events.*

@Composable internal actual fun PlatformHost(stack: List<NavEntry>, back: () -> Boolean, entries: EntryProvider) {
    DisposableEffect(back) {
        val listener: (Event) -> Unit = { event ->
            if ((event.type == "popstate" || (event as? KeyboardEvent)?.key == "Escape") && back()) event.preventDefault()
        }
        window.addEventListener("popstate", listener)
        window.addEventListener("keydown", listener)
        onDispose {
            window.removeEventListener("popstate", listener)
            window.removeEventListener("keydown", listener)
        }
    }
    SplitHost(stack, entries)
}
