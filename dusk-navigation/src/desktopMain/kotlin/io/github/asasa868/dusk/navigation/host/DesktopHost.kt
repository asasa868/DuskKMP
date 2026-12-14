/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:13"
 * @version 0.1.0-alpha01
 * @description 仅活动窗口处理退出键，离开组合注销监听。
 */
package io.github.asasa868.dusk.navigation.host

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import io.github.asasa868.dusk.navigation.controller.NavEntry
import java.awt.*
import java.awt.event.KeyEvent

@Composable internal actual fun PlatformHost(stack: List<NavEntry>, back: () -> Boolean, entries: EntryProvider) {
    val focused = LocalWindowInfo.current.isWindowFocused
    if (focused && stack.size > 1) DisposableEffect(back) {
        val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        val listener = KeyEventDispatcher { event ->
            event.id == KeyEvent.KEY_PRESSED && event.keyCode == KeyEvent.VK_ESCAPE && back()
        }
        manager.addKeyEventDispatcher(listener)
        onDispose { manager.removeKeyEventDispatcher(listener) }
    }
    SplitHost(stack, entries)
}
