/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按宿主配置创建独立播放器。
 */
package io.github.asasa868.dusk.media

import io.github.asasa868.dusk.media.audio.*
import io.github.asasa868.dusk.media.config.*
import io.github.asasa868.dusk.media.player.*

public object DuskMedia {
    public fun createPlayer(config: DuskMediaConfig = DuskMediaConfig()): DuskPlayer =
        DuskPlayer(engine(config), config.audio).also { DuskAudioFocusController(it).bind() }
}
