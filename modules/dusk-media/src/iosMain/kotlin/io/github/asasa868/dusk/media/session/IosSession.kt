/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:06"
 * @version 0.1.0-alpha01
 * @description 绑定系统播放和暂停命令，关闭会话时交还音频焦点。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.media.session

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.media.player.DuskPlayer
import platform.AVFAudio.*
import platform.MediaPlayer.*
import platform.darwin.*

private var active: DuskPlayer? = null
internal actual fun connect(player: DuskPlayer): Outcome<() -> Unit> {
    if (active != null) return Outcome.Failure(DuskFailure("已有播放会话", "busy"))
    val audio = AVAudioSession.sharedInstance()
    if (!audio.setCategory(AVAudioSessionCategoryPlayback, error = null) || !audio.setActive(true, error = null)) {
        return Outcome.Failure(DuskFailure("无法激活音频会话", "audio_session"))
    }
    active = player
    val center = MPRemoteCommandCenter.sharedCommandCenter()
    fun bind(command: MPRemoteCommand, action: () -> Unit): Any = command.addTargetWithHandler {
        dispatch_async(dispatch_get_main_queue()) { if (active === player && !player.released) action() }
        MPRemoteCommandHandlerStatusSuccess
    }
    val play = bind(center.playCommand, player::play)
    val pause = bind(center.pauseCommand, player::pause)
    return Outcome.Value {
        center.playCommand.removeTarget(play)
        center.pauseCommand.removeTarget(pause)
        active = null
        audio.setActive(false, error = null)
        Unit
    }
}
