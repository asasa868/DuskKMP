/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 进程存活期间接收桌面转交的媒体键。
 */
package io.github.asasa868.dusk.media.session

import io.github.asasa868.dusk.media.player.DuskPlayer
import io.github.asasa868.dusk.core.Outcome
import java.awt.*
import java.awt.event.KeyEvent

internal actual fun connect(player: DuskPlayer): Outcome<() -> Unit> {
    if (GraphicsEnvironment.isHeadless()) return Outcome.Unsupported("media.session", "没有窗口会话")
    val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
    val keys = KeyEventDispatcher { key ->
        if (key.id != KeyEvent.KEY_PRESSED) return@KeyEventDispatcher false
        when (key.keyCode) {
            0xb3 -> if (player.state.value.playing) player.pause() else player.play()
            0xb2 -> player.stop()
            else -> return@KeyEventDispatcher false
        }
        true
    }
    manager.addKeyEventDispatcher(keys)
    return Outcome.Value { manager.removeKeyEventDispatcher(keys) }
}
