/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 注册网页媒体动作并在会话关闭时归还。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.media.session

import io.github.asasa868.dusk.media.player.DuskPlayer
import io.github.asasa868.dusk.core.Outcome

private fun actions(play: () -> Unit, pause: () -> Unit, seek: (Double) -> Unit): Boolean = js("""
(() => {
    if (!navigator.mediaSession) return false;
    const session = navigator.mediaSession;
    session.setActionHandler('play',play);
    session.setActionHandler('pause',pause);
    session.setActionHandler('seekto',e=>seek(e.seekTime));
    return true;
})()
""")
private fun clear(): Unit = js("['play','pause','seekto'].forEach(a=>navigator.mediaSession.setActionHandler(a,null))")
internal actual fun connect(player: DuskPlayer): Outcome<() -> Unit> =
    if (actions(player::play, player::pause) { player.seekTo((it * 1000).toLong()) }) Outcome.Value(::clear)
    else Outcome.Unsupported("media.session", "浏览器没有媒体会话接口")
