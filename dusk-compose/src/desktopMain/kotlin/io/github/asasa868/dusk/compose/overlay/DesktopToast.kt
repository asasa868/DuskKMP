/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:12"
 * @version 0.1.0-alpha01
 * @description 跟随活动窗口显示限时提示，关闭时回收窗口。
 */
package io.github.asasa868.dusk.compose.overlay

import androidx.compose.runtime.*
import java.awt.KeyboardFocusManager
import javax.swing.*

@Composable internal actual fun platformToast(): ToastTarget {
    val popups = remember { mutableMapOf<JWindow, Timer>() }
    DisposableEffect(Unit) { onDispose {
        popups.forEach { (popup, timer) -> timer.stop(); popup.dispose() }
        popups.clear()
    } }
    return remember { ToastTarget { text, long ->
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        if (owner == null || !owner.isShowing || !SwingUtilities.isEventDispatchThread()) false
        else {
            val popup = JWindow(owner)
            popup.focusableWindowState = false
            popup.add(JLabel(text).apply {
                putClientProperty("html.disable", true)
                border = BorderFactory.createEmptyBorder(10, 20, 10, 20)
            })
            popup.pack()
            popup.setLocation(owner.x + (owner.width - popup.width) / 2, owner.y + owner.height - popup.height - 48)
            popup.isVisible = true
            popups[popup] = Timer(if (long) 3500 else 2000) { popup.dispose(); popups.remove(popup) }
                .apply { isRepeats = false; start() }
            true
        }
    } }
}
