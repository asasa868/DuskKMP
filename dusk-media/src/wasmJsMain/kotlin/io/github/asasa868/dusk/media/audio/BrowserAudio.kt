/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 分别处理网页失焦和隐藏，解绑后移除监听。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.media.audio

import io.github.asasa868.dusk.media.player.DuskPlayer

internal actual val routeEvents: Boolean = false
private fun listen(blur: () -> Unit, hide: () -> Unit): JsAny = js("""
(() => {
    const changed = () => { if (document.hidden) hide(); };
    window.addEventListener('blur',blur);
    document.addEventListener('visibilitychange',changed);
    return () => { window.removeEventListener('blur',blur); document.removeEventListener('visibilitychange',changed); };
})()
""")
private fun clear(fn: JsAny): Unit = js("fn()")
internal actual fun observe(player: DuskPlayer, event: (AudioEvent) -> Unit): () -> Unit {
    val fn = listen({ event(AudioEvent.LOST_FOCUS) }, { event(AudioEvent.BACKGROUND) })
    return { clear(fn) }
}
