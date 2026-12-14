/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:06"
 * @version 0.1.0-alpha01
 * @description 视图拥有播放图层，退出组合时解绑并保留播放器。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.media.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import io.github.asasa868.dusk.media.player.*
import platform.AVFoundation.*
import platform.UIKit.UIView

private class VideoView(player: AVPlayer) : UIView() {
    val video = AVPlayerLayer.playerLayerWithPlayer(player)
    init { layer.addSublayer(video) }
    override fun layoutSubviews() {
        super.layoutSubviews()
        video.frame = bounds
    }
}

@Composable public actual fun DuskPlayerSurface(player: DuskPlayer, modifier: Modifier) {
    key(player) {
        UIKitView(factory = { VideoView((player.backend as IosPlayer).native) }, modifier = modifier,
            onRelease = { it.video.player = null; it.video.removeFromSuperlayer() })
    }
}
