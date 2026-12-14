/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:06"
 * @version 0.1.0-alpha01
 * @description 仅在音频中断开始、旧设备离线或应用进入后台时通知策略层。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.media.audio

import io.github.asasa868.dusk.media.player.DuskPlayer
import platform.AVFAudio.*
import platform.Foundation.*
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

internal actual val routeEvents: Boolean = true
internal actual fun observe(player: DuskPlayer, event: (AudioEvent) -> Unit): () -> Unit {
    val center = NSNotificationCenter.defaultCenter
    val queue = NSOperationQueue.mainQueue
    val tokens = listOf(
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, queue) { event(AudioEvent.BACKGROUND) },
        center.addObserverForName(AVAudioSessionInterruptionNotification, null, queue) { note ->
            val type = note?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber
            if (type?.unsignedLongLongValue == AVAudioSessionInterruptionTypeBegan) event(AudioEvent.LOST_FOCUS)
        },
        center.addObserverForName(AVAudioSessionRouteChangeNotification, null, queue) { note ->
            val reason = note?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber
            if (reason?.unsignedLongLongValue == AVAudioSessionRouteChangeReasonOldDeviceUnavailable) event(AudioEvent.UNPLUG)
        },
    )
    return { tokens.forEach { center.removeObserver(it) } }
}
