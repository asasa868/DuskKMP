/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:47"
 * @version 0.1.0-alpha01
 * @description 浏览器没有可靠的传输分类，只采用公共层已识别的超时。
 */
package io.github.asasa868.dusk.network.failover

internal actual fun connectionFailure(error: Throwable): Boolean = false
