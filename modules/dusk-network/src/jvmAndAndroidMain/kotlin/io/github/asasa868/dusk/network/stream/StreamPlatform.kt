/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:44"
 * @version 0.1.0-alpha01
 * @description 原生引擎提供流和控制帧。
 */
package io.github.asasa868.dusk.network.stream

internal actual fun browserSocket(): Boolean = false
internal actual fun checkStreaming() { check(!browserSocket()) }
