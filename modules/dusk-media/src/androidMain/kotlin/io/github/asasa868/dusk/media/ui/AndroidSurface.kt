/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 解绑原生播放器视图，避免持有离开的活动。
 */
package io.github.asasa868.dusk.media.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import io.github.asasa868.dusk.media.player.*

@Composable public actual fun DuskPlayerSurface(player: DuskPlayer, modifier: Modifier) {
    AndroidView({ PlayerView(it) }, modifier, onRelease = { it.player = null }) {
        it.player = (player.backend as ExoDuskPlayerEngine).native
    }
}
