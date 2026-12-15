/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 缓存上限与传输所有权由宿主指定，运行时只关闭自己创建的播放器。
 */
package io.github.asasa868.dusk.media.config

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.FileRef
import io.github.asasa868.dusk.media.DuskMedia
import io.github.asasa868.dusk.media.audio.AudioPolicy
import io.github.asasa868.dusk.media.player.DuskPlayer

public interface MediaTransport
public data class DuskMediaConfig(
    val cacheBytes: Long = 128L * 1024 * 1024, val cacheDir: FileRef? = null,
    val transport: MediaTransport? = null, val audio: AudioPolicy = AudioPolicy(),
) {
    init { require(cacheBytes >= 0) }
}
public class DuskMediaRuntime internal constructor(private val config: DuskMediaConfig) : DuskService() {
    private val players = mutableSetOf<DuskPlayer>()
    public fun createPlayer(): DuskPlayer {
        ensureServiceActive()
        return DuskMedia.createPlayer(config).also { player ->
            players.add(player)
            player.cleanup.add { players.remove(player) }
        }
    }
    override suspend fun close() { players.toList().forEach { it.release() } }
}
