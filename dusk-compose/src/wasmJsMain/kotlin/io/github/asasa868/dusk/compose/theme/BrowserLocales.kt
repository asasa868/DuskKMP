/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:19"
 * @version 0.1.0-alpha01
 * @description 同步文档语言并在组合离开时还原。
 */
package io.github.asasa868.dusk.compose.theme

import androidx.compose.runtime.*
import kotlinx.browser.document

@Composable internal actual fun PlatformLocales(tags: List<String>, content: @Composable () -> Unit) {
    DisposableEffect(tags) {
        val root = document.documentElement
        val previous = root?.getAttribute("lang")
        tags.firstOrNull()?.let { root?.setAttribute("lang", it) }
        onDispose { if (previous == null) root?.removeAttribute("lang") else root?.setAttribute("lang", previous) }
    }
    content()
}
