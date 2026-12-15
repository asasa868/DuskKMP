/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:44"
 * @version 0.1.0-alpha01
 * @description 浏览器引擎依赖可取消的读取器和原生双向连接。
 */
package io.github.asasa868.dusk.network.stream

internal actual fun browserSocket(): Boolean = true
private fun supported(): Boolean = js("typeof ReadableStream !== 'undefined' && typeof AbortController !== 'undefined' && 'body' in Response.prototype")
internal actual fun checkStreaming() {
    if (!supported()) throw UnsupportedOperationException("stream_unsupported")
}
