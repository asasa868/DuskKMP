/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:44"
 * @version 0.1.0-alpha01
 * @description 按系统版本检查原生会话能力。
 */
package io.github.asasa868.dusk.network.stream

import platform.Foundation.NSProcessInfo

internal actual fun browserSocket(): Boolean = false
internal actual fun checkStreaming() { check(NSProcessInfo.processInfo.operatingSystemVersionString.isNotEmpty()) }
