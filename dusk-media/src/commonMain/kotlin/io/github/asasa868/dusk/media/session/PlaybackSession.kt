/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 同一时刻只托管一个播放器，播放器关闭时同步解绑。
 */
package io.github.asasa868.dusk.media.session

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.media.player.*

internal expect fun connect(player: DuskPlayer): Outcome<() -> Unit>
public class PlaybackSession : DuskResource {
    private var detach: (() -> Unit)? = null
    public suspend fun attach(player: DuskPlayer): Outcome<Unit> {
        if (player.released) return Outcome.Failure(DuskFailure("播放器已释放", "released"))
        close()
        return when (val binding = connect(player)) {
            is Outcome.Value -> {
                val release = {
                    detach?.let { player.cleanup.remove(it) }
                    detach = null
                    binding.value()
                }
                detach = release
                player.cleanup.add(release)
                Outcome.Value(Unit)
            }
            is Outcome.Failure -> binding
            is Outcome.Unsupported -> binding
        }
    }
    override suspend fun close() { detach?.invoke() }
}
