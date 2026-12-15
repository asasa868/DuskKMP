/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 监听窗口失焦与应用离开前台。
 */
package io.github.asasa868.dusk.media.audio

import io.github.asasa868.dusk.media.player.DuskPlayer
import java.awt.KeyboardFocusManager
import java.beans.PropertyChangeListener

internal actual val routeEvents: Boolean = false
internal actual fun observe(player: DuskPlayer, event: (AudioEvent) -> Unit): () -> Unit {
    val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
    val listener = PropertyChangeListener {
        if (it.oldValue != null) event(if (it.newValue == null && player.policy.pauseOnBackground) AudioEvent.BACKGROUND else AudioEvent.LOST_FOCUS)
    }
    manager.addPropertyChangeListener("activeWindow", listener)
    return { manager.removePropertyChangeListener("activeWindow", listener) }
}
