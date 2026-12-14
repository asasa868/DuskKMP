/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 分别处理失焦、拔出耳机与退后台，恢复时不自动播放。
 */
package io.github.asasa868.dusk.media.audio

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.media.player.DuskPlayer

public data class AudioPolicy(val focus: Boolean = true, val pauseOnUnplug: Boolean = true, val pauseOnBackground: Boolean = true)
public enum class AudioEvent { LOST_FOCUS, UNPLUG, BACKGROUND }
internal fun AudioPolicy.pauses(event: AudioEvent): Boolean = when (event) {
    AudioEvent.LOST_FOCUS -> focus
    AudioEvent.UNPLUG -> pauseOnUnplug
    AudioEvent.BACKGROUND -> pauseOnBackground
}
internal expect fun observe(player: DuskPlayer, event: (AudioEvent) -> Unit): () -> Unit
internal expect val routeEvents: Boolean
public class DuskAudioFocusController(private val player: DuskPlayer) {
    public fun unplugSupport(): Outcome<Unit> = if (routeEvents) Outcome.Value(Unit)
        else Outcome.Unsupported("media.unplug", "平台无音频路由变化通知")
    internal fun bind() {
        player.cleanup.add(observe(player) { if (!player.released && player.policy.pauses(it)) player.pause() })
    }
}
