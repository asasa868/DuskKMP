/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 仅在视图可见时转换解码帧。
 */
package io.github.asasa868.dusk.media.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.media.player.*

@Composable public actual fun DuskPlayerSurface(player: DuskPlayer, modifier: Modifier) {
    val source = player.backend as DesktopPlayer
    DisposableEffect(source) {
        source.attached = true
        onDispose { source.attached = false; source.frame.value = null }
    }
    source.frame.collectAsState().value?.let { Image(it, null, modifier) }
}
