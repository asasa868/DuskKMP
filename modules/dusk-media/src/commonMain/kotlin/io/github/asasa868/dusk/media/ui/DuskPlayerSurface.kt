/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 视图随组合绑定，退出时保留播放器。
 */
package io.github.asasa868.dusk.media.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.media.player.DuskPlayer

@Composable public expect fun DuskPlayerSurface(player: DuskPlayer, modifier: Modifier = Modifier)
