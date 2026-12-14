/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 进程退后台时暂停，系统焦点与耳机事件由播放引擎接管。
 */
package io.github.asasa868.dusk.media.audio

import androidx.lifecycle.*
import io.github.asasa868.dusk.media.player.DuskPlayer

internal actual val routeEvents: Boolean = true
internal actual fun observe(player: DuskPlayer, event: (AudioEvent) -> Unit): () -> Unit {
    val lifecycle = ProcessLifecycleOwner.get().lifecycle
    val listener = LifecycleEventObserver { _, change -> if (change == Lifecycle.Event.ON_STOP) event(AudioEvent.BACKGROUND) }
    lifecycle.addObserver(listener)
    return { lifecycle.removeObserver(listener) }
}
